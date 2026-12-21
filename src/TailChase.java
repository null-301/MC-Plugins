package chase;

import java.io.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.nio.file.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

public class TailChase extends JavaPlugin implements Listener {
    Ring ring = new Ring();
    Names names;
    Arena arena;
    Rules rules;
    YamlConfiguration data;
    File file;
    boolean easy,preparing,allowDuo;
    Settings options;
    int generation;
    boolean running() {return !ring.seats.isEmpty();}
    boolean lobbyBuilder(Player p) {
        return !running() && !preparing &&
            p.getUniqueId().toString().equals(getConfig().getString("lobby-builder",""));
    }
    boolean admin(CommandSender s) {
        return s instanceof ConsoleCommandSender || (s instanceof Player p &&
            p.getUniqueId().toString().equals(getConfig().getString("manager")));
    }
    static void say(Component msg) { Bukkit.getServer().sendMessage(text("◆ ",GOLD).append(msg)); }
    public void onEnable() {
        saveDefaultConfig();
        easy=getConfig().getBoolean("easy");
        options=new Settings(this);
        allowDuo=getConfig().getBoolean("allow-duo",false);
        arena=new Arena(getConfig());
        file=new File(getDataFolder(),"state.yml");
        data=new YamlConfiguration();
        try { if(file.exists()) data.load(file); }
        catch(Exception e) { throw new IllegalStateException("Cannot load state.yml",e); }
        names=new Names(this);
        rules=new Rules(this);
        for(String key:data.getStringList("seats")) {
            UUID id=UUID.fromString(key);
            ring.add(id);
            ring.owners.put(id,UUID.fromString(data.getString("owner."+id)));
            int left=data.getInt("down."+id);
            if(left>0) rules.down.put(id,left);
        }
        if (running()) for(World w:Bukkit.getWorlds()) w.setDifficulty(easy?Difficulty.EASY:Difficulty.NORMAL);
        for(Listener listener:List.of(this,names,rules)) Bukkit.getPluginManager().registerEvents(listener,this);
        Bukkit.getScheduler().runTaskTimer(this,names::updateSigns,2,2);
        Bukkit.getScheduler().runTaskTimer(this,rules::second,20,20);
        Bukkit.getScheduler().runTaskTimer(this,rules::particles,2,2);
        Bukkit.getScheduler().runTaskTimer(this,rules::heartbeat,1,2);
        getLogger().info("TailChase ready | "+ring.count()+" teams | lobby "+arena.lobby.toVector());
    }
    void save() {
        data.set("seats",ring.seats.stream().map(UUID::toString).toList());
        data.set("owner",null);
        data.set("down",null);
        data.set("discovered",null);
        for(UUID id:ring.seats) {
            data.set("owner."+id,ring.owners.get(id).toString());
            data.set("down."+id,rules.down.get(id));
        }
        File temp=new File(getDataFolder(),"state.tmp");
        try {
            data.save(temp);
            Files.move(temp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } catch(IOException e) { getLogger().severe("경기 저장 실패 "+e); }
    }
    public void onDisable() {
        if (names!=null) {
            save();
            rules.reset();
            names.close();
        }
    }
    void lobby(Player p) {
        rules.clearMember(p);
        p.setGravity(true);
        p.setFallDistance(0);
        p.clearActivePotionEffects();
        p.setFoodLevel(20);
        p.setHealth(20);
        p.setFireTicks(0);
        p.setGameMode(lobbyBuilder(p)?GameMode.CREATIVE:GameMode.ADVENTURE);
        p.teleport(arena.lobby);
        p.sendMessage(text("대기 중  ·  /실명 이름  ·  /꼬리 규칙",AQUA));
        if(lobbyBuilder(p)) p.sendMessage(text("로비 건축 가능  ·  경기 시작 시 빈손 생존 모드로 전환됩니다.",GOLD));
    }
    @EventHandler public void join(PlayerJoinEvent e) {
        Player p=e.getPlayer();
        UUID id=p.getUniqueId();
        data.set("accounts."+id,p.getName());
        names.refresh(p);
        e.joinMessage(names.plain(id).append(text(" 님이 접속했습니다.",GRAY)));
        if (!running()) lobby(p);
        else if (!ring.owners.containsKey(id)) {
            p.setGameMode(GameMode.SPECTATOR);
            p.sendMessage(text("이미 시작한 경기입니다. 관전 모드로 참여합니다.",GRAY));
        } else {
            rules.restore(p);
            p.sendActionBar(names.relationship(id));
        }
        save();
    }
    @EventHandler public void quit(PlayerQuitEvent e) {
        Player p=e.getPlayer();
        rules.clearMember(p);
        names.remove(p);
        rules.silence(p);
        e.quitMessage(names.plain(p.getUniqueId()).append(text(" 님이 나갔습니다.",GRAY)));
        save();
    }
    void announce() {
        rules.refreshMembers();
        for(Player p:Bukkit.getOnlinePlayers()) {
            names.refresh(p);
            if(rules.active(p)) p.sendActionBar(names.relationship(p.getUniqueId()));
        }
    }
    void begin(CommandSender sender) {
        if(running() || preparing) {sender.sendMessage("이미 진행 중입니다.");return;}
        List<Player> players=new ArrayList<>(Bukkit.getOnlinePlayers());
        if((players.size()<4 || players.size()>8) && !(allowDuo && players.size()==2)) {
            sender.sendMessage("접속자 "+(allowDuo?"2명 또는 ":"")+"4~8명이 필요합니다.");return;
        }
        List<String> missing=players.stream().filter(p->!data.contains("names."+p.getUniqueId())).map(Player::getName).toList();
        if(!missing.isEmpty()) {sender.sendMessage("먼저 /실명 이름 등록 필요 · "+String.join(", ",missing));return;}
        preparing=true;
        int round=++generation;
        say(text("시작 위치를 찾는 중입니다. 모두 접속을 유지해 주세요.",YELLOW));
        Collections.shuffle(players);
        List<CompletableFuture<Location>> points=new ArrayList<>();
        double first=Math.random()*Math.PI*2;
        List<Location> reserved=new ArrayList<>();
        for(int i=0;i<players.size();i++) points.add(arena.spawn(first+i*2*Math.PI/players.size(),0,reserved));
        CompletableFuture.allOf(points.toArray(CompletableFuture[]::new)).whenComplete((ok,err)->
            Bukkit.getScheduler().runTask(this,()->{
                if(round!=generation) return;
                preparing=false;
                if(err!=null || !new HashSet<>(Bukkit.getOnlinePlayers()).equals(new HashSet<>(players))) {
                    say(text("시작 취소 · 지형 또는 접속 인원이 바뀌었습니다. 다시 시작해 주세요.",RED));
                    if (err!=null) getLogger().warning(err.toString());
                    return;
                }
                Collections.shuffle(points);
                for(Player p:players) ring.add(p.getUniqueId());
                save();
                arena.world.setTime(1000);
                arena.world.setStorm(false);
                for(World w:Bukkit.getWorlds()) w.setDifficulty(easy?Difficulty.EASY:Difficulty.NORMAL);
                for(int i=0;i<players.size();i++) {
                    Player p=players.get(i);
                    if(p.getVehicle() instanceof Cushion) p.leaveVehicle();
                    p.getInventory().clear();
                    p.getEnderChest().clear();
                    p.setExp(0); p.setLevel(0); p.setTotalExperience(0);
                    p.setRespawnLocation(null,true);
                    p.clearActivePotionEffects();
                    p.setFireTicks(0); p.setFallDistance(0);
                    p.setHealth(20); p.setFoodLevel(20); p.setSaturation(5);
                    p.setGameMode(GameMode.SURVIVAL);
                    p.teleport(points.get(i).join());
                    p.showTitle(Title.title(text("꼬리잡기",GOLD),text("표적 < 내 팀 < 추격자",WHITE)));
                }
                say(text("경기 시작! 지정된 표적만 공격할 수 있습니다.",GREEN));
                announce();
            }));
    }
    void finish(UUID winner) {
        generation++;
        preparing=false;
        Component result=winner==null ? text("경기 중단",YELLOW) : names.tag(winner).append(text(" 팀 우승!",GOLD));
        say(result);
        ring=new Ring();
        rules.reset();
        save();
        for(Player p:Bukkit.getOnlinePlayers()) {
            p.showTitle(Title.title(result,text("대기 장소로 돌아갑니다.",GRAY)));
            names.refresh(p);
            if(!p.isDead()) lobby(p);
        }
    }
    void register(CommandSender s,String[] args) {
        Player who=s instanceof Player p ? p : null;
        if(args.length==2 && admin(s)) who=Bukkit.getPlayerExact(args[0]);
        else if(args.length!=1) {s.sendMessage("/실명 이름"+(admin(s)?"  또는  /실명 마크닉네임 이름":""));return;}
        if(who==null) {s.sendMessage("접속 중인 마크 닉네임을 확인하세요.");return;}
        if((running()||preparing) && !admin(s)) {s.sendMessage("경기 중에는 관리자만 변경할 수 있습니다.");return;}
        String name=args[args.length-1];
        if(!name.matches("[가-힣a-zA-Z]{1,12}")) {s.sendMessage("공백 없이 한글·영문 1~12자로 등록하세요.");return;}
        UUID id=who.getUniqueId();
        var entries=data.getConfigurationSection("names");
        if(entries!=null) for(String key:entries.getKeys(false)) {
            if(!key.equals(id.toString()) && name.equalsIgnoreCase(entries.getString(key))) {
                s.sendMessage("이미 사용 중인 이름입니다. 성이나 이니셜을 덧붙여 주세요.");return;
            }
        }
        data.set("names."+id,name);
        save();
        names.refresh(who);
        who.sendMessage(text("표시 이름 등록 완료  ·  ",GRAY).append(names.tag(id)));
        if(s!=who) s.sendMessage(text(who.getName()+"  →  ",GRAY).append(names.plain(id)));
    }
    String settings() {
        return "난이도 "+(easy?"쉬움":"보통")+"  ·  빈손 시작  ·  팀원 공격 "+options.scope.label+" (표적 팀 한정)"
            +"  ·  인벤토리 유지"+(allowDuo?"  ·  2인 테스트 허용":"");
    }
    public boolean onCommand(CommandSender s,Command cmd,String label,String[] a) {
        if(cmd.getName().equals("realname")) {register(s,a);return true;}
        String sub=a.length==0?"도움":a[0];
        switch(sub) {
            case "상태","status" -> {
                s.sendMessage(settings());
                s.sendMessage(running()?"남은 팀 "+ring.count():preparing?"시작 준비 중":"대기 중");
            }
            case "규칙","도움" -> {
                s.sendMessage("/실명 이름  ·  /꼬리 상태  ·  /꼬리 규칙");
                s.sendMessage("리더는 표적 리더만 공격합니다. 표적 팀원 처치는 포획으로 계산하지 않습니다.");
                s.sendMessage("하단에는 표적 < 내 팀 < 추격자 순서로 세 팀의 색이 표시됩니다.");
                s.sendMessage("자연사 기절 "+options.get(Settings.Option.DOWN)+"초 · 팀원 거리 "+options.get(Settings.Option.LEASH)+"블록 · 심장 "+options.get(Settings.Option.PULSE)+"블록 (0이면 꺼짐)");
                s.sendMessage("리더만 다이아 우클릭으로 추적합니다. 비용 "+options.get(Settings.Option.COST)+"개 · /꼬리 설정 으로 상세 수치 확인");
                s.sendMessage(settings());
                if(admin(s)) s.sendMessage("/꼬리 시작 | 종료 | 2인테스트 켜기/끄기 | 설정 항목 값 | 기절해제 닉네임/전체 | 난이도 쉬움/보통");
            }
            case "설정" -> {
                if(a.length==1)options.show(s);
                else if(!admin(s))s.sendMessage("관리자 전용입니다.");
                else if(a.length!=3)s.sendMessage("/꼬리 설정 항목 값");
                else options.change(s,a[1],a[2]);
            }
            default -> {
                if(!admin(s)) {s.sendMessage("관리자 전용입니다.");return true;}
                String arg=a.length==2?a[1]:"";
                switch(sub) {
                    case "시작","start" -> begin(s);
                    case "종료","stop" -> {if(running()||preparing) finish(null);else s.sendMessage("이미 대기 중입니다.");}
                    case "2인테스트" -> {
                        if(!Set.of("켜기","끄기").contains(arg)) {s.sendMessage("/꼬리 2인테스트 켜기 또는 끄기");break;}
                        allowDuo=arg.equals("켜기");
                        getConfig().set("allow-duo",allowDuo); saveConfig();
                        s.sendMessage("다음 경기 시작 인원  ·  "+(allowDuo?"2명 또는 ":"")+"4~8명");
                    }
                    case "팀원공격" -> options.change(s,"공격",arg);
                    case "기절해제" -> rules.release(s,arg);
                    case "난이도" -> {
                        if(running()||preparing) {s.sendMessage("경기 전에만 변경할 수 있습니다.");break;}
                        if(!Set.of("쉬움","보통").contains(arg)) {s.sendMessage("/꼬리 난이도 쉬움 또는 보통");break;}
                        easy=arg.equals("쉬움");
                        getConfig().set("easy",easy); saveConfig();
                        say(text(settings(),YELLOW));
                    }
                    default -> s.sendMessage("/꼬리 도움");
                }
            }
        }
        return true;
    }
    public List<String> onTabComplete(CommandSender s, Command c,String label,String[] a) {
        if(!c.getName().equals("tail")) return List.of();
        List<String> options=new ArrayList<>();
        if(a.length==1) {
            options.addAll(List.of("규칙","상태","설정"));
            if(admin(s)) options.addAll(List.of("시작","종료","팀원공격","난이도","2인테스트","기절해제"));
        } else if(a.length==2 && admin(s)) {
            if(a[0].equals("설정"))options.addAll(this.options.keys());
            if(a[0].equals("기절해제")){
                options.add("전체");
                for(Player p:Bukkit.getOnlinePlayers())if(rules.frozen(p))options.add(p.getName());
            }
            if(a[0].equals("팀원공격"))options.addAll(List.of("금지","리더만","팀원만","전원"));
            if(a[0].equals("2인테스트")) options.addAll(List.of("켜기","끄기"));
            if(a[0].equals("난이도")) options.addAll(List.of("쉬움","보통"));
        } else if(a.length==3 && admin(s) && a[0].equals("설정") && a[1].equals("공격")){
            options.addAll(List.of("금지","리더만","팀원만","전원"));
        }
        return options.stream().filter(o->o.startsWith(a[a.length-1])).toList();
    }
}

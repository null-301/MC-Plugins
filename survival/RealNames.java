package survival;

import java.io.File;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Team;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

public final class RealNames extends JavaPlugin implements Listener {
    private final Map<UUID,TextDisplay> signs=new HashMap<>();
    private final YamlConfiguration state=new YamlConfiguration();
    private File namesFile;
    private UUID manager;
    private Team hidden;

    @Override public void onEnable() {
        if(Bukkit.getPluginManager().getPlugin("TailChase")!=null)
            throw new IllegalStateException("Stop the server and select one game mode.");
        // The two server modes are mutually exclusive. Preserve existing registrations
        // and update only names and accounts when a player explicitly registers.
        File shared=new File(getDataFolder().getParentFile(),"TailChase");
        namesFile=new File(shared,"state.yml");
        try {
            Files.createDirectories(shared.toPath());
            if(namesFile.isFile())state.load(namesFile);
            var settings=new YamlConfiguration();
            File config=new File(shared,"config.yml");
            if(config.isFile())settings.load(config);
            String id=settings.getString("manager","").trim();
            if(!id.isEmpty())manager=UUID.fromString(id);
        } catch(Exception ex) {throw new IllegalStateException("실명 데이터 로드 실패",ex);}
        var board=Bukkit.getScoreboardManager().getMainScoreboard();
        hidden=board.getTeam("survival_names");
        if(hidden==null) hidden=board.registerNewTeam("survival_names");
        hidden.setOption(Team.Option.NAME_TAG_VISIBILITY,Team.OptionStatus.NEVER);
        hidden.setAllowFriendlyFire(true);
        hidden.setCanSeeFriendlyInvisibles(false);
        Bukkit.getPluginManager().registerEvents(this,this);
        for(World w:Bukkit.getWorlds()) keepItems(w);
        Bukkit.getScheduler().runTaskTimer(this,this::updateSigns,2,2);
        var names=state.getConfigurationSection("names");
        getLogger().info("Registered names: "+(names==null?0:names.getKeys(false).size()));
    }
    private void keepItems(World world) {
        world.setGameRule(GameRules.KEEP_INVENTORY,true);
        getLogger().info(world.getName()+" | difficulty="+world.getDifficulty()
            +" | keepInventory="+world.getGameRuleValue(GameRules.KEEP_INVENTORY));
    }
    @EventHandler public void loadWorld(WorldLoadEvent event) {keepItems(event.getWorld());}
    @Override public void onDisable() {
        signs.values().forEach(Entity::remove);
        if(hidden!=null) hidden.unregister();
    }
    private Component name(Player p) {
        return text(state.getString("names."+p.getUniqueId(),p.getName()),WHITE);
    }
    private void refresh(Player p) {
        Component name=name(p);
        p.displayName(name);
        p.playerListName(name);
        TextDisplay sign=signs.get(p.getUniqueId());
        if(sign!=null) sign.text(name);
    }
    @EventHandler public void join(PlayerJoinEvent event) {
        Player p=event.getPlayer();
        hidden.addEntry(p.getName());
        refresh(p);
        event.joinMessage(name(p).append(text(" 님이 접속했습니다.",GRAY)));
        if(!state.contains("names."+p.getUniqueId()))
            p.sendMessage(text("/실명 이름  ·  함께 플레이할 친구들에게 표시할 이름을 등록하세요.",AQUA));
    }
    @EventHandler public void quit(PlayerQuitEvent event) {
        Player p=event.getPlayer();
        remove(p);
        event.quitMessage(name(p).append(text(" 님이 나갔습니다.",GRAY)));
    }
    @EventHandler public void chat(AsyncChatEvent event) {
        event.renderer((source,display,msg,viewer)->display.append(text("  »  ",GRAY)).append(msg.colorIfAbsent(WHITE)));
    }
    private void remove(Player p) {
        TextDisplay d=signs.remove(p.getUniqueId());
        if(d!=null) d.remove();
    }
    private void updateSigns() {
        for(Player p:Bukkit.getOnlinePlayers()) {
            if(p.isDead() || p.isSneaking() || p.isInvisible() || p.getGameMode()==GameMode.SPECTATOR) {
                remove(p);
                continue;
            }
            Location pos=p.getLocation().add(0,p.getHeight()+.28,0);
            TextDisplay d=signs.get(p.getUniqueId());
            if(d==null || !d.isValid() || d.getWorld()!=p.getWorld()) {
                remove(p);
                d=p.getWorld().spawn(pos,TextDisplay.class,entity->{
                    entity.setPersistent(false);
                    entity.setBillboard(Display.Billboard.CENTER);
                    entity.setTeleportDuration(2);
                    entity.setSeeThrough(false);
                    entity.setViewRange(.75f);
                    entity.text(name(p));
                });
                signs.put(p.getUniqueId(),d);
                p.hideEntity(this,d);
            } else if(d.getLocation().distanceSquared(pos)>.001) d.teleport(pos);
        }
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        Player p=sender instanceof Player player?player:null;
        boolean admin=sender instanceof ConsoleCommandSender || p!=null && p.getUniqueId().equals(manager);
        if(args.length==2 && admin) p=Bukkit.getPlayerExact(args[0]);
        else if(args.length!=1) {sender.sendMessage("/실명 이름"+(admin?"  또는  /실명 마크닉네임 이름":""));return true;}
        if(p==null) {sender.sendMessage("접속 중인 닉네임을 확인하세요.");return true;}
        String value=args[args.length-1];
        if(!value.matches("[가-힣a-zA-Z]{1,12}")) {sender.sendMessage("공백 없이 한글·영문 1~12자로 등록하세요.");return true;}
        String id=p.getUniqueId().toString();
        var entries=state.getConfigurationSection("names");
        if(entries!=null) for(String key:entries.getKeys(false)) {
            if(!key.equals(id) && value.equalsIgnoreCase(entries.getString(key))) {
                sender.sendMessage("이미 사용 중인 이름입니다.");return true;
            }
        }
        String old=state.getString("names."+id),account=state.getString("accounts."+id);
        state.set("names."+id,value);
        state.set("accounts."+id,p.getName());
        try {
            File tmp=new File(namesFile.getParentFile(),"names.tmp");
            state.save(tmp);
            Files.move(tmp.toPath(),namesFile.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } catch(Exception ex) {
            state.set("names."+id,old);state.set("accounts."+id,account);
            getLogger().severe("실명 저장 실패 "+ex);
            sender.sendMessage("저장하지 못했습니다. 서버 로그를 확인하세요.");
            return true;
        }
        refresh(p);
        p.sendMessage(text("표시 이름 등록 완료  ·  ",GREEN).append(name(p)));
        if(sender!=p) sender.sendMessage(text(p.getName()+" → "+value));
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String alias,String[] args) {
        return List.of();
    }
}

package chase;

import java.util.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.potion.PotionEffectType;

final class Settings {
    enum Option {
        HEARTS("체력","member-hearts",10,1,40),
        WEAK("나약함","member-effects.weakness",0,0,5),
        SLOW("구속","member-effects.slowness",0,0,5),
        MINING("채굴피로","member-effects.mining-fatigue",0,0,5),
        HUNGER("허기","member-effects.hunger",0,0,5),
        GLOW("발광","member-effects.glowing",0,0,1),
        LEASH("거리","leash-blocks",80,0,10000),
        WARN("경고","warning-seconds",15,0,3600),
        DAMAGE("피해","damage-per-second",1,0,20),
        DOWN("기절","down-seconds",180,0,3600),
        PULSE("심장","heartbeat-blocks",50,0,256),
        COST("추적비용","diamond-cost",1,1,64),
        TRAIL("파티클","particle-ticks",30,4,100),
        NAME("이름표","discovery-blocks",40,1,48),
        ANGLE("시야각","name-angle",40,1,180),
        SPEED("알신속","egg-speed",1,0,5),
        REGEN("알재생","egg-regeneration",1,0,5),
        POWER("알힘","egg-strength",1,0,5);
        final String label,path;
        final int initial,min,max;
        Option(String label,String path,int initial,int min,int max){
            this.label=label;this.path=path;this.initial=initial;this.min=min;this.max=max;
        }
        double parse(String text){
            double n;
            try{n=Double.parseDouble(text);}catch(NumberFormatException ex){n=Double.NaN;}
            if(!Double.isFinite(n)||n<min||n>max||(this!=DAMAGE && n!=Math.rint(n)))
                throw new IllegalArgumentException(label+" 범위 "+min+"~"+max+(this==DAMAGE?"":" 정수"));
            return n;
        }
    }
    final EnumMap<Option,Double> values=new EnumMap<>(Option.class);
    final Map<Option,PotionEffectType> debuffs=Map.of(
        Option.WEAK,PotionEffectType.WEAKNESS,Option.SLOW,PotionEffectType.SLOWNESS,
        Option.MINING,PotionEffectType.MINING_FATIGUE,Option.HUNGER,PotionEffectType.HUNGER,Option.GLOW,PotionEffectType.GLOWING);
    Ring.Scope scope;
    final TailChase plugin;
    Settings(TailChase plugin){
        this.plugin=plugin;
        FileConfiguration cfg=plugin.getConfig();
        for(Option o:Option.values()){
            int initial=o.initial;
            if(o==Option.SPEED||o==Option.REGEN||o==Option.POWER)
                initial=Math.clamp(cfg.getInt("egg-amplifier",0),0,4)+1;
            String value=cfg.contains(o.path,true)?cfg.getString(o.path):Integer.toString(initial);
            try{values.put(o,o.parse(value));}
            catch(IllegalArgumentException ex){plugin.getLogger().warning(o.path+" invalid, using "+initial);values.put(o,(double)initial);}
        }
        String label=cfg.contains("member-attack",true)?cfg.getString("member-attack"):
            (cfg.getBoolean("team-attack",false)?"LEADER":"NONE");
        try{scope=Ring.Scope.parse(label);}
        catch(IllegalArgumentException e){scope=Ring.Scope.NONE;plugin.getLogger().warning("Invalid member-attack, using NONE");}
    }
    int get(Option o){return values.get(o).intValue();}
    List<String> keys(){
        List<String> result=new ArrayList<>(List.of("공격"));
        for(Option o:Option.values())result.add(o.label);
        return result;
    }
    void show(CommandSender s){
        s.sendMessage("팀원 공격 "+scope.label+" (표적 팀 한정) · /꼬리 설정 항목 값");
        var row=new StringJoiner(" · ");
        for(Option o:Option.values()){
            row.add(o.label+" "+(o==Option.DAMAGE?values.get(o).toString():Integer.toString(get(o))));
            if(o.ordinal()%4==3 || o==Option.POWER){s.sendMessage(row.toString());row=new StringJoiner(" · ");}
        }
    }
    void change(CommandSender s,String key,String input){
        if(plugin.preparing){s.sendMessage("경기 시작 준비가 끝난 뒤 시도하세요.");return;}
        try{
            String display;
            if(key.equals("공격")){
                scope=Ring.Scope.parse(input);
                plugin.getConfig().set("member-attack",scope.name());
                plugin.getConfig().set("team-attack",null);
                display=scope.label+" (표적 팀 한정)";
            }else{
                Option o=Arrays.stream(Option.values()).filter(x->x.label.equals(key)).findFirst()
                    .orElseThrow(()->new IllegalArgumentException("/꼬리 설정 으로 항목을 확인하세요."));
                double n=o.parse(input);
                values.put(o,n);
                if(o==Option.DAMAGE)plugin.getConfig().set(o.path,n);
                else plugin.getConfig().set(o.path,(int)n);
                display=o==Option.DAMAGE?Double.toString(n):Integer.toString((int)n);
                if(o==Option.LEASH||o==Option.WARN)plugin.rules.far.clear();
                plugin.rules.refreshMembers();
                if(o==Option.DOWN)plugin.rules.shortenDown(get(o));
            }
            plugin.saveConfig();
            TailChase.say(net.kyori.adventure.text.Component.text("설정 변경 · "+key+" "+display));
        }catch(IllegalArgumentException ex){s.sendMessage(ex.getMessage());}
    }
}

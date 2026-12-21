package friends.voice;

import java.io.File;
import java.net.URI;
import java.security.SecureRandom;
import java.util.*;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class VoicePlugin extends JavaPlugin implements Listener {
    private final SecureRandom random=new SecureRandom();
    private final Map<UUID,Integer> assigned=new HashMap<>();
    private Relay relay;
    private URI origin;
    private static final String[] ROLES={"listen","broadcast","call"};

    @Override public void onEnable(){
        saveDefaultConfig();
        try{
            if(Bukkit.getPluginManager().getPlugin("OpenAudioMc")!=null)
                throw new IllegalStateException("OpenAudioMc must be parked before enabling FriendsVoice");
            origin=URI.create(getConfig().getString("origin",""));
            int port=getConfig().getInt("port");
            if(port<1||port>65535)throw new IllegalArgumentException("Invalid port");
            if(!origin.toString().equals("http://127.0.0.1:"+port) &&
                    !Relay.validOrigin(origin))
                throw new IllegalArgumentException("Use the dedicated HTTPS origin or local test origin");
            var route=new Relay.Route(getConfig().getString("bind","127.0.0.1"),
                                      getConfig().getString("proxy","127.0.0.1"));
            if((!route.loopback() || !"127.0.0.1".equals(Bukkit.getIp())) &&
                    (!Bukkit.getOnlineMode()||!"https".equals(origin.getScheme())))
                throw new IllegalArgumentException("Internet access requires online mode and HTTPS");
            int radius=50;
            File old=new File(getDataFolder().getParentFile(),"OpenAudioMc/config.yml");
            if(old.exists()){
                var config=new YamlConfiguration();
                config.load(old);
                if(config.getBoolean("options.voicechat-moderation-support",true))
                    throw new IllegalStateException("OpenAudioMc moderation must be explicitly disabled");
                radius=config.getInt("options.voicechat-radius",0);
            }
            if(radius!=50)throw new IllegalArgumentException("Expected voice radius 50");
            for(int i=0;i<ROLES.length;i++)for(String id:getConfig().getStringList("roles."+ROLES[i]))
                assigned.merge(UUID.fromString(id),1<<i,(a,b)->a|b);
            relay=new Relay(origin,radius);
            relay.bind(port,route);
            Bukkit.getPluginManager().registerEvents(this,this);
            Bukkit.getScheduler().runTaskTimer(this,this::update,1L,1L);
            getLogger().info("Voice ready on port "+port+" | radius "+radius);
        }catch(Exception ex){
            getLogger().severe("Voice disabled. Check port, online mode, HTTPS, role configuration and plugin conflicts.");
            Bukkit.getPluginManager().disablePlugin(this);
        }
    }
    @Override public void onDisable(){if(relay!=null)relay.close();}
    private void update(){
        Map<UUID,Room.PlayerInfo> snapshot=new HashMap<>();
        for(Player p:Bukkit.getOnlinePlayers()){
            UUID id=p.getUniqueId();
            int permissions=assigned.getOrDefault(id,0);
            for(int i=0;i<ROLES.length;i++)if(p.hasPermission("friendsvoice."+ROLES[i]))permissions|=1<<i;
            var l=p.getLocation();
            String name=PlainTextComponentSerializer.plainText().serialize(p.displayName());
            snapshot.put(id,new Room.PlayerInfo(name,p.getWorld().getUID(),l.getX(),l.getY(),l.getZ(),permissions));
        }
        relay.snapshot(snapshot);
    }
    @EventHandler public void quit(PlayerQuitEvent e){relay.leave(e.getPlayer().getUniqueId());}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)||args.length!=0)return false;
        byte[] bytes=new byte[32];
        random.nextBytes(bytes);
        String code=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        update();
        relay.issue(p.getUniqueId(),code);
        p.sendMessage(text("[ 음성 채팅 열기 ]",AQUA).clickEvent(ClickEvent.openUrl(origin+"/#"+code))
                .append(text("  60초 안에 한 번만 사용하세요. 링크 공유 금지",GRAY).clickEvent(null)));
        return true;
    }
}

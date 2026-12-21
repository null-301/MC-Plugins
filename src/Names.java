package chase;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.scoreboard.Team;
import org.bukkit.event.*;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class Names implements Listener {
    private static final NamedTextColor[] COLORS = {LIGHT_PURPLE,RED,GOLD,YELLOW,GREEN,AQUA,BLUE,DARK_PURPLE};
    private static final String[] LABELS = {"분홍","빨강","주황","노랑","초록","파랑","남색","보라"};
    private final TailChase plugin;
    private final Team hidden;
    private final Map<UUID,TextDisplay> signs = new HashMap<>();
    Names(TailChase plugin) {
        this.plugin = plugin;
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        var existing = board.getTeam("chase_names");
        hidden = existing != null ? existing : board.registerNewTeam("chase_names");
        hidden.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        hidden.setAllowFriendlyFire(true);
        hidden.setCanSeeFriendlyInvisibles(false);
    }
    private String raw(UUID id) {
        return plugin.data.getString("names."+id,plugin.data.getString("accounts."+id,"미등록"));
    }
    Component plain(UUID id) { return text(raw(id),WHITE); }
    Component tag(UUID id) {
        UUID owner = plugin.ring.owners.get(id);
        int i = plugin.ring.seats.indexOf(owner);
        if (i<0) return plain(id);
        return text("["+LABELS[i]+(owner.equals(id) ? "" : " 팀원")+"] "+raw(id), COLORS[i]);
    }
    private static Component teamColor(Ring ring,UUID leader) {
        int i=ring.seats.indexOf(leader);
        return text("["+LABELS[i]+"]",COLORS[i]);
    }
    Component relationship(UUID viewer) {
        return relationship(plugin.ring,viewer);
    }
    static Component relationship(Ring ring,UUID viewer) {
        UUID target=ring.target(viewer);
        if(target==null) return Component.empty();
        Component arrow=text(" < ",GRAY);
        return Component.text().append(teamColor(ring,target)).append(arrow)
            .append(teamColor(ring,ring.owners.get(viewer))).append(arrow)
            .append(teamColor(ring,ring.hunter(viewer))).build();
    }
    void refresh(Player p) {
        hidden.addEntry(p.getName());
        // Keep the roster neutral even after players see each other's nameplates.
        Component name = plain(p.getUniqueId());
        p.displayName(name);
        p.playerListName(name);
        TextDisplay sign = signs.get(p.getUniqueId());
        if (sign!=null) sign.text(tag(p.getUniqueId()));
    }
    @EventHandler
    public void chat(AsyncChatEvent event) {
        event.renderer((source, name, message, viewer) ->
            name.append(text("  »  ",GRAY)).append(message.colorIfAbsent(WHITE)));
    }
    void remove(Player p) {
        TextDisplay d = signs.remove(p.getUniqueId());
        if (d!=null) d.remove();
    }
    private boolean inSight(Player viewer,Player subject,Location label) {
        if(viewer==subject || viewer.isDead() || viewer.getWorld()!=subject.getWorld()
                || !viewer.canSee(subject) || viewer.getLocation().distanceSquared(subject.getLocation())>Math.pow(plugin.options.get(Settings.Option.NAME),2)) return false;
        Location eye=viewer.getEyeLocation();
        var ray=label.toVector().subtract(eye.toVector());
        double distance=ray.length();
        if(distance<.01) return true;
        ray.multiply(1/distance);
        if(eye.getDirection().dot(ray)<Math.cos(Math.toRadians(plugin.options.get(Settings.Option.ANGLE)))) return false;
        return viewer.getWorld().rayTraceBlocks(eye,ray,distance,FluidCollisionMode.NEVER,true)==null;
    }
    void updateSigns() {
        for (Player p:Bukkit.getOnlinePlayers()) {
            if (p.isDead() || p.isSneaking() || p.isInvisible() || p.getGameMode()==GameMode.SPECTATOR) {
                remove(p);
                continue;
            }
            UUID id=p.getUniqueId();
            Location pos=p.getLocation().add(0,p.getHeight()+.28,0);
            TextDisplay d=signs.get(id);
            if (d==null || !d.isValid() || d.getWorld()!=p.getWorld()) {
                remove(p);
                d=p.getWorld().spawn(pos,TextDisplay.class, entity -> {
                    entity.setPersistent(false);
                    entity.setVisibleByDefault(false);
                    entity.setBillboard(Display.Billboard.CENTER);
                    entity.setTeleportDuration(2);
                    entity.setSeeThrough(false);
                    entity.setViewRange(.75f);
                    entity.text(tag(id));
                });
                signs.put(id,d);
            } else if (d.getLocation().distanceSquared(pos)>.001) d.teleport(pos);
            for(Player viewer:Bukkit.getOnlinePlayers()) {
                boolean visible=inSight(viewer,p,pos);
                if(visible && !viewer.canSee(d)) viewer.showEntity(plugin,d);
                if(!visible && viewer.canSee(d)) viewer.hideEntity(plugin,d);
            }
        }
    }
    void close() {
        signs.values().forEach(Entity::remove);
        hidden.unregister();
    }
}

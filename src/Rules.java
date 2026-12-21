package chase;

import java.util.*;
import static chase.Settings.Option.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.CommandSender;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class Rules implements Listener {
    final TailChase plugin;
    final Settings cfg;
    private final NamespacedKey healthKey;
    private final Map<UUID,Integer> pulses=new HashMap<>();

    final Map<UUID,Integer> down=new HashMap<>(), far=new HashMap<>();
    final Map<UUID,Location> respawn=new HashMap<>();
    private record Trail(Location origin, Vector direction, UUID target, int age) {}
    private final Map<UUID,Trail> trails=new HashMap<>();
    private static final Particle.DustOptions CYAN=new Particle.DustOptions(Color.fromRGB(36,229,231),1.0f);
    private static final Particle.DustOptions LIGHT=new Particle.DustOptions(Color.fromRGB(192,255,255),1.25f);
    int clock;
    Rules(TailChase p) {
        plugin=p;
        cfg=p.options;
        healthKey=new NamespacedKey(p,"member_hearts");
    }
    private boolean member(Player p){return active(p)&&!plugin.ring.leader(p.getUniqueId());}
    void clearMember(Player p){
        var hp=p.getAttribute(Attribute.MAX_HEALTH);
        if(hp!=null && hp.getModifier(healthKey)!=null){
            hp.removeModifier(healthKey);
            if(!p.isDead()&&p.getHealth()>hp.getValue())p.setHealth(hp.getValue());
        }
    }
    void applyMember(Player p){
        if(p.isDead())return;
        if(!member(p)){clearMember(p);return;}
        var hp=p.getAttribute(Attribute.MAX_HEALTH);
        double offset=cfg.get(HEARTS)*2-hp.getBaseValue();
        var old=hp.getModifier(healthKey);
        if(old!=null && old.getAmount()!=offset)hp.removeModifier(healthKey);
        if(offset!=0&&hp.getModifier(healthKey)==null)
            hp.addTransientModifier(new AttributeModifier(healthKey,offset,AttributeModifier.Operation.ADD_NUMBER));
        if(p.getHealth()>hp.getValue())p.setHealth(hp.getValue());
        cfg.debuffs.forEach((o,type)->{
            int level=cfg.get(o);
            if(level>0)p.addPotionEffect(new PotionEffect(type,45,level-1,true,false,true));
        });
    }
    void refreshMembers(){
        for(Player p:Bukkit.getOnlinePlayers())applyMember(p);
    }
    private void wake(UUID id){
        down.remove(id);
        Player p=Bukkit.getPlayer(id);
        if(p!=null&&!p.isDead()){
            restore(p);
            p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
            p.setFireTicks(0);
            p.sendMessage(text("부활했습니다!",GREEN));
        }
    }
    void shortenDown(int seconds){
        for(UUID id:List.copyOf(down.keySet())){
            if(seconds==0)wake(id);
            else down.computeIfPresent(id,(key,n)->Math.min(n,seconds));
        }
        plugin.save();
    }
    void release(CommandSender sender,String arg){
        if(arg.isBlank()){sender.sendMessage("/꼬리 기절해제 마크닉네임 또는 전체");return;}
        int count=0;
        for(UUID id:List.copyOf(down.keySet())){
            if(arg.equals("전체")||arg.equalsIgnoreCase(plugin.data.getString("accounts."+id,""))){
                wake(id);count++;
            }
        }
        if(count>0)plugin.save();
        sender.sendMessage("기절 해제 "+count+"명");
    }
    void reset() {
        for(Player p:Bukkit.getOnlinePlayers()) {
            clearMember(p);
            silence(p);
            p.sendActionBar(Component.empty());
        }
        pulses.clear();
        down.clear();far.clear();trails.clear();respawn.clear();
    }
    boolean frozen(Player p) {return down.containsKey(p.getUniqueId());}
    boolean active(Player p) {return plugin.ring.owners.containsKey(p.getUniqueId());}
    boolean allowed(Player a,Player b) {
        return !frozen(a) && plugin.ring.canHit(a.getUniqueId(),b.getUniqueId(),cfg.scope);
    }
    void silence(Player p) {
        if(pulses.remove(p.getUniqueId())!=null) {
            p.stopSound(Sound.ENTITY_WARDEN_HEARTBEAT,SoundCategory.PLAYERS);
            if(active(p)) p.sendActionBar(plugin.names.relationship(p.getUniqueId()));
        }
    }
    private void warning(Player p,Component alert) {
        p.sendActionBar(plugin.names.relationship(p.getUniqueId()).append(text("   ")).append(alert));
    }
    void heartbeat() {
        if(!plugin.running()) return;
        for(Player victim:Bukkit.getOnlinePlayers()) {
            UUID id=victim.getUniqueId();
            double nearest=Double.POSITIVE_INFINITY;
            int radius=cfg.get(PULSE);
            if(radius>0 && active(victim) && !victim.isDead() && victim.getGameMode()!=GameMode.SPECTATOR) {
                for(Player other:Bukkit.getOnlinePlayers()) {
                    if(other.isDead() || other.getGameMode()==GameMode.SPECTATOR || other.getWorld()!=victim.getWorld()
                        || !allowed(other,victim)) continue;
                    nearest=Math.min(nearest,other.getLocation().distanceSquared(victim.getLocation()));
                }
            }
            if(nearest>radius*radius) {silence(victim);continue;}
            double fraction=Math.sqrt(nearest)/radius;
            int interval=10+2*(int)Math.round(8*fraction);
            int phase=pulses.getOrDefault(id,0);
            if(phase>=interval) phase=0;
            if(phase==0) victim.playSound(victim.getLocation(),Sound.ENTITY_WARDEN_HEARTBEAT,
                SoundCategory.PLAYERS,.95f,(float)(1.20-.28*fraction));
            boolean peak=phase==0 || phase==4;
            Component heart=text("[ ",RED).append(text("♥",peak?RED:DARK_RED)
                .decoration(TextDecoration.BOLD,peak)).append(text(" ]",RED));
            if(frozen(victim)) heart=heart.append(text("  부활 "+down.get(id)+"초",YELLOW));
            warning(victim,heart);
            pulses.put(id,phase+2);
        }
    }
    Player source(Entity e) {
        if(e instanceof Player p) return p;
        if(e instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        if(e instanceof Tameable t && t.getOwner() instanceof Player p) return p;
        if(e instanceof TNTPrimed t && t.getSource() instanceof Player p) return p;
        if(e instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player p) return p;
        return null;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void hit(EntityDamageEvent e) {
        if(!(e.getEntity() instanceof Player victim)) return;
        Player a=source(e.getDamageSource().getCausingEntity());
        if(a==null && e instanceof EntityDamageByEntityEvent by) a=source(by.getDamager());
        if(!active(victim) || ((a==null || a==victim) ? frozen(victim) : !allowed(a,victim))) e.setCancelled(true);
    }
    @EventHandler public void splash(PotionSplashEvent e) {
        if(e.getPotion().getShooter() instanceof Player a)
            for(LivingEntity b:e.getAffectedEntities())
                if(b instanceof Player p && a!=p && !allowed(a,p)) e.setIntensity(p,0);
    }
    @EventHandler public void cloud(AreaEffectCloudApplyEvent e) {
        if(e.getEntity().getSource() instanceof Player a)
            e.getAffectedEntities().removeIf(b->b instanceof Player p && a!=p && !allowed(a,p));
    }
    @EventHandler public void death(PlayerDeathEvent e) {
        Player p=e.getEntity();
        UUID id=p.getUniqueId();
        if(!active(p)) return;
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
        e.deathMessage(null);
        trails.remove(id);
        Ring ring=plugin.ring;
        Player killer=p.getKiller();
        if(ring.leader(id) && killer!=null && ring.canHit(killer.getUniqueId(),id,cfg.scope)) {
            UUID owner=ring.capture(killer.getUniqueId(),id,cfg.scope);
            down.remove(id);
            far.clear();
            TailChase.say(text("한 팀이 흡수됐습니다. 남은 팀 "+ring.count()+"개",GOLD));
            if(ring.count()==1) {plugin.finish(owner);return;}
            plugin.announce();
        } else if(ring.leader(id)) {
            int seconds=cfg.get(DOWN);
            if(seconds>0)down.put(id,seconds);
            Location pos=plugin.arena.nearby(p.getLocation());
            respawn.put(id,pos);
            if(seconds>0)TailChase.say(text("리더 한 명이 자연사했습니다. "+seconds+"초 동안 포획 가능합니다.",YELLOW));
        }
        if(!ring.leader(id)) {
            Player owner=Bukkit.getPlayer(ring.owners.get(id));
            respawn.put(id,plugin.arena.nearby(owner==null?p.getLocation():owner.getLocation()));
            far.remove(id);
        }
        plugin.save();
    }
    @EventHandler public void respawn(PlayerRespawnEvent e) {
        Player p=e.getPlayer();
        UUID id=p.getUniqueId();
        if(!plugin.running()) {
            e.setRespawnLocation(plugin.arena.lobby);
            Bukkit.getScheduler().runTask(plugin,()->{
                if(p.isOnline() && !plugin.running()) plugin.lobby(p);
            });
            return;
        }
        Location loc=respawn.remove(id);
        if(loc!=null || frozen(p)) {
            if(loc!=null) e.setRespawnLocation(loc);
            Bukkit.getScheduler().runTask(plugin,()->{
                if(active(p) && p.isOnline()) {
                    restore(p);
                    if(member(p))p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
                    plugin.names.refresh(p);
                }
            });
        }
    }
    void restore(Player p) {
        applyMember(p);
        p.setGravity(!frozen(p));
        p.setGameMode(frozen(p)?GameMode.ADVENTURE:GameMode.SURVIVAL);
        if(frozen(p)) {p.setFireTicks(0);p.setFoodLevel(20);}
    }
    @EventHandler public void move(PlayerMoveEvent e) {
        if(frozen(e.getPlayer()) && e.hasChangedPosition()) {
            Location at=e.getFrom().clone();
            at.setYaw(e.getTo().getYaw()); at.setPitch(e.getTo().getPitch());
            e.setTo(at);
        }
    }
    @EventHandler public void teleport(PlayerTeleportEvent e) {
        if(frozen(e.getPlayer()) && e.getCause()!=PlayerTeleportEvent.TeleportCause.PLUGIN) e.setCancelled(true);
    }
    @EventHandler public void portal(PlayerPortalEvent e) {if(frozen(e.getPlayer())) e.setCancelled(true);}
    @EventHandler public void entity(PlayerInteractEntityEvent e) {
        if(frozen(e.getPlayer()) || (!plugin.running() &&
                (plugin.preparing || !(e.getRightClicked() instanceof Cushion)))) e.setCancelled(true);
    }
    @EventHandler public void cushionPlacement(EntityPlaceEvent e) {
        if(e.getEntity() instanceof Cushion && !plugin.running() &&
                (e.getPlayer()==null || !plugin.lobbyBuilder(e.getPlayer()))) e.setCancelled(true);
    }
    @EventHandler public void drop(PlayerDropItemEvent e) {if(frozen(e.getPlayer())||!plugin.running()) e.setCancelled(true);}
    @EventHandler public void pickup(EntityPickupItemEvent e) {
        if(e.getEntity() instanceof Player p && (frozen(p)||!plugin.running())) e.setCancelled(true);
    }
    @EventHandler public void inventory(InventoryClickEvent e) {
        if(e.getWhoClicked() instanceof Player p && (frozen(p)||(!plugin.running()&&!plugin.lobbyBuilder(p)))) e.setCancelled(true);
    }
    @EventHandler public void place(BlockPlaceEvent e) {
        if(!plugin.running()&&!plugin.lobbyBuilder(e.getPlayer())) e.setCancelled(true);
    }
    @EventHandler public void breakBlock(BlockBreakEvent e) {
        if(!plugin.running()&&!plugin.lobbyBuilder(e.getPlayer())) e.setCancelled(true);
    }
    @EventHandler public void interact(PlayerInteractEvent e) {
        Player p=e.getPlayer(); UUID id=p.getUniqueId();
        if(frozen(p)) {e.setCancelled(true);return;}
        if(!plugin.running()) {
            boolean placing=e.getAction()==Action.RIGHT_CLICK_BLOCK && e.hasItem() &&
                (e.getMaterial().isBlock() || Tag.ITEMS_CUSHIONS.isTagged(e.getMaterial()));
            if(!plugin.lobbyBuilder(p)||(!placing && e.getAction()!=Action.LEFT_CLICK_BLOCK)) e.setCancelled(true);
            return;
        }
        if(!active(p) || e.getHand()!=EquipmentSlot.HAND || !e.getAction().isRightClick() || e.getMaterial()!=Material.DIAMOND) return;
        e.setCancelled(true);
        if(!plugin.ring.leader(id)) {
            p.sendMessage(text("다이아 추적은 리더만 사용할 수 있습니다.",YELLOW));
            return;
        }
        if(trails.containsKey(id)) return;
        UUID prey=plugin.ring.target(id);
        Player target=Bukkit.getPlayer(prey);
        if(target==null || target.getWorld()!=p.getWorld()) {
            p.sendMessage(text(target==null?"표적 접속 종료 · 다이아 미사용":"표적 차원 · "+dimension(target)+" · 다이아 미사용",YELLOW));
            return;
        }
        Location origin=p.getEyeLocation().subtract(0,.32,0);
        Vector delta=target.getEyeLocation().subtract(0,.32,0).toVector().subtract(origin.toVector());
        if(delta.lengthSquared()<1.0e-6) {
            p.sendMessage(text("표적과 같은 위치입니다 · 다이아 미사용",YELLOW));
            return;
        }
        var stack=p.getInventory().getItemInMainHand();
        int cost=cfg.get(COST);
        if(stack.getAmount()<cost) {p.sendMessage("손에 다이아 "+cost+"개가 필요합니다.");return;}
        stack.setAmount(stack.getAmount()-cost);
        trails.put(id,new Trail(origin,delta.normalize(),prey,0));
        p.playSound(p.getLocation(),Sound.BLOCK_AMETHYST_BLOCK_CHIME,1,1);
    }
    String dimension(Player p) {
        return switch(p.getWorld().getEnvironment()) {case NETHER->"네더";case THE_END->"엔드";default->"오버월드";};
    }
    void particles() {
        int duration=cfg.get(TRAIL);
        var it=trails.entrySet().iterator();
        while(it.hasNext()) {
            var entry=it.next();
            UUID id=entry.getKey();
            Trail trail=entry.getValue();
            Player p=Bukkit.getPlayer(id), t=Bukkit.getPlayer(trail.target());
            if(p==null || t==null || p.getWorld()!=trail.origin().getWorld() || t.getWorld()!=p.getWorld()
                    || !trail.target().equals(plugin.ring.target(id))) {
                it.remove();
                continue;
            }
            // One outward sweep. Neither endpoint follows player motion after the click.
            int age=trail.age()+2;
            int end=Math.min(18, 18*age/Math.min(12,duration));
            for(int i=0;i<=end;i++) {
                Location point=trail.origin().clone().add(trail.direction().clone().multiply(.55+.30*i));
                p.spawnParticle(Particle.DUST,point,1,0,0,0,0,i==end?LIGHT:CYAN,true);
            }
            if(age>=duration) it.remove();
            else entry.setValue(new Trail(trail.origin(),trail.direction(),trail.target(),age));
        }
    }
    private void eggBuffs(Player p) {
        if(cfg.get(SPEED)>0)p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED,50,cfg.get(SPEED)-1,true,false,true));
        if(cfg.get(POWER)>0)p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH,50,cfg.get(POWER)-1,true,false,true));
        int amplifier=cfg.get(REGEN)-1;
        if(amplifier<0)return;

        // Vanilla heals when remaining ticks are divisible by the regeneration period.
        // Resetting to 50 every second would make Regeneration I heal every second.
        PotionEffect regen=p.getPotionEffect(PotionEffectType.REGENERATION);
        int ticks=50;
        if(regen!=null && regen.getAmplifier()>=amplifier) {
            if(regen.isInfinite() || regen.getDuration()>20 || regen.getAmplifier()>amplifier) return;
            int period=50 >> amplifier;
            ticks=regen.getDuration()+((50+period-1)/period)*period;
        }
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION,ticks,amplifier,true,false,true));
    }
    void second() {
        if(!plugin.running()) return;
        boolean save=false;
        for(UUID id:plugin.ring.seats) {
            Player p=Bukkit.getPlayer(id);
            if(p==null || p.isDead()) continue;
            if(frozen(p)) {
                int left=down.get(id)-1;
                if(left<=0) {
                    wake(id);save=true;
                } else {
                    down.put(id,left);
                    if(!pulses.containsKey(id)) warning(p,text("부활 "+left+"초 · 포획 가능",RED));
                }
                continue;
            }
            if(p.getInventory().contains(Material.DRAGON_EGG) || p.getInventory().getItemInOffHand().getType()==Material.DRAGON_EGG) {
                eggBuffs(p);
            }
            if(member(p))applyMember(p);
            int leash=cfg.get(LEASH),grace=cfg.get(WARN);
            double damage=cfg.values.get(DAMAGE);
            if(member(p)&&leash>0) {
                Player leader=Bukkit.getPlayer(plugin.ring.owners.get(id));
                if(leader!=null && !leader.isDead() && (p.getWorld()!=leader.getWorld()
                    || p.getLocation().distanceSquared(leader.getLocation())>leash*leash)) {
                    int elapsed=far.merge(id,1,Integer::sum);
                    String hint=p.getWorld()!=leader.getWorld()?dimension(leader):
                        "X "+leader.getLocation().getBlockX()+" Z "+leader.getLocation().getBlockZ();
                    warning(p,text("리더  "+hint+"  ·  "+
                        (elapsed>grace?(damage>0?"거리 피해!":"거리 초과"):(grace-elapsed+1)+"초 후 피해"),RED));
                    if(elapsed>grace&&damage>0)p.damage(damage);
                    continue;
                }
                far.remove(id);
            }
            if(!pulses.containsKey(id)) p.sendActionBar(plugin.names.relationship(id));
        }
        if(save || (++clock%10==0 && !down.isEmpty())) plugin.save();
    }
}

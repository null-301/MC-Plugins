package chase;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.configuration.file.FileConfiguration;

final class Arena {
    final World world = Bukkit.getWorlds().getFirst();
    final int x,z,width;
    final Random rng = new Random();
    Location lobby;
    Arena(FileConfiguration config) {
        x=config.getInt("center-x");
        z=config.getInt("center-z");
        width=Math.clamp(config.getInt("border"),400,10000);
        for (World w:Bukkit.getWorlds()) {
            w.setGameRule(GameRules.KEEP_INVENTORY,true);
            w.setGameRule(GameRules.IMMEDIATE_RESPAWN,true);
            w.setGameRule(GameRules.LOCATOR_BAR,false);
            w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES,false);
            w.setGameRule(GameRules.SPECTATORS_GENERATE_CHUNKS,false);
        }
        WorldBorder border=world.getWorldBorder();
        border.setCenter(x,z);
        border.setSize(width);
        // Nether positions scale by 8. Leave room for the fortress and portal search.
        for (World w:Bukkit.getWorlds()) if (w.getEnvironment()==World.Environment.NETHER) {
            w.getWorldBorder().setCenter(x/8.0,z/8.0);
            w.getWorldBorder().setSize(Math.max(800,width/4.0));
        }
        lobby=surface(x,z);
        if (lobby==null) {
            Block block=world.getHighestBlockAt(x,z).getRelative(0,1,0);
            for(int dx=-3;dx<=3;dx++) for(int dz=-3;dz<=3;dz++)
                block.getRelative(dx,0,dz).setType(Material.STONE);
            lobby=block.getLocation().add(.5,1,.5);
        }
        world.setSpawnLocation(lobby);
    }
    static boolean safe(Block b) {
        Material floor=b.getRelative(0,-1,0).getType();
        return floor.isSolid() && floor.isOccluding() && floor!=Material.MAGMA_BLOCK
            && floor!=Material.POWDER_SNOW && floor!=Material.CACTUS
            && b.getType().isAir() && b.getRelative(0,1,0).getType().isAir()
            && b.getWorld().getWorldBorder().isInside(b.getLocation());
    }
    Location surface(int cx,int cz) {
        for (int i=0;i<256;i++) {
            int a=(cx & ~15)+((cx+i)%16+16)%16, b=(cz & ~15)+Math.floorMod(cz+i/16,16);
            Block feet=world.getBlockAt(a,world.getHighestBlockYAt(a,b,HeightMap.MOTION_BLOCKING_NO_LEAVES)+1,b);
            if (safe(feet)) return feet.getLocation().add(.5,0,.5);
        }
        return null;
    }
    // Reserve separated landing sites on the server thread. Retry across all
    // quadrants, since an entire coastal sector may contain no dry blocks.
    CompletableFuture<Location> spawn(double angle,int attempt,List<Location> reserved) {
        if (attempt>=60) return CompletableFuture.failedFuture(new IllegalStateException("안전한 시작 지점 부족"));
        double radius=width*(.15+rng.nextDouble()*.29);
        double theta=angle+attempt*2.39996+(rng.nextDouble()-.5)*.42;
        int a=x+(int)(radius*Math.cos(theta)), b=z+(int)(radius*Math.sin(theta));
        return world.getChunkAtAsync(a>>4,b>>4,true).thenCompose(chunk -> {
            Location loc=surface(a,b);
            double min=width*(attempt<30?.14:.09);
            if(loc==null || reserved.stream().anyMatch(other->
                Math.hypot(loc.getX()-other.getX(),loc.getZ()-other.getZ())<min))
                return spawn(angle,attempt+1,reserved);
            reserved.add(loc);
            return CompletableFuture.completedFuture(loc);
        });
    }
    Location nearby(Location from) {
        World w=from.getWorld();
        Block origin=from.getBlock();
        if (origin.getY()>=w.getMinHeight() && origin.getY()<w.getMaxHeight()) {
            for (int r=0;r<=5;r++) for (int dy=0;dy<=r*2;dy++)
                for (int dx=-r;dx<=r;dx++) for(int dz=-r;dz<=r;dz++) {
                    int y=dy%2==0 ? dy/2 : -(dy+1)/2;
                    if (Math.max(Math.max(Math.abs(dx),Math.abs(dz)),Math.abs(y))!=r) continue;
                    Block b=origin.getRelative(dx,y,dz);
                    if (safe(b)) return b.getLocation().add(.5,0,.5);
                }
        }
        if (w==world) {
            Location top=surface(from.getBlockX(),from.getBlockZ());
            if (top!=null) return top;
        }
        return lobby.clone();
    }
}

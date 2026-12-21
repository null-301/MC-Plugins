package friends.voice;

import com.google.gson.Gson;
import java.util.*;
import java.util.function.LongSupplier;

/** All transitions and audio routing run on the same Netty event loop. */
final class Room {
    static final int FRAME = 640; // 20 ms of 16 kHz, mono signed PCM16LE.
    static final int LISTEN=1, BROADCAST=2, CALL=4;
    record PlayerInfo(String name, UUID world, double x,double y,double z, int permissions) {
        boolean near(PlayerInfo b, int radius) {
            double dx=x-b.x, dy=y-b.y, dz=z-b.z;
            return world.equals(b.world) && dx*dx+dy*dy+dz*dz <= radius*radius;
        }
    }
    interface Sink {
        void send(String json);
        void audio(int peer,byte[] frame);
        void close();
    }
    static final class User {
        final int id;
        final UUID player;
        final Sink sink;
        PlayerInfo info;
        boolean mic, deaf, consent, initiated;
        User partner;
        Invite invite;
        String last;
        User(int id,UUID player,PlayerInfo info,Sink sink) {
            this.id=id;this.player=player;this.info=info;this.sink=sink;
        }
        boolean can(int bit){return (info.permissions & bit)!=0;}
        void mute(){mic=false;}
    }
    record Invite(int key,User from,User to,long expires){}
    record Pass(UUID player,long expires){}
    record Label(int id,String name){}
    private final Map<UUID,User> users=new LinkedHashMap<>();
    private final Map<String,Pass> passes=new HashMap<>();
    private Map<UUID,PlayerInfo> online=Map.of();
    private final LongSupplier clock;
    private final int radius;
    private long updated;
    private int seq;
    private User listener, target, speaker;
    private static final Gson JSON=new Gson();
    Room(int radius,LongSupplier clock){this.radius=radius;this.clock=clock;}
    private long now(){return clock.getAsLong();}
    private boolean fresh(){return now()-updated<1000;}
    void snapshot(Map<UUID,PlayerInfo> players){
        if(!fresh() && !users.isEmpty()) shutdown();
        online=players;
        updated=now();
        passes.values().removeIf(p->!online.containsKey(p.player)||p.expires<=updated);
        for(User u:List.copyOf(users.values())){
            PlayerInfo p=online.get(u.player);
            if(p==null){remove(u);continue;}
            boolean renamed=!u.info.name.equals(p.name);
            u.info=p;
            if((listener==u && (renamed||!u.can(LISTEN))) || (target==u && renamed)) stopListening();
            if(speaker==u && (renamed||!u.can(BROADCAST))) stopBroadcast();
            if(u.invite!=null && (renamed||u.invite.expires<=updated||!u.invite.from.can(CALL))) cancel(u);
            if(u.partner!=null && (renamed||u.initiated&&!u.can(CALL))) hangup(u);
        }
        sync();
    }
    void issue(UUID player,String code){
        leave(player);
        passes.put(code,new Pass(player,now()+60_000));
    }
    User connect(String code,Sink sink){
        Pass pass=passes.remove(code);
        if(pass==null||pass.expires<=now()||!fresh()||!online.containsKey(pass.player)||users.containsKey(pass.player))return null;
        User u=new User(++seq,pass.player,online.get(pass.player),sink);
        users.put(u.player,u);
        sync();
        return u;
    }
    void leave(UUID player){
        passes.values().removeIf(p->p.player.equals(player));
        User old=users.get(player);
        if(old!=null){remove(old);sync();}
    }
    void disconnect(User u){
        if(u!=null && users.get(u.player)==u){ remove(u);sync(); }
    }
    void shutdown(){
        passes.clear();
        for(User u:List.copyOf(users.values()))remove(u);
        online=Map.of();
    }
    private void remove(User u){
        users.remove(u.player);
        cancel(u);hangup(u);
        if(listener==u||target==u)stopListening();
        if(speaker==u)stopBroadcast();
        u.mute();u.consent=false;
        u.sink.close();
    }
    private void stopListening(){
        listener=target=null;
    }
    private void stopBroadcast(){speaker.mute();speaker=null;}
    private void cancel(User u){
        Invite i=u.invite;
        if(i!=null){i.from.invite=null;i.to.invite=null;}
    }
    private void hangup(User u){
        User other=u.partner;
        if(other!=null){
            u.partner=null;other.partner=null;u.initiated=other.initiated=false;
            u.mute();other.mute();
        }
    }
    private boolean free(User u){
        return !u.deaf && u!=listener && u!=speaker && u.partner==null && u.invite==null;
    }
    private boolean selectable(User u){
        return u.consent && u.mic && !u.deaf && u.partner==null && u!=speaker && u!=listener;
    }
    private Label label(User u){return u==null?null:new Label(u.id,u.info.name);}
    boolean control(User u,String msg){
        if(u==null||users.get(u.player)!=u||!fresh())return false;
        String[] parts=msg.split(":",2);
        int arg=-1;
        if(parts.length==2)try{arg=Integer.parseInt(parts[1]);}catch(NumberFormatException e){return false;}
        switch(parts[0]){
            case "micOn" -> {if(u.deaf||listener==u)return false;u.mic=true;}
            case "micOff" -> {u.mute();if(speaker==u)stopBroadcast();}
            case "deaf" -> {
                u.deaf=true;u.mute();cancel(u);hangup(u);
                if(listener==u)stopListening();
                if(speaker==u)stopBroadcast();
            }
            case "hear" -> u.deaf=false;
            case "listen" -> {
                if(!u.can(LISTEN)||(listener!=u && (listener!=null||!free(u))))return false;
                User selected=null;
                for(User peer:users.values())if(peer.id==arg)selected=peer;
                if(selected==null||selected==u||!selectable(selected))return false;
                u.mute();listener=u;target=selected;
            }
            case "stopListen" -> {if(u!=listener)return false;stopListening();}
            case "allow" -> {if(parts.length!=1)return false;u.consent=true;}
            case "revoke" -> u.consent=false;
            case "broadcast" -> {
                if(!u.can(BROADCAST)||speaker!=null||!free(u)||!u.mic)return false;
                speaker=u;
            }
            case "stopBroadcast" -> {if(u!=speaker)return false;stopBroadcast();}
            case "invite" -> {
                if(!u.can(CALL)||!free(u))return false;
                User to=null;
                for(User peer:users.values())if(peer.id==arg)to=peer;
                if(to==null||to==u||!free(to))return false;
                u.invite=to.invite=new Invite(++seq,u,to,now()+30_000);
            }
            case "accept" -> {
                Invite i=u.invite;
                if(i==null||i.key!=arg||i.to!=u||i.expires<=now()||!i.from.can(CALL))return false;
                cancel(u);
                u.mute();i.from.mute();
                u.partner=i.from;i.from.partner=u;i.from.initiated=true;
            }
            case "cancel" -> {if(u.invite==null||u.invite.key!=arg)return false;cancel(u);}
            case "hangup" -> {if(u.partner==null)return false;hangup(u);}
            default -> {return false;}
        }
        sync();
        return true;
    }
    private boolean routes(User a,User b){
        if(a==b||!a.mic||a.deaf||b.deaf)return false;
        if(a.partner!=null||b.partner!=null)return a.partner==b && b.partner==a;
        if(a==speaker)return a.can(BROADCAST);
        if(b==listener)return b.can(LISTEN)&&a==target&&selectable(a);
        return a.info.near(b.info,radius);
    }
    void frame(User a,byte[] bytes){
        if(bytes.length!=FRAME||!fresh()||!a.mic||users.get(a.player)!=a)return;
        for(User b:users.values())if(routes(a,b))b.sink.audio(a.id,bytes);
    }
    private void sync(){
        // A mute, revocation or private call ends the selection. Unmuting never restarts it.
        if(target!=null && !selectable(target))stopListening();
        for(User u:users.values()){
            Map<String,Object> s=new LinkedHashMap<>();
            s.put("me",label(u));s.put("roles",u.info.permissions);s.put("radius",radius);
            s.put("mic",u.mic);s.put("deaf",u.deaf);s.put("consent",u.consent);
            s.put("partner",label(u.partner));s.put("speaker",label(speaker));
            if(target==u)s.put("listener",label(listener));
            if(listener==u)s.put("listeningTo",label(target));
            if(u.can(LISTEN) && (listener==null||listener==u))
                s.put("targets",users.values().stream().filter(p->p!=u&&selectable(p)).map(this::label).toList());
            if(u.invite!=null){
                var i=u.invite;
                s.put("invite",Map.of("key",i.key,"from",label(i.from),"to",label(i.to)));
            }
            if(u.can(CALL))s.put("peers",users.values().stream().filter(p->p!=u&&free(p)).map(this::label).toList());
            // Recipients use these ephemeral stream IDs only to discard buffered samples on revocation.
            s.put("sources",users.values().stream().filter(a->routes(a,u)).map(a->a.id).toList());
            String next=JSON.toJson(s);
            if(!next.equals(u.last)){u.last=next;u.sink.send(next);}
        }
    }
}

package friends.voice;

import java.util.*;
import static friends.voice.Room.*;

public final class RoomTest {
    static final UUID world=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
    static long now=100;
    static final Room r=new Room(50,()->now);
    static final byte[] pcm=new byte[FRAME];
    static final class Peer implements Sink {
        int received;
        String state="";
        boolean closed;
        public void close(){closed=true;}
        public void send(String s){state=s;}
        public void audio(int id,byte[] data){assert data.length==FRAME;received++;}
    }
    static void snapshot(double distance,UUID dimension,int permissions){
        r.snapshot(Map.of(a,new PlayerInfo("관리",world,0,0,0,permissions),
            b,new PlayerInfo("봄",dimension,0,distance,0,0),c,new PlayerInfo("달",world,0,0,1,CALL)));
    }
    static User join(UUID id,Peer sink){
        r.issue(id,"test");
        var u=r.connect("test",sink);
        assert u!=null && !u.mic && !u.consent;
        assert r.connect("test",sink)==null;
        return u;
    }
    static void deliver(User from,Peer recipient,boolean yes){
        int count=recipient.received;
        r.frame(from,pcm);
        assert recipient.received==count+(yes?1:0);
    }
    public static void main(String[] args){
        var loop=new Relay.Route("127.0.0.1","127.0.0.1");
        var lan=new Relay.Route("10.23.45.4","10.23.45.2");
        assert loop.loopback() && loop.accepts("127.0.0.1") && !loop.accepts("10.23.45.2");
        assert lan.accepts("10.23.45.2")&&!lan.loopback();
        assert Relay.validOrigin(java.net.URI.create("https://voice.example.org"));
        for(String bad:List.of("http://voice.example.org","https://voice.example.org/","https://user@example.org","https://example.org#x"))
            assert !Relay.validOrigin(java.net.URI.create(bad));
        for(String bad:List.of("0.0.0.0","8.8.8.8","127.0.0.1","localhost")){
            try{new Relay.Route(bad,"10.23.45.2");throw new AssertionError(bad);}
            catch(IllegalArgumentException ok){}
        }
        for(String other:List.of("127.0.0.1","10.23.45.4","10.23.45.20","10.23.45.115","::1"))
            assert !lan.accepts(other);
        snapshot(49,world,7);
        Peer admin=new Peer(), guest=new Peer(), friend=new Peer();
        User x=join(a,admin),y=join(b,guest),z=join(c,friend);
        for(String cmd:List.of("listen","broadcast","invite:"+x.id,"allow:1","accept:0"))
            assert !r.control(y,cmd);
        assert !r.control(z,"listen") && !r.control(z,"broadcast");
        deliver(y,admin,false);
        assert r.control(y,"micOn");
        for(int d:new int[]{49,50,51}){
            snapshot(d,world,7);
            deliver(y,admin,d<=50);
        }
        snapshot(1,UUID.randomUUID(),7);
        deliver(y,admin,false);
        System.out.println("PASS 49/50/51, height, dimension, roles, default off and one-time link");
        snapshot(51,world,7);
        assert !r.control(x,"listen")&&!r.control(x,"listen:"+y.id);
        assert !r.control(y,"listen:"+x.id);
        deliver(y,admin,false);
        assert r.control(y,"allow") && !guest.state.contains("\"listener\"");
        assert !guest.state.contains("\"targets\"");
        assert r.control(z,"allow") && !r.control(x,"listen:"+z.id);
        assert r.control(z,"micOn") && r.control(x,"micOn");
        assert !r.control(x,"listen:"+x.id);
        assert r.control(x,"listen:"+y.id) && !x.mic;
        assert guest.state.contains("관리") && guest.state.contains("\"listener\"");
        assert !friend.state.contains("\"listener\"");
        deliver(y,admin,true);deliver(z,admin,false);
        assert r.control(x,"listen:"+z.id);
        deliver(y,admin,false);deliver(z,admin,true);
        assert !guest.state.contains("\"listener\"") && friend.state.contains("\"listener\"");
        assert r.control(x,"listen:"+y.id);
        assert r.control(z,"micOff");
        snapshot(51,UUID.randomUUID(),7);
        deliver(y,admin,true);
        assert r.control(y,"revoke");
        deliver(y,admin,false);
        assert !r.control(x,"listen:"+y.id);
        assert r.control(y,"allow") && r.control(x,"listen:"+y.id);
        assert r.control(y,"micOff");
        deliver(y,admin,false);
        assert y.consent && !r.control(x,"listen:"+y.id);
        assert r.control(y,"micOn") && y.consent;
        deliver(y,admin,false);
        assert r.control(x,"listen:"+y.id);
        assert r.control(x,"stopListen") && y.consent;
        deliver(y,admin,false);
        assert r.control(x,"listen:"+y.id);
        assert r.control(z,"invite:"+y.id) && r.control(y,"accept:"+y.invite.key());
        assert r.control(y,"micOn") && !r.control(x,"listen:"+y.id);
        deliver(y,admin,false);
        assert r.control(y,"hangup") && r.control(y,"micOn") && r.control(x,"listen:"+y.id);
        snapshot(51,world,6);
        deliver(y,admin,false);
        assert !guest.state.contains("\"listener\"") && !admin.state.contains("\"targets\"");
        snapshot(51,world,7);
        assert r.control(x,"listen:"+y.id);
        int oldId=y.id;
        y=join(b,guest);
        assert !r.control(x,"listen:"+oldId) && !r.control(x,"listen:"+y.id) && !y.consent;
        System.out.println("PASS session consent, switching, revoke, mute, isolation, permission loss, reconnect");
        assert r.control(x,"micOn") && r.control(x,"broadcast");
        deliver(x,guest,true);deliver(x,friend,true);
        assert r.control(y,"deaf");
        deliver(x,guest,false);
        assert r.control(x,"micOff") && r.control(y,"hear");
        deliver(x,guest,false);
        assert r.control(x,"invite:"+y.id);
        assert guest.state.contains("관리") && admin.state.contains("봄");
        assert !r.control(z,"accept:"+y.invite.key());
        assert r.control(y,"accept:"+y.invite.key());
        assert !x.mic&&!y.mic;
        assert r.control(x,"micOn") && r.control(y,"micOn");
        deliver(x,guest,true);deliver(y,admin,true);
        deliver(x,friend,false);deliver(y,friend,false);
        assert r.control(y,"hangup");
        assert !x.mic&&!y.mic;
        assert r.control(x,"invite:"+y.id);
        int expired=y.invite.key();
        for(int j=0;j<61;j++){now+=500;snapshot(51,world,6);}
        assert !r.control(y,"accept:"+expired);
        assert r.control(x,"micOn") && r.control(x,"broadcast");
        now+=1100;
        deliver(x,guest,false);
        snapshot(51,world,7);
        assert guest.closed && friend.closed && admin.closed;
        r.issue(a,"expires");
        now+=60001;snapshot(51,world,7);
        assert r.connect("expires",admin)==null;
        System.out.println("PASS broadcast, deaf, 1:1, third party denied, expiry, heartbeat failure");
    }
}

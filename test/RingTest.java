package chase;

import java.util.*;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import static net.kyori.adventure.text.format.NamedTextColor.*;

public class RingTest {
    static void relationshipTest() {
        Ring ring=new Ring();
        for(int i=0;i<6;i++) ring.add(new UUID(0,i+1));
        var seats=ring.seats;
        var plain=PlainTextComponentSerializer.plainText();
        UUID me=seats.get(4);
        assert plain.serialize(Names.relationship(ring,me)).equals("[노랑] < [초록] < [파랑]");
        assert plain.serialize(Names.relationship(ring,seats.get(0))).equals("[파랑] < [분홍] < [빨강]");
        assert plain.serialize(Names.relationship(ring,new UUID(0,99))).isEmpty();
        ring.capture(seats.get(2),seats.get(1),Ring.Scope.LEADER);
        ring.capture(seats.get(5),me,Ring.Scope.LEADER);
        var merged=Names.relationship(ring,me);
        assert plain.serialize(merged).equals("[노랑] < [파랑] < [분홍]");
        assert merged.equals(Names.relationship(ring,seats.get(5)));
        assert plain.serialize(Names.relationship(ring,seats.get(0))).equals("[파랑] < [분홍] < [주황]");
        ring.capture(seats.get(0),seats.get(5),Ring.Scope.LEADER);
        ring.capture(seats.get(0),seats.get(3),Ring.Scope.LEADER);
        assert plain.serialize(Names.relationship(ring,me)).equals("[주황] < [분홍] < [주황]");
        ring.capture(seats.get(0),seats.get(2),Ring.Scope.LEADER);
        assert plain.serialize(Names.relationship(ring,me)).isEmpty();
        System.out.println("Relationship bar tests passed");
    }
    public static void main(String[] args) {
        relationshipTest();
        Random rand = new Random(42);
        var palette=List.of(LIGHT_PURPLE,RED,GOLD,YELLOW,GREEN,AQUA,BLUE,DARK_PURPLE);
        int matches=0;
        for (int n : new int[]{2,4,5,6,7,8}) for (int attempt=0;attempt<250;attempt++) {
            matches++;
            Ring r = new Ring();
            for (int i=0;i<n;i++) r.add(new UUID(0, i+1));
            List<UUID> remaining = new ArrayList<>(r.seats);
            while (remaining.size()>1) {
                assert r.count()==remaining.size();
                for (UUID a : r.seats) {
                    UUID owner = r.owners.get(a);
                    assert remaining.contains(owner);
                    UUID t = remaining.get(Math.floorMod(remaining.indexOf(owner)-1,remaining.size()));
                    assert r.target(a).equals(t);
                    assert r.hunter(a).equals(remaining.get((remaining.indexOf(owner)+1)%remaining.size()));
                    assert r.target(r.hunter(a)).equals(owner);
                    var slots=Names.relationship(r,a).children();
                    assert slots.size()==5;
                    assert slots.get(0).color()==palette.get(r.seats.indexOf(t));
                    assert slots.get(2).color()==palette.get(r.seats.indexOf(owner));
                    assert slots.get(4).color()==palette.get(r.seats.indexOf(r.hunter(a)));
                    for (UUID b:r.seats) {
                        assert r.canHit(a,b,Ring.Scope.LEADER) == b.equals(t);
                        assert r.canHit(a,b,Ring.Scope.NONE) == (b.equals(t) && remaining.contains(a));
                        boolean targetTeam=r.owners.get(b).equals(t);
                        assert r.canHit(a,b,Ring.Scope.MEMBERS)==(r.leader(a)?b.equals(t):targetTeam&&!b.equals(t));
                        assert r.canHit(a,b,Ring.Scope.TEAM)==(r.leader(a)?b.equals(t):targetTeam);
                    }
                }
                UUID a = r.seats.get(rand.nextInt(n)), t = r.target(a);
                List<UUID> absorbed = r.seats.stream().filter(p->r.owners.get(p).equals(t)).toList();
                UUID owner = r.capture(a,t,Ring.Scope.LEADER);
                for (UUID member:absorbed) assert r.owners.get(member).equals(owner);
                remaining.remove(t);
            }
            assert r.count()==1;
            for (UUID member:r.seats) assert r.target(member)==null;
        }
        System.out.println("Ring tests: "+matches+" matches passed");
    }
}

package chase;

import java.util.*;

final class Ring {
    enum Scope {
        NONE("금지"), LEADER("리더만"), MEMBERS("팀원만"), TEAM("전원");
        final String label;
        Scope(String label){this.label=label;}
        static Scope parse(String word){
            if("켜기".equals(word))return LEADER;
            if("끄기".equals(word))return NONE;
            for(Scope scope:values())if(scope.label.equals(word)||scope.name().equalsIgnoreCase(word))return scope;
            throw new IllegalArgumentException("금지 / 리더만 / 팀원만 / 전원");
        }
    }
    final List<UUID> seats = new ArrayList<>();
    final Map<UUID,UUID> owners = new LinkedHashMap<>();

    void add(UUID id) {
        if (owners.putIfAbsent(id, id) != null) throw new IllegalArgumentException("Duplicate player");
        seats.add(id);
    }
    boolean leader(UUID id) { return id != null && id.equals(owners.get(id)); }
    int count() { return (int) seats.stream().filter(this::leader).count(); }
    UUID target(UUID id) { return neighbour(id,-1); }
    UUID hunter(UUID id) { return neighbour(id,1); }
    private UUID neighbour(UUID id,int step) {
        UUID head = owners.get(id);
        int start = seats.indexOf(head);
        if (start < 0) return null;
        // Pink < red < orange ... means red hunts pink. Skip captured seats.
        for (int i=1; i<seats.size(); i++) {
            UUID other = seats.get(Math.floorMod(start+i*step, seats.size()));
            if (leader(other)) return other;
        }
        return null;
    }
    boolean canHit(UUID attacker, UUID victim, Scope scope) {
        UUID prey=target(attacker);
        if(prey==null || !prey.equals(owners.get(victim)))return false;
        if(leader(attacker))return leader(victim);
        return switch(scope){
            case NONE -> false;
            case LEADER -> leader(victim);
            case MEMBERS -> !leader(victim);
            case TEAM -> true;
        };
    }
    UUID capture(UUID attacker, UUID victim, Scope scope) {
        if (!leader(victim)||!canHit(attacker,victim,scope)) throw new IllegalArgumentException("Invalid capture");
        UUID winner = owners.get(attacker);
        owners.replaceAll((id,owner) -> owner.equals(victim) ? winner : owner);
        return winner;
    }
}

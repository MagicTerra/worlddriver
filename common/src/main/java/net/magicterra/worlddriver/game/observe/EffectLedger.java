package net.magicterra.worlddriver.game.observe;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;

/**
 * What the effect events reported lately, kept so an action can sum up its own share when it ends: the breaks and hits
 * a body made, the deaths, and where each dropped item went. Written on the server thread and read by whichever thread
 * ends the action, so every method is synchronized. Bounded: an action longer than the last few thousand of each sees
 * only those.
 */
public final class EffectLedger {
    private static final int MOST = 4096;

    private static final Deque<Broke> BROKE = new ArrayDeque<>();

    private static final Deque<Hit> HITS = new ArrayDeque<>();

    private static final Deque<Died> DIED = new ArrayDeque<>();

    private static final Map<Integer, Integer> MERGED_INTO = bounded();

    /** Item entities no longer on the ground: taken whole, or gone. */
    private static final Set<Integer> ENDED = Collections.newSetFromMap(bounded());

    private static long seq;

    private EffectLedger() {}

    /** A block {@code breaker} broke, with the item entities it dropped. */
    public record Broke(long seq, int breaker, BlockPos pos, String block, List<Integer> drops) {}

    /** One damage attempt by {@code attacker} on {@code target}. */
    public record Hit(long seq, int attacker, int target, String targetType, boolean landed, double dealt) {}

    /** A death and its drops. */
    public record Died(long seq, int entity, List<Integer> drops) {}

    /** What has been recorded so far: an action keeps this at its start and asks for what came after. */
    public static synchronized long mark() {
        return seq;
    }

    /** Records a break. */
    public static synchronized void broke(int breaker, BlockPos pos, String block, List<Integer> drops) {
        add(BROKE, new Broke(++seq, breaker, pos.immutable(), block, List.copyOf(drops)));
    }

    /** Records a damage attempt. */
    public static synchronized void hit(int attacker, int target, String targetType, boolean landed, double dealt) {
        add(HITS, new Hit(++seq, attacker, target, targetType, landed, dealt));
    }

    /** Records a death. */
    public static synchronized void died(int entity, List<Integer> drops) {
        add(DIED, new Died(++seq, entity, List.copyOf(drops)));
    }

    /** Item entity {@code from} merged into {@code into}. */
    public static synchronized void merged(int from, int into) {
        MERGED_INTO.put(from, into);
    }

    /** Item entity {@code id} is off the ground. */
    public static synchronized void ended(int id) {
        ENDED.add(id);
    }

    /** The breaks by {@code breaker} after {@code since} whose block {@code kind} accepts, oldest first. */
    public static synchronized List<Broke> brokeBy(int breaker, long since, Predicate<Broke> kind) {
        return BROKE.stream()
                .filter(b -> b.seq() > since && b.breaker() == breaker && kind.test(b))
                .toList();
    }

    /** The damage attempts by {@code attacker} after {@code since}, oldest first. */
    public static synchronized List<Hit> hitsBy(int attacker, long since) {
        return HITS.stream()
                .filter(h -> h.seq() > since && h.attacker() == attacker)
                .toList();
    }

    /** {@code entity}'s latest death after {@code since}, or null: a respawned player keeps its entity id. */
    public static synchronized Died death(int entity, long since) {
        for (Iterator<Died> it = DIED.descendingIterator(); it.hasNext(); ) {
            Died d = it.next();
            if (d.seq() <= since) {
                return null;
            }
            if (d.entity() == entity) {
                return d;
            }
        }
        return null;
    }

    /** Of {@code drops}, the item entities still holding them on the ground, a merge followed to the one it joined. */
    public static synchronized List<Integer> left(List<Integer> drops) {
        Set<Integer> out = new LinkedHashSet<>();
        for (Integer id : drops) {
            Integer at = id;
            for (int hops = 0; MERGED_INTO.containsKey(at) && hops < MOST; hops++) {
                at = MERGED_INTO.get(at);
            }
            if (!ENDED.contains(at)) {
                out.add(at);
            }
        }
        return new ArrayList<>(out);
    }

    /** The world closed. */
    public static synchronized void clear() {
        BROKE.clear();
        HITS.clear();
        DIED.clear();
        MERGED_INTO.clear();
        ENDED.clear();
    }

    private static <T> void add(Deque<T> into, T entry) {
        into.addLast(entry);
        if (into.size() > MOST) {
            into.removeFirst();
        }
    }

    private static <V> Map<Integer, V> bounded() {
        return new LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, V> eldest) {
                return size() > MOST;
            }
        };
    }
}

package net.magicterra.worlddriver.game.body;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;

/**
 * The blocks each body placed with a click, in order, so a task can say what its walk spent and where: a walk that
 * builds its own footing otherwise spends the inventory without a word. Written by the two place clicks, the client's
 * and the server player's, on the body's own thread; keyed weakly so a body that is gone takes its log with it.
 */
public final class Placements {

    /** One placed block. */
    public record Placed(BlockPos pos, String block) {}

    /** The most a log keeps; a task longer than this reads the latest ones. */
    private static final int KEPT = 1024;

    private static final Map<Entity, Log> LOGS = Collections.synchronizedMap(new WeakHashMap<>());

    private Placements() {}

    /** Where {@code body}'s log stands now: pass it to {@link #since} later. */
    public static long mark(Entity body) {
        Log log = LOGS.get(body);
        return log == null ? 0 : log.total;
    }

    /** What {@code body} placed after {@code mark}, oldest first, at most {@code max} of the latest. */
    public static List<Placed> since(Entity body, long mark, int max) {
        Log log = LOGS.get(body);
        if (log == null) {
            return List.of();
        }
        List<Placed> out = new ArrayList<>();
        long seq = log.total - log.kept.size();
        for (Placed p : log.kept) {
            if (seq >= mark) {
                out.add(p);
            }
            seq++;
        }
        return out.size() <= max ? out : List.copyOf(out.subList(out.size() - max, out.size()));
    }

    /** {@code body} placed {@code block} at {@code pos}. */
    static void record(Entity body, BlockPos pos, Block block) {
        Log log = LOGS.computeIfAbsent(body, b -> new Log());
        log.kept.addLast(new Placed(
                pos.immutable(), BuiltInRegistries.BLOCK.getKey(block).toString()));
        if (log.kept.size() > KEPT) {
            log.kept.removeFirst();
        }
        log.total++;
    }

    private static final class Log {
        private final Deque<Placed> kept = new ArrayDeque<>();

        private long total;
    }
}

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
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The blocks each body placed with a click and broke with a dig, in order, so a task can say what its walk changed and
 * where: a walk that builds its own footing or tunnels through a hill otherwise does it without a word. Written by the
 * place clicks and dig drives, the client's and the server player's, on the body's own thread; keyed weakly so a body
 * that is gone takes its logs with it.
 */
public final class BlockEdits {
    /** Every block a body placed. */
    public static final BlockEdits PLACED = new BlockEdits();

    /** Every block a body broke. */
    public static final BlockEdits BROKEN = new BlockEdits();

    /** One block placed or broken. */
    public record Edit(BlockPos pos, String block) {}

    /** The most a log keeps; a task longer than this reads the latest ones. */
    private static final int KEPT = 1024;

    private final Map<Entity, Log> logs = Collections.synchronizedMap(new WeakHashMap<>());

    private BlockEdits() {}

    /** Where {@code body}'s log stands now: pass it to {@link #since} later. */
    public long mark(Entity body) {
        Log log = logs.get(body);
        return log == null ? 0 : log.total;
    }

    /** What {@code body} did after {@code mark}, oldest first, at most {@code max} of the latest. */
    public List<Edit> since(Entity body, long mark, int max) {
        Log log = logs.get(body);
        if (log == null) {
            return List.of();
        }
        List<Edit> out = new ArrayList<>();
        long seq = log.total - log.kept.size();
        for (Edit e : log.kept) {
            if (seq >= mark) {
                out.add(e);
            }
            seq++;
        }
        return out.size() <= max ? out : List.copyOf(out.subList(out.size() - max, out.size()));
    }

    /**
     * {@code body} drove a dig at {@code pos}, which held {@code was} before and holds {@code now} after: a break when
     * the block gave way to air or to the water it held.
     */
    static void dug(Entity body, BlockPos pos, BlockState was, BlockState now) {
        if (was.isAir() || was.getBlock() == now.getBlock()) {
            return;
        }
        if (now.isAir() || now.getBlock() instanceof LiquidBlock) {
            BROKEN.record(body, pos, was.getBlock());
        }
    }

    /** {@code body} placed or broke {@code block} at {@code pos}. */
    void record(Entity body, BlockPos pos, Block block) {
        Log log = logs.computeIfAbsent(body, b -> new Log());
        log.kept.addLast(
                new Edit(pos.immutable(), BuiltInRegistries.BLOCK.getKey(block).toString()));
        if (log.kept.size() > KEPT) {
            log.kept.removeFirst();
        }
        log.total++;
    }

    private static final class Log {
        private final Deque<Edit> kept = new ArrayDeque<>();

        private long total;
    }
}

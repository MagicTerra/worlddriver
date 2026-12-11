package net.magicterra.worlddriver.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.function.Predicate;
import net.magicterra.worlddriver.api.methods.client.ClientContracts.ChunkRef;
import net.magicterra.worlddriver.api.methods.query.QueryContracts;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.BlockField;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.BlockRow;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.BlockRows;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockPosition;
import net.magicterra.worlddriver.game.observe.BlockMatch;
import net.magicterra.worlddriver.game.observe.LoadedCube;
import net.magicterra.worlddriver.game.observe.RegistryIds;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * {@code mc.query q=blocks}: the nearest matching non-air cells of a cube, as rows.
 *
 * <p>The whole cube is read in one task on the level's own thread, from chunks that are already loaded: a read-only
 * query that loaded or generated chunks would stall the tick it runs in, so the chunks that are not loaded are skipped
 * and named instead. Only the {@code limit} nearest matches are kept while reading, so a wide cube costs reading time,
 * not memory.
 */
final class BlockQuery {
    static final int MAX_RADIUS = QueryContracts.MAX_BLOCK_RADIUS;

    /** Nearest first; ties by y, x, then z so the same world answers the same rows. */
    static final Comparator<Match> NEAREST = Comparator.comparingLong(Match::distanceSquared)
            .thenComparingInt(Match::y)
            .thenComparingInt(Match::x)
            .thenComparingInt(Match::z);

    private final int radius;

    private final Predicate<BlockState> match;

    private final Optional<List<BlockField>> select;

    private final int limit;

    private BlockQuery(int radius, Predicate<BlockState> match, Optional<List<BlockField>> select, int limit) {
        this.radius = radius;
        this.match = match;
        this.select = select;
        this.limit = limit;
    }

    /** The contract has bounded the radius, the limit and the select keys; a {@code #tag} filter is resolved here. */
    static BlockQuery of(QueryContracts.Blocks p) {
        Predicate<BlockState> type = p.filter().type().map(BlockMatch::of).orElse(null);
        Predicate<BlockState> state =
                p.filter().state().map(BlockQuery::inState).orElse(null);
        Predicate<BlockState> both = type == null ? state : state == null ? type : type.and(state);
        return new BlockQuery(p.filter().inRadius(), both, p.select(), p.limit());
    }

    /** A state whose every named property has exactly the named value. */
    static Predicate<BlockState> inState(Map<String, String> wanted) {
        return st -> {
            for (Map.Entry<String, String> e : wanted.entrySet()) {
                Property<?> prop = st.getBlock().getStateDefinition().getProperty(e.getKey());
                if (prop == null || !e.getValue().equals(valueName(st, prop))) {
                    return false;
                }
            }
            return true;
        };
    }

    private static <T extends Comparable<T>> String valueName(BlockState st, Property<T> prop) {
        return prop.getName(st.getValue(prop));
    }

    /** One matched cell and how far it lies from the center cell. */
    record Match(int x, int y, int z, long distanceSquared, BlockState state) {}

    /** Keeps the {@code limit} nearest of the matches offered, and how many were offered. */
    static final class Nearest {
        private final int limit;

        private final Queue<Match> farthestFirst;

        private long offered;

        Nearest(int limit) {
            this.limit = limit;
            this.farthestFirst = new PriorityQueue<>(Math.min(limit, 1024) + 1, NEAREST.reversed());
        }

        void offer(Match m) {
            offered++;
            if (farthestFirst.size() < limit) {
                farthestFirst.add(m);
            } else if (NEAREST.compare(m, farthestFirst.peek()) < 0) {
                farthestFirst.poll();
                farthestFirst.add(m);
            }
        }

        boolean truncated() {
            return offered > limit;
        }

        List<Match> sorted() {
            List<Match> out = new ArrayList<>(farthestFirst);
            out.sort(NEAREST);
            return out;
        }
    }

    /** One row with only the selected fields, so the client fallback projects like the server. */
    BlockRow row(Match m) {
        BlockState st = m.state();
        return new BlockRow(
                keep(BlockField.POS, new BlockPosition(m.x(), m.y(), m.z())),
                keep(BlockField.TYPE, RegistryIds.blockId(st)),
                RegistryIds.stateProperties(st).filter(s -> wants(BlockField.STATE)),
                keep(BlockField.DISTANCE, Math.sqrt(m.distanceSquared())));
    }

    private <T> Optional<T> keep(BlockField f, T value) {
        return wants(f) ? Optional.of(value) : Optional.empty();
    }

    private boolean wants(BlockField f) {
        return select.isEmpty() || select.get().isEmpty() || select.get().contains(f);
    }

    /** Runs on the level's own thread, reading loaded chunks only; see {@link LoadedCube}. */
    BlockRows scan(Level level, int centerX, int centerY, int centerZ) {
        Nearest nearest = new Nearest(limit);
        List<ChunkPos> unloaded = LoadedCube.scan(level, centerX, centerY, centerZ, radius, match, (x, y, z, st) -> {
            long dx = x - centerX;
            long dy = y - centerY;
            long dz = z - centerZ;
            nearest.offer(new Match(x, y, z, dx * dx + dy * dy + dz * dz, st));
        });
        List<BlockRow> rows = new ArrayList<>();
        for (Match m : nearest.sorted()) {
            rows.add(row(m));
        }
        List<ChunkRef> skipped =
                unloaded.stream().map(c -> new ChunkRef(c.x, c.z)).toList();
        return new BlockRows(
                rows,
                nearest.truncated() ? Optional.of(true) : Optional.empty(),
                skipped.isEmpty() ? Optional.empty() : Optional.of(skipped));
    }
}

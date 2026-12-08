package net.magicterra.worlddriver.bot.behavior;

import java.util.HashSet;
import java.util.Set;
import java.util.function.LongPredicate;
import net.magicterra.worlddriver.bot.control.Locomotor;
import net.magicterra.worlddriver.bot.control.Navigator;
import net.magicterra.worlddriver.bot.control.NavigatorSettings;
import net.magicterra.worlddriver.bot.rules.Goal;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;

/** Walks outward from a centre chunk, visiting new chunks until the chunk budget is spent. */
public final class ExploreProcess implements BotProcess, Navigating {
    /** Rings searched around the centre before an exploration has nowhere left to go. */
    private static final int MAX_RING = 32;

    private final int centerChunkX;

    private final int centerChunkZ;

    private final int maxChunks;

    private final Set<Long> visited = new HashSet<>();

    private final Navigator navigator = new Navigator(NavigatorSettings.named("explore"));

    private int visitedCount;

    private BlockPos currentChunkCenter;

    private int currentChunkX;

    private int currentChunkZ;

    /** Chunks tried whose walk fell short of the centre column; {@link #visitedCount} counts every try. */
    private int missed;

    private String failure;

    @Override
    public Navigator navigator() {
        return navigator;
    }

    /**
     * Creates an exploration around the block at ({@code centerBlockX}, {@code centerBlockZ}), visiting at most
     * {@code maxChunks}.
     */
    public ExploreProcess(int centerBlockX, int centerBlockZ, int maxChunks) {
        this.centerChunkX = centerBlockX >> 4;
        this.centerChunkZ = centerBlockZ >> 4;
        this.maxChunks = maxChunks;
    }

    @Override
    public String kind() {
        return "explore";
    }

    /** Chunk centres reached so far. */
    public int visited() {
        return visitedCount;
    }

    @Override
    public void attach(BotState st) {
        st.explore.beginRun("explore around chunk (" + centerChunkX + "," + centerChunkZ + ") max=" + maxChunks, null);
    }

    @Override
    public boolean tick(Body a, WorldView w, BotState st) {
        LivingEntity p = a.entity();
        // Stamped for the same reason BuildProcess stamps its own: `ProcessSlot
        // .snapshot()` emits lastError only `if (lastError != null)` and `attach` cleared it, so an
        // unstamped exit is not silence — it is the POSITIVE report "finished, no error". Every
        // other exit in this file already stamps; this one was the hole.
        if (p == null) {
            failure = st.explore.lastError = "player vanished";
            st.explore.reset();
            return true;
        }
        if (visitedCount >= maxChunks) {
            st.explore.lastError = "done (visited=" + visitedCount + ", missed=" + missed + ")";
            st.explore.reset();
            failure = incomplete();
            return true;
        }
        if (currentChunkCenter == null) {
            Long next = pickNextChunk();
            if (next == null) {
                st.explore.lastError =
                        "no more chunks to explore (visited=" + visitedCount + ", missed=" + missed + ")";
                st.explore.reset();
                failure = incomplete();
                return true;
            }
            currentChunkX = (int) (next >> 32);
            currentChunkZ = (int) (long) next;
            currentChunkCenter =
                    new BlockPos(currentChunkX * 16 + 8, (int) Math.floor(p.getY()), currentChunkZ * 16 + 8);
            navigator.start(new Goal.XZ(currentChunkCenter.getX(), currentChunkCenter.getZ()));
            st.explore.target = currentChunkCenter;
        }
        Locomotor.Status s = navigator.tick(a, w);
        st.explore.pathLen = navigator.pathLen();
        st.explore.pathStep = navigator.pathStep();
        if (s != Locomotor.Status.MOVING) {
            visited.add(chunkKey(currentChunkX, currentChunkZ));
            visitedCount++;
            if (navigator.result().reason() != null) {
                missed++;
            }
            currentChunkCenter = null;
        }
        return false;
    }

    /**
     * Running out of chunks ends an exploration like the budget does; either is short only by the chunks it tried and
     * did not reach.
     */
    private String incomplete() {
        return missed == 0 ? null : "incomplete: " + missed + " of " + visitedCount + " chunks not reached";
    }

    @Override
    public String failure() {
        return failure;
    }

    private Long pickNextChunk() {
        int fromX = visitedCount == 0 ? centerChunkX : currentChunkX;
        int fromZ = visitedCount == 0 ? centerChunkZ : currentChunkZ;
        return nextChunk(centerChunkX, centerChunkZ, fromX, fromZ, visited::contains);
    }

    /**
     * The unvisited chunk on the innermost ring around the centre that still has one, nearest the chunk the bot is in.
     * Within a ring nearest-first walks round it and steps out where it ends, a spiral of one chunk a step; taking a
     * ring in row order sent the bot back and forth across it, over twice as far for two rings.
     */
    static Long nextChunk(int centerX, int centerZ, int fromX, int fromZ, LongPredicate visited) {
        for (int r = 0; r < MAX_RING; r++) {
            Long best = null;
            long bestD = Long.MAX_VALUE;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int cx = centerX + dx;
                    int cz = centerZ + dz;
                    long key = chunkKey(cx, cz);
                    long d = (long) (cx - fromX) * (cx - fromX) + (long) (cz - fromZ) * (cz - fromZ);
                    if (!visited.test(key) && d < bestD) {
                        best = key;
                        bestD = d;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }
}

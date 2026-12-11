package net.magicterra.worlddriver.game.observe;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * A cube of blocks read from chunks that are already loaded, and only from those: a read that loaded or generated
 * chunks would stall the tick it runs in. Runs on the thread that owns the level, where {@code getChunkNow} answers
 * from loaded chunks; a client level reads the chunks the server has sent it.
 */
public final class LoadedCube {
    private LoadedCube() {}

    /** One matching cell: its coordinates and state. */
    @FunctionalInterface
    public interface Cell {
        /** Called once for each cell the scan matched. */
        void accept(int x, int y, int z, BlockState state);
    }

    /**
     * Hand every non-air cell within Chebyshev {@code radius} of the center that {@code match} accepts (every one when
     * it is null) to {@code cell}, in no particular order. Chunks that are not loaded are skipped and answered; an
     * empty answer means every cell was read. A section holding no block the match accepts is skipped whole.
     */
    public static List<ChunkPos> scan(
            Level level, int centerX, int centerY, int centerZ, int radius, Predicate<BlockState> match, Cell cell) {
        int minX = centerX - radius;
        int maxX = centerX + radius;
        int minY = Math.max(centerY - radius, level.getMinBuildHeight());
        int maxY = Math.min(centerY + radius, level.getMaxBuildHeight() - 1);
        int minZ = centerZ - radius;
        int maxZ = centerZ + radius;
        List<ChunkPos> unloaded = new ArrayList<>();
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    unloaded.add(new ChunkPos(cx, cz));
                } else if (minY <= maxY) {
                    int x0 = Math.max(minX, cx << 4);
                    int x1 = Math.min(maxX, (cx << 4) + 15);
                    int z0 = Math.max(minZ, cz << 4);
                    int z1 = Math.min(maxZ, (cz << 4) + 15);
                    chunkCells(chunk, x0, x1, minY, maxY, z0, z1, match, cell);
                }
            }
        }
        return unloaded;
    }

    private static void chunkCells(
            LevelChunk chunk,
            int x0,
            int x1,
            int minY,
            int maxY,
            int z0,
            int z1,
            Predicate<BlockState> match,
            Cell cell) {
        LevelChunkSection[] sections = chunk.getSections();
        for (int sy = minY >> 4; sy <= maxY >> 4; sy++) {
            LevelChunkSection section = sections[chunk.getSectionIndexFromSectionY(sy)];
            // maybeHas reads the section's palette, not its cells: no match there means none in any of its 4096.
            if (section.hasOnlyAir() || match != null && !section.maybeHas(match)) {
                continue;
            }
            int y0 = Math.max(minY, sy << 4);
            int y1 = Math.min(maxY, (sy << 4) + 15);
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        BlockState st = section.getBlockState(x & 15, y & 15, z & 15);
                        if (!st.isAir() && (match == null || match.test(st))) {
                            cell.accept(x, y, z, st);
                        }
                    }
                }
            }
        }
    }
}

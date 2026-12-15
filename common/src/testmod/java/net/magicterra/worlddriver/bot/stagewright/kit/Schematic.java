package net.magicterra.worlddriver.bot.stagewright.kit;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.magicterra.stagewright.test.Game;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A box of terrain saved as a Sponge schematic, version 3, the format WorldEdit reads and writes: a palette of block
 * states and one varint per cell, x fastest, then z, then y. A natural course's box of eleven million cells is a file
 * of under a megabyte this way; a structure file holds a compound for each of its four million blocks, and reading one
 * builds them all.
 *
 * <p>{@link #place} writes the blocks into the chunks' sections directly, which is what makes a box this size quick to
 * place, and is why it leaves three things as they were. It schedules no block or fluid ticks, so the water stays as it
 * was saved, settled, until a block beside it changes. It does not relight: nothing a course run does reads light, and
 * relighting millions of blocks costs more than placing them. And it sends nothing to a client already watching a chunk
 * except the whole chunk again, once the chunk is done.
 */
public final class Schematic {

    private static final int VERSION = 3;

    private final String name;

    private final Vec3i size;

    private final int dataVersion;

    private final List<String> palette;

    /** Each cell's palette index, x fastest, then z, then y. */
    private final short[] cells;

    private final List<CompoundTag> blockEntities;

    private Schematic(
            String name,
            Vec3i size,
            int dataVersion,
            List<String> palette,
            short[] cells,
            List<CompoundTag> blockEntities) {
        this.name = name;
        this.size = size;
        this.dataVersion = dataVersion;
        this.palette = palette;
        this.cells = cells;
        this.blockEntities = blockEntities;
    }

    /** The schematic {@code stagewright/<directory>/<name>.schem} on the test class path. */
    public static Schematic read(String directory, String name) {
        String resource = "/stagewright/" + directory + "/" + name + ".schem";
        CompoundTag root;
        try (InputStream in = Schematic.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("the testmod has no schematic " + resource);
            }
            root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + resource, e);
        }
        CompoundTag s = root.getCompound("Schematic");
        if (s.getInt("Version") != VERSION) {
            throw new IllegalStateException(resource + " is a version " + s.getInt("Version")
                    + " schematic; only version " + VERSION + " is read");
        }
        Vec3i size =
                new Vec3i(s.getShort("Width") & 0xFFFF, s.getShort("Height") & 0xFFFF, s.getShort("Length") & 0xFFFF);
        CompoundTag blocks = s.getCompound("Blocks");
        CompoundTag byState = blocks.getCompound("Palette");
        String[] palette = new String[byState.size()];
        for (String state : byState.getAllKeys()) {
            palette[byState.getInt(state)] = state;
        }
        short[] cells = decode(blocks.getByteArray("Data"), size.getX() * size.getY() * size.getZ(), resource);
        List<CompoundTag> blockEntities = new ArrayList<>();
        for (Tag t : blocks.getList("BlockEntities", Tag.TAG_COMPOUND)) {
            blockEntities.add((CompoundTag) t);
        }
        return new Schematic(name, size, s.getInt("DataVersion"), List.of(palette), cells, blockEntities);
    }

    private static short[] decode(byte[] data, int count, String resource) {
        short[] cells = new short[count];
        int at = 0;
        for (int i = 0; i < count; i++) {
            int value = 0;
            int shift = 0;
            byte b;
            do {
                if (at == data.length) {
                    throw new IllegalStateException(resource + " holds " + i + " cells of " + count);
                }
                b = data[at++];
                value |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0);
            cells[i] = (short) value;
        }
        return cells;
    }

    /** The box's size: width along x, height, length along z. */
    public Vec3i size() {
        return size;
    }

    /**
     * Write the box into the overworld with its minimum corner at {@code corner}, every cell but air; the air cells are
     * left as they are. One server task for each chunk the box covers, so no task holds the server thread long.
     */
    public void place(Game game, BlockPos corner) {
        BlockState[] states = game.onServer(s -> states(s.registryAccess().lookupOrThrow(Registries.BLOCK)));
        for (int cx = SectionPos.blockToSectionCoord(corner.getX());
                cx <= SectionPos.blockToSectionCoord(corner.getX() + size.getX() - 1);
                cx++) {
            for (int cz = SectionPos.blockToSectionCoord(corner.getZ());
                    cz <= SectionPos.blockToSectionCoord(corner.getZ() + size.getZ() - 1);
                    cz++) {
                int x = cx;
                int z = cz;
                game.runOnServer(s -> placeChunk(s.overworld(), corner, states, x, z));
            }
        }
    }

    private BlockState[] states(HolderLookup<Block> blocks) {
        BlockState[] states = new BlockState[palette.size()];
        for (int i = 0; i < states.length; i++) {
            try {
                states[i] = BlockStateParser.parseForBlock(blocks, palette.get(i), false)
                        .blockState();
            } catch (CommandSyntaxException e) {
                throw new IllegalStateException(
                        "the schematic " + name + " (data version " + dataVersion
                                + ", this game's "
                                + SharedConstants.getCurrentVersion()
                                        .getDataVersion()
                                        .getVersion()
                                + ") names a block state this game does not have: " + palette.get(i),
                        e);
            }
        }
        return states;
    }

    private void placeChunk(ServerLevel level, BlockPos corner, BlockState[] states, int cx, int cz) {
        LevelChunk chunk = level.getChunk(cx, cz);
        int minX = Math.max(corner.getX(), SectionPos.sectionToBlockCoord(cx));
        int maxX = Math.min(corner.getX() + size.getX() - 1, SectionPos.sectionToBlockCoord(cx, 15));
        int minZ = Math.max(corner.getZ(), SectionPos.sectionToBlockCoord(cz));
        int maxZ = Math.min(corner.getZ() + size.getZ() - 1, SectionPos.sectionToBlockCoord(cz, 15));
        int topY = corner.getY() + size.getY() - 1;
        for (int sy = SectionPos.blockToSectionCoord(corner.getY()); sy <= SectionPos.blockToSectionCoord(topY); sy++) {
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
            boolean wasEmpty = section.hasOnlyAir();
            int fromY = Math.max(corner.getY(), SectionPos.sectionToBlockCoord(sy));
            int toY = Math.min(topY, SectionPos.sectionToBlockCoord(sy, 15));
            for (int y = fromY; y <= toY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    int row = ((y - corner.getY()) * size.getZ() + z - corner.getZ()) * size.getX() - corner.getX();
                    for (int x = minX; x <= maxX; x++) {
                        BlockState state = states[cells[row + x]];
                        if (!state.isAir()) {
                            section.setBlockState(x & 15, y & 15, z & 15, state, false);
                        }
                    }
                }
            }
            // What a block change tells the light engine when a section stops being empty.
            if (wasEmpty && !section.hasOnlyAir()) {
                level.getChunkSource().getLightEngine().updateSectionStatus(SectionPos.of(cx, sy, cz), false);
            }
        }
        Set<Heightmap.Types> heightmaps = EnumSet.noneOf(Heightmap.Types.class);
        for (Map.Entry<Heightmap.Types, Heightmap> h : chunk.getHeightmaps()) {
            heightmaps.add(h.getKey());
        }
        Heightmap.primeHeightmaps(chunk, heightmaps);
        for (CompoundTag entry : blockEntities) {
            int[] at = entry.getIntArray("Pos");
            BlockPos pos = corner.offset(at[0], at[1], at[2]);
            if (SectionPos.blockToSectionCoord(pos.getX()) == cx && SectionPos.blockToSectionCoord(pos.getZ()) == cz) {
                CompoundTag tag = entry.getCompound("Data").copy();
                tag.putString("id", entry.getString("Id"));
                tag.putInt("x", pos.getX());
                tag.putInt("y", pos.getY());
                tag.putInt("z", pos.getZ());
                BlockEntity be = BlockEntity.loadStatic(pos, chunk.getBlockState(pos), tag, level.registryAccess());
                if (be != null) {
                    chunk.addAndRegisterBlockEntity(be);
                }
            }
        }
        // Written past the chunk's own bookkeeping, so it would otherwise unload without saving them.
        chunk.setUnsaved(true);
        for (ServerPlayer p : level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false)) {
            p.connection.send(new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null));
        }
    }
}

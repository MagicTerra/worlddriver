package net.magicterra.worlddriver.game.observe;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Furnaces a smelt loaded and left, read on the server until each stops cooking. A smelt runs on whichever thread
 * drives its body, so furnaces are added from any thread and read on the server's. Where no server runs in the same
 * game nothing reads them: a client joined to a remote server is not told what a furnace holds.
 */
public final class FurnaceWatch {
    /** How many furnaces are watched at once; a smelt leaving one more forgets the oldest. */
    private static final int MOST = 16;

    /** How often a furnace is read, in server ticks. */
    private static final int EVERY = 20;

    /** Reads in a row a loaded furnace must sit dark with no fuel before that is its end, not a refuel in flight. */
    private static final int DARK_READS = 2;

    private static final Map<Key, Watched> WATCHED = new ConcurrentHashMap<>();

    private FurnaceWatch() {}

    private record Key(ResourceKey<Level> dimension, BlockPos pos) {}

    private static final class Watched {
        final long since;

        int dark;

        Watched(long since) {
            this.since = since;
        }
    }

    /** Why a watched furnace stopped, and its slots when it did. */
    public record Ended(BlockPos pos, String ended, ItemStack output, int left) {}

    /** Watch the furnace at {@code pos}, replacing any watch on it. */
    public static void watch(ResourceKey<Level> dimension, BlockPos pos) {
        WATCHED.put(new Key(dimension, pos.immutable()), new Watched(System.nanoTime()));
        while (WATCHED.size() > MOST) {
            WATCHED.entrySet().stream()
                    .min((a, b) -> Long.compare(a.getValue().since, b.getValue().since))
                    .ifPresent(e -> WATCHED.remove(e.getKey()));
        }
    }

    /** Server thread: the furnaces that stopped since the last read, no longer watched. */
    public static List<Ended> poll(MinecraftServer server) {
        if (WATCHED.isEmpty() || server.getTickCount() % EVERY != 0) {
            return List.of();
        }
        List<Ended> out = new ArrayList<>();
        for (Map.Entry<Key, Watched> e : WATCHED.entrySet()) {
            Ended ended = read(server, e.getKey(), e.getValue());
            if (ended != null) {
                WATCHED.remove(e.getKey());
                out.add(ended);
            }
        }
        return out;
    }

    /** Forget every watch: the world they were in has closed. */
    public static void clear() {
        WATCHED.clear();
    }

    private static Ended read(MinecraftServer server, Key key, Watched w) {
        ServerLevel level = server.getLevel(key.dimension());
        if (level == null || !level.isLoaded(key.pos())) {
            return null; // an unloaded furnace does not cook, and does not end either
        }
        if (!(level.getBlockEntity(key.pos()) instanceof AbstractFurnaceBlockEntity furnace)) {
            return new Ended(key.pos(), "gone", ItemStack.EMPTY, 0);
        }
        ItemStack in = furnace.getItem(0);
        ItemStack fuel = furnace.getItem(1);
        ItemStack out = furnace.getItem(2).copy();
        if (in.isEmpty()) {
            return new Ended(key.pos(), "done", out, 0);
        }
        BlockState state = level.getBlockState(key.pos());
        boolean lit = state.hasProperty(AbstractFurnaceBlock.LIT) && state.getValue(AbstractFurnaceBlock.LIT);
        w.dark = !lit && fuel.isEmpty() ? w.dark + 1 : 0;
        return w.dark >= DARK_READS ? new Ended(key.pos(), "noFuel", out, in.getCount()) : null;
    }
}

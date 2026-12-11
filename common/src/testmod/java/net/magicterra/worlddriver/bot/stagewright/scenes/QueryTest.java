package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.game.Positions.position;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.client.ClientBlockingApi;
import net.magicterra.worlddriver.api.methods.client.ClientContracts;
import net.magicterra.worlddriver.api.methods.client.ClientContracts.BlocksParams;
import net.magicterra.worlddriver.api.methods.query.QueryBlockingApi;
import net.magicterra.worlddriver.api.methods.query.QueryContracts;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.BlockRows;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import org.junit.jupiter.api.Test;

/**
 * {@code mc.query q=blocks} against a real level: rows come nearest first, a state filter and a limit find the nearest
 * fluid source, and a cube reaching into an unloaded chunk names it and leaves it unloaded. The last is the half a unit
 * test cannot hold — only a live chunk source can say whether the read loaded anything. The client half checks that the
 * client's own level names what it never received.
 *
 * <p>Both scenes: the server half needs no client and runs in each, the client half only where a client joined.
 */
@Scene({"wd.scenes", "wd.clientScenes"})
class QueryTest {

    /** The radius every scene here reads: wide enough for the plot, and the old maximum, so it stays cheap. */
    private static final int MAX_RADIUS = 15;

    /** Far enough that nothing else in the suite has a reason to have it loaded. */
    private static final int FAR = 1_000_000;

    /** How long the client has to receive the chunks around a player the server just moved: five seconds. */
    private static final int CLIENT_CATCH_UP_TICKS = 100;

    @Test
    void queryBlocksStaysInLoadedChunks(Game game, @Plot.Centered @Plot.Size(32) Plot plot) {
        QueryBlockingApi query = game.api(QueryBlockingApi::of);
        BlockPos center = plot.at(0, 0, 0);
        BlockPos probe = plot.at(3, 2, -2);
        plot.place(3, 2, -2, Blocks.GOLD_BLOCK);

        QueryContracts.Rows rows = query.query(
                QueryContracts.Blocks.around(position(center), MAX_RADIUS).ofType("minecraft:gold_block"));
        game.check(
                rows instanceof BlockRows b
                        && b.blocks().stream().anyMatch(r -> r.pos().equals(Optional.of(position(probe)))),
                "A the documented maximum radius answers and finds the probe block: " + rows);

        BlockPos far = new BlockPos(center.getX() + FAR, 80, center.getZ() + FAR);
        int fcx = far.getX() >> 4;
        int fcz = far.getZ() >> 4;
        boolean loaded = game.onServer(s -> s.overworld().getChunkSource().getChunkNow(fcx, fcz) != null);
        assumeTrue(!loaded, "the far probe chunk [" + fcx + ", " + fcz + "] is already loaded");
        QueryContracts.Rows skipped = query.query(QueryContracts.Blocks.around(position(far), 2));
        game.check(
                skipped instanceof BlockRows b
                        && b.blocks().isEmpty()
                        && b.unloaded().orElse(List.of()).stream().anyMatch(c -> c.x() == fcx && c.z() == fcz),
                "C a cube in an unloaded chunk answers no rows and names chunk [" + fcx + ", " + fcz + "]: " + skipped);
        game.check(
                game.<Boolean>onServer(s -> s.overworld().getChunkSource().getChunkNow(fcx, fcz) == null),
                "E the query left the chunk unloaded");
    }

    /**
     * The search a caller makes for the nearest source of a fluid: the state filter keeps the source out of the flowing
     * cells beside it, the rows come nearest first, and a limit of one answers that nearest and says more matched.
     */
    @Test
    void queryBlocksFindsTheNearestInState(Game game, @Plot.Centered @Plot.Size(32) Plot plot) {
        QueryBlockingApi query = game.api(QueryBlockingApi::of);
        BlockPos center = plot.at(0, 2, 0);
        plot.place(6, 2, 0, Blocks.LAVA);
        plot.place(-9, 2, 0, Blocks.LAVA);
        // Lava flows every thirty ticks, so the cell is still flowing when the query reads it a moment later.
        BlockPos flowing = plot.at(2, 2, 0);
        game.onServer(s -> s.getLevel(plot.dimension())
                .setBlockAndUpdate(flowing, Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 3)));
        plot.place(0, 2, 4, Blocks.GOLD_BLOCK);
        plot.place(0, 2, -2, Blocks.GOLD_BLOCK);

        QueryContracts.Rows gold = query.query(
                QueryContracts.Blocks.around(position(center), MAX_RADIUS).ofType("minecraft:gold_block"));
        game.check(
                gold instanceof BlockRows b
                        && b.blocks().size() == 2
                        && b.blocks().get(0).pos().equals(Optional.of(position(plot.at(0, 2, -2))))
                        && b.blocks().get(0).distance().equals(Optional.of(2.0)),
                "A rows come nearest first, each with its distance: " + gold);

        QueryContracts.Rows source = query.query(QueryContracts.Blocks.around(position(center), MAX_RADIUS)
                .ofType("minecraft:lava")
                .inState(Map.of("level", "0"))
                .nearest(1));
        game.check(
                source instanceof BlockRows b
                        && b.blocks().size() == 1
                        && b.blocks().get(0).pos().equals(Optional.of(position(plot.at(6, 2, 0))))
                        && b.truncated().equals(Optional.of(true)),
                "B the nearest lava source, past the nearer flowing lava, and a farther one left out: " + source);
    }

    /**
     * The client half of the refusal: ClientLevel reads a chunk it never received as air, so {@code mc.client.blocks}
     * must name it in {@code unloaded} for the {@code mc.query} client fallback to refuse the scan rather than answer
     * "nothing here".
     */
    @Test
    @Requires(Requires.Capability.CLIENT)
    void clientBlocksNamesUnloadedChunks(Game game, Client client, Player player) {
        ClientBlockingApi blocks = client.api(ClientBlockingApi::of);
        // The player stands where the test before left it, which may have moved it a moment ago: its chunks reach
        // the client a few ticks later. Asked from this thread, as a client call from the server's would wait on it.
        ClientContracts.BlockScan near = blocks.blocks(BlocksParams.aroundPlayer(1));
        for (int tick = 0; tick < CLIENT_CATCH_UP_TICKS && !near.unloaded().isEmpty(); tick++) {
            game.ticks(1);
            near = blocks.blocks(BlocksParams.aroundPlayer(1));
        }
        game.check(near.unloaded().isEmpty(), "A a scan around the player reports no unloaded chunk (" + near + ")");

        BlockPos at = player.blockPos();
        BlockPos far = new BlockPos(at.getX() + FAR, 80, at.getZ() + FAR);
        int fcx = far.getX() >> 4;
        int fcz = far.getZ() >> 4;
        ClientContracts.BlockScan distant = blocks.blocks(BlocksParams.around(position(far), 1));
        game.check(
                distant.unloaded().orElse(List.of()).stream().anyMatch(c -> c.x() == fcx && c.z() == fcz),
                "B a scan far from the player names chunk [" + fcx + ", " + fcz + "] as unloaded: " + distant);
    }
}

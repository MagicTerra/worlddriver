package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.methods.shared.Responses.SELF;

import java.util.Map;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.BuildContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.api.methods.wait.WaitBlockingApi;
import net.magicterra.worlddriver.api.methods.wait.WaitContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Digging down from grassy ground on the client's real player, bare-handed. Its digs land only on the block under its
 * crosshair, and short grass in the cell over the block to dig holds the crosshair, so the grass is broken first.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientDigPastGrassTest {

    /** A bunker three deep in dirt with its niche and plug, bare-handed, with room to spare. */
    private static final int BUNKER_TICKS = 600;

    /** A stair four steps down through dirt, bare-handed, with room to spare. */
    private static final int DESCENT_TICKS = 1200;

    /** A goto four down through dirt, bare-handed, with room to spare. */
    private static final int GOTO_TICKS = 800;

    /** How near the goto's goal block the player has to stand, as a caller asks to reach an ore it will mine. */
    private static final int GOTO_NEAR = 2;

    /** A bunker ordered while standing in short grass, as at a world's spawn, seals. */
    @Test
    void clientBunkerDigsDownThroughTheGrassItStandsIn(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(16) Plot plot) {
        grassyGround(plot);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        rig.settings().set(Map.of("allowBreak", true, "allowPlace", true));
        rig.sync(20);
        String id = Calls.started(
                        "bunker", rig.tasks().bunker(new BuildContracts.BunkerParams(SELF, Optional.empty(), false, 0)))
                .actionId();
        rig.awaitIdle(BUNKER_TICKS, null);
        Responses.ActionSnapshot<Object> ended =
                client.api(WaitBlockingApi::of).result(new WaitContracts.ActionQuery(id))
                                instanceof WaitContracts.ActionReply reply
                        ? reply.action()
                        : null;
        game.check(
                ended instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof BuildContracts.Bunkered b
                        && b.sealed(),
                "the bunker did not seal: " + ended + "; " + rig.where());
    }

    /** A stair cut down from grassy ground clears the grass over its first cell. */
    @Test
    void clientEscapeDigsDownFromGrassyGround(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(16) Plot plot) {
        grassyGround(plot);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), 180f);
        rig.settings().set("allowBreak", true);
        rig.sync(20);
        int bottom = plot.at(0, -3, 0).getY();
        Calls.started(
                "escape to y=" + bottom,
                rig.tasks().escape(new BuildContracts.EscapeParams(ClientRig.SELF, Optional.of(bottom), false, 0)));
        ClientRig.End end = rig.awaitIdle(DESCENT_TICKS, null);
        game.check(end.ended(), "the descent did not end within " + DESCENT_TICKS + " ticks: " + end.status());
        game.check(
                Math.floor(rig.feetY()) <= bottom,
                "the descent stopped at " + rig.where() + ", above y=" + bottom + ": " + end.status());
    }

    /**
     * A goto to a block four below and beside the player, from grassy ground: each dig its route starts beside the
     * player has short grass over it, which holds the crosshair, and a refused dig was retried until the goto was
     * cancelled.
     */
    @Test
    void clientGotoDigsDownThroughTheGrass(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(16) Plot plot) {
        grassyGround(plot);
        BlockPos goal = plot.at(1, -4, 1);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        rig.settings().set(Map.of("allowBreak", true, "allowPlace", false));
        rig.sync(20);
        ClientRig.End end = rig.goTo(Targets.near(goal, GOTO_NEAR), GOTO_TICKS, null);
        double rise = rig.feetY() - goal.getY();
        double off = Math.sqrt(rig.flatDistance(goal) * rig.flatDistance(goal) + rise * rise);
        game.check(end.ended(), "the goto did not end within " + GOTO_TICKS + " ticks: " + end.status());
        // A block of slack over the goal's reach: the feet stand anywhere in the cell the goal counts.
        game.check(
                off <= GOTO_NEAR + 1,
                "the goto ended at " + rig.where() + ", " + String.format("%.1f", off) + " from " + goal.toShortString()
                        + ": " + end.status());
    }

    /** Dirt under a layer of grass blocks, with short grass on every one. */
    private static void grassyGround(Plot plot) {
        plot.fill(-7, -7, -7, 7, -1, 7, Blocks.DIRT);
        plot.fill(-7, 0, -7, 7, 0, 7, Blocks.GRASS_BLOCK);
        plot.fill(-7, 1, -7, 7, 1, 7, Blocks.SHORT_GRASS);
    }
}

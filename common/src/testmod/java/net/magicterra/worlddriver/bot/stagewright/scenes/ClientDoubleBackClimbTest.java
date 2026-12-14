package net.magicterra.worlddriver.bot.stagewright.scenes;

import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A route that walks into a cell, steps up beside it and comes back over it, bridging the cell's top from the step,
 * then steps up again on the other side. The client's real player is walled in under a roof it may not break, and the
 * only ledge out is two blocks above that cell: with too few blocks for a pillar, a step up, a bridge block back and a
 * second step are the cheaper way. Standing in the cell, the node over it is nearer than the step, so a route that
 * counts the step as passed before standing on it bridges from below, into the cell the player stands in.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientDoubleBackClimbTest {

    /** Long enough for a stuck walk to repath and still arrive, so a slow arrival is told from none. */
    private static final int TICKS = 400;

    /**
     * Three steps, a turn and a bridge block take about 30 ticks. Bridging from below, the walk clicks into itself
     * until it is stuck long enough to repath, about 200.
     */
    private static final int CLEAN_TICKS = 100;

    /** Fewer than a full stack, so a pillar block costs more than a step and a bridge block. */
    private static final int BLOCKS = 8;

    @Test
    void clientGotoStepsUpAndBridgesBackOverTheCellItCrossed(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(16) Plot plot, TestReporter reporter) {
        plot.fill(-1, 0, -2, 2, 5, 2, Blocks.STONE);
        // The start, two high, east of the cell the route crosses.
        plot.fill(1, 1, 0, 1, 2, 0, Blocks.AIR);
        // The crossed cell, open up to the roof so the bridged node over it has room to jump from.
        plot.fill(0, 1, 0, 0, 4, 0, Blocks.AIR);
        // South of it, a step under a low roof: no jump onward from there.
        plot.fill(0, 2, 1, 0, 3, 1, Blocks.AIR);
        // North of it, the ledge out, one above the bridged node.
        plot.fill(0, 3, -1, 0, 4, -1, Blocks.AIR);
        BlockPos crossed = plot.at(0, 1, 0);
        BlockPos ledge = plot.at(0, 3, -1);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(1, 1, 0), 90f);
        rig.settings().set("allowBreak", false);
        rig.settings().set("allowPlace", true);
        rig.settings().set("navigatorDebug", true);
        rig.hold(new ItemStack(Items.COBBLESTONE, BLOCKS));
        rig.sync(20);

        ClientRig.End end = rig.goTo(Targets.block(ledge), TICKS, null);
        boolean bridged = rig.onServer(p -> p.level().getBlockState(crossed).is(Blocks.COBBLESTONE));

        reporter.publishEntry("doubleBack.ticks", String.valueOf(end.ticks()));
        reporter.publishEntry("doubleBack.end", rig.where());
        game.check(end.ended(), "the goto did not end within " + TICKS + " ticks: " + end.status());
        game.check(
                bridged && Math.floor(rig.feetY()) == ledge.getY() && rig.flatDistance(ledge) < 0.8,
                "the goto ended at " + rig.where() + " (bridged=" + bridged + "), not on " + ledge.toShortString()
                        + ": " + end.status());
        game.check(
                end.ticks() <= CLEAN_TICKS,
                "the goto took " + end.ticks() + " ticks, more than " + CLEAN_TICKS
                        + ": the bridge was clicked before the player stood on the step");
    }
}

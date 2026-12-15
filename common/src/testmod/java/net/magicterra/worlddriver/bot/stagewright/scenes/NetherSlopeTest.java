package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.methods.shared.Responses.SELF;

import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts.Risk;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts.Baseline;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseTerrain;
import net.magicterra.worlddriver.bot.stagewright.kit.Routes;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A nether slope copied out of a long run's save where the client's bot died: a netherrack tunnel whose goal lies two
 * cells past its end, and a staircase down to a ledge beside holes that drop into lava. The box reaches three cells
 * past every cell the tunnel's search got to in the save, and is sealed in netherrack beyond that.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class NetherSlopeTest {

    /** The minimum corner of the copied box in the save. */
    private static final BlockPos CORNER = new BlockPos(126, 29, -318);

    private static final int BOX_X = 65;

    private static final int BOX_Y = 55;

    private static final int BOX_Z = 76;

    /** Where the tunnel ends, in the save. */
    private static final BlockPos TUNNEL_END = new BlockPos(129, 70, -275);

    /** The goal two cells past it, behind netherrack. */
    private static final BlockPos PAST_THE_TUNNEL = new BlockPos(127, 70, -275);

    /** Long enough for every search a failing goto runs; the old walk was off down the slope well inside it. */
    private static final int GIVE_UP_TICKS = 200;

    /** The top of the staircase, in the save. */
    private static final BlockPos STAIRS_TOP = new BlockPos(149, 79, -278);

    /** The ledge at the foot of the staircase, across a hanging vine, in the save. */
    private static final BlockPos LEDGE = new BlockPos(145, 71, -276);

    /** Three times the 130 ticks the walk down takes. */
    private static final int DESCENT_TICKS = 400;

    /** A step down with a jump's rise on top; a drop of three hurts. */
    private static final double DEEPEST_STEP = 2.5;

    /**
     * Asked for a cell past the end of the tunnel with digging off, the search tried every cell it could reach and none
     * reached it, and the walk set off for the farthest of them anyway, sixty blocks down a slope it then fell from.
     */
    @Test
    void clientGotoPastTheTunnelEndFailsWhereItStands(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = BOX_X + 2, y = BOX_Y + 2, z = BOX_Z + 2) @Plot.In("minecraft:the_nether") Plot plot,
            TestReporter reporter) {
        BlockPos shift = placeSealed(game, plot);
        BlockPos start = TUNNEL_END.offset(shift);
        ClientRig rig = ClientRig.adopt(game, client, player, Level.NETHER, start, 90f, Baseline.COMPILED);
        rig.sync(20);
        GotoContracts.Params past = gotoParams(
                Targets.block(PAST_THE_TUNNEL.offset(shift)),
                Routes.plain().noBreak().risk(Risk.BOLD));
        Calls.started("goto past the tunnel's end", rig.tasks().goTo(past));
        ClientRig.End end = rig.awaitIdle(GIVE_UP_TICKS, null);
        double moved = rig.flatDistance(start);
        reporter.publishEntry("tunnel.moved", String.format("%.2f", moved));
        reporter.publishEntry(
                "tunnel.end", rig.where() + " " + end.gotoSlot().lastError().orElse("-"));
        game.check(end.ended(), "the goto was still going after " + GIVE_UP_TICKS + " ticks, " + rig.where());
        game.check(
                !end.gotoSlot().goalReached().orElse(false),
                "the goto reached a goal behind netherrack with digging off, " + rig.where());
        game.check(moved < 1.0, "the bot walked " + String.format("%.1f", moved) + " blocks off, " + rig.where());
    }

    /**
     * Going down the staircase on a safe route, the walk was projected onto the leg six rows under it and driven back
     * into the riser it stood on, and recovery hops beside the holes ended in falls; the way across a hanging vine to
     * the ledge cut the corner over a hole.
     */
    @Test
    void clientGotoDownTheStaircaseTakesNoFall(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = BOX_X + 2, y = BOX_Y + 2, z = BOX_Z + 2) @Plot.In("minecraft:the_nether") Plot plot,
            TestReporter reporter) {
        BlockPos shift = placeSealed(game, plot);
        ClientRig rig =
                ClientRig.adopt(game, client, player, Level.NETHER, STAIRS_TOP.offset(shift), 90f, Baseline.COMPILED);
        rig.sync(20);
        float full = rig.onServer(p -> p.getHealth());
        GotoContracts.Params down = gotoParams(
                Targets.near(LEDGE.offset(shift), 1), Routes.plain().noBreak().risk(Risk.SAFE));
        Calls.started("goto the ledge", rig.tasks().goTo(down));
        float[] deepest = {0f};
        ClientRig.End end =
                rig.awaitIdle(DESCENT_TICKS, t -> deepest[0] = Math.max(deepest[0], rig.onServer(p -> p.fallDistance)));
        float health = rig.onServer(p -> p.getHealth());
        reporter.publishEntry("stairs.ticks", String.valueOf(end.ticks()));
        reporter.publishEntry("stairs.deepestFall", String.format("%.1f", deepest[0]));
        reporter.publishEntry("stairs.end", rig.where());
        game.check(
                deepest[0] <= DEEPEST_STEP && health >= full,
                "the bot fell " + String.format("%.1f", deepest[0]) + " blocks on a safe route, down to " + health
                        + " health, " + rig.where());
        game.check(
                end.ended() && end.gotoSlot().goalReached().orElse(false),
                "the bot did not reach the ledge in " + DESCENT_TICKS + " ticks, " + rig.where() + ": " + end.status());
    }

    /** Place the box one block in from every side of {@code plot}, wall it in netherrack, and answer the shift. */
    private static BlockPos placeSealed(Game game, Plot plot) {
        BlockPos shift = CourseTerrain.placeSaved(game, plot, "nether-slope", CORNER, 1, 1, 1);
        int top = BOX_Y + 1;
        plot.fill(0, 0, 0, BOX_X + 1, 0, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(0, top, 0, BOX_X + 1, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(0, 1, 0, 0, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(BOX_X + 1, 1, 0, BOX_X + 1, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(1, 1, 0, BOX_X, top, 0, Blocks.NETHERRACK);
        plot.fill(1, 1, BOX_Z + 1, BOX_X, top, BOX_Z + 1, Blocks.NETHERRACK);
        return shift;
    }

    private static GotoContracts.Params gotoParams(GotoContracts.Target target, Routes route) {
        return new GotoContracts.Params(
                SELF,
                Optional.of(target),
                false,
                Optional.of(route.build()),
                Optional.empty(),
                false,
                Optional.empty(),
                false,
                0);
    }
}

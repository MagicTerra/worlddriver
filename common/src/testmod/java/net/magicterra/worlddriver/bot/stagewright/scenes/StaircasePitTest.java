package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.methods.shared.Responses.SELF;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts;
import net.magicterra.worlddriver.api.methods.bot.MoveContracts;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts.Risk;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts.Baseline;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseTerrain;
import net.magicterra.worlddriver.bot.stagewright.kit.Routes;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A ravine whose west side steps down in ledges a block wide, each beside a shaft fifteen or more deep, copied out of a
 * long run's save where the client's bot died in it twice.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class StaircasePitTest {

    /** The minimum corner of the copied box in the save. */
    private static final BlockPos CORNER = new BlockPos(-114, 16, -111);

    /** Where the bot set off, on the ravine's south rim, in the save. */
    private static final BlockPos START = new BlockPos(-97, 46, -108);

    /** The ravine's bottom, where the bot was going, in the save. */
    private static final BlockPos BOTTOM = new BlockPos(-105, 19, -101);

    private static final int MARGIN = 2;

    /**
     * Past the ledges where the searches run out, which the walk reaches in a hundred and twenty ticks. The rest of the
     * way down is dug by hand, a block every ten seconds, and has no ledge to fall from.
     */
    private static final int TICKS = 600;

    /**
     * A search that runs out short of the bottom from the rim and the ledges, whatever the machine: the run's searches
     * stopped at 35000 nodes, and given time the ones here reach the bottom from most ledges at 28000 to 43000.
     */
    private static final int SEARCH_NODES = 20_000;

    /** The deepest drop a route plans, four blocks, with a jump's rise on top. */
    private static final double DEEPEST_PLANNED_FALL = 5.5;

    /** The minimum corner, in the save, of the box around the pit's floor and the slope up out of it. */
    private static final BlockPos PIT_FLOOR_CORNER = new BlockPos(-110, 10, -110);

    /** Where the bot stood, on a step in the pit, in the save, when it ran from a skeleton. */
    private static final BlockPos CORNERED = new BlockPos(-91, 33, -88);

    /** The cell it ran from, in the save. */
    private static final BlockPos SKELETON = new BlockPos(-90, 31, -89);

    /** How far it was asked to run. */
    private static final int RUN_DISTANCE = 24;

    /** Twice what the walk past the shafts takes; a route digging two blocks bare-handed stands still for 300. */
    private static final int GET_AWAY_TICKS = 500;

    /**
     * Going down to the bottom on 8 health, the search ran out on the ledges, and on the partial path's last node the
     * walk drove at the goal's centre instead of down the planned drop, off the ledge into a shaft.
     */
    @Test
    void clientGotoDownTheRavineKeepsToItsPlannedDrops(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = 32 + 2 * MARGIN, y = 51, z = 38 + 2 * MARGIN) Plot plot,
            TestReporter reporter) {
        BlockPos shift = CourseTerrain.placeSaved(game, plot, "staircase-pit", CORNER, MARGIN, 0, MARGIN);
        ClientRig rig =
                ClientRig.adopt(game, client, player, Level.OVERWORLD, START.offset(shift), 90f, Baseline.COMPILED);
        rig.settings().set(Map.of("pathfinder.maxNodes", SEARCH_NODES, "pathfinder.maxMs", 30_000));
        rig.onServer(p -> {
            p.setHealth(8f);
            return null;
        });
        rig.sync(20);
        GotoContracts.Params down = new GotoContracts.Params(
                SELF,
                Optional.of(Targets.near(BOTTOM.offset(shift), 4)),
                false,
                Optional.of(Routes.plain().risk(Risk.SAFE).build()),
                Optional.empty(),
                false,
                Optional.empty(),
                false,
                0);
        Calls.started("goto the ravine's bottom", rig.tasks().goTo(down));
        float[] deepest = {0f};
        ClientRig.End end =
                rig.awaitIdle(TICKS, t -> deepest[0] = Math.max(deepest[0], rig.onServer(p -> p.fallDistance)));
        float health = rig.onServer(p -> p.getHealth());
        reporter.publishEntry("pit.deepestFall", String.format("%.1f", deepest[0]));
        reporter.publishEntry("pit.health", String.valueOf(health));
        reporter.publishEntry("pit.end", rig.where());
        game.check(health > 0f, "the bot died on its way down the ravine, at " + rig.where() + ": " + end.status());
        game.check(
                deepest[0] <= DEEPEST_PLANNED_FALL,
                "the bot fell " + String.format("%.1f", deepest[0]) + " blocks, more than a planned drop, ending at "
                        + rig.where() + " on " + health + " health: " + end.status());
    }

    /**
     * Cornered on a step in the pit by a skeleton, bare-handed and on 7 health, the bot ran: it walked the stub a quick
     * search had handed it down to the pit's floor, though the full search had a way out, and was shot digging stone by
     * hand there. Walking past the pit's shafts gets far enough in a quarter of a minute; any route that digs stands
     * still for seven seconds a block.
     */
    @Test
    void clientRunAwayInThePitWalksInsteadOfDigging(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = 41 + 2 * MARGIN, y = 51, z = 51 + 2 * MARGIN) Plot plot,
            TestReporter reporter) {
        BlockPos shift = CourseTerrain.placeSaved(game, plot, "pit-runaway", PIT_FLOOR_CORNER, MARGIN, 0, MARGIN);
        BlockPos skeleton = SKELETON.offset(shift);
        BlockPos start = CORNERED.offset(shift);
        ClientRig rig = ClientRig.adopt(game, client, player, Level.OVERWORLD, start, 0f, Baseline.COMPILED);
        // A first slice too short to finish the search, so the walk takes the quick search's stub as the run's did.
        rig.settings().set("pathfinder.idleSliceMs", 10);
        rig.onServer(p -> {
            p.setHealth(7f);
            return null;
        });
        rig.sync(20);
        BlockState[] before = boxStates(rig, plot);
        MoveContracts.RunAwayParams away = new MoveContracts.RunAwayParams(
                SELF, Optional.of(Targets.pos(skeleton)), Optional.empty(), RUN_DISTANCE, false, 0);
        Calls.started("run from the skeleton", rig.tasks().runAway(away));
        ClientRig.End end = rig.awaitIdle(GET_AWAY_TICKS, null);
        BlockState[] after = boxStates(rig, plot);
        int dug = solidCount(before) - solidCount(after);
        String changed = changes(before, after, plot);
        boolean away24 = rig.onServer(p -> p.blockPosition().distSqr(skeleton) >= RUN_DISTANCE * RUN_DISTANCE);
        reporter.publishEntry("pit.runaway.ticks", String.valueOf(end.ticks()));
        reporter.publishEntry("pit.runaway.dug", String.valueOf(dug));
        reporter.publishEntry("pit.runaway.changed", changed);
        reporter.publishEntry("pit.runaway.end", rig.where());
        game.check(
                dug == 0,
                "the bot dug " + dug + " blocks running away, ending " + rig.where() + "; cells changed: " + changed);
        game.check(
                end.ended() && away24,
                "the bot was not " + RUN_DISTANCE + " blocks away in " + GET_AWAY_TICKS + " ticks, ending "
                        + rig.where() + ": " + end.status());
    }

    /** The copied box's block states, in {@link BlockPos#betweenClosed} order. */
    private static BlockState[] boxStates(ClientRig rig, Plot plot) {
        return rig.onServer(p -> {
            List<BlockState> states = new ArrayList<>();
            for (BlockPos cell : BlockPos.betweenClosed(boxLow(plot), boxHigh(plot))) {
                states.add(p.level().getBlockState(cell));
            }
            return states.toArray(BlockState[]::new);
        });
    }

    /** Solid cells among {@code states}; a dig turns one into air, or into water flowing in. */
    private static int solidCount(BlockState[] states) {
        int solid = 0;
        for (BlockState state : states) {
            if (!state.isAir() && state.getFluidState().isEmpty()) {
                solid++;
            }
        }
        return solid;
    }

    /** The cells whose state differs between two snapshots, at most a dozen, from the box's minimum corner. */
    private static String changes(BlockState[] before, BlockState[] after, Plot plot) {
        BlockPos low = boxLow(plot);
        List<String> changed = new ArrayList<>();
        int count = 0;
        int i = 0;
        for (BlockPos cell : BlockPos.betweenClosed(low, boxHigh(plot))) {
            if (before[i] != after[i]) {
                count++;
                if (changed.size() < 12) {
                    changed.add(cell.subtract(low).toShortString() + " " + blockName(before[i]) + ">"
                            + blockName(after[i]));
                }
            }
            i++;
        }
        return count + " " + changed;
    }

    private static String blockName(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    private static BlockPos boxLow(Plot plot) {
        return plot.at(MARGIN, 0, MARGIN);
    }

    private static BlockPos boxHigh(Plot plot) {
        return plot.at(MARGIN + 40, 50, MARGIN + 50);
    }
}

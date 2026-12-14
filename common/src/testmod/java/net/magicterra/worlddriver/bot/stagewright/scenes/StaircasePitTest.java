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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A ravine whose west side steps down in ledges a block wide, each beside a shaft fifteen or more deep, copied out of a
 * long run's save where the client's bot fell to its death going down to the bottom on 8 health. Its searches ran out
 * on the ledges, and on a partial path's last node the walk drove at the goal's centre instead of down the planned
 * drop, off the ledge into a shaft.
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

    @Test
    void clientGotoDownTheRavineKeepsToItsPlannedDrops(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = 32 + 2 * MARGIN, y = 51, z = 38 + 2 * MARGIN) Plot plot,
            TestReporter reporter) {
        BlockPos shift = CourseTerrain.placeSaved(plot, "staircase-pit", CORNER, MARGIN, 0, MARGIN);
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
}

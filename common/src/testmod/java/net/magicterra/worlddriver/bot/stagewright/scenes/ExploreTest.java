package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.BotTaskBlockingApi;
import net.magicterra.worlddriver.api.methods.bot.MoveContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

/** {@code mc.bot.explore} walks ring by ring round a centre chunk until its chunk budget is spent. */
@Scene("wd.scenes")
class ExploreTest {

    /**
     * On open flat ground the first ring and its centre, nine chunks, are all reached, and walked round rather than
     * across.
     */
    @Test
    void exploreVisitsTheFirstRingWithoutMissingAChunk(
            Game game, @Plot.Centered @Plot.Size(x = 80, y = 16, z = 80) Plot plot) {
        // The last-node hold is on as a player's walk has it; the scene baseline turns it off.
        Settings.pin(game).set("navigatorDebug", false).set("navigatorHoldLastNodeUntilStanding", true);
        plot.fill(-40, 0, -40, 39, 0, 39, Blocks.STONE);
        plot.fill(-40, 1, -40, 39, 6, 39, Blocks.AIR);
        BlockPos centre = plot.at(0, 1, 0);
        SceneBot bot = SceneBot.spawn(game, centre);
        String id = game.onServer(s -> Calls.started(
                        "explore",
                        game.api(BotTaskBlockingApi::of)
                                .explore(new MoveContracts.ExploreParams(
                                        bot.ref(), centre.getX(), centre.getZ(), 9, false, 0)))
                .actionId());
        double[] walked = {0};
        double[] last = game.onServer(
                s -> new double[] {bot.player().getX(), bot.player().getZ()});
        game.await().within(2400).as("the exploration ends").until(() -> {
            double x = bot.player().getX();
            double z = bot.player().getZ();
            walked[0] += Math.hypot(x - last[0], z - last[1]);
            last[0] = x;
            last[1] = z;
            return !bot.busy();
        });
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        assertTrue(
                ended instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof MoveContracts.Explored e
                        && e.visited() == 9,
                "the exploration did not reach all nine chunks: " + ended);
        // Walked round, the ring is eight one-chunk steps, 128 blocks, plus up to 11 from the spawn cell to the first
        // centre; row order is 190 blocks of centre-to-centre steps.
        assertTrue(walked[0] < 165, "the first ring took " + walked[0] + " blocks of walking");
    }
}

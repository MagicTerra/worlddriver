package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

/**
 * The tread of a stair cut into a Nether cliff beside a lava fall, as a bot on its way through the Nether died from it.
 * The tread is the only cell near the lava with a floor under it: a wall to its north, the shaft the lava falls down to
 * a sheet seven blocks below to its east, a drop of one to its west and of two to its south.
 */
@Scene("wd.scenes")
@Execution(ExecutionMode.SAME_THREAD)
class LavaFallStairTest {

    /** The dy of the lava sheet at the shaft's foot, the tread's top being dy 0. */
    private static final int SHEET = -7;

    /** The dy of the source the fall comes from, high enough that nothing the bot does reaches its enclosure. */
    private static final int SOURCE = 8;

    private static final int TICKS = 120;

    /**
     * A sprinting bot on the east side of the tread, the lava's flow front one cell north of the shaft beside it, steps
     * away from the lava by the drop to the west. The escape took the shaft instead: no side had a floor right under
     * it, so it took the first side open, and that was east.
     */
    @Test
    void serverStepsOffTheStairAwayFromTheLavaFall(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 32, z = 16) Plot plot, TestReporter reporter) {
        Settings.pin(game).set("lavaProximityEscape", true).set("lavaEscapeWaterRadius", 0);
        plot.fill(-6, SHEET - 1, -6, 0, -1, 6, Blocks.NETHERRACK); // the cliff below the tread's level
        plot.fill(-6, 0, -6, 0, SOURCE + 1, -1, Blocks.NETHERRACK); // and to the north of it
        plot.place(0, 0, 0, Blocks.NETHERRACK); // the tread
        plot.place(0, -1, 1, Blocks.AIR); // the drop of two to its south
        plot.fill(1, SHEET - 1, -6, 6, SHEET - 1, 6, Blocks.NETHERRACK);
        plot.fill(1, SHEET, -6, 6, SHEET, 6, Blocks.LAVA);
        plot.fill(1, SOURCE, -2, 2, SOURCE + 1, 0, Blocks.NETHERRACK);
        plot.place(1, SOURCE, -1, Blocks.LAVA);
        BlockState falling = Fluids.FLOWING_LAVA.getFlowing(8, true).createLegacyBlock();
        game.runOnServer(s -> {
            ServerLevel level = s.getLevel(plot.dimension());
            for (int dy = SHEET + 1; dy < SOURCE; dy++) {
                level.setBlockAndUpdate(plot.at(1, dy, -1), falling);
            }
        });
        BlockPos tread = plot.at(0, 0, 0);
        SceneBot bot = SceneBot.spawn(game, tread.above());
        double[] run = game.onServer(s -> {
            ServerPlayer fp = bot.player();
            fp.setPos(tread.getX() + 0.9, tread.getY() + 1, tread.getZ() + 0.3);
            fp.setSprinting(true);
            boolean inLava = false;
            double lowest = fp.getY();
            for (int t = 0; t < TICKS; t++) {
                bot.tick();
                inLava |= fp.isInLava();
                lowest = Math.min(lowest, fp.getY());
            }
            return new double[] {inLava ? 1 : 0, lowest - tread.getY(), fp.getX() - tread.getX()};
        });
        reporter.publishEntry("inLava/lowest/x", String.format(Locale.ROOT, "%.0f/%.2f/%.2f", run[0], run[1], run[2]));
        assertTrue(
                run[0] == 0 && run[1] > -1.5,
                "the bot went over the side into the shaft: in lava " + (run[0] > 0) + ", lowest dy " + run[1]);
        assertTrue(run[2] < 0, "the bot did not step off the tread away from the lava: x " + run[2]);
    }
}

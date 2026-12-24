package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;

/**
 * A dry descent that starts from a lip with a film of flowing water on it, as on the way down a cave under a spring: a
 * drop of two, then one of three round a corner. The body stands on the lip with water at its feet, which is not
 * floating over the landing below it.
 */
@Scene("wd.scenes")
class WetLipDescentTest {

    /**
     * The longer walk takes about 80; one that spends the first landing from the lip replans there and takes longer.
     */
    private static final int TICKS = 100;

    /** The two drops taken as one cost two health, so a body on two dies of it. */
    private static final float HEALTH = 2f;

    /** Below the level that heals, so the health read at the end is what the descent left. */
    private static final int FOOD = 17;

    /** From one cell back the body rounded the corner in the air and missed the first landing. */
    @Test
    void takesTheTwoDropsOneAtATimeFromBesideAWetLip(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 24, z = 16) Plot plot, TestReporter reporter) {
        assertDescends(game, plot, reporter, 1, 0.5);
    }

    /** Off the line of the way in, the first landing was also spent from the lip two blocks above it. */
    @Test
    void takesTheTwoDropsOneAtATimeAfterAWetWalkIn(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 24, z = 16) Plot plot, TestReporter reporter) {
        assertDescends(game, plot, reporter, 4, 0.7);
    }

    private static void assertDescends(Game game, Plot plot, TestReporter reporter, int startZ, double offsetX) {
        Settings.pin(game).set("allowBreak", false).set("allowPlace", false);
        plot.fill(-3, -8, -3, 6, 4, 6, Blocks.STONE);
        plot.fill(0, 0, 0, 0, 3, 4, Blocks.AIR); // the way in, along -z
        plot.fill(0, -2, -1, 0, 3, -1, Blocks.AIR); // the first landing
        plot.fill(1, -5, -1, 4, 3, -1, Blocks.AIR); // the second, and the way on
        plot.fill(1, -5, 0, 1, 3, 0, Blocks.AIR); // the inside of the corner, open to the second landing's level
        BlockPos start = plot.at(0, 0, startZ);
        SceneBot bot = SceneBot.spawn(game, start);
        float[] deepest = {0f};
        // One server task: no world tick falls inside it, so the water stays the film on the lip.
        String end = game.onServer(s -> {
            ServerPlayer fp = bot.player();
            ServerLevel level = s.getLevel(plot.dimension());
            BlockState film = Fluids.FLOWING_WATER.getFlowing(2, false).createLegacyBlock();
            for (int z = 0; z <= startZ; z++) {
                level.setBlockAndUpdate(plot.at(0, 0, z), film);
            }
            fp.setPos(start.getX() + offsetX, start.getY(), start.getZ() + 0.3);
            fp.setHealth(HEALTH);
            fp.getFoodData().setFoodLevel(FOOD);
            bot.goTo(Targets.block(plot.at(4, -5, -1)));
            int t = 0;
            for (; t < TICKS && bot.busy() && fp.isAlive(); t++) {
                bot.tick();
                deepest[0] = Math.max(deepest[0], fp.fallDistance);
            }
            for (int z = 0; z <= startZ; z++) {
                level.setBlockAndUpdate(plot.at(0, 0, z), Blocks.AIR.defaultBlockState());
            }
            return String.format(
                    Locale.ROOT,
                    "alive=%b health=%.1f at=%s ticks=%d busy=%b",
                    fp.isAlive(),
                    fp.getHealth(),
                    fp.blockPosition().subtract(plot.at(0, 0, 0)).toShortString(),
                    t,
                    bot.busy());
        });
        reporter.publishEntry("deepest fall", String.format(Locale.ROOT, "%.2f, %s", deepest[0], end));
        assertTrue(
                deepest[0] <= 3f && end.startsWith("alive=true health=2.0 at=") && end.endsWith("busy=false"),
                "the walk down fell " + deepest[0] + " in one go or never ended: " + end);
    }
}

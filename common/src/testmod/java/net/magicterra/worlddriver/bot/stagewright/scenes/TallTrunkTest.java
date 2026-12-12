package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;

/**
 * A trunk taller than the bot can reach from the ground is felled whole: the bot builds a pillar beside it, of the
 * blocks it carries or of the logs it has just cut, mines the logs above from the top, and takes the pillar back down.
 * Mined from the ground alone, a twelve-log trunk was cut to the bot's reach and the rest left standing.
 */
@Scene("wd.scenes")
class TallTrunkTest {

    private static final int TRUNK_HEIGHT = 12;

    /** The ground, low in the plot so the trunk and the air above it fit. */
    private static final int FLOOR = -9;

    /** The highest cell of the plot. */
    private static final int TOP = 9;

    /** Twelve logs, the pillar up and down, and the drops collected on the way. */
    private static final int FELL_TICKS = 2400;

    /** With a stack of dirt to build from, every log comes down and none of the dirt is left standing. */
    @Test
    void mineFellsATallTrunkFromAPillarOfCarriedBlocks(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        bot.give(Items.DIRT, 16);
        fellAndCheck(game, plot, bot, reporter);
    }

    /** With nothing else to stand on, the bot builds its pillar of the logs it has cut and keeps the rest. */
    @Test
    void mineFellsATallTrunkFromAPillarOfItsOwnLogs(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        fellAndCheck(game, plot, bot, reporter);
    }

    /**
     * Under a crown of leaves three deep and capped over the trunk, as a grown tree has it: the column the pillar rises
     * in stays clear, and the leaves are left as they are.
     */
    @Test
    void mineFellsATallTrunkUnderItsCrown(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        int top = FLOOR + TRUNK_HEIGHT;
        plot.fill(-2, top - 2, -2, 2, top, 2, Blocks.OAK_LEAVES);
        plot.fill(-1, top + 1, -1, 1, top + 1, 1, Blocks.OAK_LEAVES);
        plot.fill(0, top - 2, 0, 0, top, 0, Blocks.OAK_LOG);
        bot.give(Items.DIRT, 16);
        fellAndCheck(game, plot, bot, reporter);
    }

    private static SceneBot trunkAndBot(Game game, Plot plot) {
        // The bot as it ships: the scene baseline turns off placing and the navigator's pillar-up goal, both of which a
        // pillar needs.
        Settings.compiledDefaults(game).set("navigatorDebug", false);
        plot.fill(-7, FLOOR, -7, 7, FLOOR, 7, Blocks.GRASS_BLOCK);
        plot.fill(-7, FLOOR + 1, -7, 7, TOP, 7, Blocks.AIR);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + TRUNK_HEIGHT, 0, Blocks.OAK_LOG);
        SceneBot bot = SceneBot.spawn(game, plot, 2, FLOOR + 1, 0);
        bot.give(Items.STONE_AXE, 1);
        return bot;
    }

    private static void fellAndCheck(Game game, Plot plot, SceneBot bot, TestReporter reporter) {
        String id = game.onServer(
                s -> bot.mine(List.of("minecraft:oak_log"), TRUNK_HEIGHT, 8).actionId());
        int[] ticks = {0};
        int[] highest = {Integer.MIN_VALUE};
        game.await().within(FELL_TICKS).as("the mine ends").until(() -> {
            ticks[0]++;
            highest[0] = Math.max(highest[0], bot.player().blockPosition().getY());
            return !bot.busy();
        });
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        List<BlockPos> logsLeft = new ArrayList<>();
        List<String> leftStanding = new ArrayList<>();
        game.onServer(s -> {
            for (int y = FLOOR + 1; y <= TOP; y++) {
                for (int x = -7; x <= 7; x++) {
                    for (int z = -7; z <= 7; z++) {
                        BlockPos cell = plot.at(x, y, z);
                        var state = bot.level().getBlockState(cell);
                        if (state.is(Blocks.OAK_LOG)) {
                            logsLeft.add(cell);
                        } else if (!state.isAir() && !state.is(Blocks.OAK_LEAVES)) {
                            leftStanding.add(cell.toShortString() + " " + state.getBlock());
                        }
                    }
                }
            }
            return null;
        });
        int feetY = game.onServer(s -> bot.player().blockPosition().getY());
        int logsCarried = game.onServer(s -> bot.count(Items.OAK_LOG));
        reporter.publishEntry("fell.ticks", String.valueOf(ticks[0]));
        reporter.publishEntry(
                "fell.highestFeet",
                String.valueOf(highest[0] - plot.at(0, FLOOR + 1, 0).getY()));
        reporter.publishEntry("fell.logsCarried", String.valueOf(logsCarried));
        assertTrue(ended instanceof Responses.Succeeded<?>, "the mine did not succeed: " + ended);
        assertTrue(logsLeft.isEmpty(), "logs left on the trunk: " + logsLeft + "; " + ended);
        assertTrue(leftStanding.isEmpty(), "blocks the bot built and left standing: " + leftStanding);
        assertTrue(
                feetY <= plot.at(0, FLOOR + 2, 0).getY(),
                "the bot ended up off the ground, feet at y " + feetY + "; " + ended);
    }
}

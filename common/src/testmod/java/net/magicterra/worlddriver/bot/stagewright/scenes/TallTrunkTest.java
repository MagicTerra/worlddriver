package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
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

    /**
     * What is left of a trunk whose lower logs were cut from a stand beside it: the lowest log hangs eight above the
     * floor, so the pillar up its column is four blocks, built of the logs the bot carries and nothing else.
     */
    @Test
    void mineClimbsFourBlocksOfItsOwnLogsToAHangingTrunk(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        bot.give(Items.OAK_LOG, 7);
        fellAndCheck(game, plot, bot, reporter, TRUNK_HEIGHT - 7);
    }

    /**
     * The same hanging trunk with two logs to build of, half the four the climb needs, and a log on the ground away
     * from it: the climb is given up, the bot walks off to the other log, and the two blocks it set are dug out again
     * from the ground before the mine ends rather than left standing in the column.
     */
    @Test
    void mineDigsOutTheBlocksOfAClimbItGaveUp(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        plot.place(4, FLOOR + 1, 4, Blocks.OAK_LOG);
        bot.give(Items.OAK_LOG, 2);
        game.onServer(
                s -> bot.mine(List.of("minecraft:oak_log"), TRUNK_HEIGHT - 7, 8).actionId());
        game.await().within(FELL_TICKS).as("the mine ends").until(() -> !bot.busy());
        List<String> built = new ArrayList<>();
        game.onServer(s -> {
            for (int y = FLOOR + 1; y <= FLOOR + 7; y++) {
                var state = bot.level().getBlockState(plot.at(0, y, 0));
                if (!state.isAir()) {
                    built.add(plot.at(0, y, 0).toShortString() + " " + state.getBlock());
                }
            }
            return null;
        });
        int feetY = game.onServer(s -> bot.player().blockPosition().getY());
        reporter.publishEntry(
                "givenUp.feetY", String.valueOf(feetY - plot.at(0, FLOOR, 0).getY()));
        assertTrue(built.isEmpty(), "blocks of the climb left standing in the column: " + built);
        assertTrue(feetY <= plot.at(0, FLOOR + 2, 0).getY(), "the bot ended up the column, feet at y " + feetY);
    }

    /**
     * Two hanging trunks six apart, out of reach of each other's pillar: the bot climbs the first, fells it, and walks
     * off its pillar to climb the second, so the first pillar is behind it when the logs are done and is dug out from
     * the ground.
     */
    @Test
    void mineDigsOutThePillarItWalkedAwayFrom(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        // Two logs only: a third would be above the mine's vertical band, which a log not joined to one already cut
        // does not stretch.
        plot.fill(-6, FLOOR + 8, 0, -6, FLOOR + 9, 0, Blocks.OAK_LOG);
        bot.give(Items.DIRT, 24);
        fellAndCheck(game, plot, bot, reporter, TRUNK_HEIGHT - 7 + 2);
    }

    /**
     * The hanging trunk with a column of leaves diagonal to its column from two up, and the bot standing a quarter
     * block off the column's centre toward it, as it was left by the walk in: jumping from there the head strikes the
     * leaves and the feet never clear the first block. The bot centres in the column before each jump and climbs.
     */
    @Test
    void mineCentresInTheColumnBeforeEachJump(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        // Up to the ceiling, so it has no top for a stand that would draw the mine off the column.
        BlockPos floor = plot.at(0, FLOOR + 1, 0);
        game.onServer(s -> {
            for (int y = FLOOR + 3; y <= TOP; y++) {
                bot.level()
                        .setBlockAndUpdate(
                                plot.at(1, y, 1),
                                Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
            }
            bot.player().teleportTo(floor.getX() + 0.78, floor.getY(), floor.getZ() + 0.78);
            return null;
        });
        bot.give(Items.DIRT, 24);
        fellAndCheck(game, plot, bot, reporter, TRUNK_HEIGHT - 7);
    }

    /**
     * The hanging trunk over the pit its stump left, one deeper than the ground round it, with the bot on the pit's
     * rim, carried by the corner of the ground beside the column: held sneaking while it centred, it never stepped down
     * into the column and gave the climb up without a block set. It steps down and climbs.
     */
    @Test
    void mineStepsDownIntoTheStumpPitBeforeClimbing(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        plot.place(0, FLOOR - 1, 0, Blocks.DIRT);
        BlockPos rim = plot.at(0, FLOOR + 1, 0);
        game.onServer(s -> {
            bot.player().teleportTo(rim.getX() + 0.79, rim.getY(), rim.getZ() + 0.3);
            return null;
        });
        bot.give(Items.DIRT, 24);
        fellAndCheck(game, plot, bot, reporter, TRUNK_HEIGHT - 7);
    }

    /**
     * The hanging trunk with one more log on the ground five blocks off: from the top of the first climb the log on the
     * ground was nearer than the trunk's top, the bot took the pillar down to walk to it, and the top, ten above the
     * floor, was more than one climb from the ground reaches. The bot finishes the column first.
     */
    @Test
    void mineFinishesTheColumnBeforeComingDownForAnotherLog(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        plot.place(-5, FLOOR + 1, 0, Blocks.OAK_LOG);
        bot.give(Items.DIRT, 24);
        fellAndCheck(game, plot, bot, reporter, TRUNK_HEIGHT - 7 + 1);
    }

    /**
     * A hanging trunk with a bare branch running five blocks out from it eight up, as an oak grows one. Walks allowed
     * to place bridged out along it and pillared beside the trunk, then fell through the bridge digging it out. The
     * felling places only up the trunk's column: the branch's far end may stay, but no block the bot set does, and the
     * bot comes down unhurt.
     */
    @Test
    void mineLeavesNoBlocksAndTakesNoFallFellingABranch(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        plot.fill(-5, FLOOR + 9, 0, -1, FLOOR + 9, 0, Blocks.OAK_LOG);
        bot.give(Items.DIRT, 24);
        String id = game.onServer(s ->
                bot.mine(List.of("minecraft:oak_log"), TRUNK_HEIGHT - 7 + 5, 8).actionId());
        game.await().within(FELL_TICKS).as("the mine ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        List<String> built = new ArrayList<>();
        int[] logsLeft = {0};
        game.onServer(s -> {
            for (BlockPos cell : BlockPos.betweenClosed(plot.at(-7, FLOOR + 1, -7), plot.at(7, TOP, 7))) {
                var state = bot.level().getBlockState(cell);
                if (state.is(Blocks.OAK_LOG)) {
                    logsLeft[0]++;
                } else if (!state.isAir()) {
                    built.add(cell.toShortString() + " " + state.getBlock());
                }
            }
            return null;
        });
        float health = game.onServer(s -> bot.player().getHealth());
        int feetY = game.onServer(s -> bot.player().blockPosition().getY());
        reporter.publishEntry("branch.logsLeft", String.valueOf(logsLeft[0]));
        reporter.publishEntry("branch.health", String.valueOf(health));
        reporter.publishEntry("branch.ended", String.valueOf(ended));
        assertTrue(built.isEmpty(), "blocks the bot built and left standing: " + built);
        assertTrue(health >= bot.player().getMaxHealth(), "the bot was hurt, health " + health);
        assertTrue(feetY <= plot.at(0, FLOOR + 2, 0).getY(), "the bot ended up off the ground, feet at y " + feetY);
    }

    /**
     * The hanging trunk, out of reach from the ground, under {@code place:'never'}: the bot builds no pillar up its
     * column, which the climb used to do whatever the order said, and every block it carries is still in the bag.
     */
    @Test
    void mineBuildsNoPillarWhenToldNotToPlace(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        bot.give(Items.DIRT, 24);
        game.onServer(s -> bot.mine(
                        List.of("minecraft:oak_log"), TRUNK_HEIGHT - 7, 8, RouteContracts.PlacePolicy.NEVER, List.of())
                .actionId());
        int[] fewestDirt = {24};
        int[] highest = {Integer.MIN_VALUE};
        game.await().within(FELL_TICKS).as("the mine ends").until(() -> {
            fewestDirt[0] = Math.min(fewestDirt[0], bot.player().getInventory().countItem(Items.DIRT));
            highest[0] = Math.max(highest[0], bot.player().blockPosition().getY());
            return !bot.busy();
        });
        int rise = highest[0] - plot.at(0, FLOOR + 1, 0).getY();
        reporter.publishEntry("noPlace.fewestDirt", String.valueOf(fewestDirt[0]));
        reporter.publishEntry("noPlace.highestFeet", String.valueOf(rise));
        assertTrue(fewestDirt[0] == 24, "the bot placed dirt under place:'never', down to " + fewestDirt[0]);
        assertTrue(rise <= 1, "the bot climbed under place:'never', feet " + rise + " above the floor");
    }

    /**
     * The hanging trunk with dirt and logs in the bag and {@code footing:['minecraft:oak_log']}: the pillar is built of
     * the logs alone. Left to choose, it builds of the dirt first, and it did so whatever the footing named.
     */
    @Test
    void mineBuildsItsPillarOnlyOfTheFootingNamed(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 20, z = 16) Plot plot, TestReporter reporter) {
        SceneBot bot = trunkAndBot(game, plot);
        plot.fill(0, FLOOR + 1, 0, 0, FLOOR + 7, 0, Blocks.AIR);
        bot.give(Items.OAK_LOG, 7);
        bot.give(Items.DIRT, 24);
        game.onServer(s -> bot.mine(
                        List.of("minecraft:oak_log"),
                        TRUNK_HEIGHT - 7,
                        8,
                        RouteContracts.PlacePolicy.ALLOW,
                        List.of("minecraft:oak_log"))
                .actionId());
        int[] fewestDirt = {24};
        int[] highest = {Integer.MIN_VALUE};
        game.await().within(FELL_TICKS).as("the mine ends").until(() -> {
            fewestDirt[0] = Math.min(fewestDirt[0], bot.player().getInventory().countItem(Items.DIRT));
            highest[0] = Math.max(highest[0], bot.player().blockPosition().getY());
            return !bot.busy();
        });
        int rise = highest[0] - plot.at(0, FLOOR + 1, 0).getY();
        reporter.publishEntry("footing.fewestDirt", String.valueOf(fewestDirt[0]));
        reporter.publishEntry("footing.highestFeet", String.valueOf(rise));
        assertTrue(rise >= 3, "the bot never climbed, feet at most " + rise + " above the floor");
        assertTrue(fewestDirt[0] == 24, "the pillar spent dirt the footing left out, down to " + fewestDirt[0]);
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
        fellAndCheck(game, plot, bot, reporter, TRUNK_HEIGHT);
    }

    private static void fellAndCheck(Game game, Plot plot, SceneBot bot, TestReporter reporter, int logs) {
        String id = game.onServer(
                s -> bot.mine(List.of("minecraft:oak_log"), logs, 8).actionId());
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

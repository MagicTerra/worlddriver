package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts.Baseline;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;

/**
 * A mine in bulk rock keeps its footing: it does not dig the block it stands on over a long drop or over lava, does not
 * follow the rock down past the band of where it began, does not walk after a drop that fell below that band, and does
 * not dig down below the band to reach a drop inside it. Each scene runs under the shipped settings, which a mine from
 * a caller runs under.
 */
@Scene("wd.scenes")
class MineFootingTest {

    private static final String NETHERRACK = "minecraft:netherrack";

    /** The top of the netherrack over the cave; the bot starts standing on it. */
    private static final int ROOF_TOP = 16;

    /** The cave's ceiling, seventeen below where the bot starts. */
    private static final int CAVE_TOP = 0;

    /** The cave's floor, the plot's lowest cell. */
    private static final int CAVE_FLOOR = -24;

    /** The shipped {@code mine.searchVerticalRadius}. */
    private static final int BAND = 8;

    /** The top block of a netherrack column the bot stands on; the column is three blocks deep. */
    private static final int COLUMN_TOP = 3;

    /** The lowest cell of the column scenes' plot. */
    private static final int COLUMN_FLOOR = -12;

    /** The lowest cell of the shaft scene's plot; the bot stands on the stone over it at height 0. */
    private static final int SHAFT_FLOOR = -8;

    /**
     * Sixty netherrack ordered on a roof of it sixteen thick over a cave, the nether case that killed a bot: the mine
     * took the block under its feet again and again, went fourteen down, and dropped thirty into the cave.
     */
    @Test
    void mineInNetherrackStaysAboveTheCaveUnderIt(
            Game game,
            @Plot.Centered @Plot.Size(x = 32, y = 48, z = 32) @Plot.In("minecraft:the_nether") Plot nether,
            TestReporter reporter) {
        Settings.pin(game, Baseline.COMPILED, false);
        nether.fill(-12, CAVE_FLOOR, -12, 12, ROOF_TOP, 12, Blocks.NETHERRACK);
        nether.fill(-8, CAVE_FLOOR + 1, -8, 8, CAVE_TOP, 8, Blocks.AIR);
        SceneBot bot = SceneBot.spawn(game, nether, 0, ROOF_TOP + 1, 0);
        bot.give(Items.IRON_PICKAXE, 1);
        int startY = nether.at(0, ROOF_TOP + 1, 0).getY();
        String id = game.onServer(s -> bot.mine(List.of(NETHERRACK), 60, 8).actionId());
        Watch watch = watchMine(game, bot, id, 6000);
        Responses.ActionSnapshot<Object> ended = watch.ended();
        boolean alive = game.onServer(s -> bot.player().isAlive());
        int dugBelowBand = game.onServer(s -> {
            int dug = 0;
            for (BlockPos cell :
                    BlockPos.betweenClosed(nether.at(-12, CAVE_TOP + 1, -12), nether.at(12, ROOF_TOP - BAND, 12))) {
                if (!bot.level().getBlockState(cell).is(Blocks.NETHERRACK)) {
                    dug++;
                }
            }
            return dug;
        });
        reporter.publishEntry("lowestFeet", String.valueOf(watch.lowestFeet() - startY));
        reporter.publishEntry("dugBelowBand", String.valueOf(dugBelowBand));
        reporter.publishEntry("ending", String.valueOf(ended));
        assertTrue(
                alive && dugBelowBand == 0 && watch.lowestFeet() >= startY - BAND,
                "the mine went " + (startY - watch.lowestFeet()) + " down, dug " + dugBelowBand
                        + " block(s) below its band, and the bot is " + (alive ? "alive" : "dead") + ": " + ended);
        assertTrue(ended instanceof Responses.Succeeded<Object>, "the mine did not take its sixty: " + ended);
    }

    /**
     * A netherrack column three deep with a ten-block hole under it: the bot digs down the column, and does not dig the
     * last block from on top of it.
     */
    @Test
    void mineDoesNotDigItsFootingOverAHole(
            Game game, @Plot.Centered @Plot.Size(x = 8, y = 24, z = 8) Plot plot, TestReporter reporter) {
        assertKeepsFooting(game, plot, reporter, false);
    }

    /** The same column with one cell of air and then lava under it: the fall is short, and ends in the lava. */
    @Test
    void mineDoesNotDigItsFootingOverLava(
            Game game, @Plot.Centered @Plot.Size(x = 8, y = 24, z = 8) Plot plot, TestReporter reporter) {
        assertKeepsFooting(game, plot, reporter, true);
    }

    /**
     * A netherrack plug one down a shaft seven deep, with a stair down to the shaft's foot, under a band of three: dug
     * from the surface, out of pickup reach, the plug drops to the foot, below the band, and the bot does not go after
     * it. Chased, the pickup jumped the shaft's mouth and fell in.
     */
    @Test
    void mineDoesNotFetchADropThatFellBelowItsBand(
            Game game, @Plot.Centered @Plot.Size(x = 24, y = 16, z = 8) Plot plot, TestReporter reporter) {
        Settings.pin(game, Baseline.COMPILED, false).set("mine.searchVerticalRadius", 3);
        plot.fill(-10, SHAFT_FLOOR, -3, 10, -1, 3, Blocks.STONE);
        plot.fill(1, SHAFT_FLOOR + 1, 0, 1, -1, 0, Blocks.AIR);
        for (int x = 2; x <= 7; x++) {
            plot.fill(x, SHAFT_FLOOR + x, 0, x, SHAFT_FLOOR + x + 2, 0, Blocks.AIR);
        }
        plot.place(1, -2, 0, Blocks.NETHERRACK);
        SceneBot bot = SceneBot.spawn(game, plot, 0, 0, 0);
        bot.give(Items.IRON_PICKAXE, 1);
        int startY = plot.at(0, 0, 0).getY();
        String id = game.onServer(s -> bot.mine(List.of(NETHERRACK), 1, 4).actionId());
        Watch watch = watchMine(game, bot, id, 1200);
        reporter.publishEntry("lowestFeet", String.valueOf(watch.lowestFeet() - startY));
        reporter.publishEntry("ending", String.valueOf(watch.ended()));
        assertTrue(
                watch.lowestFeet() >= startY - 3,
                "the bot went " + (startY - watch.lowestFeet()) + " down after the drop: " + watch.ended());
    }

    /**
     * A band of one, and a stick in a cell walled and roofed with bedrock three blocks from the mine's one block: the
     * stands that reach the stick are under it, and the way to them runs below the band, so the sweep leaves the stick.
     */
    @Test
    void mineDoesNotDigBelowItsBandToReachADrop(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 16, z = 8) Plot plot, TestReporter reporter) {
        Settings.pin(game, Baseline.COMPILED, false).set("mine.searchVerticalRadius", 1);
        plot.fill(-3, -6, -3, 7, -1, 3, Blocks.STONE);
        plot.fill(3, 0, -1, 5, 1, 1, Blocks.BEDROCK);
        plot.place(4, 0, 0, Blocks.AIR);
        plot.place(1, 0, 0, Blocks.NETHERRACK);
        SceneBot bot = SceneBot.spawn(game, plot, 0, 0, 0);
        bot.give(Items.IRON_PICKAXE, 1);
        BlockPos pocket = plot.at(4, 0, 0);
        game.onServer(s -> bot.level()
                .addFreshEntity(new ItemEntity(
                        bot.level(),
                        pocket.getX() + 0.5,
                        pocket.getY(),
                        pocket.getZ() + 0.5,
                        new ItemStack(Items.STICK),
                        0,
                        0,
                        0)));
        int startY = plot.at(0, 0, 0).getY();
        String id = game.onServer(s -> bot.mine(List.of(NETHERRACK), 1, 4).actionId());
        Watch watch = watchMine(game, bot, id, 1200);
        int dugBelowBand = game.onServer(s -> {
            int dug = 0;
            for (BlockPos cell : BlockPos.betweenClosed(plot.at(-3, -6, -3), plot.at(7, -2, 3))) {
                if (!bot.level().getBlockState(cell).is(Blocks.STONE)) {
                    dug++;
                }
            }
            return dug;
        });
        reporter.publishEntry("lowestFeet", String.valueOf(watch.lowestFeet() - startY));
        reporter.publishEntry("dugBelowBand", String.valueOf(dugBelowBand));
        reporter.publishEntry("ending", String.valueOf(watch.ended()));
        assertTrue(
                watch.lowestFeet() >= startY - 1 && dugBelowBand == 0,
                "the bot went " + (startY - watch.lowestFeet()) + " down and dug " + dugBelowBand
                        + " block(s) below its band of one after the stick: " + watch.ended());
    }

    private static void assertKeepsFooting(Game game, Plot plot, TestReporter reporter, boolean lava) {
        Settings.pin(game, Baseline.COMPILED, false);
        plot.fill(-2, COLUMN_FLOOR, -2, 2, COLUMN_TOP, 2, Blocks.STONE);
        plot.fill(0, COLUMN_FLOOR + 1, 0, 0, COLUMN_TOP - 3, 0, Blocks.AIR);
        if (lava) {
            plot.fill(0, COLUMN_FLOOR + 1, 0, 0, COLUMN_TOP - 5, 0, Blocks.STONE);
            plot.place(0, COLUMN_TOP - 4, 0, Blocks.LAVA);
        }
        plot.fill(0, COLUMN_TOP - 2, 0, 0, COLUMN_TOP, 0, Blocks.NETHERRACK);
        SceneBot bot = SceneBot.spawn(game, plot, 0, COLUMN_TOP + 1, 0);
        bot.give(Items.IRON_PICKAXE, 1);
        int lastBlockY = plot.at(0, COLUMN_TOP - 2, 0).getY();
        String id = game.onServer(s -> bot.mine(List.of(NETHERRACK), 3, 4).actionId());
        Watch watch = watchMine(game, bot, id, 1200);
        reporter.publishEntry("lowestFeet", String.valueOf(watch.lowestFeet() - lastBlockY));
        reporter.publishEntry("ticksInLava", String.valueOf(watch.ticksInLava()));
        reporter.publishEntry("ending", String.valueOf(watch.ended()));
        assertTrue(
                watch.lowestFeet() >= lastBlockY && watch.ticksInLava() == 0,
                "the bot's feet went " + (lastBlockY - watch.lowestFeet()) + " below the column's last block and spent "
                        + watch.ticksInLava() + " tick(s) in lava: " + watch.ended());
    }

    /** How a mine went: the lowest cell the bot's feet were in, its ticks in lava, and how the mine ended. */
    private record Watch(int lowestFeet, int ticksInLava, Responses.ActionSnapshot<Object> ended) {}

    /** Follow the bot's feet until mine {@code id} ends and then until the bot lands: a fall goes on past the end. */
    private static Watch watchMine(Game game, SceneBot bot, String id, int within) {
        AtomicInteger lowest = new AtomicInteger(Integer.MAX_VALUE);
        AtomicInteger burnt = new AtomicInteger();
        Runnable look = () -> {
            lowest.accumulateAndGet(bot.player().blockPosition().getY(), Math::min);
            if (bot.player().isInLava()) {
                burnt.incrementAndGet();
            }
        };
        game.await().within(within).as("the mine ends").until(() -> {
            look.run();
            return !bot.busy();
        });
        game.await().within(100).as("the bot lands").until(() -> {
            look.run();
            Player body = bot.player();
            return !body.isAlive() || body.onGround() || body.isInWater() || body.isInLava();
        });
        return new Watch(lowest.get(), burnt.get(), game.onServer(s -> bot.ending(id)));
    }
}

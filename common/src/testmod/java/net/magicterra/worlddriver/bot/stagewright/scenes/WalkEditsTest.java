package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

/**
 * What a walk breaks on its way: a tube of bedrock with one plug across it, so the only way through is through the
 * plug. A plug of stone is dug and listed in the walk's result; a chest is never dug, so that walk finds no way.
 */
@Scene("wd.scenes")
class WalkEditsTest {

    /** A walk that tunnels through two stone cells says so in its result. */
    @Test
    void walkListsTheBlocksItDug(Game game, @Plot.Centered Plot plot) {
        SceneBot bot = tube(game, plot, Blocks.STONE);
        String id = game.onServer(s -> bot.goTo(Targets.block(plot.at(5, 1, 0))).actionId());
        game.await().within(600).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        List<GotoContracts.BlockAt> dug =
                ended instanceof Responses.Succeeded<Object> done && done.result() instanceof GotoContracts.Trip trip
                        ? trip.dug()
                        : List.of();
        assertTrue(ended instanceof Responses.Succeeded<?>, "the walk did not get through the stone: " + ended);
        for (BlockPos cell : List.of(plot.at(0, 1, 0), plot.at(0, 2, 0))) {
            assertTrue(
                    dug.contains(new GotoContracts.BlockAt(Targets.pos(cell), "minecraft:stone")),
                    "the result does not list the stone dug at " + cell.toShortString() + ": " + dug);
        }
    }

    /** A chest across the only way is left whole: the walk fails rather than dig it. */
    @Test
    void walkNeverDigsAChest(Game game, @Plot.Centered Plot plot) {
        SceneBot bot = tube(game, plot, Blocks.CHEST);
        String id = game.onServer(s -> bot.goTo(Targets.block(plot.at(5, 1, 0))).actionId());
        game.await().within(600).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        boolean chest =
                game.onServer(s -> bot.level().getBlockState(plot.at(0, 1, 0)).is(Blocks.CHEST));
        assertTrue(chest, "the walk dug the chest: " + ended);
        assertFalse(ended instanceof Responses.Succeeded<?>, "the walk arrived past a chest it may not dig: " + ended);
    }

    /**
     * A target cell with stone at head height cannot be stood in: the walk ends in the standable cell nearest it and
     * succeeds, and says so, with the cell it ended in. A recorded run answered success with the bot where it started
     * and nothing to tell it from an arrival.
     */
    @Test
    void walkToACellNoBodyFitsSaysWhereItStopped(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game)
                .set("navigatorDebug", false)
                .set("allowBreak", false)
                .set("allowPlace", false)
                .set("navigatorHoldLastNodeUntilStanding", true);
        plot.fill(-7, 0, -3, 7, 0, 3, Blocks.STONE);
        plot.fill(-7, 1, -3, 7, 4, 3, Blocks.AIR);
        plot.place(4, 2, 0, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot, -4, 1, 0);
        BlockPos target = plot.at(4, 1, 0);
        String id = game.onServer(s -> bot.goTo(Targets.block(target)).actionId());
        game.await().within(400).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        BlockPos feet = game.onServer(s -> bot.player().blockPosition());
        assertTrue(
                ended instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof GotoContracts.Trip trip
                        && trip.snapped()
                        && Targets.cell(trip.at()).equals(feet)
                        && !feet.equals(target)
                        && feet.distManhattan(target) <= 2,
                "the walk did not say it stopped short of a cell no body fits, at " + feet.toShortString() + ": "
                        + ended);
    }

    /**
     * A creative bot with nothing in its bag climbs a ledge two blocks high by digging a stair into it, with breaking,
     * placing and the hold on the last node on as a live game has them. Counted as holding unbounded blocks, it planned
     * a pillar at the ledge's foot it had no block for, stood there re-searching the same path every tick, and was
     * bounced off by the stall hops until one landed it somewhere else.
     */
    @Test
    void emptyHandedCreativeClimbsWithoutAPillar(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game)
                .set("navigatorDebug", false)
                .set("allowBreak", true)
                .set("allowPlace", true)
                .set("navigatorHoldLastNodeUntilStanding", true);
        plot.fill(-7, 0, -3, 7, 0, 3, Blocks.STONE);
        plot.fill(-7, 1, -3, 7, 5, 3, Blocks.AIR);
        plot.fill(0, 1, -3, 7, 2, 3, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot, -4, 1, 0);
        game.onServer(s -> bot.player().setGameMode(GameType.CREATIVE));
        BlockPos target = plot.at(4, 3, 0);
        String id = game.onServer(s -> bot.goTo(Targets.block(target)).actionId());
        game.await().within(300).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        BlockPos feet = game.onServer(s -> bot.player().blockPosition());
        assertTrue(
                ended instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof GotoContracts.Trip trip
                        && trip.placed().isEmpty()
                        && feet.equals(target),
                "the walk did not climb the ledge without placing, at " + feet.toShortString() + ": " + ended);
    }

    /**
     * The way down from a ledge to the floor right under it is a drop off the ledge's end and a walk back beneath it.
     * Standing on the lip, the bot steers at the landing; steering at the way ahead turned it back along the top, off
     * its path, onto the same plan again, until the walk gave up.
     */
    @Test
    void dropOffALedgeThenTurnBackUnderIt(Game game, @Plot.Centered @Plot.Size(x = 16, y = 12, z = 16) Plot plot) {
        Settings.pin(game)
                .set("navigatorDebug", false)
                .set("allowBreak", false)
                .set("allowPlace", false)
                .set("navigatorHoldLastNodeUntilStanding", true);
        plot.fill(-5, -6, -6, 5, -6, 6, Blocks.STONE);
        plot.fill(-5, -5, -6, 5, 2, 6, Blocks.AIR);
        plot.fill(-5, -3, -6, 5, -3, 0, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot, 0, -2, -4);
        BlockPos target = plot.at(0, -5, -4);
        String id = game.onServer(s -> bot.goTo(Targets.block(target)).actionId());
        game.await().within(400).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        BlockPos feet = game.onServer(s -> bot.player().blockPosition());
        assertTrue(
                ended instanceof Responses.Succeeded<Object> && feet.equals(target),
                "the walk did not get under the ledge, at " + feet.toShortString() + ": " + ended);
    }

    /**
     * With the log at its feet felled, the bot takes the log one up from where it stands. The ground on the trunk's far
     * side is a block higher and so level with that log; sent there, the bot pushed under the log it was after and the
     * log was retired as unreachable.
     */
    @Test
    void mineTakesTheLogOneUpFromWhereItStands(Game game, @Plot.Centered @Plot.Size(x = 16, y = 12, z = 16) Plot plot) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-5, -6, -5, 5, -6, 5, Blocks.STONE);
        plot.fill(-5, -5, -5, 5, 2, 5, Blocks.AIR);
        plot.fill(-5, -5, -5, -1, -5, 5, Blocks.STONE);
        plot.fill(0, -5, 0, 0, -4, 0, Blocks.OAK_LOG);
        SceneBot bot = SceneBot.spawn(game, plot, 1, -5, 0);
        bot.give(Items.STONE_AXE, 1);
        int trunkX = plot.at(0, -5, 0).getX();
        String id =
                game.onServer(s -> bot.mine(List.of("minecraft:oak_log"), 2, 4).actionId());
        int[] furthestWest = {Integer.MAX_VALUE};
        game.await().within(300).as("the mine ends").until(() -> {
            furthestWest[0] =
                    Math.min(furthestWest[0], bot.player().blockPosition().getX());
            return !bot.busy();
        });
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        assertTrue(
                ended instanceof Responses.Succeeded<Object> && furthestWest[0] >= trunkX,
                "the bot went round the trunk, as far as x " + furthestWest[0] + " past the trunk at " + trunkX + ": "
                        + ended);
    }

    /**
     * A stand one step up at the end of a run, with a six-block drop past it: the bot lands on the stand and mines from
     * there. Taken as arrived the moment its jump entered the stand's cell, it let go of the walk in the air and its
     * run carried it over the far edge.
     */
    @Test
    void mineLandsOnAStandItJumpsUpTo(Game game, @Plot.Centered @Plot.Size(x = 16, y = 12, z = 16) Plot plot) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-5, -6, -5, 5, -6, 5, Blocks.STONE);
        plot.fill(-5, -5, -5, 5, 4, 5, Blocks.AIR);
        plot.fill(0, -5, -5, 0, -1, -1, Blocks.STONE);
        plot.fill(0, -5, 0, 1, 0, 0, Blocks.STONE);
        plot.place(1, 1, 0, Blocks.OAK_LOG);
        SceneBot bot = SceneBot.spawn(game, plot, 0, 0, -5);
        bot.give(Items.STONE_AXE, 1);
        int standY = plot.at(0, 1, 0).getY();
        String id =
                game.onServer(s -> bot.mine(List.of("minecraft:oak_log"), 1, 8).actionId());
        int[] lowest = {Integer.MAX_VALUE};
        game.await().within(300).as("the mine ends").until(() -> {
            lowest[0] = Math.min(lowest[0], bot.player().blockPosition().getY());
            return !bot.busy();
        });
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        assertTrue(
                ended instanceof Responses.Succeeded<Object> && lowest[0] >= standY - 1,
                "the bot fell to y " + lowest[0] + " from the stand at " + standY + ": " + ended);
    }

    /**
     * A target buried in stone, with a cave three blocks beside it: a walk that may dig digs down to the target. Taken
     * as unreachable, the target was moved to the cave, and a previewed shaft route was then searched toward the cave.
     */
    @Test
    void walkDigsDownToABuriedTargetBesideACave(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 12, z = 16) Plot plot) {
        Settings.pin(game).set("navigatorDebug", false).set("allowBreak", true);
        plot.fill(-5, -6, -5, 5, 0, 5, Blocks.STONE);
        plot.fill(-5, 1, -5, 5, 4, 5, Blocks.AIR);
        plot.fill(3, -4, 0, 3, -3, 0, Blocks.AIR);
        SceneBot bot = SceneBot.spawn(game, plot, 0, 1, 0);
        bot.give(Items.STONE_PICKAXE, 1);
        BlockPos target = plot.at(0, -4, 0);
        String id = game.onServer(s -> bot.goTo(Targets.block(target)).actionId());
        game.await().within(600).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        BlockPos at = game.onServer(s -> bot.player().blockPosition());
        assertTrue(
                ended instanceof Responses.Succeeded<Object> && at.equals(target),
                "the walk ended at " + at.toShortString() + ", not at the buried target " + target.toShortString()
                        + ": " + ended);
    }

    /**
     * Ore beside a stair that climbs eleven blocks: the mine takes what lies within its vertical band of where it began
     * and leaves the top one. Measured from the feet, the band climbed with each ore taken, and an ore run underground
     * walked the bot up to the surface.
     */
    @Test
    void mineKeepsToTheBandOfWhereItBegan(Game game, @Plot.Centered @Plot.Size(x = 48, y = 24, z = 16) Plot plot) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-2, 0, -2, 22, 0, 2, Blocks.STONE);
        plot.fill(-2, 1, -2, 22, 11, 2, Blocks.AIR);
        for (int x = 2; x <= 22; x++) {
            plot.fill(x, 1, -1, x, x / 2, 1, Blocks.STONE);
        }
        int[] oreX = {4, 8, 12, 16, 20};
        for (int x : oreX) {
            plot.place(x, x / 2 + 1, 2, Blocks.IRON_ORE);
        }
        SceneBot bot = SceneBot.spawn(game, plot, 0, 1, 0);
        bot.give(Items.STONE_PICKAXE, 1);
        BlockPos top = plot.at(20, 11, 2);
        game.onServer(
                s -> bot.mine(List.of("minecraft:iron_ore"), oreX.length, 32).actionId());
        game.await().within(2400).as("the mine ends").until(() -> !bot.busy());
        boolean topLeft = game.onServer(s -> bot.level().getBlockState(top).is(Blocks.IRON_ORE));
        boolean nineUpTaken =
                game.onServer(s -> !bot.level().getBlockState(plot.at(16, 9, 2)).is(Blocks.IRON_ORE));
        assertTrue(
                topLeft && nineUpTaken,
                "the ore eight up was " + (nineUpTaken ? "" : "not ") + "taken and the one ten up was "
                        + (topLeft ? "left" : "taken"));
    }

    /**
     * A log ten blocks above the bot is outside the mine's vertical band: the mine fails at once and says how far it
     * looked, rather than calling the log unreachable when it never saw it.
     */
    @Test
    void mineSaysHowFarItLookedWhenNothingIsInRange(
            Game game, @Plot.Centered @Plot.Size(x = 32, y = 24, z = 16) Plot plot) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-7, 0, -3, 7, 0, 3, Blocks.STONE);
        plot.fill(-7, 1, -3, 7, 11, 3, Blocks.AIR);
        plot.place(3, 11, 0, Blocks.OAK_LOG);
        SceneBot bot = SceneBot.spawn(game, plot, 0, 1, 0);
        String id =
                game.onServer(s -> bot.mine(List.of("minecraft:oak_log"), 1, 16).actionId());
        game.await().within(200).as("the mine ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        assertTrue(
                ended instanceof Responses.Failed<Object> f
                        && f.message().contains("nothing to mine in range")
                        && f.message()
                                .contains("16 blocks across of where the bot stands and 8 up or down of where"
                                        + " the mine began"),
                "the mine did not say the log was out of its range: " + ended);
    }

    /** A walk that digs dirt with a sword in hand digs bare-handed, as fast, and the sword keeps its edge. */
    @Test
    void walkDigsDirtWithoutWearingTheSword(Game game, @Plot.Centered Plot plot) {
        SceneBot bot = tube(game, plot, Blocks.DIRT);
        game.runOnServer(s -> {
            bot.level().setBlockAndUpdate(plot.at(0, 2, 0), Blocks.DIRT.defaultBlockState());
            bot.player().getInventory().clearContent();
            bot.player().getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
            bot.player().getInventory().selected = 0;
        });
        String id = game.onServer(s -> bot.goTo(Targets.block(plot.at(5, 1, 0))).actionId());
        game.await().within(600).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        int wear = game.onServer(s -> {
            ItemStack sword = bot.player().getInventory().getItem(0);
            return sword.is(Items.IRON_SWORD) ? sword.getDamageValue() : -1;
        });
        assertTrue(ended instanceof Responses.Succeeded<?>, "the walk did not get through the dirt: " + ended);
        assertTrue(wear == 0, "the sword was worn by " + wear + " digging dirt, or left its slot: " + ended);
    }

    /**
     * A one-wide, two-high tube of bedrock from x = -5 to 5 with {@code plug} across it at x = 0, its upper cell stone,
     * and a bot with a pickaxe and an axe at the west end, free to dig and not to place.
     */
    private static SceneBot tube(Game game, Plot plot, Block plug) {
        // The last-node hold is on as a player's walk has it; the scene baseline turns it off.
        Settings.pin(game)
                .set("navigatorDebug", false)
                .set("allowBreak", true)
                .set("allowPlace", false)
                .set("navigatorHoldLastNodeUntilStanding", true);
        plot.fill(-7, 0, -1, 7, 3, 1, Blocks.BEDROCK);
        plot.fill(-6, 1, 0, 6, 2, 0, Blocks.AIR);
        plot.place(0, 1, 0, plug);
        plot.place(0, 2, 0, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot, -5, 1, 0);
        bot.give(Items.IRON_PICKAXE, 1).give(Items.IRON_AXE, 1);
        return bot;
    }
}

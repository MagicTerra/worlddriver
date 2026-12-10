package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

/**
 * {@code mc.bot.useItem} with {@code item} takes the item into the hand in the same call as the click, from past the
 * hotbar too, and the reply names what the hand held. Taking it with {@code holdItem} first left a gap in which a
 * reflex could swap the hand, and the use then answered a bare {@code pass} with no word of what it clicked with.
 */
@Scene("wd.scenes")
class UseItemTest {

    private static final int BAG_SLOT = 20;

    @Test
    void useTakesTheNamedItemAndSaysWhatItHeld(Game game, @Plot.Centered Plot plot) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        Settings.pin(game);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.runOnServer(p -> {
            p.getInventory().setItem(0, new ItemStack(Items.DIRT, 4));
            p.getInventory().setItem(BAG_SLOT, new ItemStack(Items.OAK_PLANKS, 4));
            p.getInventory().selected = 0;
            p.containerMenu.broadcastChanges();
        });

        BlockPos plain = plot.at(1, 0, 0);
        String withHand = bot.useOn(plain, Direction.UP);
        assertTrue(
                withHand.endsWith(" minecraft:dirt"), "a use without item did not name the dirt in hand: " + withHand);
        assertEquals(Blocks.DIRT, block(game, plot, plain.above()), "the dirt in hand was not placed");

        BlockPos named = plot.at(-1, 0, 0);
        String withItem = bot.useOn(Optional.of("minecraft:oak_planks"), named, Direction.UP);
        assertTrue(
                withItem.endsWith(" minecraft:oak_planks"),
                "a use with item did not click with the planks: " + withItem);
        assertEquals(
                Blocks.OAK_PLANKS,
                block(game, plot, named.above()),
                "the planks taken from slot " + BAG_SLOT + " were not placed");

        String missing = bot.useOn(Optional.of("minecraft:white_bed"), plot.at(0, 0, 1), Direction.UP);
        assertTrue(
                missing.startsWith("refused invalid_world_target"),
                "a use with an item the bag lacks was not refused: " + missing);
    }

    /** A click that does nothing says what was missing: the bot's own body in the way, then an empty hand on air. */
    @Test
    void aUseThatDoesNothingSaysWhy(Game game, @Plot.Centered Plot plot) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        Settings.pin(game);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.runOnServer(p -> {
            p.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 4));
            p.getInventory().selected = 0;
            p.containerMenu.broadcastChanges();
        });

        String underFoot = bot.useOn(plot.at(0, 0, 0), Direction.UP);
        assertTrue(
                underFoot.contains("why: the bot's own body stands in"),
                "a block placed into the bot's own cell did not name the body: " + underFoot);
        assertEquals(Blocks.AIR, block(game, plot, plot.at(0, 1, 0)), "a block went into the bot's cell");

        // A block in hand would go straight into a clicked air cell, so the hand is empty here.
        bot.runOnServer(p -> {
            p.getInventory().selected = 1;
            p.containerMenu.broadcastChanges();
        });
        String intoAir = bot.useOn(plot.at(1, 2, 0), Direction.UP);
        assertTrue(intoAir.contains("why: nothing to click at"), "a click on air did not say so: " + intoAir);
    }

    /**
     * A bucket clicked on a block does what the mouse button does: the block passes on the click and the bucket's own
     * use scoops the source there, then pours against the face it is clicked on.
     */
    @Test
    void aBucketClickedOnABlockScoopsAndPours(Game game, @Plot.Centered Plot plot) {
        plot.fill(-2, -1, -2, 2, 0, 2, Blocks.STONE);
        BlockPos pool = plot.at(1, 0, 0);
        plot.fill(1, 0, 0, 1, 0, 0, Blocks.WATER);
        Settings.pin(game);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.runOnServer(p -> {
            p.getInventory().setItem(0, new ItemStack(Items.BUCKET));
            p.getInventory().selected = 0;
            p.containerMenu.broadcastChanges();
        });

        String scooped = bot.turnAndUseOn("minecraft:bucket", pool, Direction.UP);
        assertTrue(scooped.endsWith(" minecraft:water_bucket"), "the bucket did not fill from the pool: " + scooped);
        assertEquals(Blocks.AIR, block(game, plot, pool), "the source was not taken");

        BlockPos floor = plot.at(-1, 0, 0);
        String poured = bot.turnAndUseOn("minecraft:water_bucket", floor, Direction.UP);
        assertTrue(poured.endsWith(" minecraft:bucket"), "the bucket did not empty onto the floor: " + poured);
        assertEquals(Blocks.WATER, block(game, plot, floor.above()), "no water stands on the face clicked");
    }

    private static Block block(Game game, Plot plot, BlockPos at) {
        return game.onServer(s -> s.getLevel(plot.dimension()).getBlockState(at).getBlock());
    }
}

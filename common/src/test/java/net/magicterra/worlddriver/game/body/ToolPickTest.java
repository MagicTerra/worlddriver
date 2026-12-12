package net.magicterra.worlddriver.game.body;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.magicterra.worlddriver.VanillaBoot;
import net.magicterra.worlddriver.config.GameConfig;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The tool each picker and the planner's price settle on, ranked over a bag the way they rank it. */
class ToolPickTest {

    @BeforeAll
    static void boot() {
        VanillaBoot.boot();
    }

    /** The winner over a bare hand of every stack in {@code bag}, as the pickers scan. */
    private static Item pick(Block block, Item... bag) {
        BlockState state = block.defaultBlockState();
        ItemStack best = ItemStack.EMPTY;
        float bestSpeed = best.getDestroySpeed(state);
        boolean bestCorrect = best.isCorrectToolForDrops(state);
        for (Item item : List.of(bag)) {
            ItemStack stack = new ItemStack(item);
            float speed = stack.getDestroySpeed(state);
            boolean correct = stack.isCorrectToolForDrops(state);
            if (ToolPick.better(stack, speed, correct, best, bestSpeed, bestCorrect)) {
                best = stack;
                bestSpeed = speed;
                bestCorrect = correct;
            }
        }
        return best.getItem();
    }

    @Test
    void aToolWornToTheKeepIsPutAwayForTheNextBest() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        ItemStack worn = new ItemStack(Items.STONE_PICKAXE);
        worn.setDamageValue(worn.getMaxDamage() - 5);
        ItemStack iron = new ItemStack(Items.IRON_PICKAXE);
        int before = GameConfig.toolKeepDurability;
        try {
            GameConfig.toolKeepDurability = 5;
            assertTrue(
                    ToolPick.better(iron, iron.getDestroySpeed(stone), true, worn, worn.getDestroySpeed(stone), true));
            assertTrue(
                    ToolPick.better(ItemStack.EMPTY, 1f, false, worn, worn.getDestroySpeed(stone), true),
                    "the bare hand stands in for a kept tool");
            assertFalse(ToolPick.better(worn, worn.getDestroySpeed(stone), true, ItemStack.EMPTY, 1f, false));
            GameConfig.toolKeepDurability = 0;
            assertTrue(
                    ToolPick.better(worn, worn.getDestroySpeed(stone), true, iron, iron.getDestroySpeed(stone), true),
                    "with nothing kept the worn stone pickaxe is used up first");
        } finally {
            GameConfig.toolKeepDurability = before;
        }
    }

    @Test
    void stoneTakesTheStonePickaxeAndLeavesTheIronOne() {
        assertEquals(Items.STONE_PICKAXE, pick(Blocks.STONE, Items.IRON_PICKAXE, Items.STONE_PICKAXE));
        assertEquals(Items.STONE_PICKAXE, pick(Blocks.IRON_ORE, Items.DIAMOND_PICKAXE, Items.STONE_PICKAXE));
    }

    @Test
    void aBlockOnlyABetterPickaxeDropsTakesTheCheapestOfThose() {
        assertEquals(
                Items.IRON_PICKAXE,
                pick(Blocks.DIAMOND_ORE, Items.STONE_PICKAXE, Items.DIAMOND_PICKAXE, Items.IRON_PICKAXE));
    }

    @Test
    void aToolMadeForTheBlockBeatsOneThatIsNot() {
        assertEquals(Items.WOODEN_SHOVEL, pick(Blocks.DIRT, Items.IRON_PICKAXE, Items.WOODEN_SHOVEL));
        assertEquals(
                Items.AIR, pick(Blocks.DIRT, Items.IRON_SWORD), "a sword digs dirt no faster than a hand, and wears");
    }
}

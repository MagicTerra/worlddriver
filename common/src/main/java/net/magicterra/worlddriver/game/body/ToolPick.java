package net.magicterra.worlddriver.game.body;

import net.minecraft.world.item.ItemStack;

/**
 * Which of two stacks digs a block better, for the client's and the server player's tool pick alike: the one that drops
 * the block, then the faster one, then, between two that dig alike, the one that does not wear. Without the last term a
 * sword in hand dug dirt and stone as fast as a bare hand would and lost two points of durability a block.
 */
public final class ToolPick {
    private ToolPick() {}

    /**
     * Whether {@code candidate}, digging at {@code speed} and dropping the block when {@code correct}, beats
     * {@code best}, digging at {@code bestSpeed} and dropping it when {@code bestCorrect}. An empty stack is the bare
     * hand.
     */
    public static boolean better(
            ItemStack candidate, float speed, boolean correct, ItemStack best, float bestSpeed, boolean bestCorrect) {
        if (correct != bestCorrect) {
            return correct;
        }
        if (speed != bestSpeed) {
            return speed > bestSpeed;
        }
        return wears(best) && !wears(candidate);
    }

    private static boolean wears(ItemStack s) {
        return !s.isEmpty() && s.isDamageableItem();
    }
}

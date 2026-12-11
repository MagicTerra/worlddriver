package net.magicterra.worlddriver.game.body;

import net.minecraft.world.item.ItemStack;

/**
 * Which of two stacks digs a block better, for the client's and the server player's tool pick and the planner's price
 * alike: the one that drops the block; then one made for the block over one that is not; between two made for it, the
 * cheaper, as its full durability tells; then the faster; then, between two that dig alike, the one that does not wear.
 *
 * <p>Cheaper before faster spends a stone pickaxe on stone and keeps the iron one for the ore only iron drops: ranking
 * by speed alone wore an iron pickaxe out on an 88-block shaft of stone with four stone ones in the bag. Without the
 * last term a sword in hand dug dirt and stone as fast as a bare hand would and lost two points of durability a block.
 */
public final class ToolPick {
    /** The bare hand's speed on any block; a stack faster than this is made for the block. */
    private static final float BARE_HAND_SPEED = 1f;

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
        boolean madeFor = speed > BARE_HAND_SPEED;
        if (madeFor != bestSpeed > BARE_HAND_SPEED) {
            return madeFor;
        }
        if (madeFor && wears(candidate) && wears(best) && candidate.getMaxDamage() != best.getMaxDamage()) {
            return candidate.getMaxDamage() < best.getMaxDamage();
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

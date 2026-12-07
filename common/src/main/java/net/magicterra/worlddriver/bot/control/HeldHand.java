package net.magicterra.worlddriver.bot.control;

import net.magicterra.worlddriver.game.body.Equipment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;

/**
 * The navigator's hands while a caller's hand order holds the use key: a tool swap, a slot change and an item use do
 * nothing, since any of them ends the use the caller asked for. The walk already stands before the edges that dig or
 * place ({@link Navigator}); what still reaches for a block here is a guard keeping the body out of the void or out of
 * the water, and staying alive is worth the bite, so block placement is the body's own.
 */
final class HeldHand implements Equipment {

    private final Equipment body;

    HeldHand(Equipment body) {
        this.body = body;
    }

    @Override
    public LivingEntity entity() {
        return body.entity();
    }

    @Override
    public boolean holdPlaceable() {
        return body.holdPlaceable();
    }

    @Override
    public boolean holdPillarBlock() {
        return body.holdPillarBlock();
    }

    @Override
    public boolean holdThrowawayPlaceable() {
        return body.holdThrowawayPlaceable();
    }

    @Override
    public void selectTool(BlockPos cell) {
        // The hand keeps what the caller holds.
    }

    @Override
    public void setSelectedSlot(int slot) {
        // The hand keeps what the caller holds.
    }

    @Override
    public boolean holdItem(Item item) {
        return false;
    }

    @Override
    public void commandUseItem(boolean hold) {
        // The use key is the caller's order's.
    }

    @Override
    public InteractionResult useItemInHand() {
        return InteractionResult.PASS;
    }

    @Override
    public boolean startFallFlying() {
        return body.startFallFlying();
    }
}

package net.magicterra.worlddriver.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.magicterra.worlddriver.EffectEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The three ways a followed item entity is used up that its removal alone cannot tell apart: a player picking it up, it
 * merging into another, and damage destroying it.
 */
@Mixin(ItemEntity.class)
abstract class ItemEntityMixin {

    @WrapMethod(method = "playerTouch")
    @SuppressWarnings("PMD.UnusedPrivateMethod") // Mixin calls it in place of the method
    private void worlddriver$reportThePickup(Player player, Operation<Void> original) {
        ItemEntity self = (ItemEntity) (Object) this;
        int before = EffectEvents.beginTouch(self);
        original.call(player);
        if (before >= 0) {
            EffectEvents.endTouch(self, player, before);
        }
    }

    @WrapMethod(
            method = "merge(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V")
    @SuppressWarnings("PMD.UnusedPrivateMethod") // Mixin calls it in place of the method
    private static void worlddriver$reportTheMerge(
            ItemEntity into, ItemStack intoStack, ItemEntity from, ItemStack fromStack, Operation<Void> original) {
        boolean followed = EffectEvents.beginMerge(from);
        original.call(into, intoStack, from, fromStack);
        if (followed) {
            EffectEvents.endMerge(into, from);
        }
    }

    @Inject(method = "setItem", at = @At("HEAD"))
    @SuppressWarnings({"PMD.UnusedPrivateMethod", "PMD.UnusedFormalParameter"}) // Mixin calls it with its signature
    private void worlddriver$rememberTheStack(ItemStack stack, CallbackInfo ci) {
        EffectEvents.restacked((ItemEntity) (Object) this);
    }

    @WrapMethod(method = "hurt")
    @SuppressWarnings("PMD.UnusedPrivateMethod") // Mixin calls it in place of the method
    private boolean worlddriver$markTheDestruction(DamageSource source, float amount, Operation<Boolean> original) {
        ItemEntity self = (ItemEntity) (Object) this;
        if (!EffectEvents.followed(self)) {
            return original.call(source, amount);
        }
        EffectEvents.beginItemHurt(self);
        try {
            return original.call(source, amount);
        } finally {
            EffectEvents.endItemHurt();
        }
    }
}

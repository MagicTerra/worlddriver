package net.magicterra.worlddriver.mixin;

import net.magicterra.worlddriver.EffectEvents;
import net.magicterra.worlddriver.game.observe.BlockChanges;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Logs a server-side block change into {@link BlockChanges}, at the call where vanilla asks each mob's navigation
 * whether the change made its path stale, so a navigator can ask the same question of its route. Also hands each item
 * entity added to the level to {@link EffectEvents}, which follows the ones near a driven body.
 */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    @SuppressWarnings({"PMD.UnusedPrivateMethod", "PMD.UnusedFormalParameter"}) // Mixin calls it; target fixes params
    private void worlddriver$noteBlockChange(
            BlockPos pos, BlockState before, BlockState after, int flags, CallbackInfo ci) {
        BlockChanges.record((ServerLevel) (Object) this, pos, before, after);
    }

    @Inject(method = "addFreshEntity", at = @At("RETURN"))
    @SuppressWarnings("PMD.UnusedPrivateMethod") // Mixin calls it
    private void worlddriver$followAnItem(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && entity instanceof ItemEntity item) {
            EffectEvents.itemAdded(item);
        }
    }
}

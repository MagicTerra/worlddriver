package net.magicterra.worlddriver.mixin;

import net.magicterra.worlddriver.EffectEvents;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every removal, a discard, a kill, an unload or a portal, passes here; a followed item entity's is reported. */
@Mixin(Entity.class)
abstract class EntityMixin {

    @Inject(method = "setRemoved", at = @At("HEAD"))
    @SuppressWarnings({"PMD.UnusedPrivateMethod", "PMD.UnusedFormalParameter"}) // Mixin calls it; target fixes params
    private void worlddriver$reportARemoval(Entity.RemovalReason reason, CallbackInfo ci) {
        EffectEvents.removed((Entity) (Object) this, reason);
    }
}

package net.magicterra.worlddriver.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.magicterra.worlddriver.EffectEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * {@code entity.hurt} around vanilla's own damage method, so the outcome is the one the game decided; and the window in
 * which a death's item entities are dropped, so {@code entity.death} can name them. Player and ServerPlayer override
 * {@code hurt} but reach this one through super.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityEffectsMixin {

    @WrapMethod(method = "hurt")
    @SuppressWarnings("PMD.UnusedPrivateMethod") // Mixin calls it in place of the method
    private boolean worlddriver$reportTheHurt(DamageSource source, float amount, Operation<Boolean> original) {
        LivingEntity self = (LivingEntity) (Object) this;
        EffectEvents.HurtBefore before = EffectEvents.beforeHurt(self, source, amount);
        boolean landed = original.call(source, amount);
        if (before != null) {
            EffectEvents.afterHurt(self, source, amount, before, landed);
        }
        return landed;
    }

    @WrapMethod(method = "dropAllDeathLoot")
    @SuppressWarnings("PMD.UnusedPrivateMethod") // Mixin calls it in place of the method
    private void worlddriver$collectTheDrops(ServerLevel level, DamageSource source, Operation<Void> original) {
        EffectEvents.beginDeathDrops();
        try {
            original.call(level, source);
        } finally {
            EffectEvents.endDeathDrops((LivingEntity) (Object) this);
        }
    }
}

package net.magicterra.worlddriver.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.magicterra.worlddriver.EffectEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Brackets a player's break so the item entities it drops are named in its {@code block.break}. Both loaders post their
 * break event from inside this method, which is where the block is recorded.
 */
@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {

    @Shadow
    @Final
    protected ServerPlayer player;

    @WrapMethod(method = "destroyBlock")
    @SuppressWarnings("PMD.UnusedPrivateMethod") // Mixin calls it in place of the method
    private boolean worlddriver$collectTheDrops(BlockPos pos, Operation<Boolean> original) {
        EffectEvents.beginBreak();
        boolean broke = false;
        try {
            broke = original.call(pos);
            return broke;
        } finally {
            EffectEvents.endBreak(player, broke);
        }
    }
}

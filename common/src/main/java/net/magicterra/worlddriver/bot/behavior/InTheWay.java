package net.magicterra.worlddriver.bot.behavior;

import net.magicterra.worlddriver.game.body.Body;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The cover a dig has to clear first: a plant or other block with no collision that breaks at once or is replaceable,
 * lying where the crosshair meets it on the way from the eye to the cell to dig. Short grass in the feet cell holds the
 * crosshair off the block under it, and a client refuses a dig the crosshair is not on, so a person breaks it first.
 */
final class InTheWay {

    private InTheWay() {}

    /**
     * The block to dig this tick for {@code target}: the cover the crosshair is on, if there is one, else the target.
     */
    static BlockPos digFirst(Body a, BlockPos target) {
        BlockPos seen = a.lookingAtBlock();
        LivingEntity p = a.entity();
        if (seen == null || p == null || seen.equals(target) || !isCover(p.level(), seen)) {
            return target;
        }
        Vec3 eye = p.getEyePosition();
        return new AABB(seen).clip(eye, Vec3.atCenterOf(target)).isPresent() ? seen.immutable() : target;
    }

    /** No collision, no fluid, and gone at the first swing or replaceable: grass, flowers, a thin snow layer. */
    private static boolean isCover(Level level, BlockPos cell) {
        BlockState s = level.getBlockState(cell);
        if (s.isAir()
                || !s.getFluidState().isEmpty()
                || !s.getCollisionShape(level, cell).isEmpty()) {
            return false;
        }
        float hardness = s.getDestroySpeed(level, cell);
        return hardness == 0f || hardness > 0f && s.canBeReplaced();
    }
}

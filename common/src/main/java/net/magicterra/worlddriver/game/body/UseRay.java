package net.magicterra.worlddriver.game.body;

import net.magicterra.worlddriver.game.observe.RegistryIds;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PlaceOnWaterBlockItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Where a use in the air looked, read the instant before the click: the eye, the view, and for an item whose use casts
 * a ray from the eye (buckets, a glass bottle, a lily pad, a boat, a spawn egg) the same ray the item's own use casts,
 * {@code Item.getPlayerPOVHitResult}'s, so a click that did nothing can say what the ray met instead.
 */
public final class UseRay {
    private UseRay() {}

    /** The eye and view at the click, and the item's ray when it casts one. */
    public record Reading(
            Vec3 eye,
            float yaw,
            float pitch,
            boolean eyeInWater,
            @Nullable Cast cast) {}

    /**
     * The item's ray: which fluids stop it, how far it reaches, what it hit and the block there, and, for a ray only a
     * source stops, the first flowing fluid cell it passed before that. The states are the ones before the click, which
     * may take the very fluid the ray hit.
     */
    public record Cast(
            ClipContext.Fluid fluids,
            double reach,
            BlockHitResult hit,
            BlockState hitState,
            @Nullable BlockPos passedFlowing,
            @Nullable FluidState passedFluid) {}

    /** Reads {@code p}'s eye and, for {@code held}, its ray. */
    public static Reading read(Player p, ItemStack held) {
        ClipContext.Fluid fluids = fluidsFor(held);
        return new Reading(
                p.getEyePosition(),
                p.getYRot(),
                p.getXRot(),
                p.isEyeInFluid(FluidTags.WATER),
                fluids == null ? null : cast(p, fluids));
    }

    /** Which fluids stop {@code held}'s ray, as its use asks; null for an item whose use casts none. */
    public static @Nullable ClipContext.Fluid fluidsFor(ItemStack held) {
        if (held.getItem() instanceof BucketItem) {
            return held.is(Items.BUCKET) ? ClipContext.Fluid.SOURCE_ONLY : ClipContext.Fluid.NONE;
        }
        if (held.is(Items.GLASS_BOTTLE)
                || held.getItem() instanceof PlaceOnWaterBlockItem
                || held.getItem() instanceof SpawnEggItem) {
            return ClipContext.Fluid.SOURCE_ONLY;
        }
        return held.getItem() instanceof BoatItem ? ClipContext.Fluid.ANY : null;
    }

    /** Why a use of {@code held} that cast {@code r}'s ray did nothing. */
    public static String why(Player p, Level level, Reading r, ItemStack held) {
        Cast c = r.cast();
        String item = RegistryIds.itemId(held);
        if (c == null) {
            return UseFailure.inAir(p, held);
        }
        if (p.getCooldowns().isOnCooldown(held.getItem())) {
            return item + " is cooling down";
        }
        String passed = c.passedFlowing() == null
                ? ""
                : ", passing flowing " + RegistryIds.fluidId(c.passedFluid()) + " (amount "
                        + c.passedFluid().getAmount() + " of 8) at "
                        + c.passedFlowing().toShortString()
                        + ", which only a source stops";
        if (c.hit().getType() == HitResult.Type.MISS) {
            return item + "'s ray met no block within " + Math.round(c.reach() * 10) / 10.0 + " blocks of the eye"
                    + passed;
        }
        BlockPos at = c.hit().getBlockPos();
        BlockState state = c.hitState();
        String hit = "the ray hit " + RegistryIds.blockId(state) + " at " + at.toShortString() + passed;
        if (!level.mayInteract(p, at)) {
            return hit + ", where this player may not change blocks";
        }
        if (c.fluids() == ClipContext.Fluid.SOURCE_ONLY) {
            return hit + "; " + item + " takes only a fluid source";
        }
        if (held.getItem() instanceof BucketItem && c.fluids() == ClipContext.Fluid.NONE) {
            BlockPos into = state.getBlock() instanceof LiquidBlockContainer
                    ? at
                    : at.relative(c.hit().getDirection());
            BlockState there = level.getBlockState(into);
            if (level.dimensionType().ultraWarm() && held.is(Items.WATER_BUCKET)) {
                return hit + "; water boils away in this dimension";
            }
            if (!there.canBeReplaced() && !(there.getBlock() instanceof LiquidBlockContainer)) {
                return hit + "; the fluid would go in " + into.toShortString() + ", which holds "
                        + RegistryIds.blockId(there);
            }
        }
        return hit + "; " + item + " did nothing there";
    }

    private static Cast cast(Player p, ClipContext.Fluid fluids) {
        Vec3 eye = p.getEyePosition();
        double reach = p.blockInteractionRange();
        Vec3 end = eye.add(p.getViewVector(1f).scale(reach));
        BlockHitResult hit = p.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, fluids, p));
        BlockPos passed = null;
        FluidState passedFluid = null;
        if (fluids == ClipContext.Fluid.SOURCE_ONLY) {
            BlockHitResult any =
                    p.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, p));
            FluidState f = p.level().getFluidState(any.getBlockPos());
            boolean nearer = hit.getType() == HitResult.Type.MISS
                    || any.getLocation().distanceToSqr(eye) < hit.getLocation().distanceToSqr(eye);
            if (any.getType() != HitResult.Type.MISS && !f.isEmpty() && !f.isSource() && nearer) {
                passed = any.getBlockPos().immutable();
                passedFluid = f;
            }
        }
        return new Cast(fluids, reach, hit, p.level().getBlockState(hit.getBlockPos()), passed, passedFluid);
    }
}

package net.magicterra.worlddriver.application;

import java.util.Optional;
import net.magicterra.worlddriver.api.game.Positions;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts;
import net.magicterra.worlddriver.game.body.UseRay;
import net.magicterra.worlddriver.game.observe.RegistryIds;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;

/**
 * A use's {@link UseRay.Reading} as the reply's {@code eye} and {@code ray}, for the client's and a bot's use alike.
 */
public final class UseReadings {
    private UseReadings() {}

    /** Where the body looked from. */
    public static Optional<InteractContracts.Eye> eye(UseRay.Reading r) {
        return Optional.of(new InteractContracts.Eye(Positions.point(r.eye()), r.yaw(), r.pitch(), r.eyeInWater()));
    }

    /** The item's ray, absent for an item that casts none; the block and fluids as they were before the click. */
    public static Optional<InteractContracts.Ray> ray(UseRay.Reading r) {
        UseRay.Cast c = r.cast();
        if (c == null) {
            return Optional.empty();
        }
        Optional<InteractContracts.RayHit> hit = Optional.empty();
        if (c.hit().getType() != HitResult.Type.MISS) {
            BlockPos at = c.hit().getBlockPos();
            hit = Optional.of(new InteractContracts.RayHit(
                    Positions.position(at),
                    InteractContracts.Face.valueOf(c.hit().getDirection().name()),
                    RegistryIds.blockId(c.hitState()),
                    fluid(at, c.hitState().getFluidState())));
        }
        return Optional.of(new InteractContracts.Ray(
                fluids(c.fluids()),
                c.reach(),
                hit,
                c.passedFlowing() == null ? Optional.empty() : fluid(c.passedFlowing(), c.passedFluid())));
    }

    private static Optional<InteractContracts.RayFluid> fluid(BlockPos at, FluidState f) {
        return f.isEmpty()
                ? Optional.empty()
                : Optional.of(new InteractContracts.RayFluid(
                        Positions.position(at), RegistryIds.fluidId(f), f.isSource(), f.getAmount()));
    }

    private static String fluids(ClipContext.Fluid f) {
        return switch (f) {
            case NONE -> "none";
            case SOURCE_ONLY -> "sourceOnly";
            default -> "any";
        };
    }
}

package net.magicterra.worlddriver.application.client;

/**
 * When the player went into a fluid: once on entering, and not again until the player has left it, onto dry ground or
 * out of it for {@link #DRY_TICKS}. A swimmer at the surface bobs out of the fluid for a few ticks every half second,
 * and that is not leaving it; only evidence that the swim ended may arm the next entry.
 */
final class FluidEntry {

    /** Far longer than a bob at the surface keeps the player out of the fluid. */
    static final int DRY_TICKS = 20;

    private boolean inside;

    private int dryTicks;

    /** Once a tick: whether the player went into the fluid this tick. */
    boolean entered(boolean inFluid, boolean onGround) {
        if (inFluid) {
            dryTicks = 0;
            boolean entering = !inside;
            inside = true;
            return entering;
        }
        if (inside && (onGround || ++dryTicks >= DRY_TICKS)) {
            inside = false;
        }
        return false;
    }
}

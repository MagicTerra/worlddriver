package net.magicterra.worlddriver.bot.control.controller;

import net.minecraft.core.BlockPos;

/**
 * Whether a dig that holds the body in place is getting anywhere: it breaks its cell further than it has been broken.
 * Compared with the last tick alone, a dig the bob keeps resetting would gain on every lap and never finish, so a cell
 * starts over only {@value #RESTARTS} times; after that it has to pass its furthest.
 */
final class DigGain {

    /** How often a dig on one cell may lose its progress and still count from the start again. */
    static final int RESTARTS = 2;

    private BlockPos cell;

    private float furthest;

    private float last;

    private int restarts;

    /** The cell broke, or the dig is over: what lands in the same cell next is a new dig. */
    void clear() {
        cell = null;
    }

    /**
     * One tick of the dig on {@code driven}.
     *
     * @param progress how far the block being destroyed is broken, 0..1; negative when none is
     */
    boolean gains(BlockPos driven, float progress) {
        if (!driven.equals(cell)) {
            // The first reading can still be the block dug before.
            cell = driven;
            furthest = 0;
            last = 0;
            restarts = 0;
            return false;
        }
        if (progress < 0) {
            return false;
        }
        if (progress < last && restarts < RESTARTS) {
            restarts++;
            furthest = 0;
        }
        last = progress;
        if (progress <= furthest) {
            return false;
        }
        furthest = progress;
        return true;
    }
}

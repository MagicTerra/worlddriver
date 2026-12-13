package net.magicterra.worlddriver.application.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FluidEntryTest {

    @Test
    void bobbingAtTheSurfaceIsOneEntry() {
        FluidEntry water = new FluidEntry();
        assertTrue(water.entered(true, false));
        // Eight ticks a bob, out of the water for three of them, for ten seconds.
        for (int tick = 1; tick < 200; tick++) {
            boolean in = tick % 8 >= 3;
            assertFalse(water.entered(in, false), "tick " + tick);
        }
    }

    @Test
    void steppingOntoDryGroundEndsTheSwim() {
        FluidEntry water = new FluidEntry();
        assertTrue(water.entered(true, false));
        assertFalse(water.entered(false, true));
        assertTrue(water.entered(true, true));
    }

    @Test
    void aSecondOutOfTheFluidEndsTheSwim() {
        FluidEntry water = new FluidEntry();
        assertTrue(water.entered(true, false));
        for (int tick = 1; tick < FluidEntry.DRY_TICKS; tick++) {
            assertFalse(water.entered(false, false));
        }
        assertFalse(water.entered(true, false), "back in before a second out");
        for (int tick = 0; tick < FluidEntry.DRY_TICKS; tick++) {
            assertFalse(water.entered(false, false));
        }
        assertTrue(water.entered(true, false));
    }

    @Test
    void wadingStaysInTheFluid() {
        FluidEntry water = new FluidEntry();
        assertTrue(water.entered(true, true));
        assertFalse(water.entered(true, true));
        assertFalse(water.entered(true, false));
    }
}

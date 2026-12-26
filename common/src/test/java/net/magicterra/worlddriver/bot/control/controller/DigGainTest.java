package net.magicterra.worlddriver.bot.control.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class DigGainTest {

    /** Dirt dug by hand afloat: a fifth of a fifteenth a tick. */
    private static final float STEP = 1f / 75;

    private static final BlockPos CELL = new BlockPos(1, 2, 3);

    private final DigGain gain = new DigGain();

    /** Dig {@code cell} from nothing for {@code ticks}; how many of them gained. */
    private int dig(BlockPos cell, int ticks) {
        int gained = 0;
        for (int i = 1; i <= ticks; i++) {
            gained += gain.gains(cell, i * STEP) ? 1 : 0;
        }
        return gained;
    }

    @Test
    void everyTickOfASteadyDigGainsAfterTheFirst() {
        assertEquals(74, dig(CELL, 75));
    }

    @Test
    void whatTheLastBlockLeftIsNoGainOnANewCell() {
        dig(CELL, 60);
        assertFalse(gain.gains(CELL.above(), 60 * STEP));
        assertTrue(gain.gains(CELL.above(), STEP));
    }

    @Test
    void aBlockThatFallsIntoTheBrokenCellIsANewDig() {
        for (int i = 0; i < 10; i++) {
            assertEquals(73, dig(CELL, 74));
            gain.clear();
        }
    }

    @Test
    void aDigThatKeepsStartingOverStopsGaining() {
        int gained = 0;
        for (int i = 0; i < 20; i++) {
            gained += dig(CELL, 30);
        }
        assertEquals(29 + DigGain.RESTARTS * 30, gained);
        assertEquals(20, dig(CELL, 50), "past its furthest it gains again");
    }

    @Test
    void noDigInFlightIsNoGain() {
        assertFalse(gain.gains(CELL, -1));
        assertFalse(gain.gains(CELL, -1));
    }
}

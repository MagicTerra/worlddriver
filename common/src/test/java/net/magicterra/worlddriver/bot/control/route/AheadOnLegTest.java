package net.magicterra.worlddriver.bot.control.route;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/** Whether a node is still ahead on the leg to it, which its distance against the next node's cannot tell. */
class AheadOnLegTest {

    // A nether bridge at 23..30,223,-199932, moved to the origin: seven blocks east, one north, one down.
    private static final List<BlockPos> BRIDGE =
            List.of(new BlockPos(0, 64, 0), new BlockPos(7, 64, 0), new BlockPos(7, 64, -1), new BlockPos(8, 63, -1));

    @Test
    void theFarEndOfABridgeIsAheadFromItsNearEnd() {
        assertTrue(PathSmoothing.aheadOnLeg(BRIDGE, 1, 0.156, -0.065));
    }

    @Test
    void theFarEndIsNoLongerAheadBesideItOrPastIt() {
        assertFalse(PathSmoothing.aheadOnLeg(BRIDGE, 1, 6.9, 0.2), "a block short, as near as the jog is long");
        assertFalse(PathSmoothing.aheadOnLeg(BRIDGE, 1, 9.5, 0.5), "two blocks past it");
    }

    @Test
    void aCornerCutTowardALongNextLegIsLeftToTheDistances() {
        List<BlockPos> corner = List.of(new BlockPos(0, 64, 0), new BlockPos(7, 64, 0), new BlockPos(7, 64, 6));
        assertFalse(PathSmoothing.aheadOnLeg(corner, 1, 4.5, 3.5));
    }

    @Test
    void aSingleStepIsNoLeg() {
        assertFalse(PathSmoothing.aheadOnLeg(BRIDGE, 2, 7.5, 2.5));
    }

    @Test
    void theLastNodeHasNoNextToMistakeItFor() {
        assertFalse(PathSmoothing.aheadOnLeg(BRIDGE, 3, 0.5, 0.5));
    }

    @Test
    void aPillarsFootIsNotHeldAheadOfTheBodyBesideIt() {
        List<BlockPos> pillar = List.of(new BlockPos(0, 64, 0), new BlockPos(4, 64, 0), new BlockPos(4, 65, 0));
        assertFalse(PathSmoothing.aheadOnLeg(pillar, 1, 3.6, 0.5));
    }
}

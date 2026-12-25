package net.magicterra.worlddriver.bot.control.steer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.magicterra.worlddriver.bot.control.BodyForecast;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * {@link HazardClearance} beside lava. The first case is a deep descent's: the body fell into the pit at 1,20,-23 a
 * tick after the lava falling down the column at x 1, z -22 reached 1,21,-22, drifting south toward it in the air while
 * the walk pushed east for the step.
 */
class HazardClearanceTest {

    private static final double WALK_SPEED = 0.1;

    /** Cells by a single letter: {@code S} solid, {@code L} lava; air by default. */
    private static final class CharView implements WorldView {
        final Map<BlockPos, Character> cells = new HashMap<>();

        void set(int x, int y, int z, char c) {
            cells.put(new BlockPos(x, y, z), c);
        }

        @Override
        public boolean isSolid(BlockPos p) {
            return cells.getOrDefault(p, ' ') == 'S';
        }

        @Override
        public boolean isPassable(BlockPos p) {
            return cells.getOrDefault(p, ' ') != 'S';
        }

        @Override
        public boolean isHazard(BlockPos p) {
            return cells.getOrDefault(p, ' ') == 'L';
        }

        @Override
        public boolean isWater(BlockPos p) {
            return false;
        }

        @Override
        public boolean isClimbable(BlockPos p) {
            return false;
        }
    }

    private static BodyForecast.Motion motion(Vec3 at, Vec3 velocity, boolean onGround) {
        return new BodyForecast.Motion(at, velocity, onGround, 0.0, 0.0, false, WALK_SPEED, 0.6, 1.8);
    }

    private static CharView floorAt20(int fromZ, int toZ) {
        CharView w = new CharView();
        for (int x = -1; x <= 2; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                w.set(x, 20, z, 'S');
            }
        }
        return w;
    }

    @Test
    void aFallIntoThePitBesideTheLavaFallBrakesInsteadOfPushingOn() {
        CharView w = new CharView();
        for (int x = 0; x <= 3; x++) {
            for (int z = -25; z <= -23; z++) {
                w.set(x, 20, z, 'S');
            }
        }
        w.set(1, 20, -23, ' ');
        w.set(1, 19, -23, 'S');
        w.set(2, 21, -23, 'S');
        w.set(1, 21, -22, 'L');
        w.set(1, 22, -22, 'L');
        BodyForecast.Motion m = motion(new Vec3(1.700, 20.922, -22.520), new Vec3(0.0, -0.155, 0.082), false);
        HazardClearance.Push cleared = HazardClearance.clear(w, m, 0.99, 0.139);
        assertTrue(cleared.z() < 0, "still pushed toward the column: " + cleared);
        assertNull(BodyForecast.hazardBeforeStopping(w, m.pushing(cleared.x(), cleared.z()), 12, 0.05));
    }

    @Test
    void aWalkPastLavaBesideTheWayIsLeftAlone() {
        CharView w = floorAt20(-3, 4);
        w.set(0, 21, 1, 'L');
        w.set(0, 21, 2, 'L');
        BodyForecast.Motion m = motion(new Vec3(1.5, 21.0, 0.5), new Vec3(0.0, -0.078, 0.1), true);
        assertNull(HazardClearance.clear(w, m, 0.0, 1.0));
    }

    @Test
    void aWalkStraightAtLavaStopsShortOfIt() {
        CharView w = floorAt20(-3, 1);
        w.set(0, 21, 1, 'L');
        BodyForecast.Motion m = motion(new Vec3(0.5, 21.0, 0.5), new Vec3(0.0, -0.078, 0.1), true);
        HazardClearance.Push cleared = HazardClearance.clear(w, m, 0.0, 1.0);
        assertTrue(cleared.z() <= 0, "still pushed into the lava: " + cleared);
    }

    @Test
    void aWalkDriftingTowardALavaStripSlidesAlongIt() {
        CharView w = floorAt20(-3, 6);
        for (int z = -3; z <= 6; z++) {
            w.set(-1, 20, z, ' ');
            w.set(0, 21, z, 'L');
        }
        // Close enough that the push held a tick brings the box within the margin, slow enough that it coasts short.
        BodyForecast.Motion m = motion(new Vec3(1.37, 21.0, 0.5), new Vec3(-0.01, -0.078, 0.1), true);
        HazardClearance.Push cleared = HazardClearance.clear(w, m, -0.3, 0.95);
        assertArrayEquals(
                new double[] {0.0, 0.95},
                new double[] {cleared.x(), cleared.z()},
                1e-9,
                "the push keeps only its part along the strip");
    }

    @Test
    void aBodyWithinTheMarginKeepsThePushThatTakesItAway() {
        CharView w = floorAt20(-3, 4);
        w.set(-1, 21, 0, 'L');
        BodyForecast.Motion m = motion(new Vec3(0.33, 21.0, 0.5), new Vec3(0.01, -0.078, 0.0), true);
        assertNull(HazardClearance.clear(w, m, 1.0, 0.0));
        HazardClearance.Push slid = HazardClearance.clear(w, m, -0.6, 0.8);
        assertArrayEquals(new double[] {0.0, 0.8}, new double[] {slid.x(), slid.z()}, 1e-9);
    }

    @Test
    void aBrakeStopsASlowBodyInsteadOfTurningItRound() {
        BodyForecast.Motion m = motion(new Vec3(0.5, 21.0, 0.5), new Vec3(0.01, -0.078, 0.0), true);
        assertArrayEquals(new double[] {-0.01 / (WALK_SPEED * 0.98), 0.0}, m.brake(), 1e-9);
    }

    @Test
    void sprintingStopsWithinReachOfLavaOnly() {
        CharView w = new CharView();
        w.set(0, 21, 1, 'L');
        assertTrue(HazardClearance.near(w, 1.5, 1.5, new BlockPos(1, 21, 1)));
        assertFalse(HazardClearance.near(w, 2.5, 1.5, new BlockPos(2, 21, 1)));
    }
}

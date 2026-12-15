package net.magicterra.worlddriver.bot.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * {@link BodyForecast} against the corner a deep descent burned at: a floor at y 20 with a pit at 1,20,-23, steps at
 * 2,21,-23 and 2,21,-24, and a lava column at 1,21..23,-22 beside the step.
 */
class BodyForecastTest {

    private static final double SPRINT_SPEED = 0.13;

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

    private static CharView deepDescentCorner() {
        CharView w = new CharView();
        for (int x = -2; x <= 4; x++) {
            for (int z = -26; z <= -19; z++) {
                w.set(x, 20, z, 'S');
            }
        }
        w.set(1, 20, -23, ' ');
        w.set(1, 19, -23, 'S');
        // The lava falls on down the column: the cells under it are open.
        w.set(1, 20, -22, ' ');
        w.set(2, 21, -23, 'S');
        w.set(2, 21, -24, 'S');
        for (int y = 21; y <= 23; y++) {
            w.set(1, y, -22, 'L');
        }
        return w;
    }

    /** A body standing at {@code at} with {@code velocity}, its forward key held facing {@code yaw}. */
    private static BodyForecast.Motion forward(Vec3 at, Vec3 velocity, float yaw, boolean sprinting) {
        double radians = Math.toRadians(yaw);
        return new BodyForecast.Motion(
                at,
                velocity,
                true,
                -Math.sin(radians),
                Math.cos(radians),
                sprinting,
                sprinting ? SPRINT_SPEED : WALK_SPEED,
                0.6,
                1.8);
    }

    @Test
    void aSprintJumpFacingPastTheStepSlidesAlongItsFaceIntoTheLava() {
        BodyForecast.Motion m = forward(new Vec3(1.552, 21.0, -23.066), new Vec3(0.039, -0.078, 0.095), -35.5f, true);
        assertTrue(BodyForecast.jumpEntersHazard(deepDescentCorner(), m, -35.5f));
    }

    @Test
    void aJumpFacingTheStepLandsOnItsTop() {
        BodyForecast.Motion m = forward(new Vec3(1.029, 21.0, -23.319), new Vec3(0.06, -0.078, 0.02), -70f, false);
        assertFalse(BodyForecast.jumpEntersHazard(deepDescentCorner(), m, -70f));
    }

    @Test
    void aWallBetweenTheJumpAndTheLavaStopsTheFlight() {
        CharView w = new CharView();
        for (int z = -1; z <= 2; z++) {
            w.set(0, 20, z, 'S');
            w.set(-2, 20, z, 'S');
        }
        for (int y = 21; y <= 23; y++) {
            w.set(-1, y, 0, 'S');
            w.set(-2, y, 0, 'L');
        }
        BodyForecast.Motion m = forward(new Vec3(0.5, 21.0, 0.5), new Vec3(-0.2, -0.078, 0.0), 90f, true);
        assertFalse(BodyForecast.jumpEntersHazard(w, m, 90f));
    }

    @Test
    void aJumpOffALipComesDownInTheLavaPoolBeyondIt() {
        CharView w = new CharView();
        w.set(0, 20, 0, 'S');
        for (int z = 1; z <= 4; z++) {
            w.set(0, 19, z, 'L');
        }
        BodyForecast.Motion m = forward(new Vec3(0.5, 21.0, 0.7), new Vec3(0.0, -0.078, 0.2), 0f, true);
        assertTrue(BodyForecast.jumpEntersHazard(w, m, 0f));
    }

    /** A sprint holds about 0.15 a tick after the ground's friction, and covers 0.28 with the push added. */
    private static final Vec3 SPRINTING_SOUTH = new Vec3(0.0, -0.078, 0.153);

    private static CharView lavaAcrossTheWayAt(int z) {
        CharView w = new CharView();
        for (int c = -3; c <= z; c++) {
            w.set(0, 20, c, 'S');
        }
        w.set(0, 21, z, 'L');
        return w;
    }

    @Test
    void aSprintTowardLavaTwoCellsAwayCanStillStopShortOfIt() {
        BodyForecast.Motion m = forward(new Vec3(0.5, 21.0, 0.5), SPRINTING_SOUTH, 0f, true);
        assertNull(BodyForecast.hazardBeforeStopping(lavaAcrossTheWayAt(3), m, 12, 0.05));
    }

    @Test
    void aSprintTowardLavaAQuarterBlockAheadCannot() {
        BodyForecast.Motion m = forward(new Vec3(0.5, 21.0, 2.45), SPRINTING_SOUTH, 0f, true);
        assertEquals(new BlockPos(0, 21, 3), BodyForecast.hazardBeforeStopping(lavaAcrossTheWayAt(3), m, 12, 0.05));
    }

    @Test
    void aFallIntoThePitBesideTheLavaFallStopsShortOnlyIfItBrakesNow() {
        // The pit's reading a tick after the lava arrived: in the air, drifting south at 0.08 a tick toward the column,
        // while the walk pushed east for the step.
        BodyForecast.Motion m = forward(new Vec3(1.700, 20.922, -22.520), new Vec3(0.0, -0.155, 0.082), -82f, false);
        m = new BodyForecast.Motion(
                m.at(), m.velocity(), false, m.pushX(), m.pushZ(), false, m.groundSpeed(), m.width(), m.height());
        assertEquals(new BlockPos(1, 21, -22), BodyForecast.hazardBeforeStopping(deepDescentCorner(), m, 12, 0.05));
        assertNull(BodyForecast.hazardBeforeStopping(deepDescentCorner(), m.pushing(0.0, -1.0), 12, 0.05));
    }

    /** A floor at y 20 across x -3..3, z -1..1, with fire on it at {@code fireX}, 21, 0 for each x given. */
    private static CharView fireOnTheFloorAt(int... fireX) {
        CharView w = new CharView();
        for (int x = -3; x <= 3; x++) {
            for (int z = -1; z <= 1; z++) {
                w.set(x, 20, z, 'S');
            }
        }
        for (int x : fireX) {
            w.set(x, 21, 0, 'L');
        }
        return w;
    }

    @Test
    void aBodyStandingInAFireIsNotHeldInItByTheFireItIsIn() {
        BodyForecast.Motion m = forward(new Vec3(0.5, 21.0, 0.5), new Vec3(0.0, -0.078, 0.0), 90f, false);
        assertNull(BodyForecast.hazardBeforeStopping(fireOnTheFloorAt(0), m, 12, 0.05));
    }

    @Test
    void aBodyStandingInAFireStillStopsShortOfTheNextFire() {
        BodyForecast.Motion m = forward(new Vec3(0.4, 21.0, 0.5), new Vec3(-0.1, -0.078, 0.0), 90f, false);
        assertEquals(new BlockPos(-1, 21, 0), BodyForecast.hazardBeforeStopping(fireOnTheFloorAt(0, -1), m, 12, 0.05));
    }
}

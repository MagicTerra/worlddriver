package net.magicterra.worlddriver.bot.behavior;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * The solved angles, flown the way {@code Projectile.shootFromRotation} and {@code AbstractArrow.tick} fly an arrow.
 */
class RangedShotTest {

    private static final Vec3 STILL = Vec3.ZERO;

    @Test
    void aStillTargetOnTheLevelIsHitAtEveryRange() {
        for (double range : new double[] {4, 10, 20, 35}) {
            Vec3 to = new Vec3(range, 0, 3);
            assertTrue(miss(to, STILL, STILL, RangedShot.BOW_SPEED) < 0.3, "missed at " + range);
        }
    }

    @Test
    void aTargetAboveOrBelowIsHit() {
        assertTrue(miss(new Vec3(12, 6, -5), STILL, STILL, RangedShot.BOW_SPEED) < 0.3);
        assertTrue(miss(new Vec3(-15, -8, 2), STILL, STILL, RangedShot.CROSSBOW_SPEED) < 0.3);
    }

    @Test
    void aWalkingTargetIsLed() {
        // A zombie's walk is about 0.23 blocks a tick; a sideways one is the hard case.
        Vec3 walk = new Vec3(0, 0, 0.23);
        assertTrue(miss(new Vec3(20, 0, 0), walk, STILL, RangedShot.BOW_SPEED) < 0.3);
    }

    @Test
    void theShootersOwnMovementIsTakenOut() {
        Vec3 backing = new Vec3(-0.1, 0, 0.05);
        assertTrue(miss(new Vec3(15, 1, 4), STILL, backing, RangedShot.BOW_SPEED) < 0.3);
    }

    @Test
    void aTargetBeyondEveryArcHasNoShot() {
        assertNull(RangedShot.solve(Vec3.ZERO, new Vec3(400, 0, 0), STILL, STILL, RangedShot.BOW_SPEED));
    }

    /** The closest the arrow comes to the moving target, flown for at most a hundred ticks. */
    private static double miss(Vec3 to, Vec3 toVelocity, Vec3 carried, double speed) {
        float[] aim = RangedShot.solve(Vec3.ZERO, to, toVelocity, carried, speed);
        assertNotNull(aim, "no shot at " + to);
        double yaw = Math.toRadians(aim[0]);
        double pitch = Math.toRadians(aim[1]);
        Vec3 v = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch))
                .scale(speed)
                .add(carried);
        Vec3 arrow = Vec3.ZERO;
        Vec3 target = to;
        double closest = Double.MAX_VALUE;
        for (int tick = 0; tick < 100; tick++) {
            // The gap between two ticks' positions, so a fast arrow does not step over the target unmeasured.
            for (int part = 0; part < 10; part++) {
                double f = part / 10.0;
                closest = Math.min(closest, arrow.add(v.scale(f)).distanceTo(target.add(toVelocity.scale(f))));
            }
            arrow = arrow.add(v);
            target = target.add(toVelocity);
            v = v.scale(RangedShot.DRAG).subtract(0, RangedShot.GRAVITY, 0);
        }
        return closest;
    }
}

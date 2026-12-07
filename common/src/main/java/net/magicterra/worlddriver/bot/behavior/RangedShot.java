package net.magicterra.worlddriver.bot.behavior;

import net.minecraft.world.phys.Vec3;

/**
 * Where to point a bow or crossbow so its arrow meets a moving target: the arrow's own flight (each tick it moves by
 * its velocity, then keeps 0.99 of it and falls 0.05, as {@code AbstractArrow.tick} does), the target's movement over
 * that flight, and the shooter's movement a bow adds to the arrow. Aiming straight at the target with a fixed rise
 * missed a walking zombie by the distance it walked and fell short beyond twenty blocks.
 */
final class RangedShot {

    /** Vanilla's arrow drag per tick in air. */
    static final double DRAG = 0.99;

    /** Vanilla's arrow gravity per tick. */
    static final double GRAVITY = 0.05;

    /** A bow's arrow speed at full draw. */
    static final double BOW_SPEED = 3.0;

    /** A crossbow's arrow speed. */
    static final double CROSSBOW_SPEED = 3.15;

    /**
     * Ticks of flight past which a shot is not tried: the arrow has slowed to a third and the target can step aside.
     */
    private static final int MAX_FLIGHT = 100;

    /** Rounds of re-aiming at where the target will be after the last round's flight time. */
    private static final int ROUNDS = 4;

    private static final double STEEPEST = 60.0;

    private static final int BISECTIONS = 16;

    private RangedShot() {}

    /**
     * The {yaw, pitch} in vanilla's degrees that sends an arrow from {@code from} at {@code speed} onto {@code to},
     * which moves {@code toVelocity} a tick; {@code carried} is the shooter's movement the arrow inherits. The flatter
     * of the two arcs, which is the shorter flight. Null when no arc of up to {@value #MAX_FLIGHT} ticks reaches it.
     */
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull") // a fixed pair; null is "no arc reaches"
    static float[] solve(Vec3 from, Vec3 to, Vec3 toVelocity, Vec3 carried, double speed) {
        double flight = 0.0;
        double elevation = 0.0;
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        for (int round = 0; round < ROUNDS; round++) {
            // Over n ticks a velocity carried by the arrow covers v * (1 - DRAG^n) / (1 - DRAG).
            double carriedSpan = (1.0 - Math.pow(DRAG, flight)) / (1.0 - DRAG);
            Vec3 aim = to.add(toVelocity.scale(flight)).subtract(carried.scale(carriedSpan));
            dx = aim.x - from.x;
            dz = aim.z - from.z;
            double[] arc = elevation(Math.sqrt(dx * dx + dz * dz), aim.y - from.y, speed);
            if (arc == null) {
                return null;
            }
            elevation = arc[0];
            flight = arc[1];
        }
        return new float[] {(float) Math.toDegrees(Math.atan2(-dx, dz)), (float) -elevation};
    }

    /**
     * The flattest elevation in degrees above level, and the ticks of flight, at which an arrow at {@code speed} is
     * {@code rise} above its start once it has gone {@code across} horizontally; null when none is.
     */
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull") // a fixed pair; null is "no arc reaches"
    private static double[] elevation(double across, double rise, double speed) {
        double low = -STEEPEST;
        if (heightAt(low, across, speed)[0] > rise) {
            return null; // even the steepest shot down passes over it
        }
        // Up to the arc of longest reach, the height at a given distance grows with the elevation.
        double high = Double.NaN;
        for (double deg = -STEEPEST + 1.0; deg <= 45.0; deg += 1.0) {
            if (heightAt(deg, across, speed)[0] >= rise) {
                high = deg;
                break;
            }
            low = deg;
        }
        if (Double.isNaN(high)) {
            return null;
        }
        for (int i = 0; i < BISECTIONS; i++) {
            double mid = (low + high) / 2.0;
            if (heightAt(mid, across, speed)[0] >= rise) {
                high = mid;
            } else {
                low = mid;
            }
        }
        double[] at = heightAt(high, across, speed);
        return new double[] {high, at[1]};
    }

    /**
     * {height, ticks} of an arrow launched at {@code degrees} above level once it has gone {@code across}; a height of
     * negative infinity when it never gets that far.
     */
    private static double[] heightAt(double degrees, double across, double speed) {
        double r = Math.toRadians(degrees);
        double vh = speed * Math.cos(r);
        double vy = speed * Math.sin(r);
        double h = 0.0;
        double y = 0.0;
        for (int tick = 0; tick < MAX_FLIGHT; tick++) {
            if (h + vh >= across) {
                double part = vh <= 0.0 ? 0.0 : (across - h) / vh;
                return new double[] {y + vy * part, tick + part};
            }
            h += vh;
            y += vy;
            vh *= DRAG;
            vy = vy * DRAG - GRAVITY;
        }
        return new double[] {Double.NEGATIVE_INFINITY, MAX_FLIGHT};
    }
}

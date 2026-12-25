package net.magicterra.worlddriver.bot.control.steer;

import net.magicterra.worlddriver.bot.control.BodyForecast;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * The walk's push kept to one the body can still stop from short of lava or fire. A fixed distance from the hazard
 * cannot do it: a deep descent's body fell into a pit beside a lava fall moving a twelfth of a block a tick, the push
 * in the air took a fiftieth off that a tick, and its box crossed into the column a thousandth of a block.
 *
 * <p>So each tick the push the walk wants is forecast with every later tick braking
 * ({@link BodyForecast#hazardBeforeStopping}). When the body could not stop in time, the push loses its part toward the
 * hazard the forecast met, and when that is not enough it brakes. A push that passes leaves the next tick able to
 * brake, so the body is never put where it cannot stop.
 */
final class HazardClearance {

    /** Ticks forecast: a sprinting body in the air sheds its speed in about this many once it pushes against it. */
    private static final int HORIZON = 12;

    /** How far short of a hazard's side the box is kept: what the forecast's model of the body can be off by. */
    private static final double MARGIN = 0.05;

    /** Within this of a hazard's side the walk does not sprint, so a turn beside one starts from walking speed. */
    private static final double SPRINT_REACH = 0.8;

    private HazardClearance() {}

    /** A world-space push, {@code x} and {@code z}. */
    record Push(double x, double z) {}

    /**
     * The world-space push to give instead of {@code pushX, pushZ} for a body moving as {@code m}, so that it can still
     * stop; null when that push already can, so the caller keeps its own command exactly.
     */
    @Nullable
    static Push clear(WorldView world, BodyForecast.Motion m, double pushX, double pushZ) {
        BlockPos met = BodyForecast.hazardBeforeStopping(world, m.pushing(pushX, pushZ), HORIZON, MARGIN);
        if (met == null) {
            return null;
        }
        double[] away = awayFrom(met, m.at().x, m.at().z);
        double into = pushX * away[0] + pushZ * away[1];
        double vx = m.velocity().x;
        double vz = m.velocity().z;
        // Already within the margin the forecast meets the hazard whatever the push, so what counts is getting away.
        if (vx * away[0] + vz * away[1] >= 0
                && BodyForecast.hazardBeforeStopping(world, m.still(), 1, MARGIN) != null) {
            return into >= 0 ? null : new Push(pushX - into * away[0], pushZ - into * away[1]);
        }
        if (into < 0) {
            double slideX = pushX - into * away[0];
            double slideZ = pushZ - into * away[1];
            if (BodyForecast.hazardBeforeStopping(world, m.pushing(slideX, slideZ), HORIZON, MARGIN) == null) {
                return new Push(slideX, slideZ);
            }
        }
        double[] brake = m.brake();
        return brake[0] == 0 && brake[1] == 0 ? new Push(away[0], away[1]) : new Push(brake[0], brake[1]);
    }

    /**
     * The unit {x, z} from the nearest point of {@code cell}'s column to a body at {@code x, z}; from the cell's centre
     * when the body stands over the column itself.
     */
    private static double[] awayFrom(BlockPos cell, double x, double z) {
        double ox = x - Math.max(cell.getX(), Math.min(x, cell.getX() + 1.0));
        double oz = z - Math.max(cell.getZ(), Math.min(z, cell.getZ() + 1.0));
        double d = Math.sqrt(ox * ox + oz * oz);
        if (d < 1.0e-6) {
            ox = x - (cell.getX() + 0.5);
            oz = z - (cell.getZ() + 0.5);
            d = Math.sqrt(ox * ox + oz * oz);
        }
        return d < 1.0e-6 ? new double[] {0.0, 0.0} : new double[] {ox / d, oz / d};
    }

    /** Whether lava or fire is within sprinting distance of a body at {@code x, z}, at the feet or the head. */
    static boolean near(WorldView world, double x, double z, BlockPos foot) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                BlockPos n = foot.offset(dx, 0, dz);
                if (!inHazard(world, n) && !inHazard(world, n.above())) {
                    continue;
                }
                double ox = x - Math.max(n.getX(), Math.min(x, n.getX() + 1.0));
                double oz = z - Math.max(n.getZ(), Math.min(z, n.getZ() + 1.0));
                if (ox * ox + oz * oz < SPRINT_REACH * SPRINT_REACH) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean inHazard(WorldView world, BlockPos c) {
        return world.isBurning(c) && !world.isSolid(c);
    }
}

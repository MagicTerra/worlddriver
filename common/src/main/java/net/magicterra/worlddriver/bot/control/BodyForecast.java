package net.magicterra.worlddriver.bot.control;

import java.util.HashSet;
import java.util.Set;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Where a player's box goes in the next ticks, moved as vanilla moves it: the push each tick, friction on the ground
 * and drag in the air, gravity, a jump's take-off with its sprint boost, and each axis stopped by the solid cells in
 * its way. Asked whether that box comes into lava or fire, because a body cannot be steered out of the speed it already
 * has: in the air the push adds a fiftieth of a block a tick, and a body that walks off a lip falls with what it had.
 */
public final class BodyForecast {

    /** The vertical speed a jump takes off with, in blocks a tick. */
    private static final double JUMP_SPEED = 0.42;

    /** The horizontal speed a sprinting jump adds along the facing. */
    private static final double SPRINT_BOOST = 0.2;

    /** The push a player's input gets in the air, walking and sprinting. */
    private static final double AIR_PUSH = 0.02;

    private static final double AIR_PUSH_SPRINTING = 0.026;

    /** What vanilla scales the movement input by before it moves the body. */
    private static final double INPUT_SCALE = 0.98;

    /** Friction on a common block: its 0.6 times the air's 0.91. */
    private static final double GROUND_FRICTION = 0.546;

    private static final double AIR_FRICTION = 0.91;

    private static final double GRAVITY = 0.08;

    private static final double VERTICAL_DRAG = 0.98;

    /** Long enough for a jump that misses its step to come down past the take-off. */
    private static final int JUMP_TICKS = 20;

    /** How far a box is shrunk on each side, so that a face it only touches does not count as inside. */
    private static final double INSET = 1.0e-3;

    /** Below this horizontal speed a body is taken as stopped, and braking has nothing to push against. */
    private static final double STOPPED = 1.0e-3;

    private BodyForecast() {}

    /**
     * A body as it moves now: where it stands and how fast, whether it is on the ground, the world-space push its input
     * gives it ({@code pushX, pushZ}, at most one long), whether it sprints, its ground speed, and its box.
     */
    public record Motion(
            Vec3 at,
            Vec3 velocity,
            boolean onGround,
            double pushX,
            double pushZ,
            boolean sprinting,
            double groundSpeed,
            double width,
            double height) {

        /** This motion with {@code x, z} as its push, cut to one long as vanilla cuts a longer input. */
        public Motion pushing(double x, double z) {
            double length = Math.sqrt(x * x + z * z);
            double scale = length > 1.0 ? 1.0 / length : 1.0;
            return new Motion(at, velocity, onGround, x * scale, z * scale, sprinting, groundSpeed, width, height);
        }

        /** This body where it is, at rest and pushed nowhere. */
        public Motion still() {
            return new Motion(at, Vec3.ZERO, onGround, 0.0, 0.0, sprinting, groundSpeed, width, height);
        }

        /** The world-space {x, z} push that brakes this motion; see {@link BodyForecast#braking}. */
        public double[] brake() {
            return braking(velocity.x, velocity.z, pushSpeed(onGround, sprinting, groundSpeed));
        }
    }

    /** The speed a push one long adds in a tick. */
    private static double pushSpeed(boolean ground, boolean sprinting, double groundSpeed) {
        return (ground ? groundSpeed : sprinting ? AIR_PUSH_SPRINTING : AIR_PUSH) * INPUT_SCALE;
    }

    /** The push against a motion, no harder than stops it: a full push on a slower body turns it round. */
    private static double[] braking(double vx, double vz, double push) {
        double speed = Math.sqrt(vx * vx + vz * vz);
        double scale = speed < STOPPED ? 0.0 : Math.min(1.0, speed / push) / speed;
        return new double[] {-vx * scale, -vz * scale};
    }

    /**
     * Whether a jump taken now, facing {@code yaw} degrees, puts the box into lava or fire before it lands. The push is
     * taken to be held through the flight, as the walk holds it.
     */
    public static boolean jumpEntersHazard(WorldView w, Motion m, float yaw) {
        double sin = Mth.sin(yaw * Mth.DEG_TO_RAD);
        double cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
        Vec3 v = new Vec3(
                m.velocity().x + (m.sprinting() ? -sin * SPRINT_BOOST : 0.0),
                JUMP_SPEED,
                m.velocity().z + (m.sprinting() ? cos * SPRINT_BOOST : 0.0));
        Motion flight = new Motion(
                m.at(), v, true, m.pushX(), m.pushZ(), m.sprinting(), m.groundSpeed(), m.width(), m.height());
        return simulate(w, flight, JUMP_TICKS, true, 0.0) != null;
    }

    /**
     * The lava or fire cell the box comes within {@code margin} of when this tick holds the push and every later tick
     * of {@code ticks} pushes against the motion; null when the body stops short of every one. A push this answers null
     * for is safe to give: whatever the next tick finds, it can still brake in time. A cell the box is in already is
     * not met: the body cannot stop short of it, and braking for it would only hold the body where it burns.
     */
    @Nullable
    public static BlockPos hazardBeforeStopping(WorldView w, Motion m, int ticks, double margin) {
        return simulate(w, m, ticks, false, margin);
    }

    @Nullable
    private static BlockPos simulate(WorldView w, Motion m, int ticks, boolean holdPush, double margin) {
        double half = m.width() / 2 - INSET;
        double x = m.at().x;
        double y = m.at().y;
        double z = m.at().z;
        double vx = m.velocity().x;
        double vy = m.velocity().y;
        double vz = m.velocity().z;
        boolean ground = m.onGround();
        Set<BlockPos> inAlready = new HashSet<>();
        BlockPos in = firstCell(w, x - half, y, z - half, half, m.height(), true, inAlready);
        while (in != null) {
            inAlready.add(in);
            in = firstCell(w, x - half, y, z - half, half, m.height(), true, inAlready);
        }
        for (int tick = 0; tick < ticks; tick++) {
            double push = pushSpeed(ground, m.sprinting(), m.groundSpeed());
            double pushX = m.pushX();
            double pushZ = m.pushZ();
            if (tick > 0 && !holdPush) {
                double[] brake = braking(vx, vz, push);
                pushX = brake[0];
                pushZ = brake[1];
            }
            vx += pushX * push;
            vz += pushZ * push;
            // Friction is the block under the body at the start of the tick, as vanilla reads it.
            final double friction = ground ? GROUND_FRICTION : AIR_FRICTION;
            if (firstCell(w, x - half, y + vy, z - half, half, m.height(), false, Set.of()) != null) {
                ground = vy < 0;
                if (ground && holdPush && tick > 0) {
                    return null;
                }
                vy = 0;
            } else {
                y += vy;
                ground = false;
            }
            if (firstCell(w, x + vx - half, y, z - half, half, m.height(), false, Set.of()) != null) {
                vx = 0;
            } else {
                x += vx;
            }
            if (firstCell(w, x - half, y, z + vz - half, half, m.height(), false, Set.of()) != null) {
                vz = 0;
            } else {
                z += vz;
            }
            BlockPos met =
                    firstCell(w, x - half - margin, y, z - half - margin, half + margin, m.height(), true, inAlready);
            if (met != null) {
                return met;
            }
            vx *= friction;
            vz *= friction;
            vy = (vy - GRAVITY) * VERTICAL_DRAG;
        }
        return null;
    }

    /**
     * The first cell the box from these corners overlaps that is solid, or with {@code hazard} that is lava or fire a
     * body can be in and is not in {@code skip}; null when there is none.
     */
    @Nullable
    private static BlockPos firstCell(
            WorldView w,
            double minX,
            double minY,
            double minZ,
            double half,
            double height,
            boolean hazard,
            Set<BlockPos> skip) {
        for (int bx = Mth.floor(minX); bx <= Mth.floor(minX + 2 * half); bx++) {
            for (int by = Mth.floor(minY + INSET); by <= Mth.floor(minY + height - INSET); by++) {
                for (int bz = Mth.floor(minZ); bz <= Mth.floor(minZ + 2 * half); bz++) {
                    BlockPos c = new BlockPos(bx, by, bz);
                    if (hazard ? w.isBurning(c) && !w.isSolid(c) && !skip.contains(c) : w.isSolid(c)) {
                        return c;
                    }
                }
            }
        }
        return null;
    }
}

package net.magicterra.worlddriver.bot.behavior;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * A short walk of cells away from a point, for a run too urgent to plan: a flood over the cells a body can step, jump
 * or drop to, never onto one nearer the threat than where it began, ending at the cell farthest from it.
 *
 * <p>{@link StepAway} tests straight headings, which cannot find a one-wide tunnel that turns one cell along: the ray
 * that clears the first cell rounds into the wall on the second. In such a tunnel every heading failed but the one back
 * at the threat, and the run swung between the two.
 */
public final class RetreatRoute {

    /** Cells the flood visits at most; a radius-eight disc is about two hundred columns. */
    private static final int MAX_CELLS = 400;

    /** How far, in blocks along either horizontal axis, the flood reaches from the start. */
    private static final int RADIUS = 8;

    /** The deepest drop a step may take; deeper ones cost health the run is meant to save. */
    private static final int MAX_DROP = 3;

    /** How much nearer the threat than the start a cell may be: a body's width, so a cell beside it still counts. */
    private static final double GIVE = 0.5;

    /** Cells past the next that {@link #aim} may steer straight at. */
    private static final int LOOKAHEAD = 4;

    /** Half a player's width: the line {@link #aim} checks is this wide on either side. */
    private static final double HALF_WIDTH = 0.3;

    /** Spacing of the points {@link #aim} checks along that line. */
    private static final double SAMPLE_STEP = 0.25;

    private RetreatRoute() {}

    /**
     * The cells from {@code start} (excluded) to the reachable cell farthest from {@code threat}, or an empty list when
     * none is at least a block farther than the start.
     */
    public static List<BlockPos> from(WorldView w, BlockPos start, Vec3 threat, int survivableFall) {
        double startDistance = horizontal(start, threat);
        Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
        Deque<BlockPos> open = new ArrayDeque<>();
        cameFrom.put(start, start);
        open.add(start);
        BlockPos best = start;
        double bestDistance = startDistance;
        int drop = Math.min(MAX_DROP, Math.max(0, survivableFall));
        while (!open.isEmpty() && cameFrom.size() < MAX_CELLS) {
            BlockPos cell = open.poll();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = step(w, cell, side, drop);
                if (next == null
                        || cameFrom.containsKey(next)
                        || Math.abs(next.getX() - start.getX()) > RADIUS
                        || Math.abs(next.getZ() - start.getZ()) > RADIUS) {
                    continue;
                }
                double distance = horizontal(next, threat);
                if (distance < startDistance - GIVE) {
                    continue;
                }
                cameFrom.put(next, cell);
                open.add(next);
                if (distance > bestDistance) {
                    best = next;
                    bestDistance = distance;
                }
            }
        }
        if (bestDistance < startDistance + 1.0) {
            return List.of();
        }
        List<BlockPos> walk = new ArrayList<>();
        for (BlockPos at = best; !at.equals(start); at = cameFrom.get(at)) {
            walk.add(at);
        }
        return walk.reversed();
    }

    /**
     * Where a body standing at {@code feet} lands moving one cell toward {@code side}: level, a jump up with room over
     * its head, or a drop of at most {@code maxDrop} through open cells; null when none.
     */
    private static BlockPos step(WorldView w, BlockPos feet, Direction side, int maxDrop) {
        BlockPos level = feet.relative(side);
        if (w.canStandAt(level)) {
            return level;
        }
        BlockPos up = level.above();
        if (w.canStandAt(up) && w.isPassable(feet.above(2))) {
            return up;
        }
        if (!w.isPassable(level) || !w.isPassable(level.above())) {
            return null;
        }
        for (int down = 1; down <= maxDrop; down++) {
            BlockPos landing = level.below(down);
            if (w.canStandAt(landing)) {
                return landing;
            }
            if (!w.isPassable(landing) || w.isHazard(landing)) {
                return null;
            }
        }
        return null;
    }

    /**
     * The index of the cell to steer at from {@code body}: the farthest of the next few on the body's level that a
     * body-wide line reaches over standable cells, else {@code step}. The walk is a chain of side-by-side cells, so
     * steering at each in turn zigzags over open ground; a tunnel's corner still has the body walk to its middle.
     */
    public static int aim(WorldView w, Vec3 body, List<BlockPos> walk, int step) {
        int best = step;
        int floor = walk.get(step).getY();
        for (int k = step + 1; k < Math.min(walk.size(), step + LOOKAHEAD + 1); k++) {
            BlockPos cell = walk.get(k);
            if (cell.getY() != floor || !clearLine(w, body, cell)) {
                break;
            }
            best = k;
        }
        return best;
    }

    /** Whether the body's width, moved straight to the middle of {@code cell}, stays over standable cells. */
    private static boolean clearLine(WorldView w, Vec3 body, BlockPos cell) {
        double tx = cell.getX() + 0.5 - body.x;
        double tz = cell.getZ() + 0.5 - body.z;
        double length = Math.sqrt(tx * tx + tz * tz);
        if (length < 1.0e-6) {
            return true;
        }
        double sideX = -tz / length * HALF_WIDTH;
        double sideZ = tx / length * HALF_WIDTH;
        int samples = (int) Math.ceil(length / SAMPLE_STEP);
        for (int i = 1; i <= samples; i++) {
            double t = (double) i / samples;
            for (int side = -1; side <= 1; side++) {
                BlockPos at = BlockPos.containing(
                        body.x + tx * t + sideX * side, cell.getY(), body.z + tz * t + sideZ * side);
                if (!w.canStandAt(at)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double horizontal(BlockPos cell, Vec3 point) {
        double dx = cell.getX() + 0.5 - point.x;
        double dz = cell.getZ() + 0.5 - point.z;
        return Math.sqrt(dx * dx + dz * dz);
    }
}

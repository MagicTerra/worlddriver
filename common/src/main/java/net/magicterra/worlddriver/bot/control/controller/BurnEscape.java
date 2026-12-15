package net.magicterra.worlddriver.bot.control.controller;

import static net.magicterra.worlddriver.bot.control.NavigatorGeometry.angleDiff;

import java.util.EnumSet;
import java.util.Set;
import net.magicterra.worlddriver.bot.control.Navigator;
import net.magicterra.worlddriver.bot.control.TickCtx;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Steps out of a cell that burns the body (fire, soul fire, a lit campfire, lava) into the nearest cell beside it that
 * the body can stand in and that does not burn, before anything else the walk does: a recovery hop, a dig or a wait for
 * a search all leave the body where it burns, and a person who walks into a fire is out of it within half a second. The
 * planner never routes through such a cell, but the body can be standing in one already: fire lit under it, the cell a
 * walk started from, or where a hop came down. Once out, the plan is dropped, so the next one starts beside the fire
 * instead of leading back through it.
 */
public final class BurnEscape implements Controller {

    private static final Set<Channel> CHANNELS = EnumSet.of(Channel.MOVE, Channel.LOOK, Channel.JUMP);

    /** Long enough to cross a cell from a standstill; a run that has not got out by then picks its cell again. */
    private static final int MAX_TICKS = 20;

    /** Kept off the overlap test, as vanilla keeps it off the one that hurts: a hull touching a cell is not in it. */
    private static final double TOUCH = 1.0e-3;

    /** Whether the body is in a cell that burns it, this tick. */
    private boolean burning;

    /** The cell this run steps into. */
    private BlockPos exit;

    /** Whether this run has got the body out, and dropped the plan. */
    private boolean out;

    @Override
    public String name() {
        return "burnEscape";
    }

    @Override
    public Set<Channel> channels() {
        return CHANNELS;
    }

    @Override
    public int priority() {
        return 2;
    }

    /** A walk waiting for its search lets go of every key, and a body in a fire stays in it. */
    @Override
    public boolean runsWhileWaiting() {
        return true;
    }

    @Override
    public int maxTicks() {
        return MAX_TICKS;
    }

    @Override
    public void sense(Navigator nav, TickCtx cx, WorldView world) {
        LivingEntity p = cx.frame.player;
        burning = p.isAlive()
                && !p.fireImmune()
                && !p.hasEffect(MobEffects.FIRE_RESISTANCE)
                && touchesBurning(p.level(), p.getBoundingBox().deflate(TOUCH));
    }

    @Override
    public String whyNot(Navigator nav, TickCtx cx, WorldView world) {
        if (!burning) {
            return "not in a burning cell";
        }
        exit = exitFrom(cx.frame.player, cx.frame.foot, world);
        return exit == null ? "no cell beside it to stand in that does not burn" : null;
    }

    @Override
    public boolean canContinue(Navigator nav, TickCtx cx, WorldView world) {
        return exit != null && !out;
    }

    /**
     * Once out, drops the plan and holds still for that tick. Letting go instead would hand the tick to the phases
     * after the controllers, which walk the plan this tick has already checked and find none.
     */
    @Override
    public boolean tick(Navigator nav, TickCtx cx, Body a, WorldView world) {
        if (!burning) {
            nav.route.drop("stepped out of a burning cell");
            out = true;
            a.commandMove(0f, 0f);
            nav.keys.jump(a, false);
            return true;
        }
        LivingEntity p = cx.frame.player;
        float toward =
                (float) Math.toDegrees(Math.atan2(-(exit.getX() + 0.5 - p.getX()), exit.getZ() + 0.5 - p.getZ()));
        double d = Math.toRadians(angleDiff(p.getYRot(), toward));
        a.commandMove((float) -Math.sin(d), (float) Math.cos(d));
        p.setSprinting(false);
        boolean jump = exit.getY() > cx.frame.foot.getY() || p.horizontalCollision || p.isInLava();
        if (jump) {
            nav.jumpTag = "burnEscape";
        }
        nav.keys.jump(a, jump);
        return true;
    }

    @Override
    public void stop(String why) {
        exit = null;
        out = false;
    }

    /**
     * The cell beside {@code foot}, level with it or a step up or down, nearest the body, that it can stand in, that
     * does not burn and that no other living body stands in; null when there is none. A step up needs the headroom to
     * jump; a diagonal, both cells it cuts. A body in the cell pushes back: a blaze in a doorway is what held the walk
     * in the fire.
     */
    private static BlockPos exitFrom(LivingEntity p, BlockPos foot, WorldView world) {
        Level level = p.level();
        BlockPos best = null;
        double bestCost = Double.MAX_VALUE;
        for (int dy = -1; dy <= 1; dy++) {
            if (dy > 0 && !world.isPassable(foot.above(2))) {
                continue;
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos c = foot.offset(dx, dy, dz);
                    if (dx == 0 && dz == 0
                            || !world.canStandAt(c)
                            || burns(level.getBlockState(c))
                            || burns(level.getBlockState(c.above()))
                            || dx != 0
                                    && dz != 0
                                    && !(clear(world, foot.offset(dx, 0, 0)) && clear(world, foot.offset(0, 0, dz)))
                            || occupied(p, c)) {
                        continue;
                    }
                    double cost = Mth.length(c.getX() + 0.5 - p.getX(), c.getZ() + 0.5 - p.getZ()) + Math.abs(dy);
                    if (cost < bestCost) {
                        bestCost = cost;
                        best = c;
                    }
                }
            }
        }
        return best;
    }

    /** Whether a living body other than {@code p} stands where {@code p} would, at {@code feet}. */
    private static boolean occupied(LivingEntity p, BlockPos feet) {
        double half = p.getBbWidth() / 2;
        AABB hull = new AABB(
                feet.getX() + 0.5 - half,
                feet.getY(),
                feet.getZ() + 0.5 - half,
                feet.getX() + 0.5 + half,
                feet.getY() + p.getBbHeight(),
                feet.getZ() + 0.5 + half);
        return !p.level()
                .getEntities(p, hull, e -> e instanceof LivingEntity && e.isAlive())
                .isEmpty();
    }

    /** Room for the body to pass through {@code feet}'s column. */
    private static boolean clear(WorldView world, BlockPos feet) {
        return world.isPassable(feet) && world.isPassable(feet.above());
    }

    /** Whether any cell {@code box} overlaps burns. */
    private static boolean touchesBurning(Level level, AABB box) {
        for (BlockPos c : BlockPos.betweenClosed(
                Mth.floor(box.minX),
                Mth.floor(box.minY),
                Mth.floor(box.minZ),
                Mth.floor(box.maxX),
                Mth.floor(box.maxY),
                Mth.floor(box.maxZ))) {
            if (burns(level.getBlockState(c))) {
                return true;
            }
        }
        return false;
    }

    /** Fire, soul fire, a lit campfire or lava: what hurts a body for standing in it. */
    private static boolean burns(BlockState state) {
        return state.is(BlockTags.FIRE)
                || state.getFluidState().is(FluidTags.LAVA)
                || CampfireBlock.isLitCampfire(state);
    }
}

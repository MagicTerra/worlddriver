package net.magicterra.worlddriver.bot.behavior.reflex;

import static net.magicterra.worlddriver.config.Mod.LOG;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import net.magicterra.worlddriver.bot.control.NavigatorGeometry;
import net.magicterra.worlddriver.bot.world.SurvivalMath;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.config.BehaviorConfig;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.BotUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Lava-front escape reflex (devil-bench iron ep-014/#27, ep-025/#29, ep-026/#30 — three lava deaths in one day, each a
 * different last metre of the same disease: a breached pocket's FLOW FRONT advances ~1 cell / 1.5 s while every
 * existing layer assumes static hazards).
 *
 * <p>The navigator's path-hazard brake (ep-014 fix) stops the bot from WALKING into flowed lava, and the fall-edge
 * margin (ep-025 fix) refuses drops beside a front — but ep-026 died STANDING STILL: the brake vetoed every forward
 * move, the repath loop kept it in place, and the front arrived. What was missing is the reflex a human plays by feel:
 * lava creeping next to your feet means you WALK AWAY NOW and think afterwards.
 *
 * <p>Mechanics: sibling of {@link ContactDamageEscape} — an unconditional client-tick reflex run after the scheduler,
 * not a movement chain. Trigger: the bot is IN lava or standing on it, or a FLOWING (non-source) lava cell sits in the
 * foot 8-neighbourhood. Static source pools do NOT trigger: mining beside a calm lava lake is normal iron-country work
 * and the planner already prices it; nor does lava a level below the feet. Drive: face directly away from the nearest
 * triggering cell and hold forward (jump on collision), preferring a hazard-free cardinal that leads farther from the
 * lava when the away-vector is degenerate or itself blocked; beside a lethal drop, sneak and never jump, as the
 * navigator's footing guard does; linger a few ticks past the last sighting, hard-capped per episode so a fully-ringed
 * bot hands the channel back to the planner.
 *
 * <p>Leaving lava does not put a bot out: it burns for fifteen seconds more, and walking further from the lava does
 * nothing about that. So once clear, a bot still alight with water within {@link BehaviorConfig#lavaEscapeWaterRadius}
 * walks into it and stands there until the fire is out, and only then hands back; with no water in reach it hands back
 * burning.
 */
public final class LavaProximityEscape {

    private static final int LINGER_TICKS = 12;

    private static final int MAX_EPISODE_TICKS = 80;

    /** A walk to water within the largest radius takes about a hundred ticks; past this it is not getting there. */
    private static final int MAX_QUENCH_TICKS = 200;

    /** How far, along either horizontal axis, a bot in lava looks for a dry cell to swim to. */
    private static final int SHORE_RADIUS = 6;

    private boolean active;

    private int linger;

    private int episodeTicks;

    private BlockPos lastLava;

    /** The side the fallback chose to step to, null before one is chosen or where none was safe. */
    private Direction step;

    /** The floor cell {@link #step} was chosen from, null when it was chosen off the ground. */
    private BlockPos stepFrom;

    /** Clear of the lava, still burning, walking into water ({@link #quench}). */
    private boolean quenching;

    private int quenchTicks;

    /** Whether the last tick this drove commanded a sneak. */
    private boolean sneaking;

    /**
     * Before the body's task: takes back the sneak of the last tick, which a server body holds until told otherwise.
     * Taken back on handing over instead, it would undo a sneak the task commanded that same tick.
     */
    public void letGoOfSneak(Body body) {
        if (sneaking) {
            sneaking = false;
            body.commandSneak(false);
        }
    }

    /**
     * Drives the walk away from nearby lava this tick, holding the movement keys while it does.
     *
     * @return true if it drove the escape this tick (keys are ours)
     */
    public boolean tick(Body body, WorldView world) {
        // Everything read and set here is a LivingEntity's, so a mob walks away from lava too.
        LivingEntity p = body.entity();
        if (!BehaviorConfig.lavaProximityEscape) {
            reset("off");
            return false;
        }
        if (world.signals().leaping && !p.isInLava()) {
            reset("leaping over it");
            return false;
        }
        Level level = p.level();
        if (!p.isInLava() && workingLava(level, p)) {
            reset("working lava");
            return false;
        }
        BlockPos threat = nearestThreat(level, p);
        boolean hot = threat != null || p.isInLava();
        if (quenching) {
            if (!hot) {
                return quench(body, level, p);
            }
            quenching = false; // back among the lava: escape first
        }
        if (!active) {
            if (!hot) {
                return false;
            }
            active = true;
            episodeTicks = 0;
            lastLava = null;
            step = null;
            stepFrom = null;
            // blockPosition(), NOT (int) casts. `(int)` truncates toward zero, so at x=-9.3 it
            // printed -9 while every decision below used foot.getX() == -10 — and on the rehearsal
            // burn of 2026-08-23 that one digit was the whole question: a bot standing ON TOP of
            // a source pool read as merely "adjacent" to it. The two are not cosmetic variants of
            // each other here. `own` (ox==0 && oz==0) is what exempts a cell from the source
            // carve-out in nearestThreat, so own-vs-adjacent decides whether a calm pool can
            // trigger this reflex at all — and the log was printing the wrong one of the two.
            LOG.info(
                    "[lavaEscape] {} at {} (hp={}) → walking away",
                    p.isInLava() ? "IN lava" : "flow front adjacent " + threat.toShortString(),
                    p.blockPosition().toShortString(),
                    String.format("%.1f", p.getHealth()));
        }
        if (hot) {
            linger = LINGER_TICKS;
        } else if (p.isOnFire()
                && BehaviorConfig.lavaEscapeWaterRadius > 0
                && towardWater(level, p.blockPosition(), BehaviorConfig.lavaEscapeWaterRadius) != null) {
            // Clear of the lava and still alight: walking further from the lava does not put it out, water does.
            quenching = true;
            quenchTicks = 0;
            LOG.info(
                    "[lavaEscape] still burning at {} → walking into water",
                    p.blockPosition().toShortString());
            return quench(body, level, p);
        } else if (--linger <= 0) {
            reset("clear");
            return false;
        }
        // A bot still in the lava has nothing better to hand the keys to, and a swim out of a lake can outlast the cap.
        if (++episodeTicks > MAX_EPISODE_TICKS && !p.isInLava()) {
            reset("episode-cap");
            return false;
        }

        if (threat != null) {
            lastLava = threat;
        }
        return walkAway(body, world, level, p, hot);
    }

    /**
     * Face directly away from the last sighted lava cell and hold forward, or hold still where no side is safe to step
     * to; always holds the keys, so always true.
     */
    private boolean walkAway(Body body, WorldView world, Level level, LivingEntity p, boolean hot) {
        Vec3 me = p.position();
        if (p.isInLava()) {
            // In a lake every cardinal is lava, and the away-vector from the bot's own cell is no direction at all:
            // head for the nearest dry cell instead, swimming through the lava to it.
            BlockPos shore = towardShore(level, p.blockPosition(), SHORE_RADIUS);
            if (shore != null) {
                double sx = shore.getX() + 0.5 - me.x;
                double sz = shore.getZ() + 0.5 - me.z;
                p.setYRot((float) Math.toDegrees(Math.atan2(-sx, sz)));
                p.setXRot(0f);
                body.commandMove(0f, 1f);
                body.commandJump(true);
                return true;
            }
        }
        double dx = 0;
        double dz = 0;
        if (lastLava != null) {
            dx = me.x - (lastLava.getX() + 0.5);
            dz = me.z - (lastLava.getZ() + 0.5);
        }
        // Degenerate (standing in it / directly below), the away cell is
        // itself lava, or it has NO SOLID FLOOR (death #31: the escape run
        // walked off a ledge into the pool below — trading a front for a
        // fall): fall back to a clear cardinal, which prefers floors.
        BlockPos awayCell = BlockPos.containing(me.x + Math.signum(dx), me.y, me.z + Math.signum(dz));
        boolean descending = false;
        boolean badVector = Math.hypot(dx, dz) < 0.35
                || isLava(level, awayCell)
                || isLava(level, awayCell.below())
                || !level.getBlockState(awayCell.below()).blocksMotion();
        if (badVector) {
            // `open` is this reflex's own notion of a cell the player fits through, and it is
            // LOOSER than the contact sibling's: `!blocksMotion()` steps over a carpet or a
            // pressure plate that `getCollisionShape().isEmpty()` refuses. The shared picker
            // takes the test as a parameter so merging the two moved neither.
            // A step is chosen from the floor the body stands on and held until it stands on another: past a ledge's
            // edge the centre is over the air cell while the edge still holds the body, and from the air cell the only
            // floored side is back the way it came.
            BlockPos stand =
                    p.onGround() ? p.mainSupportingBlockPos.map(BlockPos::above).orElse(null) : null;
            boolean onFloor = stand != null && !level.getBlockState(stand).blocksMotion();
            if (step == null || onFloor && !stand.equals(stepFrom)) {
                stepFrom = onFloor ? stand : null;
                // A drop is worth its fall only while the lava is beside the feet: once out of its reach the walk on
                // keeps to floors, since the drop away from a lava fall is as often the pit it pours into.
                step = BotUtil.stepAwayCardinal(
                        onFloor ? stand : p.blockPosition(),
                        lastLava,
                        c -> isLava(level, c),
                        c -> !level.getBlockState(c).blocksMotion(),
                        hot ? SurvivalMath.survivableFall(p.getHealth()) : 0);
            }
            Direction d = step;
            if (d == null) {
                // Every side is wall, lava, or a drop the body does not survive. A push anyway walked a bot off the
                // tread of a stair beside a lava fall into the shaft under it; holding on the floor it has does not.
                body.commandMove(0f, 0f);
                sneak(body, true);
                body.commandJump(false);
                return true;
            }
            dx = d.getStepX();
            dz = d.getStepZ();
            BlockPos from = stepFrom != null ? stepFrom : p.blockPosition();
            descending = !level.getBlockState(from.relative(d).below()).blocksMotion();
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        p.setYRot(yaw);
        p.setXRot(0f);
        // Forward along the yaw just set, on the channel that OUTRANKS the navigator's own per-tick
        // command. This reflex was written FOR the case where a process is pinned against an
        // advancing front (the ep-026 shape: the brake vetoes every forward move, the repath loop
        // holds position, the lava arrives) — and that is exactly the case where a movement
        // process is commanding every tick. On the SHARED keybind the steer never reached the
        // player at all; on commandForward it was discarded whenever the Navigator commanded a move.
        // Either way the reflex was inert precisely on the occasion it was built for.
        body.commandMove(0f, 1f);
        // The navigator's footing guard: beside a drop the body does not survive, sneaking keeps it on the floor it
        // walks along, and a jump off a wall it scrapes clears the edge. A step chosen down a survivable drop still
        // goes.
        boolean ledge = NavigatorGeometry.lethalDropAdjacent(world, p, p.blockPosition());
        if (ledge) {
            p.setSprinting(false);
        }
        sneak(body, ledge && !descending);
        body.commandJump(!ledge && p.horizontalCollision || p.isInLava());
        return true;
    }

    private void sneak(Body body, boolean on) {
        sneaking = on;
        body.commandSneak(on);
    }

    /**
     * Nearest FLOWING lava cell in the foot 8-neighbourhood. The own and below cells count regardless of source-ness —
     * standing on or in any lava is hot.
     *
     * <p>Lava beside the floor, a level below the feet, is no front: lava never flows up, so it cannot reach a body
     * standing over it, and stepping into it is the walk's to refuse. Counted, it set the escape off at every lava
     * fall's edge and every shore of a lower lava lake.
     */
    private static BlockPos nearestThreat(Level lvl, LivingEntity p) {
        BlockPos foot = p.blockPosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                boolean own = ox == 0 && oz == 0;
                for (int oy = own ? -1 : 0; oy <= 0; oy++) {
                    BlockPos cand = foot.offset(ox, oy, oz);
                    FluidState fs = lvl.getFluidState(cand);
                    if (!fs.is(FluidTags.LAVA)) {
                        continue;
                    }
                    if (!own && fs.isSource()) {
                        continue; // calm pool: not a front
                    }
                    double d = cand.distToCenterSqr(p.getX(), p.getY(), p.getZ());
                    if (d < bestD) {
                        bestD = d;
                        best = cand;
                    }
                }
            }
        }
        return best;
    }

    /**
     * Whether the body is deliberately handling lava this tick: an empty bucket aimed at a lava source in reach (a
     * scoop), or a lava bucket aimed at a block in reach (a pour). The flow off a source being scooped is exactly what
     * triggers this reflex, and walking away with the aim reset spoiled every scoop — 0 of 10 casts in
     * {@code PortalTest.serverBuildsAndLightsPortal}. The ray is the bucket's own ({@code Item.getPlayerPOVHitResult}):
     * eye along the look, sources only for the empty bucket.
     */
    private static boolean workingLava(Level lvl, LivingEntity p) {
        ItemStack held = p.getMainHandItem();
        boolean scoop = held.is(Items.BUCKET);
        if (!scoop && !held.is(Items.LAVA_BUCKET)) {
            return false;
        }
        double reach = p instanceof Player player ? player.blockInteractionRange() : 4.5;
        Vec3 eye = p.getEyePosition();
        BlockHitResult hit = lvl.clip(new ClipContext(
                eye,
                eye.add(p.getViewVector(1f).scale(reach)),
                ClipContext.Block.OUTLINE,
                scoop ? ClipContext.Fluid.SOURCE_ONLY : ClipContext.Fluid.NONE,
                p));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        return !scoop || lvl.getFluidState(hit.getBlockPos()).is(FluidTags.LAVA);
    }

    private static boolean isLava(Level lvl, BlockPos pos) {
        return lvl.getFluidState(pos).is(FluidTags.LAVA);
    }

    /**
     * No key/command release here, unlike the sibling {@link ContactDamageEscape#reset}: the avatar commands this
     * reflex drives are per-tick, so an episode that stops re-asserting has already handed the channel back. (Under the
     * old keybinds that made this an actual latch leak — {@code keyUp.setDown(true)} stays down — which is why the
     * sibling had a release and this one's absence was a divergence, not a simplification.)
     */
    private void reset(String why) {
        if (active) {
            LOG.info("[lavaEscape] handing back ({}), {} ticks", why, episodeTicks + quenchTicks);
        }
        active = false;
        linger = 0;
        episodeTicks = 0;
        lastLava = null;
        step = null;
        stepFrom = null;
        quenching = false;
        quenchTicks = 0;
    }

    /**
     * One tick of the walk into water: hand back once the fire is out, stand still once in water (touching water puts
     * the fire out on the entity's next tick), otherwise step toward the nearest water cell {@link #towardWater} can
     * reach. Hands back burning when no water is reachable any more or the walk runs past {@link #MAX_QUENCH_TICKS}.
     */
    private boolean quench(Body body, Level level, LivingEntity p) {
        if (!p.isOnFire()) {
            reset("fire out");
            return false;
        }
        if (++quenchTicks > MAX_QUENCH_TICKS) {
            reset("quench-cap");
            return false;
        }
        if (p.isInWater()) {
            body.commandMove(0f, 0f);
            body.commandJump(false);
            return true;
        }
        BlockPos step = towardWater(level, p.blockPosition(), BehaviorConfig.lavaEscapeWaterRadius);
        if (step == null) {
            reset("no water");
            return false;
        }
        double dx = step.getX() + 0.5 - p.getX();
        double dz = step.getZ() + 0.5 - p.getZ();
        p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        p.setXRot(0f);
        body.commandMove(0f, 1f);
        body.commandJump(p.horizontalCollision);
        return true;
    }

    /**
     * The first cell to walk to on the shortest walk from {@code foot} to water within {@code radius} blocks
     * horizontally, or null when there is none. A walk moves one cardinal cell at a time onto a floor, up one block or
     * down at most two, never through or onto lava; it ends in a cell holding water or just above water. {@code foot}
     * itself when it already is one. Breadth first, so the walk found is a shortest one.
     */
    private static BlockPos towardWater(Level level, BlockPos foot, int radius) {
        if (watery(level, foot)) {
            return foot;
        }
        Map<BlockPos, BlockPos> firstStep = new HashMap<>();
        Queue<BlockPos> open = new ArrayDeque<>();
        firstStep.put(foot, foot);
        open.add(foot);
        while (!open.isEmpty()) {
            BlockPos at = open.poll();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos side = at.relative(d);
                if (Math.abs(side.getX() - foot.getX()) > radius || Math.abs(side.getZ() - foot.getZ()) > radius) {
                    continue;
                }
                BlockPos next = landing(level, at, side);
                if (next == null || firstStep.containsKey(next)) {
                    continue;
                }
                BlockPos first = at.equals(foot) ? next : firstStep.get(at);
                if (watery(level, next)) {
                    return first;
                }
                firstStep.put(next, first);
                open.add(next);
            }
        }
        return null;
    }

    /**
     * The first cell to swim to on the shortest way from {@code foot}, in lava, to a dry cell within {@code radius}
     * blocks horizontally, or null when there is none. The way passes through lava; it moves one cardinal cell at a
     * time, level, up one with room overhead, or down one; it ends in a cell the player fits, clear of lava, on a
     * floor.
     */
    private static BlockPos towardShore(Level level, BlockPos foot, int radius) {
        Map<BlockPos, BlockPos> firstStep = new HashMap<>();
        Queue<BlockPos> open = new ArrayDeque<>();
        firstStep.put(foot, foot);
        open.add(foot);
        while (!open.isEmpty()) {
            BlockPos at = open.poll();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos side = at.relative(d);
                if (Math.abs(side.getX() - foot.getX()) > radius || Math.abs(side.getZ() - foot.getZ()) > radius) {
                    continue;
                }
                for (BlockPos next : new BlockPos[] {side, side.above(), side.below()}) {
                    boolean climbing = next.getY() > at.getY();
                    if (firstStep.containsKey(next)
                            || !swimmable(level, next)
                            || (climbing && level.getBlockState(at.above(2)).blocksMotion())) {
                        continue;
                    }
                    BlockPos first = at.equals(foot) ? next : firstStep.get(at);
                    if (fits(level, next) && standable(level, next)) {
                        return first;
                    }
                    firstStep.put(next, first);
                    open.add(next);
                }
            }
        }
        return null;
    }

    /** The player's two cells at {@code feet} are free of anything solid; lava is no bar. */
    private static boolean swimmable(Level level, BlockPos feet) {
        return !level.getBlockState(feet).blocksMotion()
                && !level.getBlockState(feet.above()).blocksMotion();
    }

    /** Where a step from {@code at} toward the column {@code side} ends: level, up one, or down one or two. */
    private static BlockPos landing(Level level, BlockPos at, BlockPos side) {
        if (fits(level, side)) {
            for (int down = 0; down <= 2; down++) {
                BlockPos c = side.below(down);
                if (down > 0 && !fits(level, c)) {
                    return null;
                }
                if (watery(level, c) || standable(level, c)) {
                    return c;
                }
            }
            return null;
        }
        BlockPos up = side.above();
        return fits(level, up) && fits(level, at.above(2)) && standable(level, up) ? up : null;
    }

    /** The player's two cells at {@code feet} are free and free of lava. */
    private static boolean fits(Level level, BlockPos feet) {
        return !level.getBlockState(feet).blocksMotion()
                && !level.getBlockState(feet.above()).blocksMotion()
                && !isLava(level, feet)
                && !isLava(level, feet.above());
    }

    private static boolean standable(Level level, BlockPos feet) {
        return level.getBlockState(feet.below()).blocksMotion() && !isLava(level, feet.below());
    }

    private static boolean watery(Level level, BlockPos feet) {
        return level.getFluidState(feet).is(FluidTags.WATER)
                || level.getFluidState(feet.below()).is(FluidTags.WATER);
    }
}

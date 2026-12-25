package net.magicterra.worlddriver.bot.arbitration;

import static net.magicterra.worlddriver.config.Mod.LOG;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.behavior.reflex.DrownEscapeGate;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.config.ArbitrationConfig;
import net.magicterra.worlddriver.config.ControlConfig;
import net.magicterra.worlddriver.config.WorldConfig;
import net.magicterra.worlddriver.game.body.BlockInteraction;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.BodyGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * ACTIVE-process drowning-escape reflex (gap#76, live death #25). A mine process dug a shaft from y59 into water at
 * y53, and once air ran out the bot ate seven drown hits (HP 16→0) while mine KEPT BREAKING BLOCKS — the last swing
 * landed the same tick it died. Two existing defenses both missed by design: {@code AutoSwim.drowningSentinel} is
 * idle-only (gap#70's deliberate scope), and {@code AutoSwim.tick}'s in-process jump backstop shares the input channel
 * with the process, whose per-tick dig/steer drive suppresses it. The structural fix is scheduler-semantic: drowning
 * under an ACTIVE process must PREEMPT the movement channel, exactly like bunker/retreat/panic do.
 *
 * <p>Priority {@link Priorities#DROWN_ESCAPE} (500): above an ordered bunker (300 — a bunker digs DOWN, which while
 * drowning is precisely lethal) and the user task, below {@link PanicChain} (1000)/{@link DodgeChain} (900) so a
 * creeper-blast sprint still wins.
 *
 * <p>Behaviour while holding the channel: PURE VERTICAL float — hold jump, zero horizontal input, zero turning (the
 * same idle-passivity boundary gap#70 drew: a survival float is a reflex, not autonomous movement). If something is in
 * the way of the rise — asked by sweeping the player's own box up, see {@link #blockedAbove}, NOT by naming one cell
 * above one column — break it, {@code allowBreak} permitting, aiming and attacking the block like a player would
 * ({@code AntiSuffocate} owns the eye-cell case; the lid here is above it).
 *
 * <p>The lateral arm steers only along a route it has walked in the scan — see {@link #lateralEscapeScan}. Until
 * 2026-08-26 it steered at any column that could surface within five cells, whether or not the bot could get there, and
 * a bot that cannot get there is a bot denied the lid-break as well.
 *
 * <p>The one horizontal exception to "zero horizontal", and it is smaller than the lateral arm's: when the rise is
 * blocked but the bot's own column is clear to air, the bot drifts to that column's CENTRE. A player box is 0.6 wide,
 * so a player pressed against a cell boundary carries 0.3 of itself into the next column, and one solid cell there pins
 * it — while {@code halt}, the very thing this arm presses to stay passive, holds that pose. Measured 2026-08-23
 * (`wd.drownEscapeClientPinnedByNeighbourColumn`): 200 ticks, 0.000 blocks gained, with the scan reporting a clear path
 * the whole time.
 *
 * <p>Entry/release live in the pure {@link DrownEscapeGate} (matrix-tested with no client): enter at {@code air <=
 * }{@link ControlConfig#drownEscapeAirThreshold} (100 — far below the idle float's 240, so a planned dive/crossing is
 * not preempted), release with WIDE hysteresis at {@code air >= } {@link ArbitrationConfig#drownEscapeReleaseAir} (280)
 * or head-out-and-recovering. Gated on {@link ArbitrationConfig#autoDrownEscape}, which ships off because it acts on a
 * player no bot is driving; a bot client turns it on, as it saves the bot's life and touches nothing but its own
 * vertical motion.
 *
 * <p>gap#72 lifecycle: the latch is the episode ({@link #episodePhase} = {@code "FLOATING"}), reachable by
 * {@code mc.bot.cancel} and the player-death hook via {@link #cancelEpisode}; it holds no {@code BotProcess}. Note a
 * cancel while still underwater+critical re-arms next tick by design: {@link Chain#cancelEpisode} restores "fresh
 * instance" state, not immunity.
 */
public final class DrownEscapeChain implements Chain {

    /**
     * Chain name — also the {@code mc.bot.cancel{process:...}} key and the {@code BotBrain} guard that keeps
     * {@code AutoSwim.tick}'s shore-steer off the channel while this chain floats (pure-vertical contract).
     */
    public static final String NAME = "drownEscape";

    /**
     * How far UP a column is scanned to decide "solid cap vs open surface" and to find an air surface in a neighbour:
     * about one breath of rise at the ~0.175 per tick a held jump reaches. At four, a lake one step from a pocket under
     * two blocks of stone, its surface six above the feet, read as no surface, and the bot dug the stone instead.
     */
    private static final int SURFACE_SCAN_UP = 8;

    /**
     * Chebyshev-ring radius scanned for a neighbouring column the bot can surface in. Bounded by one breath of
     * underwater swim (~5 s ≈ a handful of blocks); beyond that no lateral escape completes anyway.
     */
    private static final int LATERAL_SCAN_R = 5;

    /**
     * How many levels a route may sink below or rise above the feet. A held sneak sinks a level in about six ticks, so
     * two levels cost a small part of a breath.
     */
    private static final int LATERAL_SCAN_DY = 2;

    /** Ticks a swim may go without closing {@link #ROUTE_PROGRESS} on its destination before it is given up. */
    private static final int ROUTE_STALL_TICKS = 20;

    /** The distance a swim that is getting somewhere closes within {@link #ROUTE_STALL_TICKS}. */
    private static final double ROUTE_PROGRESS = 0.1;

    /** How far under a low ceiling the head must be before the swim pushes on into the cell beneath it. */
    private static final double CEILING_SLACK = 0.02;

    /**
     * How far up the bot's own box is swept to ask "will this rise hit something". Half a block: far enough to see the
     * face a rising player is about to meet (terminal rise in water is ~0.175 per tick), short enough that it never
     * nominates something the player would have drifted clear of. A lid a whole block higher is not in the way YET, and
     * this arm re-asks every tick.
     */
    private static final double RISE_PROBE = 0.5;

    /**
     * How far above the eye a held lid may be and still be dug: a pocket four tall, grounded, puts it 2.38 above, well
     * inside a player's reach.
     */
    private static final double LID_HOLD_ABOVE_EYE = 2.5;

    private static final LateralEscape NO_LATERAL = new LateralEscape(null, null, null);

    /** Four level steps, then up and down, as {dx, dy, dz}. See {@link LateralEscape#step} for why no diagonals. */
    private static final int[][] STEPS = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};

    /** The hysteresis latch — non-false IS the episode (see class doc). */
    private boolean latched;

    /**
     * Air supply seen on the previous evaluation, for the head-out-and- recovering release condition. Sentinel -1 = no
     * previous reading.
     */
    private int prevAir = -1;

    /** True while OUR tick() is holding the body's jump or dig, so interrupt/cancel release exactly our hold. */
    private boolean keysHeld;

    /** Throttle counter for the capped-lateral-escape debug line. */
    private int dbg;

    /**
     * The lid the vertical arm is breaking, kept while it stands solid over the body. In a pocket three tall the
     * grounded body's rise probe falls short of the lid, so asking the probe afresh each tick turned the dig off as the
     * body sank to dig standing and on again as it floated, and every turn reset the break: a granite lid at -23,49,-55
     * took a whole breath without breaking.
     */
    private BlockPos heldLid;

    /**
     * Throttle counter for {@link #verticalRow}. Deliberately NOT shared with {@link #dbg}: one counter across two
     * mutually-exclusive arms lets a run of lateral ticks advance the vertical arm's phase, so the vertical rows would
     * land on an arbitrary subset of ticks instead of every tenth of its own. Two arms, two clocks.
     */
    private int dbgV;

    /** The destination the swim is heading for, the closest it has come, and the ticks since it last came closer. */
    private BlockPos routeGoal;

    private double routeBest;

    private int routeIdle;

    /**
     * First steps a swim stalled on in this episode, each with the cell it left from. The scan only knows cells, and a
     * body can still be held back where every cell is open; every destination behind the same first step asks for the
     * same push, so the scan takes another way out of that cell or, with none left, the bot breaks the lid.
     */
    private final Set<StalledStep> stalledSteps = new HashSet<>();

    private record StalledStep(BlockPos from, Direction step) {}

    /**
     * Headless-test sensor override ({@code null} in production): lets the dedicated-server arena feed the REAL
     * FakePlayer's underwater/air readings through the real priority()/scheduler path without any client classes.
     */
    private BooleanSupplier underwaterForTest;

    private IntSupplier airForTest;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public float priority(Body body, WorldView w, BotState st) {
        if (underwaterForTest != null && airForTest != null) {
            return updateLatch(underwaterForTest.getAsBoolean(), airForTest.getAsInt()) ? Priorities.DROWN_ESCAPE : 0f;
        }
        LivingEntity p = body == null ? null : body.entity();
        if (p == null || !p.isAlive()) {
            resetEpisodeState();
            return 0f;
        }
        return updateLatch(p.isUnderWater(), p.getAirSupply()) ? Priorities.DROWN_ESCAPE : 0f;
    }

    /**
     * One pure latch transition (server-safe, matrix/arena-testable): feed this tick's readings, get the new latch.
     * Public because the scenes that drive it sit in another module.
     */
    public boolean updateLatch(boolean underwater, int air) {
        boolean was = latched;
        latched = DrownEscapeGate.next(
                latched,
                underwater,
                air,
                prevAir < 0 ? air : prevAir,
                ControlConfig.drownEscapeAirThreshold,
                ArbitrationConfig.drownEscapeReleaseAir,
                ArbitrationConfig.autoDrownEscape);
        prevAir = air;
        if (latched && !was) {
            // A way that stalled last episode may be open now: the water and the body have both moved since.
            routeGoal = null;
            stalledSteps.clear();
        }
        if (latched != was) {
            LOG.info(
                    "[drownEscape] {} (air={} underwater={} enter<={} release>={})",
                    latched ? "PREEMPT — floating straight up" : "released",
                    air,
                    underwater,
                    ControlConfig.drownEscapeAirThreshold,
                    ArbitrationConfig.drownEscapeReleaseAir);
        }
        return latched;
    }

    @Override
    public void tick(Body body, WorldView w, BotState st) {
        LivingEntity p = body == null ? null : body.entity();
        if (p == null) {
            return; // headless arena: decision-layer only
        }
        BlockInteraction blocks = body.blockInteraction().orElse(null);
        // OVERHANG LATERAL ESCAPE (live death #27, 2026-07-21 flooded Mountains
        // channel). Pure-vertical float assumes "up = air". When the bot is under a
        // SOLID cap — an undercut cliff shelf, where the lake tunnels beneath several
        // blocks of stone — floating up is blocked and breaking straight through the
        // lid can't chew a stone block underwater within one breath (~180 t bare-hand
        // vs the ~100 t of air we enter at). The bot drowned in a 1×1 capped pocket
        // ONE block from open water, because this reflex's no-horizontal contract
        // forbade the lateral swim and its preempt had locked out AutoSwim's
        // shore-steer. So: when THIS column cannot surface but an adjacent one can,
        // swim toward it (buoyant, bounded) — the sanctioned survival exception, same
        // class as PanicChain's sprint and AutoSwim's beach. Deep open water is NOT
        // capped (cappedColumn scans for a solid, not merely far water), so ordinary
        // dives still get the pure-vertical float below.
        //
        // No route (deep/open water, or capped and boxed in) falls through to the vertical arm and
        // its lid-break, best effort: MC is always escapable by breaking upward even if slow.
        if (w != null && p.isUnderWater() && swimToAir(body, w, p, blocks)) {
            return;
        }
        riseVertically(body, w, p, blocks);
    }

    /** The lateral arm of {@link #tick}: swim the scan's route toward air. False when there is no route to swim. */
    private boolean swimToAir(Body body, WorldView w, LivingEntity p, BlockInteraction blocks) {
        int bx = Mth.floor(p.getX());
        int by = Mth.floor(p.getY());
        int bz = Mth.floor(p.getZ());
        BlockPos here = new BlockPos(bx, by, bz);
        Set<Direction> stalledHere = new HashSet<>();
        for (StalledStep s : stalledSteps) {
            if (s.from().equals(here)) {
                stalledHere.add(s.step());
            }
        }
        LateralEscape lateral = lateralEscapeScan(w, bx, by, bz, stalledHere);
        int[] step = lateral.step();
        if (step == null) {
            routeGoal = null;
            if (lateral.unreachable() != null && dbgV % 10 == 0) {
                // Same %10 window as the vertical row, which runs on the same ticks.
                LOG.info(
                        "[drownEscape] CAPPED lid — breathable column {} exists but cannot be reached "
                                + "by swimming (no route within {}), falling back to breaking the lid pos={},{},{}",
                        lateral.unreachable().toShortString(),
                        LATERAL_SCAN_R,
                        bx,
                        by,
                        bz);
            }
            return false;
        }
        if (routeStalled(p, lateral.goal())) {
            LOG.info(
                    "[drownEscape] CAPPED lid — the swim to {} closed less than {} in {} ticks, giving it up pos={},{},{}",
                    lateral.goal().toShortString(),
                    ROUTE_PROGRESS,
                    ROUTE_STALL_TICKS,
                    bx,
                    by,
                    bz);
            stalledSteps.add(new StalledStep(here, Direction.fromDelta(step[0], step[1], step[2])));
            routeGoal = null;
            return false;
        }
        boolean sink;
        boolean rise;
        if (step[1] == 0) {
            // Negate as a double: -0.0 keeps due north at -180 instead of int negation's +180.
            double east = step[0];
            float yaw = (float) Math.toDegrees(Math.atan2(-east, step[2]));
            p.setYRot(yaw);
            p.yHeadRot = yaw;
            p.yBodyRot = yaw;
            p.setXRot(0f);
            // commandForward also zeroes the sideways impulse.
            body.commandForward(1f);
            // The next column's cell two above the feet is solid: a standing body whose top reaches into that cell is
            // stopped by it, so the body sinks under it first. Held up on a jump it presses forward at a speed of zero.
            boolean lowCeiling = !cellOpen(w, new BlockPos(bx + step[0], by + 2, bz + step[2]));
            double top = p.getY() + p.getDimensions(Pose.STANDING).height();
            // Held up against its own ceiling with no room to stand, the body is crouched by the game, and a crouch
            // swims at three tenths of the push: less than a current running back through the gap. It sinks clear.
            boolean cramped = !p.level()
                    .noCollision(
                            p,
                            p.getDimensions(Pose.STANDING)
                                    .makeBoundingBox(p.position())
                                    .deflate(1.0E-7));
            sink = cramped || (lowCeiling && top > by + 2 - CEILING_SLACK);
            rise = !cramped && !lowCeiling;
        } else {
            body.commandMove(0f, 0f);
            sink = step[1] < 0;
            rise = step[1] > 0;
        }
        // A held sneak sinks a body in water; jump keeps it buoyant. Released, both leave it to drift down slowly,
        // which is what a body already under a low ceiling wants: sneaking at the floor stops it at the edge.
        body.commandJump(rise);
        body.commandSneak(sink);
        body.commandSprint(false);
        if (blocks != null) {
            blocks.breakHold(false);
        }
        keysHeld = true;
        // Unconditional and throttled, like the vertical row: this arm holds the channel while the bot drowns, and
        // the horizontal speed is what tells a swim from a body held forward against something.
        if (dbg++ % 10 == 0) {
            LOG.info(
                    "[drownEscape] CAPPED lid — lateral swim to open water firstStep={},{},{} goal={} sink={} "
                            + "pos={},{},{} air={} horizontalSpeed={} y={}",
                    step[0],
                    step[1],
                    step[2],
                    lateral.goal().toShortString(),
                    sink,
                    bx,
                    by,
                    bz,
                    p.getAirSupply(),
                    String.format(Locale.ROOT, "%.4f", Math.hypot(p.getDeltaMovement().x, p.getDeltaMovement().z)),
                    String.format(Locale.ROOT, "%.3f", p.getY()));
        }
        return true;
    }

    /**
     * Whether the swim toward {@code goal} has stopped getting closer: {@link #ROUTE_STALL_TICKS} ticks without closing
     * {@link #ROUTE_PROGRESS} on the goal cell's floor centre. A new goal starts a new count.
     */
    private boolean routeStalled(LivingEntity p, BlockPos goal) {
        double distance = Math.sqrt(p.distanceToSqr(goal.getX() + 0.5, goal.getY(), goal.getZ() + 0.5));
        if (!goal.equals(routeGoal) || distance < routeBest - ROUTE_PROGRESS) {
            routeGoal = goal;
            routeBest = distance;
            routeIdle = 0;
            return false;
        }
        return ++routeIdle >= ROUTE_STALL_TICKS;
    }

    /** The pure-vertical arm of {@link #tick}: float up, and break whatever lid stops the rise. */
    private void riseVertically(Body body, WorldView w, LivingEntity p, BlockInteraction blocks) {
        // PURE VERTICAL: hold jump, actively zero every horizontal/turn input the
        // preempted process may have left pressed (mirrors AutoSwim's deep-ascent
        // discipline). Yaw/pitch are left untouched — zero turning.
        //
        // This chain PREEMPTS an active process, so the zeroing must use the channel that
        // outranks the Navigator's own per-tick command — commandMove(0,0), not
        // commandForward(0). Clearing the four direction KEYS, which is what this block used to
        // do, never zeroed anything while a process was running: AvatarInput.tick overwrites
        // the impulses after vanilla's key pass, so the keys were the one input nobody read.
        // That is the same failure this class's own doc describes AutoSwim losing to.
        body.commandJump(true);
        body.commandSprint(false);
        body.commandSneak(false); // a held sneak SINKS the bot (aiStep sink)
        keysHeld = true;
        // Sealed lid: whatever stops the rise, break it (allowBreak permitting). The eye cell
        // itself is AntiSuffocate's job; this is above it.
        //
        // ASKED OF THE BOT'S OWN BOX, not of one column. `p.blockPosition().above(2)` — the cell
        // two above the foot — is right only for a bot standing in the middle of its cell. A player
        // box is 0.6 wide, so a bot hard against a boundary has up to 0.3 of itself in the NEXT
        // column, and one solid cell there pins it while a single-column test, `cappedColumn` and
        // `nearestBreathable` all report a clear path. Measured 2026-08-23,
        // wd.drownEscapeClientPinnedByNeighbourColumn: jumpReadBack=true hitCeiling=true lidBlocks=false
        // — the command landed, physics said blocked, the scan said clear — 200 ticks, 0.000 blocks.
        // The live death it reproduces spent 261 ticks the same way.
        BlockPos probed = blockedAbove(p);
        if (probed != null) {
            heldLid = probed.immutable();
        } else if (!stillOverhead(p, heldLid)) {
            heldLid = null;
        }
        BlockPos lid = probed != null ? probed : heldLid;
        boolean lidBlocksRise = lid != null;
        boolean breaking = false;
        // RECENTRE, before reaching for a pick. When the rise is blocked but the bot's OWN column
        // is clear all the way to air, the obstruction is in a neighbour and the fix is ≤0.3 blocks
        // of drift, not a dig — a bot pressed against a boundary can simply stop pressing.
        // `commandMove(0,0)` is what HELD that pose: the pin was being maintained by this very method.
        // Note the pure-vertical contract this bends is smaller than the lateral arm's, which swims
        // whole blocks: this never leaves the cell the bot already stands in.
        if (lidBlocksRise
                && w != null
                && breathableColumn(w, Mth.floor(p.getX()), Mth.floor(p.getY()), Mth.floor(p.getZ()))) {
            double cx = Mth.floor(p.getX()) + 0.5;
            double cz = Mth.floor(p.getZ()) + 0.5;
            double off = Math.sqrt((cx - p.getX()) * (cx - p.getX()) + (cz - p.getZ()) * (cz - p.getZ()));
            // Eased by the remaining offset: a full press across 0.2 blocks of water carries the
            // bot to the OPPOSITE boundary, trading one pinning neighbour for the other one.
            body.commandToward(cx, cz, (float) Math.min(1.0, off * 5.0));
        } else {
            body.commandMove(0f, 0f);
        }
        // Only while the eyes are under: a body breathing in an air gap under the lid holds water back with that lid,
        // and breaking it floods the gap.
        if (WorldConfig.allowBreak
                && lidBlocksRise
                && p.isUnderWater()
                && blocks != null
                && p.level().getBlockState(lid).getDestroySpeed(p.level(), lid) >= 0f) {
            body.equipment().ifPresent(h -> h.selectTool(lid));
            body.aimAtBlock(lid);
            blocks.breakHold(true);
            // The drive is what breaks the lid on the exact cell, and on the client it also makes
            // vanilla's attack pass stand aside. A drowning bot under a lid has one breath, and a
            // break that never starts spends all of it.
            blocks.continueDestroy(lid);
            breaking = true;
        }
        if (!breaking && blocks != null) {
            blocks.breakHold(false);
        }
        // STAND UP TO DIG. Vanilla's Player#getDestroySpeed divides the rate by 5 when the player is
        // off the ground and by 5 AGAIN when its eyes are in water, and this arm was paying both:
        // the jump above is held every tick, so the player hovers instead of resting on whatever it
        // is standing over. Measured 2026-08-27 on the real client player
        // (wd.drownEscapeClientBreaksTheLidWhenOpenWaterIsWalledOff, integrated topology):
        // one dirt lid cost 380 ticks, the bot was on the ground for 3 of those 380 ticks, and the
        // floor was RIGHT THERE — stone underfoot, with the bot parked at y=208.235 over a floor
        // whose top is y=208.0.
        // 0.235 blocks of hover, and bare-hand dirt is ~15 ticks: 15 × 25 = 375.
        //
        // Releasing the jump drops those 0.235 blocks, `onGround` becomes true, and the same dig
        // costs a fifth. The number that makes this worth doing is the air budget: latching at
        // `drownEscapeAirThreshold` (100) buys roughly 300 ticks of life (100 air + 20 HP at 2 per
        // 20 ticks), so a 380-tick escape LOSES and a ~76-tick one wins with room to spare. The
        // navigator's own hopelessness gate has priced digs this way all along — Digging notes
        // "off-ground ÷5 always undone (the bot can always ground)" — while this reflex never
        // grounded. That gap is what the fix closes.
        //
        // GUARDED BY THE FLOOR, and the guard is geometry rather than caution. A body sinking in a
        // pocket deeper than two drops out of `blockedAbove`'s reach, so the dig keeps going only
        // because `heldLid` keeps the lid; the guard then asks whether a floor lies close enough
        // below that the lid is still within reach standing on it. Over a deep column of water it
        // is not, and the jump stays held.
        if (breaking && w != null && lidReachableFromTheFloor(w, p, lid)) {
            body.commandJump(false);
        }
        // UNCONDITIONAL, not gated on navigatorDebug: the test suites do not run with navigatorDebug on. On
        // the NeoForge integrated server both armed arms of the drown tests reported a net rise
        // of 0.000 while the same code passed on Fabric (2.291 / 2.320); `[drownEscape] PREEMPT`
        // printed twice, so the chain armed and took control of the bot, but a debug-gated vertical
        // arm row would have printed nothing about what happened next. A reading available only under
        // a flag is a reading the run that needs it never takes, and the zero it leaves cannot be told
        // apart from "the arm never ran".
        // Same lesson, same day, as BotInteract's [place] row. The %10 throttle stays: this arm
        // only ticks while the bot is actually drowning, so the volume is an episode, not a stream.
        if (dbgV++ % 10 == 0) {
            verticalRow(body, p, lid, lidBlocksRise, breaking);
        }
    }

    /**
     * Whether {@code lid} is still the lid to break: solid, over the column the body's box stands in, and within
     * {@link #LID_HOLD_ABOVE_EYE} of the eye, so a body that sank to dig standing keeps digging it.
     */
    private static boolean stillOverhead(LivingEntity p, BlockPos lid) {
        if (lid == null || !p.level().getBlockState(lid).blocksMotion()) {
            return false;
        }
        double half = p.getBbWidth() / 2;
        boolean overBox = lid.getX() + 1 > p.getX() - half
                && lid.getX() < p.getX() + half
                && lid.getZ() + 1 > p.getZ() - half
                && lid.getZ() < p.getZ() + half;
        double above = lid.getY() - p.getEyeY();
        return overBox && above > 0 && above <= LID_HOLD_ABOVE_EYE;
    }

    /**
     * The cell that stops this player from rising, or null if nothing does.
     *
     * <p>The question every column scan in this class approximates, asked exactly: sweep the player's OWN bounding box
     * up by {@link #RISE_PROBE} and see what it hits. Right for a neighbouring column, a slab, a stair, a lily pad and
     * a mangrove root alike, because it asks the same geometry vanilla's own collision does rather than re-deriving it
     * from one {@code BlockPos}.
     *
     * <p><b>The repo already knew this.</b> {@link BodyGeometry#pillarRiseBlockers} was written from the same 0.6-width
     * measurement in 2026-08-19 for {@code TowerProcess}, and this arm re-derived it — so this now delegates instead.
     * Do not re-inline it: that helper's shape test is {@code Shapes.joinIsNotEmpty}, which is exact where a
     * {@code bounds()} test over-reports every non-cubic block (a fence's bounds are a full cell, its collision is
     * not).
     *
     * <p>The list comes back lowest-first and the lowest is what this arm wants: that is the face actually bearing on
     * the player.
     *
     * <p>This used to live in {@code BotInteract}, because the arm held the client's {@code LocalPlayer} and handing it
     * to the scan's wider parameter made the verifier load that class on a dedicated server. The chain now holds only
     * the body's own entity type, so there is no client type here to widen.
     */
    private static BlockPos blockedAbove(LivingEntity p) {
        List<BlockPos> hits = BodyGeometry.riseBlockers(p, RISE_PROBE);
        return hits.isEmpty() ? null : hits.get(0);
    }

    /**
     * The execution-layer row for the pure-vertical arm.
     *
     * <p>Before this existed the arm printed <b>nothing</b> per tick, and the lid-break sub-arm printed nothing ever.
     * The log it left behind therefore could not tell apart the three ways a bot can hold jump in water and not move:
     * the intent never reached {@code Input.jumping}, buoyancy applied but a collision face pinned the player, or the
     * break arm ran and never finished. Measured 2026-08-22 on the integrated ladder (BED rung, {@code -28,61,79}): 261
     * ticks holding jump, zero rise, air monotonically down to death — and the only in-window rows in the whole log
     * were the two scheduler handovers.
     *
     * <p>Every field separates exactly one candidate, so none of them is decoration:
     *
     * <ul>
     *   <li>{@code jumpReadBack} is read back off the body's own input ({@link Body#dbgJumping()}), i.e. what the
     *       client's {@code AvatarInput#tick} actually left there on the previous tick — <b>not</b> what this class
     *       asked for. The command channel is last-writer-wins and heavily contended, so "we commanded it" is not the
     *       same claim. This said "nine callers", which is {@code AutoSwim}'s count ALONE — one file measured and
     *       reported as the whole. A repo-wide {@code grep -rn "commandJump(" common/src/main} returned 41 lines on
     *       2026-08-26, five of them plumbing (the declaration in {@code Body}, the impl in {@code AvatarInput}, the
     *       since-retired {@code BotInput} forwarder, and the {@code ClientPlayerBody} / {@code ServerPlayerBody}
     *       overrides), leaving ~36 writes across 14 behaviour classes. The argument survives either way (more
     *       contention, not less); the NUMBER is what a reader would use to bound a race audit, and it has already
     *       drifted once since being corrected here, so re-run the grep. ⚠️ The identical wrong nine also sat in the
     *       client-side copy of this row that has since been folded in here — two copies from one memory, which is why
     *       the fix is a derivation rather than a better number.
     *   <li>{@code hitCeiling} ({@code verticalCollision}) is the one-row proof of "buoyancy IS applying and something
     *       is in the way" — the state every column scan in this class is blind to. A bot that is neither rising nor
     *       sinking is pinned, and only this field says so without arithmetic on two samples taken 200 ticks apart.
     *   <li>{@code straddledColumns} prints the cells the bounding box actually straddles at the lid's height, not the
     *       one cell {@code blockPosition()} names. A bot at x=-27.716 has its box edge at -28.016 — 0.016 inside the
     *       NEXT column, which {@link #cappedColumn}, {@code nearestBreathable} and the {@code lid} cell all ignore.
     *   <li>{@code breakingLid} makes the break arm visible at all.
     * </ul>
     *
     * <p>Unconditional by design: gates never set {@code navigatorDebug}, so a flag here would mean no rows in exactly
     * the runs that need them. The {@code %10} throttle lives at the call site.
     */
    private static void verticalRow(Body body, LivingEntity p, BlockPos lid, boolean lidBlocksRise, boolean breaking) {
        Level level = p.level();
        AABB box = p.getBoundingBox();
        // With nothing in the way `lid` is null, and the row still has to say WHICH cells were
        // looked at — a reader diagnosing "did not rise" needs the neighbours named on the clear ticks too,
        // otherwise the interesting rows have no baseline to differ from.
        int scanY = lid != null ? lid.getY() : p.blockPosition().getY() + 2;
        StringBuilder straddled = new StringBuilder();
        // maxX/maxZ are EXCLUSIVE edges: a box ending exactly on a boundary does not occupy the
        // next cell, and floor(maxX) would name one it never touches. Vanilla's own convention.
        for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX - 1.0E-7); x++) {
            for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ - 1.0E-7); z++) {
                BlockPos c = new BlockPos(x, scanY, z);
                BlockState bs = level.getBlockState(c);
                if (straddled.length() > 0) {
                    straddled.append(", ");
                }
                straddled
                        .append(c.toShortString())
                        .append('=')
                        .append(BuiltInRegistries.BLOCK.getKey(bs.getBlock()))
                        .append(bs.getCollisionShape(level, c).isEmpty() ? "" : "(solid)");
            }
        }
        LOG.info(
                "[drownEscape] vertical arm y={} fallSpeed={} jumpReadBack={} onGround={} hitCeiling={} inWater={} "
                        + "underWater={} waterHeight={} air={} lidCell={} lidBlocks={} breakingLid={} straddledColumns={}",
                String.format(Locale.ROOT, "%.3f", p.getY()),
                String.format(Locale.ROOT, "%.4f", p.getDeltaMovement().y),
                body.dbgJumping(),
                p.onGround(),
                p.verticalCollision,
                p.isInWater(),
                p.isUnderWater(),
                String.format(Locale.ROOT, "%.3f", p.getFluidHeight(FluidTags.WATER)),
                p.getAirSupply(),
                lid == null ? "none (the way up is clear)" : lid.toShortString(),
                lidBlocksRise,
                breaking,
                straddled);
    }

    @Override
    public void onInterrupt(Body body, Chain by) {
        releaseHeldKeys(body);
    }

    @Override
    public String episodePhase() {
        return latched ? "FLOATING" : null;
    }

    @Override
    public void cancelEpisode(Body body, String reason) {
        resetEpisodeState();
        releaseHeldKeys(body);
    }

    /**
     * Pure episode-state reset (server-safe, matrix-testable) — the client key-release half stays in
     * {@link #releaseHeldKeys(Body)}.
     */
    public void resetEpisodeState() {
        latched = false;
        prevAir = -1;
        heldLid = null;
        routeGoal = null;
        stalledSteps.clear();
    }

    /**
     * Test seam: route priority() readings through the given suppliers instead of {@code mc.player}, so the
     * dedicated-server arena can drive the real chain+scheduler.
     */
    public void sensorForTest(BooleanSupplier underwater, IntSupplier air) {
        this.underwaterForTest = underwater;
        this.airForTest = air;
    }

    /**
     * Decision core for the overhang lateral escape (live death #27) — pure and {@link WorldView}-only, so the headless
     * matrix test drives the exact logic with no client (same seam philosophy as {@link DrownEscapeGate}). Returns
     * {dx,dy,dz}, the first step toward the nearest cell the bot can surface from WHEN the current column is capped by
     * a solid lid, else null: deep/open water (caller floats pure-vertical) or capped-but-boxed-in with no open
     * neighbour in range (caller falls back to lid-break).
     */
    public static int[] lateralEscapeDir(WorldView w, int bx, int by, int bz) {
        return lateralEscapeScan(w, bx, by, bz).step();
    }

    /**
     * What the lateral scan found — {@link #lateralEscapeDir} is this, minus the half that only the log wants.
     *
     * @param step {dx,dy,dz} of the FIRST step of a route to open water, or null if there is none. Always one cell and
     *     always axis-aligned: a 0.6-wide player does not fit through the diagonal gap between two solid cells, so a
     *     diagonal "step" is a direction no player can travel.
     * @param goal the cell the route ends in, the bot's feet there and its eyes able to reach air; null with no route.
     * @param unreachable a column that CAN surface, within range, that no route reaches — or null when the scan found
     *     nothing at all. Both fields null is "boxed in, nothing anywhere"; this one set is "open water is right there,
     *     behind rock". The caller falls back to the lid-break either way, but a human reading a death needs to tell
     *     them apart, and until 2026-08-26 could not: the answer had to be dug out of the saved region file.
     */
    public record LateralEscape(int[] step, BlockPos goal, BlockPos unreachable) {}

    /**
     * The capped-column lateral decision, in full.
     *
     * <p><b>A route, not a radius.</b> This used to be "scan outward in Chebyshev rings, take the first column that can
     * surface" — a test on the DESTINATION alone, with nothing anywhere asking whether the bot can get there. It killed
     * the ladder of 2026-08-26 at rung 9: the bot in a 1×1 pocket at 81,59,82 under a dirt lid; the scan picked
     * 81,59,80, which genuinely can surface; 81,59,81, the one cell between them, is stone. The bot held
     * {@code forward} into that stone for 532 ticks at a horizontal speed of exactly 0.0000 and drowned. The picked
     * column was not even standable — its head cell 81,60,80 is stone too, so "can surface there" was answered for a
     * player that could never have been there.
     *
     * <p>Worse than useless: {@code step == null} is what sends the caller to the lid-break, the arm the class doc
     * calls always-escapable. A false-positive lateral target does not merely fail to help — it withholds the fallback.
     * See {@code a-fix-that-cannot-reach-its-own-occasion}.
     *
     * <p>So: breadth-first, bounded to {@link #LATERAL_SCAN_R} across and {@link #LATERAL_SCAN_DY} up or down, through
     * cells the PLAYER fits in — foot AND head, water or passable, non-hazard. Asking only the foot is how a one-block-
     * high crack reads as a corridor.
     *
     * <p>Up and down, because the arm steers both: it sinks on a held sneak and rises on a held jump. An air gap one
     * cell high over water is reached a level down, feet in the water and eyes in the gap; asked only at the bot's own
     * level, the gap's head cell is the block over it and the gap reads as no way out.
     */
    public static LateralEscape lateralEscapeScan(WorldView w, int bx, int by, int bz) {
        return lateralEscapeScan(w, bx, by, bz, Set.of());
    }

    /**
     * {@link #lateralEscapeScan(WorldView, int, int, int)} with no route leaving the bot's cell by {@code skipSteps},
     * the first steps a swim already stalled on; the cells past them stay reachable by another way.
     */
    public static LateralEscape lateralEscapeScan(WorldView w, int bx, int by, int bz, Set<Direction> skipSteps) {
        if (!cappedColumn(w, bx, by, bz)) {
            return NO_LATERAL;
        }
        final int span = 2 * LATERAL_SCAN_R + 1;
        final int o = LATERAL_SCAN_R;
        final int oy = LATERAL_SCAN_DY;
        boolean[][][] seen = new boolean[span][2 * oy + 1][span];
        int[][][][] firstStep = new int[span][2 * oy + 1][span][];
        Queue<int[]> queue = new ArrayDeque<>();
        seen[o][oy][o] = true;
        queue.add(new int[] {0, 0, 0});
        while (!queue.isEmpty()) {
            int[] cur = queue.poll();
            for (int[] s : STEPS) {
                int dx = cur[0] + s[0];
                int dy = cur[1] + s[1];
                int dz = cur[2] + s[2];
                boolean fromStart = cur[0] == 0 && cur[1] == 0 && cur[2] == 0;
                if (Math.max(Math.abs(dx), Math.abs(dz)) > LATERAL_SCAN_R
                        || Math.abs(dy) > LATERAL_SCAN_DY
                        || seen[dx + o][dy + oy][dz + o]
                        || (fromStart && skipSteps.contains(Direction.fromDelta(s[0], s[1], s[2])))) {
                    continue;
                }
                seen[dx + o][dy + oy][dz + o] = true;
                BlockPos cell = new BlockPos(bx + dx, by + dy, bz + dz);
                if (!bodyFits(w, cell.getX(), cell.getY(), cell.getZ())) {
                    continue;
                }
                // The first step of the route that reached here: our own step straight off the bot's cell, otherwise
                // whatever got us to the cell we came from.
                int[] step = fromStart ? s : firstStep[cur[0] + o][cur[1] + oy][cur[2] + o];
                firstStep[dx + o][dy + oy][dz + o] = step;
                if (breathableColumn(w, cell.getX(), cell.getY(), cell.getZ())) {
                    return new LateralEscape(step, cell, null);
                }
                queue.add(new int[] {dx, dy, dz});
            }
        }
        return new LateralEscape(null, null, firstBreathableInRange(w, bx, by, bz));
    }

    /**
     * A cell this PLAYER can occupy at this level: foot and head both open and neither a hazard. Two cells, because the
     * player is two tall — see {@code the-collision-box-is-not-the-cell}.
     */
    private static boolean bodyFits(WorldView w, int x, int y, int z) {
        return cellOpen(w, new BlockPos(x, y, z)) && cellOpen(w, new BlockPos(x, y + 1, z));
    }

    /**
     * Whether the body can sink to a floor below and still reach {@code lid} standing there: the first cell under the
     * feet that is not open water or air is the floor, and the lid must lie within {@link #LID_HOLD_ABOVE_EYE} of the
     * eye of a body standing on it. Asking only the cell right under the feet kept a body that floated to the top of a
     * pocket three tall afloat, digging at a fifth of the standing rate.
     */
    private static boolean lidReachableFromTheFloor(WorldView w, LivingEntity p, BlockPos lid) {
        BlockPos cell = new BlockPos(Mth.floor(p.getX()), Mth.floor(p.getY()) - 1, Mth.floor(p.getZ()));
        for (int depth = 0; depth < LID_HOLD_ABOVE_EYE + 2; depth++, cell = cell.below()) {
            if (!cellOpen(w, cell)) {
                double eye = cell.getY() + 1 + p.getEyeHeight();
                return lid.getY() - eye <= LID_HOLD_ABOVE_EYE;
            }
        }
        return false;
    }

    private static boolean cellOpen(WorldView w, BlockPos c) {
        return !w.isHazard(c) && (w.isWater(c) || w.isPassable(c));
    }

    /**
     * The old scan, kept for exactly one purpose: naming the column the bot could see and not reach, so a death record
     * says which of the two dead ends it was. Never steers anything.
     */
    private static BlockPos firstBreathableInRange(WorldView w, int bx, int by, int bz) {
        for (int r = 1; r <= LATERAL_SCAN_R; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    if (breathableColumn(w, bx + dx, by, bz + dz)) {
                        return new BlockPos(bx + dx, by, bz + dz);
                    }
                }
            }
        }
        return null;
    }

    /**
     * True iff a SOLID cap blocks this column's ascent to air: scanning up from just above the foot, the first
     * non-water cell is solid (or a hazard), not open air. Deep water (all water within the scan) is deliberately NOT
     * capped — floating up still reaches the surface, which is the pure-vertical case.
     */
    private static boolean cappedColumn(WorldView w, int x, int by, int z) {
        for (int y = by + 1; y <= by + SURFACE_SCAN_UP; y++) {
            BlockPos c = new BlockPos(x, y, z);
            if (!w.isWater(c)) {
                return !(w.isPassable(c) && !w.isHazard(c)); // first non-water: air ⇒ open, solid ⇒ capped
            }
            // still submerged: keep looking up
        }
        return false; // all water up the scan: deep, not capped
    }

    /**
     * True iff column (x,z) has a reachable open-air surface within the scan — the first non-water cell scanning up
     * from the bot's foot level is passable air. Used to pick a lateral escape target the bot can actually breathe in.
     */
    private static boolean breathableColumn(WorldView w, int x, int by, int z) {
        for (int y = by; y <= by + SURFACE_SCAN_UP; y++) {
            BlockPos c = new BlockPos(x, y, z);
            if (!w.isWater(c)) {
                return w.isPassable(c) && !w.isHazard(c);
            }
        }
        return false;
    }

    /**
     * Release exactly what OUR tick() drove, on the body it drove. Guarded on {@link #keysHeld} so an episode that
     * never actuated releases nothing.
     *
     * <p>The movement half self-releases — the body's commands are per-tick and an uncommanded tick falls back to the
     * real keybind — so the explicit jump(false) below is only belt-and-braces for the one tick between interrupt and
     * the next scheduler pass. The dig latch is genuinely LATCHED and its release is load-bearing.
     */
    private void releaseHeldKeys(Body body) {
        if (!keysHeld) {
            return;
        }
        keysHeld = false;
        if (body == null) {
            return;
        }
        body.commandJump(false);
        body.commandSneak(false); // a server body keeps the last sneak, and sneaking in water sinks it
        body.blockInteraction().ifPresent(b -> b.breakHold(false));
    }
}

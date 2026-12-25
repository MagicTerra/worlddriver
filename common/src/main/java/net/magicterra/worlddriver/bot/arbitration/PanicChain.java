package net.magicterra.worlddriver.bot.arbitration;

import static net.magicterra.worlddriver.config.Mod.LOG;

import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.behavior.CombatProcess;
import net.magicterra.worlddriver.bot.behavior.RetreatRoute;
import net.magicterra.worlddriver.bot.behavior.StepAway;
import net.magicterra.worlddriver.bot.world.SurvivalMath;
import net.magicterra.worlddriver.bot.world.ThreatScanner;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.config.ArbitrationConfig;
import net.magicterra.worlddriver.game.body.Body;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.phys.Vec3;

/**
 * Phase B top-priority reflex — a creeper is close enough to be lethal, so sprint away from it. A creeper's fuse is
 * ~1.5 s, too short for the pathfinder, so the run walks a {@link RetreatRoute}: a few cells flooded from the body's
 * own, never nearer the creeper, which follows a tunnel back the way it came. Outbids everything except the
 * water-bucket clutch. Gated on {@link ArbitrationConfig#autoDodge}.
 *
 * <p>Stands aside while a fight on a target deals with creepers itself: its footwork lets an unlit creeper into reach
 * and runs from a lit one, so a run from every creeper within the keep-distance would take the body from it every few
 * ticks while the creeper follows, and neither would finish.
 *
 * <p>With a shield in the offhand, a lit creeper whose fuse leaves too little to clear the blast, or one met cornered,
 * is braced against instead, as the fight's own escape does ({@link CombatProcess#outrunsBlast}): a shield raised
 * toward the blast blocks all of it, and a run begun too late takes it in the back.
 */
public final class PanicChain implements Chain {

    /** Whether a fight now deals with creepers on its own. */
    private final BooleanSupplier fightHandlesCreepers;

    /** The creeper this run braces against behind the shield, or -1; once begun, the brace is held to the blast. */
    private int bracingFor = -1;

    /** Every this many ticks of a run, one line saying where it heads and whether it moves. */
    private static final int LOG_EVERY = 4;

    /** Ticks a retreat is walked before it is planned again from where the body then stands. */
    private static final int REPLAN_TICKS = 20;

    /** Horizontal distance from a cell's middle at which the body counts as on it. */
    private static final double REACHED = 0.35;

    private int logTicks;

    /** The cells this run walks; empty when it has none. */
    private List<BlockPos> retreat = List.of();

    /** Index into {@link #retreat} of the cell the body heads for. */
    private int retreatStep;

    /** Ticks since {@link #retreat} was planned. */
    private int retreatAge;

    /** Creates the chain; {@code fightHandlesCreepers} says when a fight deals with creepers on its own. */
    public PanicChain(BooleanSupplier fightHandlesCreepers) {
        this.fightHandlesCreepers = fightHandlesCreepers;
    }

    @Override
    public String name() {
        return "panic";
    }

    @Override
    public float priority(Body body, WorldView w, BotState st) {
        if (!ArbitrationConfig.autoDodge
                || body == null
                || body.entity() == null
                || fightHandlesCreepers.getAsBoolean()) {
            return 0f;
        }
        return nearestCreeper(st) != null ? Priorities.PANIC : 0f;
    }

    @Override
    public void tick(Body body, WorldView w, BotState st) {
        Entity creeper = nearestCreeper(st);
        LivingEntity p = body.entity();
        if (creeper == null || p == null) {
            return;
        }
        Creeper lit = braceable(p, creeper);
        if (lit != null && (lit.getId() == bracingFor || !CombatProcess.outrunsBlast(lit, p.distanceTo(lit)))) {
            brace(body, p, lit);
            return;
        }
        lowerShield(body);
        Vec3 away = p.position().subtract(creeper.position()); // creeper → me
        if (away.x * away.x + away.z * away.z <= 1.0e-6) {
            body.releaseControls();
            return;
        }
        BlockPos next = nextRetreatCell(w, p, creeper);
        if (next != null) {
            BlockPos at = retreat.get(RetreatRoute.aim(w, p.position(), retreat, retreatStep));
            run(body, p, creeper, at.getX() + 0.5 - p.getX(), at.getZ() + 0.5 - p.getZ());
            body.commandJump(p.onGround() && next.getY() > p.getY() + 0.5);
            return;
        }
        // No cell leads away (open ground beyond the flood's reach, or a dead end): the heading closest to
        // straight away whose next cells are walkable and not lethal, never more than square to the creeper,
        // since a run back at it is the one way sure to end in the blast.
        double[] heading = StepAway.heading(w, p, creeper.position(), 2, 90.0);
        if (heading == null && lit != null) {
            brace(body, p, lit);
            return;
        }
        if (heading == null) {
            // Cornered: every heading steps into a lethal cell. Holding still and
            // eating the blast (a full-HP bot often survives a single creeper) beats
            // a guaranteed void/lava death. Face away, but do NOT sprint forward.
            body.releaseControls();
            if (logTicks++ % LOG_EVERY == 0) {
                LOG.info("[panic] cornered at {}, every way off is unsafe; holding still", p.blockPosition());
            }
            p.setYRot((float) (Math.toDegrees(Math.atan2(away.z, away.x)) - 90.0));
            p.setXRot(0f);
            return;
        }
        body.commandJump(false);
        run(body, p, creeper, heading[0], heading[1]);
    }

    /**
     * The next cell of the retreat this run walks, planned again only once it is walked, spent or blocked: a run that
     * chose afresh every tick swung between two headings in a tunnel and went nowhere.
     */
    private BlockPos nextRetreatCell(WorldView w, LivingEntity p, Entity creeper) {
        retreatAge++;
        // Steering straight at a later cell crosses the ones between off their middles; standing in one counts.
        BlockPos feet = p.blockPosition();
        for (int i = retreat.size() - 1; i > retreatStep; i--) {
            if (retreat.get(i).equals(feet)) {
                retreatStep = i;
                break;
            }
        }
        while (retreatStep < retreat.size() && reached(p, retreat.get(retreatStep))) {
            retreatStep++;
        }
        if (retreatStep >= retreat.size() || retreatAge > REPLAN_TICKS || !w.canStandAt(retreat.get(retreatStep))) {
            retreat = RetreatRoute.from(
                    w, p.blockPosition(), creeper.position(), SurvivalMath.survivableFall(p.getHealth()));
            retreatStep = 0;
            retreatAge = 0;
            if (!retreat.isEmpty()) {
                LOG.info(
                        "[panic] retreat of {} cells from {} to {}, creeper at {}",
                        retreat.size(),
                        p.blockPosition().toShortString(),
                        retreat.getLast().toShortString(),
                        creeper.blockPosition().toShortString());
            }
        }
        return retreatStep < retreat.size() ? retreat.get(retreatStep) : null;
    }

    /** On the cell: over its middle, and within a jump or a short drop of its floor. */
    private static boolean reached(LivingEntity p, BlockPos cell) {
        double dx = cell.getX() + 0.5 - p.getX();
        double dz = cell.getZ() + 0.5 - p.getZ();
        return dx * dx + dz * dz <= REACHED * REACHED && Math.abs(p.getY() - cell.getY()) <= 1.25;
    }

    /** Sprint along {@code heading}, a horizontal {x, z} of any length. */
    private void run(Body body, LivingEntity p, Entity creeper, double towardX, double towardZ) {
        double length = Math.max(1.0e-6, Math.sqrt(towardX * towardX + towardZ * towardZ));
        double[] heading = {towardX / length, towardZ / length};
        p.setYRot(StepAway.yawOf(heading));
        p.setXRot(0f);
        body.commandForward(1f);
        body.commandSprint(true);
        if (logTicks++ % LOG_EVERY == 0) {
            LOG.info(
                    "[panic] from {} at {} heading {},{} pos {},{},{} hCol={} onG={}",
                    creeper.getType().toShortString(),
                    hundredths(p.distanceTo(creeper)),
                    hundredths(heading[0]),
                    hundredths(heading[1]),
                    hundredths(p.getX()),
                    hundredths(p.getY()),
                    hundredths(p.getZ()),
                    p.horizontalCollision,
                    p.onGround());
        }
    }

    /**
     * {@code creeper} when it is lit and {@code p} can brace with a shield in the offhand; null otherwise. The use key
     * tries the main hand first, so that needs a hotbar slot whose item has no use of its own.
     */
    private static Creeper braceable(LivingEntity p, Entity creeper) {
        return creeper instanceof Creeper c
                        && c.getSwelling(1f) > 0f
                        && p.getOffhandItem().is(Items.SHIELD)
                        && idleSlot(p) >= 0
                ? c
                : null;
    }

    /** A hotbar slot whose item leaves the use key to the offhand, the selected one if it does; -1 when none does. */
    private static int idleSlot(LivingEntity p) {
        if (!(p instanceof Player player)) {
            return -1;
        }
        Inventory inv = player.getInventory();
        if (leavesUse(inv.getSelected())) {
            return inv.selected;
        }
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (leavesUse(inv.getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    private static boolean leavesUse(ItemStack stack) {
        return stack.isEmpty() || stack.getItem() instanceof TieredItem;
    }

    /** Stands facing {@code creeper} with the shield up; the head's yaw is the one a shield blocks by. */
    private void brace(Body body, LivingEntity p, Creeper creeper) {
        if (bracingFor != creeper.getId()) {
            bracingFor = creeper.getId();
            LOG.info(
                    "[panic] bracing behind the shield, creeper at {} swollen {}",
                    hundredths(p.distanceTo(creeper)),
                    hundredths(creeper.getSwelling(1f)));
        }
        body.releaseControls();
        float yaw = StepAway.yawOf(new double[] {creeper.getX() - p.getX(), creeper.getZ() - p.getZ()});
        p.setYRot(yaw);
        p.yHeadRot = yaw;
        p.yBodyRot = yaw;
        p.setXRot(0f);
        body.equipment().ifPresent(h -> {
            int slot = idleSlot(p);
            if (p instanceof Player player && slot != player.getInventory().selected) {
                h.setSelectedSlot(slot);
            }
            h.commandUseItem(true);
        });
    }

    /** Lowers the shield a brace raised; the use key is not among the controls a release lets go of. */
    private void lowerShield(Body body) {
        if (bracingFor >= 0) {
            bracingFor = -1;
            body.equipment().ifPresent(h -> h.commandUseItem(false));
        }
    }

    @Override
    public void onInterrupt(Body body, Chain by) {
        if (body != null) {
            body.releaseControls();
            lowerShield(body);
        }
        retreat = List.of();
    }

    @Override
    public void onResume() {
        // A retreat planned before the interruption starts from where the body no longer is.
        retreat = List.of();
    }

    private static String hundredths(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    /** The closest creeper within the keep-distance (or one already swelling a bit further out), else null. */
    private Entity nearestCreeper(BotState st) {
        ThreatScanner.Scan scan = st.threats.current();
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (ThreatScanner.Threat t : scan.threats()) {
            if (!t.type().endsWith("creeper")) {
                continue;
            }
            boolean close = t.distance() <= ArbitrationConfig.creeperKeepDistance;
            boolean swelling = t.creeperSwell() > 0f && t.distance() <= ArbitrationConfig.creeperKeepDistance + 3.0;
            if ((close || swelling) && t.distance() < bestDist) {
                best = t.entity();
                bestDist = t.distance();
            }
        }
        return best;
    }
}

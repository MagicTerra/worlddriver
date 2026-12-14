package net.magicterra.worlddriver.bot.arbitration;

import java.util.function.BooleanSupplier;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.world.ThreatScanner;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.config.ArbitrationConfig;
import net.magicterra.worlddriver.game.body.Body;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Phase B reflex — an arrow/trident/fireball is predicted to hit, so strafe perpendicular to its flight to step out of
 * the line. Outranked only by PanicChain (a creeper blast is the bigger threat) and the clutch. Gated on
 * {@link ArbitrationConfig#autoDodge}. (Dragon-breath cloud avoidance reuses this lane in Phase G; ThreatScanner
 * doesn't track AreaEffectClouds yet.)
 *
 * <p>Stands aside while a fight escapes a lit creeper, for the reason PanicChain outranks it: the blast is the bigger
 * threat. Taking the body from a fight braced behind its shield dropped the fight, and the run from the creeper that
 * took over turned the body's back to the blast with too little fuse left to clear it.
 *
 * <p>Stands aside too while the shield reflex holds a shield up, and where neither side has room to step into. A
 * sidestep turns the body square to the projectile, so a raised shield faces away from it; in a tunnel one block wide a
 * recorded run took every fireball a blaze shot that way, shield up, and turned into the wall each time.
 */
public final class DodgeChain implements Chain {

    /** Whether a fight is braced against a lit creeper or running from it now. */
    private final BooleanSupplier fightEscapesLitCreeper;

    /** Whether the shield reflex holds a shield up this tick. */
    private final BooleanSupplier shieldUp;

    /**
     * Creates the chain; {@code fightEscapesLitCreeper} says when a fight is escaping a lit creeper, {@code shieldUp}
     * when the shield reflex holds a shield up.
     */
    public DodgeChain(BooleanSupplier fightEscapesLitCreeper, BooleanSupplier shieldUp) {
        this.fightEscapesLitCreeper = fightEscapesLitCreeper;
        this.shieldUp = shieldUp;
    }

    @Override
    public String name() {
        return "dodge";
    }

    @Override
    public float priority(Body body, WorldView w, BotState st) {
        LivingEntity p = body == null ? null : body.entity();
        if (!ArbitrationConfig.autoDodge
                || p == null
                || fightEscapesLitCreeper.getAsBoolean()
                || shieldUp.getAsBoolean()) {
            return 0f;
        }
        ThreatScanner.Incoming in = imminent(p, st);
        return in != null && sidestep(p, w, in) != null ? Priorities.DODGE : 0f;
    }

    @Override
    public void tick(Body body, WorldView w, BotState st) {
        LivingEntity p = body.entity();
        if (p == null) {
            return;
        }
        ThreatScanner.Incoming in = imminent(p, st);
        Vec3 side = in == null ? null : sidestep(p, w, in);
        if (side == null) {
            return;
        }
        p.setYRot((float) (Math.toDegrees(Math.atan2(side.z, side.x)) - 90.0));
        p.setXRot(0f);
        body.commandForward(1f);
        body.commandSprint(true);
    }

    /**
     * The way to step out of {@code in}'s line: square to its horizontal flight, to the side with a cell to stand in a
     * block off; straight ahead for one coming down from above. Null where there is no such cell.
     */
    private static Vec3 sidestep(LivingEntity p, WorldView w, ThreatScanner.Incoming in) {
        Vec3 v = in.vel();
        double len = Math.hypot(v.x, v.z);
        if (len <= 1.0e-6) {
            Vec3 ahead = Vec3.directionFromRotation(0f, p.getYRot());
            return roomAt(p, w, ahead) ? ahead : null;
        }
        Vec3 left = new Vec3(-v.z / len, 0, v.x / len);
        if (roomAt(p, w, left)) {
            return left;
        }
        Vec3 right = left.scale(-1);
        return roomAt(p, w, right) ? right : null;
    }

    /** Whether the cell a block from the body along {@code dir} is open at the feet and head, on a floor. */
    private static boolean roomAt(LivingEntity p, WorldView w, Vec3 dir) {
        BlockPos cell = BlockPos.containing(p.getX() + dir.x, p.getY() + 0.01, p.getZ() + dir.z);
        return w.isPassable(cell) && w.isPassable(cell.above()) && w.isSolid(cell.below());
    }

    @Override
    public void onInterrupt(Body body, Chain by) {
        if (body != null) {
            body.releaseControls();
        }
    }

    @Override
    public void onResume() {
        // Stateless between bids: nothing to restore.
    }

    /** The soonest projectile predicted to hit, within the dodge radius. */
    private ThreatScanner.Incoming imminent(LivingEntity p, BotState st) {
        ThreatScanner.Scan scan = st.threats.current();
        Vec3 me = p.position();
        ThreatScanner.Incoming best = null;
        int bestT = Integer.MAX_VALUE;
        for (ThreatScanner.Incoming in : scan.projectiles()) {
            if (!in.willHit()) {
                continue;
            }
            if (in.pos().distanceToSqr(me)
                    > ArbitrationConfig.projectileDodgeRadius * ArbitrationConfig.projectileDodgeRadius) {
                continue;
            }
            if (in.ticksToImpact() < bestT) {
                best = in;
                bestT = in.ticksToImpact();
            }
        }
        return best;
    }
}

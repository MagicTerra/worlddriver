package net.magicterra.worlddriver.bot.behavior;

import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.config.BehaviorConfig;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.Equipment;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The bow and crossbow half of a fight: aim where the arrow will meet the target ({@link RangedShot}), keep
 * {@link BehaviorConfig#kiteDistance} by backing off along ground that holds ({@link StepAway}), and work the weapon. A
 * bow is drawn to full and let go once a shot reaches; a crossbow is held until loaded, let go, and pressed again to
 * fire. Holds the use key's state between ticks, so one per fight.
 */
final class RangedFight {

    /** A bow's draw at full power (vanilla). */
    private static final int BOW_FULL_DRAW = 20;

    /** Where vanilla spawns the arrow, below the eye. */
    private static final double ARROW_DROP_FROM_EYE = 0.1;

    /** The pitch held while the target is beyond every arc: up, so the shot is nearly ready once it comes in reach. */
    private static final float OUT_OF_REACH_PITCH = -30f;

    /** Cells of footing the way back is judged over. */
    private static final int BACK_OFF_CELLS = 2;

    /** How far off straight away the way back may turn to keep its footing. */
    private static final double BACK_OFF_TURN = 135.0;

    /**
     * Ticks a press may go unanswered before the key is let up to press again: the client starts a use a tick after its
     * key, and a press that a crossbow's shot or a refused draw used up leaves nothing in hand to answer.
     */
    private static final int UNANSWERED_PRESS = 3;

    private boolean pressed; // the use key as last commanded

    private int unanswered; // ticks the key has been down with no use running

    /** Whether the main hand holds a bow or crossbow with something to shoot from it. */
    static boolean ready(Player p) {
        ItemStack stack = p.getMainHandItem();
        boolean crossbow = stack.getItem() instanceof CrossbowItem;
        return crossbow && CrossbowItem.isCharged(stack)
                || (crossbow || stack.getItem() instanceof BowItem)
                        && !p.getProjectile(stack).isEmpty();
    }

    /** One tick against {@code target}, {@code dist} away. True on the tick it shoots. */
    boolean tick(Body a, Player p, WorldView w, Equipment hands, Entity target, double dist) {
        ItemStack stack = p.getMainHandItem();
        boolean crossbow = stack.getItem() instanceof CrossbowItem;
        boolean aimed = aim(p, target, crossbow);
        p.setSprinting(false);
        float[] move = {0f, 0f};
        if (dist < BehaviorConfig.kiteDistance - 1.0) {
            double[] away = StepAway.heading(w, p, target.position(), BACK_OFF_CELLS, BACK_OFF_TURN);
            if (away != null) {
                move = CombatProcess.bodyFrame(p, away); // after the aim: the frame is the body's new yaw
            }
        } else if (dist > BehaviorConfig.kiteDistance + 2.0 || !aimed) {
            move = new float[] {0f, 1f};
        }
        CombatProcess.footedMove(a, p, w, move[0], move[1]);

        boolean shoots;
        boolean press;
        if (crossbow && CrossbowItem.isCharged(stack)) {
            shoots = aimed && !pressed; // a crossbow fires on the press itself
            press = shoots;
        } else if (p.isUsingItem()) {
            int full = crossbow ? CrossbowItem.getChargeDuration(stack, p) : BOW_FULL_DRAW;
            boolean done = p.getTicksUsingItem() >= full;
            // A crossbow loads on the let-go; a bow looses on it, so only when the shot reaches.
            shoots = done && aimed && !crossbow;
            press = !(done && (crossbow || aimed));
        } else {
            shoots = false;
            press = !pressed || ++unanswered < UNANSWERED_PRESS;
        }
        if (!press || p.isUsingItem()) {
            unanswered = 0;
        }
        hands.commandUseItem(press);
        pressed = press;
        return shoots;
    }

    /**
     * Points the body where the arrow meets {@code target}; false when no arc reaches it, which faces it pitched up
     * instead. Snapped, as the release reads the rotation on the same tick.
     */
    private static boolean aim(Player p, Entity target, boolean crossbow) {
        Vec3 from = new Vec3(p.getX(), p.getEyeY() - ARROW_DROP_FROM_EYE, p.getZ());
        Vec3 to = new Vec3(target.getX(), target.getY(0.5), target.getZ());
        Vec3 walk = new Vec3(
                target.getX() - target.xo,
                target.onGround() ? 0.0 : target.getY() - target.yo,
                target.getZ() - target.zo);
        // A bow's arrow takes on the shooter's movement, a crossbow's does not.
        Vec3 own = p.getKnownMovement();
        Vec3 carried = crossbow ? Vec3.ZERO : new Vec3(own.x, p.onGround() ? 0.0 : own.y, own.z);
        double speed = crossbow ? RangedShot.CROSSBOW_SPEED : RangedShot.BOW_SPEED;
        float[] shot = RangedShot.solve(from, to, walk, carried, speed);
        float yaw = shot != null ? shot[0] : (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
        p.setYRot(yaw);
        p.yHeadRot = yaw;
        p.yBodyRot = yaw;
        p.setXRot(shot != null ? shot[1] : OUT_OF_REACH_PITCH);
        return shot != null;
    }
}

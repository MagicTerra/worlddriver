package net.magicterra.worlddriver.bot.control.act;

import java.util.Set;
import net.magicterra.worlddriver.bot.rules.Move;
import net.magicterra.worlddriver.game.body.Body;
import net.minecraft.world.entity.LivingEntity;

/**
 * The walk without the view: while a caller holds the look elsewhere, the navigator still decides each tick with its
 * own heading on the body, then hands the head back to the held look and presses the keys that carry the body along the
 * same bearing from there. Its own heading is kept here between ticks, so the phases that read the body's yaw across
 * ticks (the heading smoothing, the step-up's heading check) see the walk's heading, not the look's.
 *
 * <p>Only a step taken by walking keeps its bearing through the keys alone: level ground, a step down or a fall, one
 * block up. A step that digs, places, leaps or swims, and a controller that takes the look or the move, aims the body
 * itself, so on those ticks the walk keeps the view.
 */
public final class ViewApart {

    /** The moves a body takes with the keys alone, whatever way it faces; a fall is named by its drop. */
    private static final Set<String> WALKED = Set.of("walk", "diag", "stepUp", "diagUp", "stepDown", "diagDown");

    /**
     * The least forward key, out of a full press, with which a player starts a sprint; a walk faced further off its way
     * does not sprint, as a player's would not.
     */
    private static final float SPRINT_FORWARD = 0.8f;

    private float ownYaw;

    private float ownPitch;

    private boolean handedBack;

    /** Start of a walking tick: put the walk's own heading back on the body if the last tick handed the head away. */
    public void resume(LivingEntity e) {
        if (handedBack && e != null) {
            turn(e, ownYaw, ownPitch);
        }
        handedBack = false;
    }

    /** Whether the walk keeps its bearing through the keys alone on {@code edge}, null when it has none to take. */
    public static boolean walked(Move.Edge edge) {
        if (edge == null) {
            return true;
        }
        if (!edge.toBreak.isEmpty() || !edge.toPlace.isEmpty() || edge.move == null) {
            return false;
        }
        return WALKED.contains(edge.move) || edge.move.startsWith("fall") && !edge.move.startsWith("fallWater");
    }

    /**
     * End of a walking tick that may give the view up: keep the walk's heading, turn {@code frame}'s move into a push
     * from the held look at {@code yaw} and {@code pitch}, and face it. Lets go of a sprint the turned keys could not
     * start.
     */
    public void handBack(InputFrame frame, Body body, float yaw, float pitch) {
        LivingEntity e = body.entity();
        if (e == null) {
            return;
        }
        ownYaw = e.getYRot();
        ownPitch = e.getXRot();
        boolean pushMoves = frame.hasPush() && (!frame.hasForward() || frame.pushLast() || e.level().isClientSide);
        if (frame.hasPush() || frame.hasForward()) {
            double[] move = frame.worldMove(ownYaw, pushMoves);
            frame.replaceMove(yaw, move[0], move[1]);
            if (frame.pushFor(yaw)[1] < SPRINT_FORWARD) {
                body.commandSprint(false);
            }
        }
        turn(e, yaw, pitch);
        handedBack = true;
    }

    /** Forget the walk's heading, as a new walk starts from where the body faces. */
    public void reset() {
        handedBack = false;
    }

    private static void turn(LivingEntity e, float yaw, float pitch) {
        e.setYRot(yaw);
        e.yHeadRot = yaw;
        e.setXRot(pitch);
    }
}

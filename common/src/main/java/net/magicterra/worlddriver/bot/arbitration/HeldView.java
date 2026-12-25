package net.magicterra.worlddriver.bot.arbitration;

import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.behavior.HoldLookProcess;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import net.minecraft.world.entity.LivingEntity;

/**
 * The view's own order and when it gets the head. The look is worked out before the body's task runs, so a walk can
 * steer under it; it is put on the head after the task, when the walk handed the head over or no task ran. Any other
 * task aims the body for work of its own (a dig, a placement, a shot), and the look waits for it to finish.
 */
public final class HeldView {

    /** The held look, or nothing. */
    public final SideChannel channel = new SideChannel();

    /**
     * Before the task: run the held look and tell the walk where it looks this tick. With the shield up the look
     * yields: a shield blocks only what it faces, and the reflex that raised it has turned the body to the threat.
     */
    public void before(Body body, WorldView w, BotState st, boolean shieldRaised) {
        channel.tick(body, w, st);
        float[] look = null;
        if (channel.process() instanceof HoldLookProcess h) {
            h.yielded(shieldRaised);
            look = shieldRaised ? null : h.aim();
        }
        w.signals().heldLook = look;
    }

    /** After the task: face the held look unless the task {@code taskRan} kept the head for itself. */
    public void after(Body body, WorldView w, boolean taskRan) {
        float[] look = w.signals().heldLook;
        LivingEntity p = body.entity();
        if (look == null || p == null || !(channel.process() instanceof HoldLookProcess h)) {
            return;
        }
        boolean kept = taskRan && !w.signals().viewGiven;
        h.yielded(kept);
        if (!kept) {
            p.setYRot(look[0]);
            p.yHeadRot = look[0];
            p.setXRot(look[1]);
        }
    }
}

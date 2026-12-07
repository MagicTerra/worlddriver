package net.magicterra.worlddriver.bot.behavior;

import static net.magicterra.worlddriver.game.body.BotUtil.smoothAngle;

import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.HandVerbs;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Keeps the view on an entity, a block or fixed angles beside the body's task, as a player looks back at what follows
 * them while they walk away. Each tick it works out where to look and turns there at the smooth-look rate; it does not
 * turn the head itself, because the task that ticks after it may need the head for a step of its own. The bot faces the
 * look once the task has had its turn (see {@code BotBrain}).
 */
public final class HoldLookProcess implements BotProcess {

    /** Why it let go. */
    public enum End {
        TICKS,
        TARGET_GONE
    }

    private final Integer entityId; // null when it looks at a block or at angles

    private final BlockPos pos; // null when it looks at an entity or at angles

    private final float yaw;

    private final float pitch;

    private final int maxTicks; // 0: no limit

    private int ticks;

    private End end;

    private float[] aim;

    private volatile boolean yielded;

    /**
     * Looks at {@code entityId}, else at {@code pos}, else at {@code yaw} and {@code pitch}; 0 ticks holds for good.
     */
    public HoldLookProcess(Integer entityId, BlockPos pos, float yaw, float pitch, int maxTicks) {
        this.entityId = entityId;
        this.pos = pos;
        this.yaw = yaw;
        this.pitch = pitch;
        this.maxTicks = maxTicks;
    }

    @Override
    public String kind() {
        return "holdLook";
    }

    @Override
    public boolean viewOnly() {
        return true;
    }

    @Override
    public void attach(BotState st) {
        // No slot: it reports through its action.
    }

    /** The entity it watches, or null. */
    public Integer entityId() {
        return entityId;
    }

    /** The block it watches, or null. */
    public BlockPos pos() {
        return pos;
    }

    /** Ticks it held the view. */
    public int heldTicks() {
        return ticks;
    }

    /** Why it let go, or null while it holds. */
    public End end() {
        return end;
    }

    /** This tick's look, {yaw, pitch}, or null before the first tick. */
    public float[] aim() {
        return aim;
    }

    /** Whether the body's task faced its own way on the last tick. Safe off the tick thread. */
    public boolean yielded() {
        return yielded;
    }

    /** Records whether the body's task faced its own way this tick. */
    public void yielded(boolean v) {
        yielded = v;
    }

    @Override
    public String failure() {
        return null; // every end is a success that says why in its result
    }

    @Override
    public boolean tick(Body a, WorldView w, BotState st) {
        LivingEntity self = a.entity();
        if (self == null) {
            end = End.TARGET_GONE;
            return true;
        }
        float[] target;
        if (entityId != null) {
            Entity t = self.level().getEntity(entityId);
            if (!HandVerbs.watchable(self, t)) {
                end = End.TARGET_GONE;
                return true;
            }
            Vec3 eye = t.getEyePosition();
            target = HandVerbs.anglesTo(self.getEyePosition(), eye.x, eye.y, eye.z);
        } else if (pos != null) {
            target = HandVerbs.anglesTo(self.getEyePosition(), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        } else {
            target = new float[] {yaw, pitch};
        }
        if (maxTicks > 0 && ticks >= maxTicks) {
            end = End.TICKS;
            return true;
        }
        ticks++;
        aim = new float[] {smoothAngle(self.getYRot(), target[0]), smoothAngle(self.getXRot(), target[1])};
        return false;
    }
}

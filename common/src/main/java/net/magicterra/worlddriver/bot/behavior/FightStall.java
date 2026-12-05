package net.magicterra.worlddriver.bot.behavior;

import net.minecraft.world.entity.LivingEntity;

/**
 * Whether a fight is getting anywhere with its target: a hit on it, or a step closer to it, within {@link #TICKS}. A
 * player in a pit with two zombies on a ledge two blocks up stood under them for almost four minutes, each side out of
 * the other's reach, and the walk the fight had suspended never came back.
 */
final class FightStall {

    /** Ticks without a hit or a step closer after which the fight leaves its target alone. */
    static final int TICKS = 200;

    /** How much nearer counts as a step closer. */
    private static final double CLOSER = 0.5;

    private int target = -1;

    private double nearest;

    private float health;

    private int still;

    /** Notes a tick on {@code foe} at {@code distance}; true once it has gone {@link #TICKS} without either. */
    boolean stalled(LivingEntity foe, double distance) {
        boolean progress = foe.getId() != target || foe.getHealth() < health || distance < nearest - CLOSER;
        if (foe.getId() != target) {
            target = foe.getId();
            nearest = distance;
        }
        health = foe.getHealth();
        if (progress) {
            nearest = Math.min(nearest, distance);
            still = 0;
            return false;
        }
        return ++still >= TICKS;
    }
}

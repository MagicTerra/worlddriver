package net.magicterra.worlddriver.bot.world;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/**
 * The damage of a fall the body's health does not show yet: the fall it is in, or the one it has just landed from. The
 * checks that ask whether a drop would kill ask with {@link #health}, the health once that damage is counted.
 *
 * <p>A body in the air has not paid for its fall. A client's own player has not either for a tick or more after it
 * lands: its fall distance is back to zero at once, but its health only drops when the server's health packet arrives.
 * Read by either, a body that a fall costing 10 of its 20 health had brought onto a ledge judged a shaft beside it by
 * 20 health, survivable, and a recovery hop took it in.
 *
 * <p>One per bot, held by its {@link WorldView}; the bot calls {@link #observe} once a tick before anything moves it.
 */
public final class LandingDamage {

    /**
     * How long a landing's damage is counted while the health has not dropped: well past a health packet's way back
     * from a server, and short enough that a landing which cost nothing (a hay bale, a slime block) is forgotten in a
     * second.
     */
    static final int LANDED_TICKS = 20;

    /** How far below the body a floor is looked for; a fall deeper than this kills anything without help. */
    private static final int FLOOR_SCAN = 64;

    private float damage;

    private float healthBefore;

    private int landedTicks;

    /** Read the body once, at the top of its tick. */
    public void observe(LivingEntity p, WorldView world) {
        if (p == null || p.isInWater()) {
            damage = 0f; // water ends a fall without damage
            return;
        }
        if (!p.onGround() && p.fallDistance > 0f) {
            falling(p.getHealth(), landingCost(p, world));
        } else {
            standing(p.getHealth());
        }
    }

    /** The body's health once the fall in progress, or the one it has just landed from, is counted. */
    public float health(LivingEntity p) {
        return health(p.getHealth());
    }

    /** {@code health} less the damage not yet taken off it. */
    float health(float health) {
        return Math.max(0f, health - damage);
    }

    /** A tick in the air, falling: landing now would cost {@code cost}. */
    void falling(float health, float cost) {
        damage = cost;
        healthBefore = health;
        landedTicks = 0;
    }

    /**
     * A tick not falling. The damage counted for the last fall stays until the health shows a loss, which is the damage
     * arriving, or until {@link #LANDED_TICKS} have passed. A hop in that time keeps it too: rising, the fall distance
     * is zero, and the health still has not dropped.
     */
    void standing(float health) {
        if (damage > 0f && (health < healthBefore || ++landedTicks > LANDED_TICKS)) {
            damage = 0f;
        }
    }

    /** What landing on the floor below would cost, from the fall so far and the drop still to go. */
    private static float landingCost(LivingEntity p, WorldView world) {
        if ((p instanceof Player player && player.getAbilities().mayfly)
                || p.getType().is(EntityTypeTags.FALL_DAMAGE_IMMUNE)) {
            return 0f;
        }
        BlockPos foot = BlockPos.containing(p.getX(), p.getY(), p.getZ());
        double drop = FLOOR_SCAN;
        for (int down = 1; down <= FLOOR_SCAN; down++) {
            BlockPos cell = foot.below(down);
            if (world.isWater(cell)) {
                return 0f;
            }
            if (world.isSolid(cell)) {
                drop = Math.max(0.0, p.getY() - (cell.getY() + 1));
                break;
            }
        }
        return SurvivalMath.fallDamage(
                p.fallDistance + (float) drop,
                p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE),
                p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER));
    }
}

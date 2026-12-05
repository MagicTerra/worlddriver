package net.magicterra.worlddriver.bot.behavior;

import net.magicterra.worlddriver.bot.world.ThreatScanner;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.EnderMan;

/**
 * Which mobs an {@code autoFight} answers. With no anchor it only hits back: a mob that hit the bot, or one close by
 * that can see it, and the fight stays within {@link #RADIUS} of where it began. Chasing whatever scored as a threat
 * dug a shaft after a zombie seventeen blocks down and swam to a creeper twenty-eight blocks off, with a walk the fight
 * had suspended waiting the whole time.
 */
public final class HitBack {

    /** How far from where it began a fight that only hits back may go. */
    public static final double RADIUS = 6.0;

    /** A mob this close that can see the bot is about to hit it. */
    private static final double CLOSE = 4.5;

    private HitBack() {}

    /** Whether {@code t} is upon the bot: it hit the bot nearby, or it is close and can see the bot. */
    public static boolean presses(LivingEntity p, ThreatScanner.Threat t) {
        if (calm(p, t) || t.distance() > RADIUS) {
            return false;
        }
        return t.attackedMe() || t.canSeeMe() && t.distance() <= CLOSE;
    }

    /**
     * A neutral mob that is not after the bot, left alone by any autoFight: an enderman hit first brings its
     * teleporting fight on a bot that was only walking past. A client sees an enderman's anger, but not another neutral
     * mob's, which counts once it lands a hit.
     */
    public static boolean calm(LivingEntity p, ThreatScanner.Threat t) {
        if (t.attackedMe() || !(t.entity() instanceof NeutralMob neutral)) {
            return false;
        }
        if (t.entity() instanceof EnderMan enderman) {
            return !enderman.isCreepy();
        }
        return p.level().isClientSide || !neutral.isAngryAt(p);
    }
}

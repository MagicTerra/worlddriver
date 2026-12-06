package net.magicterra.worlddriver.bot.behavior;

import static net.magicterra.worlddriver.config.Mod.LOG;
import static net.magicterra.worlddriver.game.observe.RegistryIds.typeId;

import java.util.List;
import net.magicterra.worlddriver.bot.world.ThreatScanner;
import net.magicterra.worlddriver.config.BehaviorConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

/**
 * Logs once when a fight stays within reach of a hostile mob with a full cooldown and swings at nothing, with what the
 * fight did on the last of those ticks. A bot was bitten to death by a spider in reach for fourteen seconds without a
 * swing, and nothing the fight logged told which of its branches had held the swing back.
 */
final class SwingWatch {

    static final int TICKS = 20;

    private static final double REACH_SLACK = 0.4;

    private int idle;

    /** One fight tick: {@code swung} when it swung, {@code why} what it did instead, {@code lockedId} its target. */
    void tick(Player p, ThreatScanner.Scan scan, boolean swung, String why, Integer lockedId) {
        double reach = BehaviorConfig.combatReach + REACH_SLACK;
        // Read from the level, not the scan: a mob the scan leaves out is one of the answers this line is for.
        List<LivingEntity> close = p.level()
                .getEntitiesOfClass(
                        LivingEntity.class,
                        p.getBoundingBox().inflate(reach),
                        e -> e instanceof Enemy && e.isAlive() && p.distanceTo(e) <= reach);
        if (swung || close.isEmpty() || p.getAttackStrengthScale(0.5f) < 1f) {
            idle = 0;
            return;
        }
        if (++idle != TICKS) {
            return;
        }
        LivingEntity near = close.get(0);
        for (LivingEntity e : close) {
            near = p.distanceTo(e) < p.distanceTo(near) ? e : near;
        }
        LivingEntity mob = near;
        boolean scanned = scan.threats().stream().anyMatch(t -> t.entity() == mob);
        LOG.info(
                "[combat] {} ticks in reach of {} {} at {} blocks with a full cooldown and no swing: last tick {};"
                        + " target={} inScan={} onGround={} using={} hand={}",
                TICKS,
                typeId(mob),
                mob.getId(),
                String.format(java.util.Locale.ROOT, "%.1f", p.distanceTo(mob)),
                why,
                lockedId,
                scanned,
                p.onGround(),
                p.isUsingItem(),
                BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem()));
    }
}

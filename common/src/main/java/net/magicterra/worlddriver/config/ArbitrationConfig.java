package net.magicterra.worlddriver.config;

import net.magicterra.worlddriver.api.methods.setting.ArbitrationSettings;

/**
 * Settings read by the scheduler and its chains ({@code bot/arbitration}). Each sits in the lowest layer that reads it;
 * {@link BotConfig} enumerates, persists and pins them all.
 */
public final class ArbitrationConfig {

    /**
     * Phase B movement-channel reflex: dodge incoming projectiles / creeper blast / dragon-breath clouds (PanicChain +
     * DodgeChain). Off by default.
     */
    public static volatile boolean autoDodge = ArbitrationSettings.DEFAULTS.autoDodge();

    /**
     * A creeper within this many blocks (and swelling) makes PanicChain sprint the bot away from it. ~3.5 = just
     * outside the lethal blast core.
     */
    public static volatile double creeperKeepDistance = ArbitrationSettings.DEFAULTS.creeperKeepDistance();

    /** Radius within which an incoming projectile predicted to hit triggers a DodgeChain sidestep. */
    public static volatile double projectileDodgeRadius = ArbitrationSettings.DEFAULTS.projectileDodgeRadius();

    /**
     * ACTIVE-process drowning-escape reflex chain (gap#76, live death #25): {@code DrownEscapeChain} (priority 500)
     * PREEMPTS the movement channel when the bot is underwater with {@code air <= drownEscapeAirThreshold} and floats
     * it straight up (pure vertical — hold jump, zero horizontal/turn; breaks a solid lid overhead when
     * {@link WorldConfig#allowBreak} allows). Complements gap#70's idle-only
     * {@link BehaviorConfig#autoFloatWhenDrowning}: that one deliberately never runs under an active process, and the
     * in-process {@code AutoSwim.tick} backstop shares the input channel with the process, whose per-tick dig/steer
     * drive suppresses it — live death #25 had mine still breaking blocks on the tick the bot drowned. Default ON: it
     * saves the bot's life and touches nothing but its own vertical motion.
     */
    public static volatile boolean autoDrownEscape = ArbitrationSettings.DEFAULTS.autoDrownEscape();

    /**
     * Air-supply level (ticks) at/above which {@code DrownEscapeChain} releases the channel back to the preempted task
     * — WIDE hysteresis above the 100 entry so the latch cannot oscillate around the trigger threshold (the frail-gate
     * no-hysteresis precedent). The gate also releases early once the head is OUT of the water and air is measurably
     * recovering. Values above vanilla max 300 are clamped by the gate. gap#76.
     */
    public static volatile int drownEscapeReleaseAir = ArbitrationSettings.DEFAULTS.drownEscapeReleaseAir();

    /**
     * Gap#68-②: HP at or below which {@link net.magicterra.worlddriver.bot.arbitration.CombatChain#frailBlocked} fails
     * a {@code mc.bot.combat} order loudly (lastError) unless the caller passes {@code force:true}. The gate is read
     * every tick the order bids, so a fight whose health drops to it mid-swing ends there too.
     */
    public static volatile float combatFrailThreshold = (float) ArbitrationSettings.DEFAULTS.combatFrailThreshold();

    /** How many blocks straight down the bunker digs before sealing the roof (mc.bot.bunker). */
    public static volatile int bunkerDepth = ArbitrationSettings.DEFAULTS.bunkerDepth();

    // Last, after every field above: see BotConfig.initialize.
    static {
        BotConfig.initialize();
    }

    private ArbitrationConfig() {}
}

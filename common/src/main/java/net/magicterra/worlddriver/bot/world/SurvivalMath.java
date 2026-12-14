package net.magicterra.worlddriver.bot.world;

/** Pure survival arithmetic shared by HazardField + reflexes. No Minecraft client types. */
public final class SurvivalMath {
    private SurvivalMath() {}

    /**
     * Max fall distance (blocks) the player survives from current health. Vanilla: fall damage = max(0,
     * floor(fallDistance) - 3). So survivable when fallDistance - 3 < health, i.e. distance < health + 3.
     * featherFalling/jump-boost ignored for v1 (conservative). Returns an int block count (floor).
     */
    public static int survivableFall(float health) {
        if (health <= 0f) {
            return 0;
        }
        // distance d survivable iff d - 3 < health  ->  d < health + 3
        int d = (int) Math.floor(health) + 3 - 1;
        return Math.max(0, d);
    }

    /**
     * Vanilla's damage for landing from {@code distance} blocks on an ordinary floor: the distance past
     * {@code safeDistance}, times {@code multiplier}, rounded up. Both come from the body's attributes (3 and 1 unless
     * something changed them); armour and enchantments are left out, so this is never less than the damage taken.
     */
    public static float fallDamage(float distance, double safeDistance, double multiplier) {
        return (float) Math.max(0.0, Math.ceil((distance - safeDistance) * multiplier));
    }
}

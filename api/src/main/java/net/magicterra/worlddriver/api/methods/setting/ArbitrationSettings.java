package net.magicterra.worlddriver.api.methods.setting;

import com.google.gson.JsonObject;
import net.magicterra.worlddriver.api.schema.ApiTypes;
import net.magicterra.worlddriver.api.schema.annotation.Default;
import net.magicterra.worlddriver.api.schema.annotation.Doc;
import net.magicterra.worlddriver.api.schema.annotation.Range;

/**
 * The arbitration layer's keys of {@code mc.bot.setting}, one component each. A component is named as the field that
 * holds the key, and {@code @Wire} gives the key where the two differ. {@link #DEFAULTS} holds every default, and each
 * field starts from it; a key with no field of its own is optional and has none.
 */
public record ArbitrationSettings(
        @Doc("Blocks to dig straight down before sealing.") @Default("2") @Range(min = 1, max = 5)
        int bunkerDepth,

        @Doc(
                "Run from a creeper about to blow up, and sidestep incoming projectiles. A lit creeper too close to outrun "
                        + "is braced against behind a shield in the offhand instead. While a fight has a target, its own "
                        + "creeper escape (combatCreeperEscape) deals with creepers, and no sidestep takes the bot from it "
                        + "while a creeper is lit. A sidestep is taken only into a cell with room to stand in, and never "
                        + "while autoShield holds a shield up: turned sideways, the shield blocks nothing.")
        @Default("false")
        boolean autoDodge,

        @Doc("A swelling creeper this close makes the bot sprint away.") @Default("3.5") @Range(min = 1, max = 16)
        double creeperKeepDistance,

        @Doc("An incoming projectile predicted to hit within this triggers a sidestep.")
        @Default("12.0")
        @Range(min = 1, max = 32)
        double projectileDodgeRadius,

        @Doc("ACTIVE-process drowning reflex (DrownEscapeChain, priority 500): underwater with air <= "
                + "drownEscapeAirThreshold PREEMPTS the running process (mine/goto/...) and floats straight up — "
                + "pure vertical, breaks a solid lid overhead when allowBreak is on — until air >= "
                + "drownEscapeReleaseAir or the head surfaces and air recovers. Complements the idle-only "
                + "autoFloatWhenDrowning (gap#76)")
        @Default("false")
        boolean autoDrownEscape,

        @Doc("Air ticks at/above which DrownEscapeChain hands the channel back (wide hysteresis; values >300 clamp "
                + "to vanilla max)")
        @Default("280")
        int drownEscapeReleaseAir,

        @Default("6.0") double combatFrailThreshold) {

    public static final ArbitrationSettings DEFAULTS =
            ApiTypes.record(ArbitrationSettings.class).decode(new JsonObject());
}

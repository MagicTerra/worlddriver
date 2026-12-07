package net.magicterra.worlddriver.application.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;

/**
 * Respawns from the death screen without going through its widget tree: vanilla's Respawn button calls these two
 * methods exactly. A client affordance, since the death screen is the client's. Stateless.
 */
final class AutoRespawn {
    private AutoRespawn() {}

    /** The autoRespawn setting's tick. Idempotent on transient ticks where mc.screen briefly isn't DeathScreen yet. */
    static void tick(Minecraft mc) {
        respawn(mc);
    }

    /** Presses Respawn; false when no death screen is open. */
    static boolean respawn(Minecraft mc) {
        if (!(mc.screen instanceof DeathScreen) || mc.player == null) {
            return false;
        }
        mc.player.respawn();
        mc.setScreen(null);
        return true;
    }
}

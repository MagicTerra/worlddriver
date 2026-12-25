package net.magicterra.worlddriver.application.client;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * The server's word that the client's player died, kept until the next client tick reads it. With the
 * {@code doImmediateRespawn} game rule no death screen opens, and the player may be a new one by that tick. Written and
 * read on the client's main thread. {@code entity} is the id the dead player had, which a respawn keeps: the id alone
 * does not tell one death from the next.
 */
public record DeathNotice(BlockPos at, Component message, int entity) {

    private static DeathNotice pending;

    /** Keeps a death at {@code at} with the server's death message, of the player whose id was {@code entity}. */
    public static void record(BlockPos at, Component message, int entity) {
        pending = new DeathNotice(at, message, entity);
    }

    /** The death since the last call, or null. */
    static DeathNotice take() {
        DeathNotice notice = pending;
        pending = null;
        return notice;
    }
}

package net.magicterra.worlddriver.bot.behavior;

import java.util.HashMap;
import java.util.Map;

/**
 * Whether putting a creeper's fuse out once more gets a fight anywhere. A creeper the bot can come near but not hit, on
 * a ledge or behind a fence, lights again on every walk in, and a fight that put it out each time would never end.
 */
final class DefuseRounds {

    /** How many times the fight puts one creeper's fuse out without a hit on it in between before it lets it go off. */
    static final int LIMIT = 4;

    private final Map<Integer, Integer> rounds = new HashMap<>(); // by creeper, since the last hit on it

    private final Map<Integer, Float> healths = new HashMap<>(); // by creeper, when last seen

    private int creeper = -1;

    private boolean underWay; // the fuse of creeper is being put out

    /**
     * Notes a tick on {@code id}, before anything is done about its fuse; false when it is {@code burning} and has been
     * put out {@link #LIMIT} times for nothing.
     */
    boolean allows(int id, float healthNow, boolean burning) {
        Float before = healths.put(id, healthNow);
        if (before != null && healthNow < before) {
            rounds.remove(id);
        }
        underWay &= id == creeper && burning;
        creeper = id;
        return !burning || underWay || rounds.getOrDefault(id, 0) < LIMIT;
    }

    /** The bot runs to put out the burning fuse of {@code id}; the same fuse counts once. */
    void begin(int id) {
        if (!underWay) {
            rounds.merge(id, 1, Integer::sum);
        }
        underWay = true;
    }
}

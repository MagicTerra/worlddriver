package net.magicterra.worlddriver.application.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.magicterra.worlddriver.api.methods.client.ClientContracts.ClientKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/**
 * The key bindings a recording reads: which are down and how often each went down, read once a client tick. Counted
 * here rather than by whoever polls, since a poll at twenty a second skips ticks and a press seen by no poll would be
 * lost. Client thread only.
 */
public final class KeyLog {

    private static final String[] NAMES = {
        "forward",
        "back",
        "left",
        "right",
        "jump",
        "sneak",
        "sprint",
        "attack",
        "use",
        "drop",
        "swapOffhand",
        "inventory",
        "pickItem"
    };

    private static final boolean[] DOWN = new boolean[NAMES.length];

    private static final int[] PRESSES = new int[NAMES.length];

    private KeyLog() {}

    /** Reads every binding at the end of a client tick. */
    public static void tick(Minecraft mc) {
        KeyMapping[] keys = bindings(mc.options);
        for (int i = 0; i < keys.length; i++) {
            boolean down = keys[i].isDown();
            if (down && !DOWN[i]) {
                PRESSES[i]++;
            }
            DOWN[i] = down;
        }
    }

    /** The bindings down at the last tick and the presses counted so far. */
    public static ClientKeys read() {
        List<String> held = new ArrayList<>();
        Map<String, Integer> presses = new LinkedHashMap<>();
        for (int i = 0; i < NAMES.length; i++) {
            if (DOWN[i]) {
                held.add(NAMES[i]);
            }
            presses.put(NAMES[i], PRESSES[i]);
        }
        return new ClientKeys(held, presses);
    }

    /** In the order of {@link #NAMES}. */
    private static KeyMapping[] bindings(Options o) {
        return new KeyMapping[] {
            o.keyUp,
            o.keyDown,
            o.keyLeft,
            o.keyRight,
            o.keyJump,
            o.keyShift,
            o.keySprint,
            o.keyAttack,
            o.keyUse,
            o.keyDrop,
            o.keySwapOffhand,
            o.keyInventory,
            o.keyPickItem
        };
    }
}

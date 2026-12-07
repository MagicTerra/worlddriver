package net.magicterra.worlddriver.bot.arbitration;

import java.util.ArrayList;
import java.util.List;
import net.magicterra.worlddriver.bot.behavior.BotProcess;
import net.magicterra.worlddriver.bot.behavior.BotState;

/**
 * The status slots a process switched on in its {@link BotProcess#attach}, read off the slots themselves rather than
 * looked up from {@link BotProcess#kind()}.
 *
 * <p>A kind does not name a slot: {@code sleep} and {@code replay} report into the goto slot, five {@code builder}
 * kinds share one, and {@code RunAwayProcess} writes a different slot depending on who started it. A lookup by kind
 * therefore misses exactly the processes that borrow a slot, and a missed slot stays {@code active} with nothing behind
 * it. Only an off-to-on flip during attach counts: a slot already on belongs to another owner (one owner per slot), and
 * is that owner's to switch off.
 */
final class SlotClaim {
    static final SlotClaim NONE = new SlotClaim(List.of());

    private final List<BotState.ProcessSlot> slots;

    private SlotClaim(List<BotState.ProcessSlot> slots) {
        this.slots = slots;
    }

    /** Attach {@code process} and record every slot its attach switched on. */
    static SlotClaim attach(BotProcess process, BotState st) {
        BotState.ProcessSlot[] all = st.processSlots();
        boolean[] wasOn = new boolean[all.length];
        for (int i = 0; i < all.length; i++) {
            wasOn[i] = all[i].active;
        }
        process.attach(st);
        List<BotState.ProcessSlot> claimed = new ArrayList<>();
        for (int i = 0; i < all.length; i++) {
            if (!wasOn[i] && all[i].active) {
                claimed.add(all[i]);
            }
        }
        return claimed.isEmpty() ? NONE : new SlotClaim(List.copyOf(claimed));
    }

    /**
     * The process is paused under another: switch its slots off, keeping what they read, so that a process of the same
     * kind on top claims them as its own. {@link Paused#resume} gives them back.
     */
    Paused pause() {
        List<Saved> saved = new ArrayList<>();
        for (BotState.ProcessSlot s : slots) {
            saved.add(new Saved(s, s.pause()));
        }
        return new Paused(this, List.copyOf(saved));
    }

    private record Saved(BotState.ProcessSlot slot, BotState.ProcessSlot.Paused readings) {}

    /** A claim whose slots are switched off while its process waits under another. */
    static final class Paused {
        private final SlotClaim claim;

        private final List<Saved> saved;

        private Paused(SlotClaim claim, List<Saved> saved) {
            this.claim = claim;
            this.saved = saved;
        }

        /** The process runs again: its slots read as they did when it was paused. */
        SlotClaim resume() {
            for (Saved s : saved) {
                s.slot().resume(s.readings());
            }
            return claim;
        }

        /** The paused process ends without running again: its slots, already off, take {@code error}. */
        void release(String error) {
            if (error != null) {
                for (Saved s : saved) {
                    s.slot().lastError = error;
                }
            }
        }
    }

    /**
     * The process ended: switch its slots off. {@code error} is stamped when non-null, and a null leaves whatever the
     * process wrote itself, because a natural ending is the process's to describe.
     */
    void release(String error) {
        for (BotState.ProcessSlot s : slots) {
            if (error != null) {
                s.lastError = error;
            }
            if (s.active) {
                s.reset();
            }
        }
    }
}

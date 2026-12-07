package net.magicterra.worlddriver.bot.arbitration;

import java.util.function.Consumer;
import net.magicterra.worlddriver.bot.behavior.BotProcess;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;

/**
 * The hand's own order, run beside the movement channel rather than in it: a caller's held use goes on while the body
 * walks. One order at a time; a new one replaces the last. While it holds, the ambient use-key reflexes stand aside,
 * because the caller chose this use over theirs.
 */
public final class HandChannel {

    private volatile BotProcess process;

    private volatile Ticket action;

    /** The body the last tick drove, for a stop that arrives without one. */
    private Body driven;

    /** Start {@code next} for {@code ticket}, replacing the order the hand held, which ends as superseded. */
    public void start(BotProcess next, Ticket ticket) {
        stop(h -> h.supersede(ticket.id()));
        process = next;
        action = ticket;
    }

    /** The process the hand runs, or null when it is free. Safe off the tick thread. */
    public BotProcess process() {
        return process;
    }

    /** The action the hand carries out, or null when it is free. Safe off the tick thread. */
    public Ticket action() {
        return action;
    }

    /** Runs the hand's order for one tick, ending its action when the order ends or throws. */
    public void tick(Body body, WorldView w, BotState st) {
        BotProcess c = process;
        if (c == null) {
            return;
        }
        driven = body;
        String failure;
        try {
            if (!c.tick(body, w, st)) {
                return;
            }
            failure = c.failure();
        } catch (RuntimeException e) {
            failure = e.getClass().getSimpleName() + ": " + e.getMessage();
            c.letGo(body);
        }
        Ticket a = action;
        process = null;
        action = null;
        if (a != null) {
            if (failure == null) {
                a.succeed();
            } else {
                a.fail(failure);
            }
        }
    }

    /** Stops the order if it is still {@code which}'s; false when the hand holds another or none. */
    public boolean cancelAction(Ticket which) {
        if (which == null || !which.equals(action)) {
            return false;
        }
        stop(h -> h.cancelled(Ticket.Stop.REQUESTED));
        return true;
    }

    /** Stops the order the hand holds, if any, ending its action with {@code ending}; true when there was one. */
    public boolean cancel(Body body, Consumer<Ticket> ending) {
        if (body != null) {
            driven = body;
        }
        return stop(ending);
    }

    private boolean stop(Consumer<Ticket> ending) {
        BotProcess c = process;
        if (c == null) {
            return false;
        }
        final Ticket a = action;
        process = null;
        action = null;
        c.onCancelled("stopped");
        if (driven != null) {
            c.letGo(driven);
        }
        if (a != null) {
            ending.accept(a);
        }
        return true;
    }
}

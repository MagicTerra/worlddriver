package net.magicterra.worlddriver.bot.arbitration;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.magicterra.worlddriver.bot.behavior.BotProcess;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.behavior.BunkerProcess;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;

/**
 * The baseline movement-channel chain: holds the single foreground {@link BotProcess} that the
 * {@code mc.bot.goto/mine/build/...} verbs start. Replaces the old {@code volatile BotProcess current} slot in
 * {@code BotApiImpl} — the process lifecycle (attach, per-tick run, error capture, completion) moved here verbatim, so
 * user-task behaviour is unchanged. The difference is that a higher-priority chain (retreat/combat/panic) can now
 * preempt it: on preempt the keys are released and the held process is left intact, and on resume the process is told
 * to {@link BotProcess#onResume()} (pathers repath from the new position).
 *
 * <p>A caller's temporary task stacks on the held one instead of replacing it: the held one is paused, its slots
 * switched off, and resumes the same way once the one on top ends. Tasks of the same kind stack too, which is why a
 * paused task gives up its slots rather than sharing them.
 */
public final class UserTaskChain implements Chain {
    private final BotState state;

    /**
     * Volatile: written on the client tick thread, read by status() which may run on an RPC handler thread (mirrors the
     * old volatile {@code current}).
     */
    private volatile BotProcess process;

    /** The slots {@link #process} switched on when it attached; switched off at every ending. */
    private SlotClaim claim = SlotClaim.NONE;

    /**
     * Releases what the process held on the body it drove (null when there is none); a seam so the chain runs in a JVM
     * test with no game.
     */
    private final Consumer<Body> keyRelease;

    /**
     * The body the last {@link #tick} drove. A stop that comes from a verb or a cancel arrives without one, and what it
     * has to release is held on this body. Null until the first tick.
     */
    private Body driven;

    /** The last process a caller started, kept after it ends, so its navigator can still be read. */
    private volatile BotProcess lastAsked;

    /** The accepted action the held process carries out, or null (none held, or one nobody can name). */
    private volatile Ticket action;

    /**
     * Whether the held process has been left running across a tick boundary, i.e. has driven the bot. One that ends on
     * its first tick never did, and the keybinds it would release are the human's.
     */
    private boolean drove;

    private volatile End end;

    /**
     * Set by {@link #onInterrupt}, cleared by {@link #onResume}: whether the channel was TAKEN from this chain, as
     * opposed to never held. The scheduler calls {@code onResume()} on every handover, including {@code idle -> user}
     * for a process that has never ticked, and forwarding that one reaches {@code IntentProcess.onResume} →
     * {@code Navigator.replan}, which drops a route the process was handed before it started ({@code mc.bot.goto} with
     * {@code planId}): the adopted lane was gone before its first tick and the navigator searched from the foot instead
     * (client lane 2026-09-06, "foot-search kickoff: pathNull=true step=0/0"). A fresh process has no stale path to
     * drop; only a suspension can make one stale.
     */
    private boolean interrupted;

    /** The chain that took the channel, while {@link #interrupted}; null when none did. */
    private String interruptedBy;

    /** One task paused under another, with everything the chain held for it. */
    private record Layer(BotProcess process, SlotClaim.Paused claim, Ticket action, boolean drove) {}

    /** The tasks paused under {@link #process}, the most recently paused first. */
    private final Deque<Layer> below = new ArrayDeque<>();

    /** Creates the chain with the default key release, which releases the bot's controls. */
    public UserTaskChain(BotState state) {
        this(state, b -> {
            if (b != null) {
                b.releaseControls();
            }
        });
    }

    UserTaskChain(BotState state, Consumer<Body> keyRelease) {
        this.state = state;
        this.keyRelease = keyRelease;
    }

    /**
     * Start a process, superseding any current one. Mirrors the old {@code BotApiImpl.startProcess}, now
     * {@code BotBrain.startProcess}.
     */
    public void setProcess(BotProcess next) {
        install(next, null);
    }

    /**
     * Start a process for the accepted action {@code action}, superseding any current one. The held action, if any,
     * ends as superseded by this one; this one ends with the process.
     */
    public void setProcess(BotProcess next, Ticket action) {
        install(next, action);
    }

    /**
     * Start a caller's task for the accepted action {@code action} on top of the held one, which is paused under it and
     * resumes once it ends. With nothing held it simply starts.
     */
    public void pushProcess(BotProcess next, Ticket action) {
        BotProcess c = process;
        if (c != null) {
            keyRelease.accept(driven);
            if (driven != null) {
                c.letGo(driven);
            }
            below.push(new Layer(c, claim.pause(), this.action, drove));
            process = null;
            this.action = null;
            claim = SlotClaim.NONE;
        }
        hold(next, action);
    }

    private void install(BotProcess next, Ticket nextAction) {
        // A process started without an action replaces the held action with one no caller can name.
        Consumer<Ticket> replaced = nextAction != null
                ? h -> h.supersede(nextAction.id())
                : h -> h.fail("replaced by a process started without an action");
        dropBelow("superseded", replaced);
        stop("superseded", replaced, false);
        hold(next, nextAction);
    }

    private void hold(BotProcess next, Ticket nextAction) {
        claim = SlotClaim.attach(next, state);
        drove = false;
        action = nextAction;
        process = next;
        lastAsked = next;
    }

    /** The held process if a caller started it, else the last one a caller started; null if none ever was. */
    public BotProcess lastAsked() {
        return lastAsked;
    }

    /** The ticket of the action this chain's process carries, or null when none does. */
    public Ticket action() {
        return action;
    }

    /**
     * Stop the held process if it is still {@code which}'s: what a cancel requested off this thread comes back to, once
     * it has hopped here. False when {@code which} has already left the slot.
     */
    public boolean cancelAction(Ticket which, String reason) {
        if (which == null) {
            return false;
        }
        if (which.equals(action)) {
            stop(reason, h -> {}, true);
            return true;
        }
        for (Iterator<Layer> it = below.iterator(); it.hasNext(); ) {
            Layer l = it.next();
            if (which.equals(l.action())) {
                it.remove();
                endPaused(l, reason, h -> {});
                return true;
            }
        }
        return false;
    }

    /**
     * Cancel the task that runs, as requested, and resume the one paused under it, if any. Whatever is paused stays:
     * stopping a task by its kind names the one the caller sees running.
     */
    public void cancelTop(String reason) {
        stop(reason, h -> h.cancelled(Ticket.Stop.REQUESTED), true);
    }

    /**
     * Cancel the held process (if any) with a reason recorded on its slot. Mirrors the old
     * {@code BotApiImpl.cancelCurrent}.
     */
    public void cancel(String reason) {
        cancel(reason, h -> h.cancelled(Ticket.Stop.REQUESTED));
    }

    /**
     * {@link #cancel} that ends the held action with {@code ending} rather than as requested. Every task paused under
     * it ends the same way.
     */
    public void cancel(String reason, Consumer<Ticket> ending) {
        dropBelow(reason, ending);
        stop(reason, ending, false);
    }

    /** Ends every paused task with {@code ending}; none of them runs again. */
    private void dropBelow(String reason, Consumer<Ticket> ending) {
        while (!below.isEmpty()) {
            endPaused(below.pop(), reason, ending);
        }
    }

    /** A paused task ends without running again. */
    private void endPaused(Layer l, String reason, Consumer<Ticket> ending) {
        l.process().onCancelled(reason);
        l.claim().release(reason);
        end = new End(l.process().kind(), reason);
        if (l.action() != null) {
            ending.accept(l.action());
        }
    }

    /**
     * The task on top ended: the one paused under it, if any, runs again, replanning from where the body stands. Its
     * keys were let go when it was paused.
     */
    private void resumeBelow() {
        Layer l = below.poll();
        if (l == null) {
            return;
        }
        claim = l.claim().resume();
        action = l.action();
        drove = l.drove();
        // Its mark is from when it was paused; the chain it names may have let go since, or another taken over.
        if (action != null) {
            action.suspendedBy(interruptedBy);
        }
        process = l.process();
        process.onResume();
    }

    private void stop(String reason, Consumer<Ticket> ending, boolean resume) {
        BotProcess c = process;
        if (c == null) {
            return;
        }
        final Ticket a = action;
        action = null;
        c.onCancelled(reason); // let the process finalize per-session observers (e.g. flush a path archive)
        endClaim(reason);
        recordEnd(c.kind(), reason);
        keyRelease.accept(driven);
        if (driven != null) {
            c.letGo(driven);
        }
        process = null;
        if (a != null) {
            ending.accept(a);
        }
        if (resume) {
            resumeBelow();
        }
    }

    // === Last ending, whatever slot the process reported into ================
    // A process whose attach switched no slot on has nowhere else to leave its
    // error, and without this it would end with active:false and no lastError,
    // which reads as success. Recorded for EVERY kind, so a reader never has to
    // know which slot, if any, a kind reports into.
    // One immutable value, because the reader is on an RPC thread: two volatiles written in turn
    // can be read as a new kind paired with the previous task's error.
    private record End(String kind, String error) {}

    private void recordEnd(String kind, String error) {
        end = new End(kind, error);
    }

    /**
     * {@code {kind, error}} of the last ending of a process a caller started, or null if none has ended this session.
     * {@code error} is null only when the process did what it was asked; a give-up, a throw and a cancel all carry
     * their reason. Surfaced as {@code lastProcessEnd} in {@code mc.bot.status}.
     */
    // null means nothing has ended; the status reader tests for it, so an empty map would read as an ending.
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    public Map<String, Object> lastEnd() {
        End e = end;
        if (e == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", e.kind());
        m.put("error", e.error());
        return m;
    }

    /** The held process, or null when idle. Read by ambient-behaviour gating and status reporting. */
    public BotProcess process() {
        return process;
    }

    @Override
    public String name() {
        return "user";
    }

    @Override
    public float priority(Body body, WorldView w, BotState st) {
        if (process == null) {
            return 0f;
        }
        // An Agent-invoked bunker (mc.bot.bunker) is a deliberate survival commitment:
        // it must outrank the combat chain, or the combat chain (60) suspends
        // it exactly when mobs are near — the ONLY time it's wanted — so it never digs
        // (observed: at night the bot stayed combat-engaged, swings=0, while the bunker
        // sat suspended → no shelter → death). BUNKER (300) sits below DODGE/PANIC, so a
        // creeper still gets dodged first, but above combat so the dig actually happens.
        if (process instanceof BunkerProcess) {
            return Priorities.BUNKER;
        }
        return Priorities.USER;
    }

    @Override
    public void tick(Body body, WorldView w, BotState st) {
        BotProcess c = process;
        if (c == null) {
            return;
        }
        driven = body;
        try {
            if (c.tick(body, w, st)) {
                final Ticket a = action;
                action = null;
                String failure = c.failure();
                endClaim(null);
                recordEnd(c.kind(), failure);
                if (drove) {
                    keyRelease.accept(body);
                }
                process = null;
                if (a != null) {
                    if (failure == null) {
                        a.succeed();
                    } else {
                        a.fail(failure);
                    }
                }
                resumeBelow();
            } else {
                drove = true;
                Ticket a = action;
                if (a != null && a.running() && c.achieved()) {
                    a.succeed();
                }
            }
        } catch (RuntimeException e) {
            String err = e.getClass().getSimpleName() + ": " + e.getMessage();
            final Ticket a = action;
            action = null;
            try {
                c.onCancelled(err);
            } catch (RuntimeException ignored) {
                /* finalize must not mask the original */
            }
            endClaim(err);
            recordEnd(c.kind(), err);
            keyRelease.accept(body);
            process = null;
            if (a != null) {
                a.fail(err);
            }
            resumeBelow();
        }
    }

    /**
     * Preempted by a higher-priority chain: stop in place, keep the process so it can resume. With no process held this
     * is the handover to idle after an ending, which already settled the keys.
     */
    @Override
    public void onInterrupt(Body body, Chain by) {
        if (process != null) {
            Body held = body != null ? body : driven;
            keyRelease.accept(held);
            if (held != null) {
                process.letGo(held);
            }
        }
        // A wait on the action otherwise sees only "running" for as long as the other chain holds the bot.
        Ticket paused = action;
        if (paused != null && by != null) {
            paused.suspendedBy(by.name());
        }
        interrupted = true;
        interruptedBy = by == null ? null : by.name();
    }

    /**
     * Regained the channel after a suspension: let the process repath from the current position so it doesn't follow a
     * path that went stale while it was held off. A first activation is not a resumption and forwards nothing (see
     * {@link #interrupted}).
     */
    @Override
    public void onResume() {
        if (interrupted && process != null) {
            process.onResume();
        }
        Ticket resumed = action;
        if (interrupted && resumed != null) {
            resumed.suspendedBy(null);
        }
        interrupted = false;
        interruptedBy = null;
    }

    @Override
    public String episodePhase() {
        BotProcess c = process;
        return c == null ? null : c.kind();
    }

    @Override
    public void cancelEpisode(Body body, String reason) {
        if (body != null) {
            driven = body;
        }
        cancel(reason);
    }

    private void endClaim(String error) {
        claim.release(error);
        claim = SlotClaim.NONE;
    }
}

package net.magicterra.worlddriver.bot.arbitration;

import static net.magicterra.worlddriver.bot.ActionTickets.of;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import net.magicterra.worlddriver.api.action.ActionHandle;
import net.magicterra.worlddriver.api.action.ActionRegistry;
import net.magicterra.worlddriver.api.methods.shared.Responses.Cancelled;
import net.magicterra.worlddriver.api.methods.shared.Responses.Running;
import net.magicterra.worlddriver.api.methods.shared.Responses.Succeeded;
import net.magicterra.worlddriver.api.methods.shared.Responses.Superseded;
import net.magicterra.worlddriver.bot.behavior.BotProcess;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import org.junit.jupiter.api.Test;

/**
 * A temporary task stacks on the held one: the held one pauses with its slot and action intact, and resumes, told to
 * replan, once the one on top ends however it ends. Two of the same kind stack, each with the slot while it runs.
 */
class UserTaskChainLayerTest {

    private static final String SELF = "self";

    /** A goto-slot walk that ends on its {@code after}-th tick and counts the resumes it is told of. */
    private static final class Walk implements BotProcess {
        private final String goal;

        private final int after;

        private int ticks;

        private int resumes;

        Walk(String goal, int after) {
            this.goal = goal;
            this.after = after;
        }

        @Override
        public String kind() {
            return "goto";
        }

        @Override
        public String failure() {
            return null;
        }

        @Override
        public void attach(BotState st) {
            st.mc_goto.beginRun(goal, null);
        }

        @Override
        public boolean tick(Body a, WorldView w, BotState st) {
            return ++ticks >= after;
        }

        @Override
        public void onResume() {
            resumes++;
        }
    }

    private final ActionRegistry registry = new ActionRegistry();

    private final BotState st = new BotState();

    private final UserTaskChain chain = new UserTaskChain(st, b -> {});

    private ActionHandle admit() {
        return ((ActionRegistry.Admitted) registry.admit(SELF, ActionHandle.Scope.CLIENT, Optional.empty(), () -> "ok"))
                .handle();
    }

    @Test
    void aTemporaryWalkPausesTheHeldOneWhichResumesWithItsSlotOnceItArrives() {
        Walk far = new Walk("far", 100);
        ActionHandle farAction = admit();
        chain.setProcess(far, of(farAction));
        chain.tick(null, null, st);

        Walk near = new Walk("near", 2);
        ActionHandle nearAction = admit();
        chain.pushProcess(near, of(nearAction));
        assertSame(near, chain.process(), "the temporary walk runs");
        assertEquals("near", st.mc_goto.goal, "the slot shows the walk that runs");
        assertTrue(st.mc_goto.active);
        assertInstanceOf(Running.class, farAction.snapshot(), "the paused walk is not ended");

        chain.tick(null, null, st);
        chain.tick(null, null, st);
        assertInstanceOf(Succeeded.class, nearAction.snapshot());
        assertSame(far, chain.process(), "the paused walk runs again");
        assertEquals(1, far.resumes, "and is told to replan");
        assertEquals("far", st.mc_goto.goal, "with its own slot back");
        assertTrue(st.mc_goto.active);
        assertInstanceOf(Running.class, farAction.snapshot());
    }

    @Test
    void cancellingThePausedTaskLeavesTheOneOnTopAndNothingToResume() {
        Walk far = new Walk("far", 100);
        ActionHandle farAction = admit();
        chain.setProcess(far, of(farAction));
        Walk near = new Walk("near", 1);
        ActionHandle nearAction = admit();
        chain.pushProcess(near, of(nearAction));

        assertTrue(chain.cancelAction(of(farAction), "cancelled: requested"));
        assertSame(near, chain.process(), "the task on top runs on");
        chain.tick(null, null, st);
        assertEquals(null, chain.process(), "nothing was left to resume");
        assertEquals(0, far.resumes);
    }

    @Test
    void cancellingTheTopResumesTheOneUnderIt() {
        Walk far = new Walk("far", 100);
        chain.setProcess(far, of(admit()));
        ActionHandle nearAction = admit();
        chain.pushProcess(new Walk("near", 100), of(nearAction));

        chain.cancelTop("user-cancel");
        assertInstanceOf(Cancelled.class, nearAction.snapshot());
        assertSame(far, chain.process());
        assertEquals(1, far.resumes);
    }

    @Test
    void aTaskPausedDuringAFightIsNotLeftSuspendedByItOnceItRunsAgain() {
        ActionHandle farAction = admit();
        chain.setProcess(new Walk("far", 100), of(farAction));
        chain.tick(null, null, st);
        chain.onInterrupt(null, new PanicChain(() -> false));
        assertEquals(Optional.of("panic"), suspendedBy(farAction));
        chain.pushProcess(new Walk("near", 1), of(admit()));
        chain.onResume();
        chain.tick(null, null, st);
        assertEquals(Optional.empty(), suspendedBy(farAction));
    }

    private static Optional<String> suspendedBy(ActionHandle action) {
        return assertInstanceOf(Running.class, action.snapshot()).suspendedBy();
    }

    @Test
    void aTaskThatIsNotTemporaryReplacesEveryLayer() {
        ActionHandle farAction = admit();
        chain.setProcess(new Walk("far", 100), of(farAction));
        ActionHandle nearAction = admit();
        chain.pushProcess(new Walk("near", 100), of(nearAction));

        ActionHandle next = admit();
        Walk other = new Walk("other", 100);
        chain.setProcess(other, of(next));
        assertInstanceOf(Superseded.class, farAction.snapshot(), "the paused walk is superseded too");
        assertInstanceOf(Superseded.class, nearAction.snapshot());
        assertSame(other, chain.process());
    }

    @Test
    void cancellingEverythingEndsEveryLayer() {
        ActionHandle farAction = admit();
        chain.setProcess(new Walk("far", 100), of(farAction));
        ActionHandle nearAction = admit();
        chain.pushProcess(new Walk("near", 100), of(nearAction));

        chain.cancel("user-cancel");
        assertInstanceOf(Cancelled.class, farAction.snapshot());
        assertInstanceOf(Cancelled.class, nearAction.snapshot());
        assertEquals(null, chain.process());
        assertFalse(st.mc_goto.active, "no slot is left on");
    }
}

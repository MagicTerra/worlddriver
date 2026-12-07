package net.magicterra.worlddriver.bot.arbitration;

import static net.magicterra.worlddriver.bot.ActionTickets.of;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import net.magicterra.worlddriver.api.action.ActionHandle;
import net.magicterra.worlddriver.api.action.ActionRegistry;
import net.magicterra.worlddriver.api.methods.shared.Responses.Cancelled;
import net.magicterra.worlddriver.api.methods.shared.Responses.Failed;
import net.magicterra.worlddriver.api.methods.shared.Responses.Running;
import net.magicterra.worlddriver.api.methods.shared.Responses.Succeeded;
import net.magicterra.worlddriver.api.methods.shared.Responses.Superseded;
import net.magicterra.worlddriver.bot.behavior.BotProcess;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import org.junit.jupiter.api.Test;

/** The hand runs one order at a time beside the task, and ends its action however the order ends. */
class SideChannelTest {

    /** A hand order that ends on its {@code after}-th tick with {@code failure}. */
    private static final class Hold implements BotProcess {
        private final int after;

        private final String failure;

        private int ticks;

        Hold(int after, String failure) {
            this.after = after;
            this.failure = failure;
        }

        @Override
        public String kind() {
            return "holdUse";
        }

        @Override
        public String failure() {
            return failure;
        }

        @Override
        public void attach(BotState st) {}

        @Override
        public boolean tick(Body a, WorldView w, BotState st) {
            return ++ticks >= after;
        }

        @Override
        public boolean handOnly() {
            return true;
        }
    }

    private final ActionRegistry registry = new ActionRegistry();

    private final BotState st = new BotState();

    private final SideChannel hand = new SideChannel();

    private ActionHandle admit() {
        return ((ActionRegistry.Admitted)
                        registry.admit("self", ActionHandle.Scope.CLIENT, Optional.empty(), () -> "held"))
                .handle();
    }

    @Test
    void anOrderEndsItsActionWhenItLetsGo() {
        ActionHandle h = admit();
        hand.start(new Hold(2, null), of(h));
        hand.tick(null, null, st);
        assertInstanceOf(Running.class, h.snapshot());
        hand.tick(null, null, st);
        assertInstanceOf(Succeeded.class, h.snapshot());
        assertNull(hand.process(), "the hand is free again");
    }

    @Test
    void anOrderThatGivesUpFailsItsAction() {
        ActionHandle h = admit();
        hand.start(new Hold(1, "no bread"), of(h));
        hand.tick(null, null, st);
        assertEquals("no bread", assertInstanceOf(Failed.class, h.snapshot()).message());
    }

    @Test
    void aNewOrderSupersedesTheOneTheHandHeld() {
        ActionHandle first = admit();
        hand.start(new Hold(100, null), of(first));
        ActionHandle second = admit();
        hand.start(new Hold(100, null), of(second));
        assertEquals(
                second.id(),
                assertInstanceOf(Superseded.class, first.snapshot()).replacementActionId());
        assertInstanceOf(Running.class, second.snapshot());
    }

    @Test
    void aCancelReachesOnlyTheOrderItNames() {
        ActionHandle held = admit();
        hand.start(new Hold(100, null), of(held));
        assertFalse(hand.cancelAction(of(admit())), "another action is not the hand's");
        assertTrue(hand.cancelAction(of(held)));
        assertInstanceOf(Cancelled.class, held.snapshot());
        assertNull(hand.process());
    }
}

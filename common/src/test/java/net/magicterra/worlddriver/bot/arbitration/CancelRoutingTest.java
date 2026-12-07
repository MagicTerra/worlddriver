package net.magicterra.worlddriver.bot.arbitration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import org.junit.jupiter.api.Test;

/**
 * A named cancel resolves, in order: the user slot by kind, then a chain's episode by NAME (only a LIVE one counts),
 * then any chain-HELD process of that kind; and its labels say what was actually cancelled, empty on zero hits. A name
 * can be both a chain's and a process kind's, so an idle chain of that name must not be counted while another chain's
 * process of that kind runs on.
 */
class CancelRoutingTest {

    private static final String BUNKER = "bunker";

    /** A chain that is only a name, an episode phase and the kind of the process it holds. */
    private static final class StubChain implements Chain {
        private final String name;

        String phase;

        String heldKind;

        StubChain(String name) {
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public float priority(Body body, WorldView w, BotState st) {
            return 0f;
        }

        @Override
        public void tick(Body body, WorldView w, BotState st) {}

        @Override
        public String episodePhase() {
            return phase;
        }

        @Override
        public String heldProcessKind() {
            return heldKind;
        }
    }

    private final StubChain bunkerChain = new StubChain(BUNKER);

    private final StubChain holder = new StubChain("holder");

    private final List<Chain> chains = List.of(bunkerChain, holder);

    @Test
    void aHeldProcessIsReachedByItsKindNotThroughAnIdleChainOfThatName() {
        holder.heldKind = BUNKER;
        CancelRouting.Plan plan = CancelRouting.resolve(BUNKER, null, chains);
        assertFalse(plan.cancelUserProcess(), "nothing in the user slot to cancel");
        assertEquals(List.of(holder), plan.episodeTargets(), "the one target is the chain holding the process");
        assertEquals(List.of("holder/bunker-process"), plan.labels());
    }

    @Test
    void nothingRunningIsAnHonestMiss() {
        CancelRouting.Plan miss = CancelRouting.resolve(BUNKER, null, chains);
        assertTrue(
                !miss.cancelUserProcess()
                        && miss.episodeTargets().isEmpty()
                        && miss.labels().isEmpty(),
                "no targets — got " + miss.labels());
    }

    @Test
    void theUserSlotIsReachedByKindAndAnIdleChainIsLeftOut() {
        CancelRouting.Plan user = CancelRouting.resolve(BUNKER, BUNKER, chains);
        assertTrue(user.cancelUserProcess(), "the user-slot target must be hit");
        assertTrue(user.episodeTargets().isEmpty(), "no chain episode to cancel — got " + user.episodeTargets());
        assertEquals(List.of("user/bunker-process"), user.labels());
    }

    @Test
    void everyMatchIsHitAndLabelledApart() {
        bunkerChain.phase = "DIGGING";
        holder.heldKind = BUNKER;
        CancelRouting.Plan all = CancelRouting.resolve(BUNKER, BUNKER, chains);
        assertTrue(all.cancelUserProcess(), "the user slot is hit too");
        assertEquals(List.of(bunkerChain, holder), all.episodeTargets(), "the named episode first, then the holder");
        assertEquals(List.of("user/bunker-process", "bunker-episode", "holder/bunker-process"), all.labels());
    }
}

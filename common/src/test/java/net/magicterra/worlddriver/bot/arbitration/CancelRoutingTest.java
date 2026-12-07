package net.magicterra.worlddriver.bot.arbitration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.magicterra.worlddriver.bot.behavior.BotState;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import org.junit.jupiter.api.Test;

/**
 * A named cancel resolves, in order: the user slot by kind, then a chain's episode by NAME, and only a LIVE episode
 * counts; its labels say what was actually cancelled, empty on zero hits. A name can be both a chain's and a process
 * kind's, so an idle chain of that name must not be reported as cancelled.
 */
class CancelRoutingTest {

    private static final String BUNKER = "bunker";

    /** A chain that is only a name and an episode phase. */
    private static final class StubChain implements Chain {
        private final String name;

        String phase;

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
    }

    private final StubChain bunkerChain = new StubChain(BUNKER);

    private final List<Chain> chains = List.of(new StubChain("other"), bunkerChain);

    @Test
    void anIdleChainOfThatNameIsAnHonestMiss() {
        CancelRouting.Plan miss = CancelRouting.resolve(BUNKER, null, chains);
        assertTrue(
                !miss.cancelUserProcess()
                        && miss.episodeTargets().isEmpty()
                        && miss.labels().isEmpty(),
                "no targets — got " + miss.labels());
    }

    @Test
    void aLiveEpisodeIsReachedByTheChainsName() {
        bunkerChain.phase = "DIGGING";
        CancelRouting.Plan plan = CancelRouting.resolve(BUNKER, null, chains);
        assertEquals(List.of(bunkerChain), plan.episodeTargets());
        assertEquals(List.of("bunker-episode"), plan.labels());
    }

    @Test
    void theUserSlotIsReachedByKindAndAnIdleChainIsLeftOut() {
        CancelRouting.Plan user = CancelRouting.resolve(BUNKER, BUNKER, chains);
        assertTrue(user.cancelUserProcess(), "the user-slot target must be hit");
        assertTrue(user.episodeTargets().isEmpty(), "no chain episode to cancel — got " + user.episodeTargets());
        assertEquals(List.of("user/bunker-process"), user.labels());
    }

    @Test
    void bothMatchesAreHitAndLabelledApart() {
        bunkerChain.phase = "DIGGING";
        CancelRouting.Plan both = CancelRouting.resolve(BUNKER, BUNKER, chains);
        assertTrue(both.cancelUserProcess(), "the user slot is hit too");
        assertEquals(List.of(bunkerChain), both.episodeTargets());
        assertEquals(List.of("user/bunker-process", "bunker-episode"), both.labels());
    }
}

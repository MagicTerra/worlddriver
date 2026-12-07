package net.magicterra.worlddriver.bot.arbitration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The reflex chains' small gates: the frail gate. */
class ChainGateMatrixTest {

    /** Gap#68-②: a bot at frail HP must not be walked into a fight unless forced. */
    @Test
    void frailBotIsKeptOutOfFight() {
        assertTrue(CombatChain.frailBlocked(5f, 6f, false), "hp5<=thr6 without force must block");
        assertFalse(CombatChain.frailBlocked(5f, 6f, true), "force overrides the frail gate");
        assertFalse(CombatChain.frailBlocked(7f, 6f, false), "hp above threshold must not block");
    }
}

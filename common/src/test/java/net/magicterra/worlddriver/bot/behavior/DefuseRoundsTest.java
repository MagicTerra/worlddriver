package net.magicterra.worlddriver.bot.behavior;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DefuseRoundsTest {

    private static final int CREEPER = 7;

    private static final int OTHER = 8;

    private final DefuseRounds rounds = new DefuseRounds();

    /** A fuse that burns for a few ticks and goes out again, put out if that is allowed; whether it was. */
    private boolean putOut(int id, float health) {
        boolean allowed = rounds.allows(id, health, true);
        if (allowed) {
            rounds.begin(id);
            assertTrue(rounds.allows(id, health, true), "a round under way goes on");
            rounds.begin(id);
        }
        assertTrue(rounds.allows(id, health, false), "a fuse running back is waited for");
        return allowed;
    }

    @Test
    void aCreeperNeverHitIsGivenUpAfterTheLimit() {
        for (int i = 0; i < DefuseRounds.LIMIT; i++) {
            assertTrue(putOut(CREEPER, 20f), "round " + i);
        }
        assertFalse(putOut(CREEPER, 20f));
    }

    @Test
    void aHitStartsTheCountOver() {
        for (int i = 0; i < DefuseRounds.LIMIT; i++) {
            putOut(CREEPER, 20f);
        }
        assertTrue(putOut(CREEPER, 13f));
    }

    @Test
    void aHitCountsAfterAnotherCreeperWasTakenInBetween() {
        for (int i = 0; i < DefuseRounds.LIMIT; i++) {
            putOut(CREEPER, 20f);
        }
        putOut(OTHER, 20f);
        assertTrue(putOut(CREEPER, 13f));
    }

    @Test
    void creepersTakenInTurnAreCountedEach() {
        for (int i = 0; i < DefuseRounds.LIMIT; i++) {
            assertTrue(putOut(CREEPER, 20f), "round " + i);
            assertTrue(putOut(OTHER, 20f), "round " + i);
        }
        assertFalse(putOut(CREEPER, 20f));
        assertFalse(putOut(OTHER, 20f));
    }

    @Test
    void aFuseTheBotDoesNothingAboutIsNotCounted() {
        for (int i = 0; i <= DefuseRounds.LIMIT; i++) {
            assertTrue(rounds.allows(CREEPER, 20f, true));
            assertTrue(rounds.allows(CREEPER, 20f, false));
        }
    }
}

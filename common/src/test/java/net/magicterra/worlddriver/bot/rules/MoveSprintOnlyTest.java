package net.magicterra.worlddriver.bot.rules;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MoveSprintOnlyTest {

    @Test
    void aTwoGapLeapNeedsASprintAndAOneGapLeapAWalkOrABridgeDoesNot() {
        assertTrue(Move.sprintOnly("parkour3"));
        assertFalse(Move.sprintOnly("parkour2"));
        assertFalse(Move.sprintOnly("bridgePlace"));
        assertFalse(Move.sprintOnly("walk"));
        assertFalse(Move.sprintOnly(null));
    }

    @Test
    void everyMoveThatNeedsASprintIsFoundByItsName() {
        for (Move m : Move.ALL) {
            assertTrue(Move.sprintOnly(m.name()) || !m.needsSprint(), m.name());
        }
    }
}

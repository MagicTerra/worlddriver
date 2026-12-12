package net.magicterra.worlddriver.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Where tool.wearing warns: the larger of the share and the count, so a short-lived tool is warned in time. */
class ToolWearWarnTest {

    @Test
    void theLargerOfShareAndCountWins() {
        double share = GameConfig.toolWearWarnFraction;
        int uses = GameConfig.toolWearWarnUses;
        try {
            GameConfig.toolWearWarnFraction = 0.1;
            GameConfig.toolWearWarnUses = 20;
            assertEquals(20, GameConfig.toolWearWarnAt(59), "a wooden pickaxe warns at the count");
            assertEquals(156.1, GameConfig.toolWearWarnAt(1561), 1e-9, "a diamond pickaxe warns at the share");

            GameConfig.toolWearWarnUses = 0;
            assertEquals(5.9, GameConfig.toolWearWarnAt(59), 1e-9, "the share alone");

            GameConfig.toolWearWarnFraction = 0;
            GameConfig.toolWearWarnUses = 20;
            assertEquals(20, GameConfig.toolWearWarnAt(1561), "the count alone");

            GameConfig.toolWearWarnUses = 0;
            assertTrue(GameConfig.toolWearWarnAt(59) < 0, "both off warns about nothing");
        } finally {
            GameConfig.toolWearWarnFraction = share;
            GameConfig.toolWearWarnUses = uses;
        }
    }
}

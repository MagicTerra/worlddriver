package net.magicterra.worlddriver.bot.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The health a drop is judged by while a fall is not yet paid. The numbers are a long run's: a fall of about thirteen
 * blocks onto a ledge cost 10 of 20 health, and the shaft beside the ledge, seventeen deep, is survivable at 20 and not
 * at 10.
 */
class LandingDamageTest {

    private static final float FULL = 20f;

    private static final int SHAFT = 17;

    @Test
    void aFallOfThirteenBlocksCostsTen() {
        assertEquals(10f, SurvivalMath.fallDamage(12.8f + 0.2f, 3.0, 1.0));
        assertEquals(0f, SurvivalMath.fallDamage(1.25f, 3.0, 1.0), "a jump's landing costs nothing");
    }

    @Test
    void inTheAirTheShaftIsJudgedByTheHealthAfterTheLanding() {
        LandingDamage landing = new LandingDamage();
        landing.falling(FULL, 10f);
        assertEquals(10f, landing.health(FULL));
        assertTrue(SurvivalMath.survivableFall(FULL) >= SHAFT, "at full health the shaft is survivable");
        assertTrue(SurvivalMath.survivableFall(landing.health(FULL)) < SHAFT, "after the landing it kills");
    }

    @Test
    void landedTheDamageCountsUntilTheHealthShowsIt() {
        LandingDamage landing = new LandingDamage();
        landing.falling(FULL, 10f);
        landing.standing(FULL); // landed; the server's health has not come back yet
        landing.standing(FULL);
        assertEquals(10f, landing.health(FULL));
        landing.standing(10f); // it has
        assertEquals(10f, landing.health(10f), "the loss is not counted twice");
    }

    @Test
    void aLandingThatNeverCostsIsForgottenInASecond() {
        LandingDamage landing = new LandingDamage();
        landing.falling(FULL, 10f);
        for (int tick = 0; tick < LandingDamage.LANDED_TICKS; tick++) {
            landing.standing(FULL);
        }
        assertEquals(10f, landing.health(FULL));
        landing.standing(FULL);
        assertEquals(FULL, landing.health(FULL));
    }

    @Test
    void aBodyThatIsNotFallingHasNothingPending() {
        LandingDamage landing = new LandingDamage();
        landing.standing(FULL);
        assertEquals(FULL, landing.health(FULL));
        landing.falling(FULL, 0f);
        assertEquals(FULL, landing.health(FULL));
    }
}

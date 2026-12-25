package net.magicterra.worlddriver.bot.control.route;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.magicterra.worlddriver.bot.rules.Move;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** Whether a body is away from a leap's take-off, and not past the leap either. */
class AwayFromTakeoffTest {

    // Off a deck along z=0 by a leap at x=5, over a slab, then back over the deck three blocks up.
    private static final List<BlockPos> ROUTE = List.of(
            new BlockPos(0, 64, 0),
            new BlockPos(5, 64, 0),
            new BlockPos(7, 64, 2),
            new BlockPos(10, 64, 5),
            new BlockPos(12, 67, 5),
            new BlockPos(12, 67, 0));

    private static final List<Move.Edge> EDGES = edges("start", "walk", "parkour2d", "walk", "stepUp", "walk");

    private static final int TAKEOFF = 1;

    @Test
    void aBodyWalkedPastTheTakeoffIsAway() {
        assertTrue(away(10.8, 64, 0.5, false));
    }

    @Test
    void aBodyAtTheTakeoffIsNot() {
        assertFalse(away(6.4, 64, 0.5, false));
    }

    @Test
    void aBodyOnTheRoutePastTheLeapIsNot() {
        assertFalse(away(7.5, 64, 2.5, false), "at the landing");
        assertFalse(away(9.5, 64, 4.0, false), "on the leg after it");
    }

    @Test
    void aLaterLegOverheadIsNotTheRouteTheBodyIsOn() {
        assertTrue(away(12.5, 64, 0.5, false));
        assertFalse(away(12.5, 67, 0.5, false), "up on that leg");
    }

    @Test
    void onlyABodyInTheAirCountsAsFlyingTheLeap() {
        List<BlockPos> far = List.of(new BlockPos(0, 64, 0), new BlockPos(4, 64, 0), new BlockPos(9, 64, 0));
        List<Move.Edge> leap = edges("start", "walk", "parkour4");
        Vec3 overTheGap = new Vec3(6.9, 64.8, 0.5);
        assertFalse(PathSmoothing.awayFromTakeoff(far, leap, TAKEOFF, overTheGap, true));
        assertTrue(PathSmoothing.awayFromTakeoff(far, leap, TAKEOFF, overTheGap, false));
    }

    @Test
    void aStepThatIsNoLeapHoldsNobody() {
        List<Move.Edge> walk = edges("start", "walk", "walk", "walk", "stepUp", "walk");
        assertFalse(PathSmoothing.awayFromTakeoff(ROUTE, walk, TAKEOFF, new Vec3(10.8, 64, 0.5), false));
    }

    private static boolean away(double x, double y, double z, boolean inAir) {
        return PathSmoothing.awayFromTakeoff(ROUTE, EDGES, TAKEOFF, new Vec3(x, y, z), inAir);
    }

    private static List<Move.Edge> edges(String... moves) {
        return List.of(moves).stream()
                .map(move -> new Move.Edge(BlockPos.ZERO, 10, List.of(), List.of(), move))
                .toList();
    }
}

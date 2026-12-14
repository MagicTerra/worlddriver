package net.magicterra.worlddriver.bot.control.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.magicterra.worlddriver.bot.planning.PathFinder;
import net.magicterra.worlddriver.bot.rules.CapabilityProfile;
import net.magicterra.worlddriver.bot.rules.CostModifier;
import net.magicterra.worlddriver.bot.rules.Goal;
import net.magicterra.worlddriver.bot.rules.SearchProfile;
import net.magicterra.worlddriver.bot.rules.SearchScope;
import net.magicterra.worlddriver.bot.rules.ThreatSnapshot;
import net.magicterra.worlddriver.bot.rules.constraints.SightExposure;
import net.magicterra.worlddriver.debug.GridWorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * Straightening a route under a sight rule whose ray budget is spent. The search drops such a rule and reruns without
 * it, so the route it hands over is weighed without it too; and when the straightening check itself spends the last
 * ray, the planner's bends stay rather than the walk failing on the exception.
 */
class SightBudgetSmoothingTest {

    private static final int Y = 64;

    private static final BlockPos START = new BlockPos(0, Y + 1, 0);

    private static final BlockPos GOAL = new BlockPos(20, Y + 1, 0);

    /** A stone floor with walking room above, wide enough for a straight lane from {@link #START} to {@link #GOAL}. */
    private static GridWorldView field() {
        GridWorldView w = new GridWorldView(-3, Y - 1, -6, 28, 6, 13).withPlace(false);
        w.fill(-3, Y, -6, 24, Y, 6, GridWorldView.SOLID);
        return w;
    }

    /** A skeleton beside the lane, in range of every cell on it; every ray is clear. */
    private static SearchScope skeletonBeside() {
        ThreatSnapshot.Threat skeleton = new ThreatSnapshot.Threat(
                1,
                "minecraft:skeleton",
                "minecraft:skeleton",
                new Vec3(10.5, Y + 2.6, 3.5),
                new Vec3(10.5, Y + 1, 3.5),
                true,
                true,
                false,
                ThreatSnapshot.Threat.defaultRange("minecraft:skeleton", false));
        return SearchScope.of(START, null, new ThreatSnapshot(List.of(skeleton)), SearchScope.ALWAYS_CLEAR);
    }

    /** The smallest budget a sight rule takes: one ray. */
    private static SightExposure oneRaySight() {
        return new SightExposure(SightExposure.Of.RANGED, List.of(), 0, false, 120, 1.62, 1);
    }

    private static PathFinder.Result search(GridWorldView w, SearchProfile profile) {
        PathFinder.Search s = new PathFinder(w, 200_000, 10_000, profile)
                .withScopeSource((start, goal, p) -> skeletonBeside())
                .newSearch(START, new Goal.Block(GOAL));
        while (!s.advance(10_000)) {}
        return s.result();
    }

    @Test
    void aRouteSearchedWithoutTheSightRuleIsStraightenedWithoutIt() {
        GridWorldView w = field();
        SightExposure sight = oneRaySight();
        SearchProfile profile = new SearchProfile(List.of(sight), CapabilityProfile.ALL, List.of());
        PathFinder.Result res = search(w, profile);
        assertTrue(res.sightBudgetExhausted(), "one ray cannot price the lane, so the search reruns without sight");
        assertTrue(res.goalReached(), "the rerun reaches the goal: " + res.path());

        List<CostModifier> bias = PathFinder.searchedBias(profile, res);
        assertEquals(List.of(), bias, "the rerun's route carries no sight rule");
        List<BlockPos> pulled =
                PathSmoothing.stringPull(w, res.path(), res.edges(), bias).path();
        assertTrue(pulled.size() < res.path().size(), "the open lane straightens: " + pulled);
    }

    @Test
    void aBudgetSpentWhileStraighteningKeepsThePlannersCells() {
        GridWorldView w = field();
        PathFinder.Result res = search(w, new SearchProfile(List.of(), CapabilityProfile.ALL, List.of()));
        assertTrue(res.goalReached(), "the plain search reaches the goal: " + res.path());
        assertTrue(
                PathSmoothing.stringPull(w, res.path(), res.edges()).path().size()
                        < res.path().size(),
                "without bias the lane straightens, so keeping its cells below means something");

        SightExposure sight = oneRaySight();
        sight.beginSearch(skeletonBeside());
        sight.seen(new BlockPos(10, Y + 1, -3)); // the one ray, on a cell off the route
        List<BlockPos> pulled = PathSmoothing.stringPull(w, res.path(), res.edges(), List.of(sight))
                .path();
        assertEquals(res.path(), pulled, "with no ray left to price a straight line, every planned cell stays");
    }
}

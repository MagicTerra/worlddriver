package net.magicterra.worlddriver.bot.stagewright.kit;

import java.util.List;
import java.util.function.BooleanSupplier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The rounds of fights a combat course's medians are judged on. One fight varies by a quarter of its length, so the
 * median of one round lands past the bar now and then with nothing wrong. A round that misses it is followed by
 * {@value #EXTRA} more, and all the fights together are judged against the same bar.
 *
 * <p>The extra rounds are fought as one block, not judged one by one until they pass: every further look at the medians
 * is another chance for a bot that is really slower.
 */
final class FightRounds {

    /** The rounds fought after a first one that misses the bar. */
    static final int EXTRA = 2;

    private static final Logger LOG = LogManager.getLogger("worlddriver.course");

    private FightRounds() {}

    /**
     * Fight a round, and the extra ones when it calls for them.
     *
     * @param round fights one round and keeps its fights with the earlier ones
     * @param won whether every fight was won; a lost one fails the test, so more would settle nothing
     * @param passes whether the fights so far meet the bar
     */
    static void fight(String course, Runnable round, BooleanSupplier won, BooleanSupplier passes) {
        round.run();
        if (!won.getAsBoolean() || passes.getAsBoolean()) {
            return;
        }
        LOG.info("[course] {}: the first round misses the bar; fighting {} more", course, EXTRA);
        for (int i = 0; i < EXTRA && won.getAsBoolean(); i++) {
            round.run();
        }
    }

    /** Whether every run did the course. */
    static boolean allFinished(List<CourseRun> runs) {
        return runs.stream().allMatch(CourseRun::finished);
    }

    /** The median ticks of the finished runs. */
    static double medianTicks(List<CourseRun> runs) {
        return median(runs.stream()
                .filter(CourseRun::finished)
                .map(r -> (double) r.ticks())
                .toList());
    }

    /** The median error count. */
    static double medianErrors(List<CourseErrors.Score> scores) {
        return median(scores.stream().map(s -> (double) s.errors()).toList());
    }

    /**
     * The median as Python's {@code statistics.median}: the mean of the middle two of an even count; NaN when empty.
     */
    private static double median(List<Double> values) {
        if (values.isEmpty()) {
            return Double.NaN;
        }
        List<Double> v = values.stream().sorted().toList();
        int n = v.size();
        return n % 2 == 1 ? v.get(n / 2) : (v.get(n / 2 - 1) + v.get(n / 2)) / 2;
    }
}

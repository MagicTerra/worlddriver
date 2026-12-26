package net.magicterra.worlddriver.bot.stagewright.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;
import net.magicterra.stagewright.test.Game;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The human's numbers a benchmark course is judged against, from the course's recorded human runs: the best time and
 * the fewest errors, each the best of any finished run, as {@code bench.py report} picks them. The criterion is
 * {@code docs/dev/benchmark.md}'s: the bot's run does the course, is faster than the human's best, and has no more
 * errors than the human's fewest; on a combat course the bot's median run is judged instead.
 *
 * @param course the course's id
 * @param seconds the human's best time, by the bench's clock
 * @param errors the fewest errors of any finished human run
 */
public record HumanBest(String course, double seconds, int errors) {

    private static final Logger LOG = LogManager.getLogger("worlddriver.course");

    /** The best time in ticks, the clock the course tests run on. */
    public int ticks() {
        return (int) Math.round(seconds * CourseRecorder.TICKS_PER_SECOND);
    }

    /** Check {@code run}, scored {@code score}, against the human; each part of the criterion fails on its own. */
    public void judge(Game game, CourseRun run, CourseErrors.Score score) {
        String summary = summary(run, score);
        LOG.info("[course] {}", summary);
        game.check(run.finished(), "the bot does the course: " + summary);
        game.check(run.finished() && run.ticks() < ticks(), "the bot beats the human's best time: " + summary);
        game.check(score.errors() <= errors, "the bot makes no more errors than the human's fewest: " + summary);
    }

    /**
     * Fight a combat course by the {@code round} and check its runs against the human: every run finishes, the median
     * time beats the human's best, and the median errors are no more than the human's fewest. A fight is partly luck,
     * so the median is judged, and over more rounds when the first misses the bar ({@link FightRounds}).
     */
    public void judgeMedian(Game game, Supplier<List<CourseRun>> round, Function<CourseRun, CourseErrors.Score> score) {
        List<CourseRun> runs = new ArrayList<>();
        List<CourseErrors.Score> scores = new ArrayList<>();
        List<String> each = new ArrayList<>();
        FightRounds.fight(
                course,
                () -> round.get().forEach(run -> {
                    CourseErrors.Score scored = score.apply(run);
                    String s = summary(run, scored);
                    LOG.info("[course] {}", s);
                    runs.add(run);
                    scores.add(scored);
                    each.add(s);
                }),
                () -> FightRounds.allFinished(runs),
                () -> faster(FightRounds.medianTicks(runs)) && cleaner(FightRounds.medianErrors(scores)));
        double medianTicks = FightRounds.medianTicks(runs);
        double medianErrors = FightRounds.medianErrors(scores);
        String summary = String.format(
                Locale.ROOT,
                "%s: median %.1f ticks (human best %d), median errors %.1f (human fewest %d); runs: %s",
                course,
                medianTicks,
                ticks(),
                medianErrors,
                errors,
                String.join(" | ", each));
        LOG.info("[course] {}", summary);
        game.check(FightRounds.allFinished(runs), "every bot run does the course: " + summary);
        game.check(faster(medianTicks), "the bot's median run beats the human's best time: " + summary);
        game.check(cleaner(medianErrors), "the bot's median errors are no more than the human's fewest: " + summary);
    }

    private boolean faster(double medianTicks) {
        return medianTicks < ticks();
    }

    private boolean cleaner(double medianErrors) {
        return medianErrors <= errors;
    }

    private String summary(CourseRun run, CourseErrors.Score score) {
        return String.format(
                Locale.ROOT,
                "%s: %s in %d ticks (%.2f s; human best %d ticks, %.1f s), %s; human fewest errors %d; %s; splits %s;"
                        + " recording %s",
                course,
                run.end(),
                run.ticks(),
                run.seconds(),
                ticks(),
                seconds,
                score,
                errors,
                run.fps(),
                run.splits(),
                run.recording());
    }
}

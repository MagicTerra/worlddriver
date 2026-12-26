package net.magicterra.worlddriver.bot.stagewright.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseRecorder.BlockEvent;
import net.minecraft.core.BlockPos;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * A server bot racing the client's bot on a benchmark course: both started on the same tick, each sampled on every tick
 * and scored by the same rules ({@link CourseErrors}). The server bot does the course, takes no more than
 * {@value #TIME_SLACK} times the client's ticks and makes no more than {@value #ERROR_SLACK} errors more than the
 * client; on a combat course the medians of the runs are compared, as a combat course is judged against the human.
 *
 * <p>On natural terrain ({@link #onTerrain}) the server's errors are held to the human's fewest instead. There the two
 * bots plan their own lines through the trees, and most of their bumps are scrapes along a trunk or a block face that
 * one line takes and the other misses, so the client's count is no bar for the server's.
 *
 * @param course the course's id
 * @param errorsAtMost the most errors the server bot may make; empty to hold it to the client's errors
 */
public record CourseRace(String course, OptionalInt errorsAtMost) {

    /** A race whose server bot makes no more than {@value #ERROR_SLACK} errors more than the client's. */
    public CourseRace(String course) {
        this(course, OptionalInt.empty());
    }

    /** A race on natural terrain, whose server bot makes no more errors than {@code human}'s fewest. */
    public static CourseRace onTerrain(String course, HumanBest human) {
        return new CourseRace(course, OptionalInt.of(human.errors()));
    }

    /** The server's ticks may be at most this many times the client's. */
    public static final double TIME_SLACK = 1.15;

    /** The server may make at most this many errors more than the client. */
    public static final int ERROR_SLACK = 2;

    /** On a task course the server's ticks must be at least this many times the client's. */
    public static final double TASK_FLOOR = 0.85;

    private static final Logger LOG = LogManager.getLogger("worlddriver.course");

    /** The block events inside {@code plot}: those of the body racing on the copy of the course placed there. */
    public static Predicate<BlockEvent> inPlot(Plot plot) {
        return inBox(
                plot.at(plot.min().getX(), plot.min().getY(), plot.min().getZ()),
                plot.at(plot.max().getX(), plot.max().getY(), plot.max().getZ()));
    }

    /**
     * The block events in the box from {@code a} to {@code b}: those of the body racing on the copy of the course
     * placed there.
     */
    public static Predicate<BlockEvent> inBox(BlockPos a, BlockPos b) {
        return e -> CourseTask.in(e.pos(), a, b);
    }

    /** Check one race: the server's run against the client's. Each part fails on its own. */
    public void judge(
            Game game,
            CourseRun client,
            CourseErrors.Score clientScore,
            CourseRun server,
            CourseErrors.Score serverScore) {
        String summary = String.format(
                Locale.ROOT,
                "%s race: client %s; server %s",
                course,
                line(client, clientScore),
                line(server, serverScore));
        LOG.info("[race] {}", summary);
        judged(
                game,
                client.finished(),
                server.finished(),
                client.ticks(),
                server.ticks(),
                clientScore.errors(),
                serverScore.errors(),
                summary);
    }

    /**
     * {@link #judge} for a task course, where the server bot must not be much faster either: a body that digs, plants
     * or builds faster than the client's is not playing by a player's rules, so it takes at least {@value #TASK_FLOOR}
     * times the client's ticks.
     */
    public void judgeTask(
            Game game,
            CourseRun client,
            CourseErrors.Score clientScore,
            CourseRun server,
            CourseErrors.Score serverScore) {
        judge(game, client, clientScore, server, serverScore);
        game.check(
                !server.finished() || !client.finished() || server.ticks() >= client.ticks() * TASK_FLOOR,
                String.format(
                        Locale.ROOT,
                        "%s: the server bot takes at least %s times the client's ticks: server %d, client %d",
                        course,
                        TASK_FLOOR,
                        server.ticks(),
                        client.ticks()));
    }

    /** One race of a combat course: the two bots' runs on the same wave. */
    public record Heat(CourseRun client, CourseRun server) {}

    /**
     * Race a combat course by the {@code round} and check it: every run finishes, and the server's medians against the
     * client's, over more rounds when the first misses the bar ({@link FightRounds}).
     */
    public void judgeMedian(Game game, Supplier<List<Heat>> round, Function<CourseRun, CourseErrors.Score> score) {
        List<CourseRun> client = new ArrayList<>();
        List<CourseRun> server = new ArrayList<>();
        List<CourseErrors.Score> clientScores = new ArrayList<>();
        List<CourseErrors.Score> serverScores = new ArrayList<>();
        List<String> each = new ArrayList<>();
        FightRounds.fight(
                course,
                () -> round.get().forEach(heat -> {
                    client.add(heat.client());
                    server.add(heat.server());
                    clientScores.add(score.apply(heat.client()));
                    serverScores.add(score.apply(heat.server()));
                    String s = String.format(
                            Locale.ROOT,
                            "run %d: client %s; server %s",
                            client.size(),
                            line(heat.client(), clientScores.getLast()),
                            line(heat.server(), serverScores.getLast()));
                    LOG.info("[race] {} {}", course, s);
                    each.add(s);
                }),
                () -> FightRounds.allFinished(client) && FightRounds.allFinished(server),
                () -> inTime(FightRounds.medianTicks(client), FightRounds.medianTicks(server))
                        && cleanEnough(FightRounds.medianErrors(clientScores), FightRounds.medianErrors(serverScores)));
        double ct = FightRounds.medianTicks(client);
        double st = FightRounds.medianTicks(server);
        double ce = FightRounds.medianErrors(clientScores);
        double se = FightRounds.medianErrors(serverScores);
        String summary = String.format(
                Locale.ROOT,
                "%s race medians: client %.1f ticks %.1f errors, server %.1f ticks %.1f errors; %s",
                course,
                ct,
                ce,
                st,
                se,
                String.join(" | ", each));
        LOG.info("[race] {}", summary);
        judged(game, FightRounds.allFinished(client), FightRounds.allFinished(server), ct, st, ce, se, summary);
    }

    private static boolean inTime(double clientTicks, double serverTicks) {
        return serverTicks <= clientTicks * TIME_SLACK;
    }

    private boolean cleanEnough(double clientErrors, double serverErrors) {
        return serverErrors <= (errorsAtMost.isPresent() ? errorsAtMost.getAsInt() : clientErrors + ERROR_SLACK);
    }

    private void judged(
            Game game,
            boolean clientDone,
            boolean serverDone,
            double clientTicks,
            double serverTicks,
            double clientErrors,
            double serverErrors,
            String summary) {
        game.check(serverDone, "the server bot does the course: " + summary);
        game.check(clientDone, "the client bot does the course it is raced on: " + summary);
        game.check(
                serverDone && clientDone && inTime(clientTicks, serverTicks),
                "the server bot takes no more than " + TIME_SLACK + " times the client's ticks: " + summary);
        String bar = errorsAtMost.isPresent()
                ? "errors than the human's fewest, " + errorsAtMost.getAsInt()
                : "than " + ERROR_SLACK + " errors more than the client";
        game.check(cleanEnough(clientErrors, serverErrors), "the server bot makes no more " + bar + ": " + summary);
    }

    private static String line(CourseRun run, CourseErrors.Score score) {
        return String.format(
                Locale.ROOT,
                "%s in %d ticks, %s; splits %s; recording %s",
                run.end(),
                run.ticks(),
                score,
                run.splits(),
                run.recording());
    }
}

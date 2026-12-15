package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.List;
import java.util.function.Predicate;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Locks;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseAttempt;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseBody;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseRace;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseRecorder.BlockEvent;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseRun;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseTerrain;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseWorld;
import net.magicterra.worlddriver.bot.stagewright.kit.RouteCourse;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A server bot against the client's bot on the benchmark's natural-terrain route, {@link TerrainCourseTest}'s
 * cross-country course. Each bot gets its own copy of the course, east of the one {@link TerrainCourseTest} runs on and
 * of each other, so neither meets the other's body or the blocks the other breaks and places.
 */
@Scene("wd.crossCountry")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
@ResourceLock(Locks.WORLD_CLOCK)
@ResourceLock(Locks.TICK_RATE)
class TerrainCourseRaceTest {

    /** How far east each copy lies of the one before it: the course is 221 blocks wide, so 163 blocks of air apart. */
    private static final int COPY_SPACING = 384;

    /** About 620 blocks over hills to the top of a cliff, with the route kit and every move the bot ships with. */
    @Test
    void crossCountryRace(Game game, Client client, Player player) {
        CourseWorld.bench(game);
        Copy onClient = copy(game, COPY_SPACING);
        Copy onServer = copy(game, 2 * COPY_SPACING);
        CourseBody c = CourseBody.client(game, client, player);
        CourseBody s = CourseBody.server(game);
        onClient.course().stage(game, c);
        onServer.course().stage(game, s);
        List<CourseRun> runs = CourseAttempt.race(
                game,
                List.of(
                        onClient.course().begin(game, c, onClient.own()),
                        onServer.course().begin(game, s, onServer.own())));
        CourseRace.onTerrain(onClient.course().name(), TerrainCourseTest.CROSS_COUNTRY_HUMAN)
                .judge(
                        game,
                        runs.get(0),
                        onClient.course().score(runs.get(0)),
                        runs.get(1),
                        onServer.course().score(runs.get(1)));
    }

    /** A copy of the course: the course at its positions, and the block events in its box. */
    private record Copy(RouteCourse course, Predicate<BlockEvent> own) {}

    /** Place a copy of the course {@code east} blocks east of its own positions. */
    private static Copy copy(Game game, int east) {
        BlockPos shift = new BlockPos(east, 0, 0);
        BlockPos corner = TerrainCourseTest.CROSS_COUNTRY_CORNER.offset(shift);
        Vec3i size = CourseTerrain.placeSchematic(game, TerrainCourseTest.CROSS_COUNTRY.name(), corner);
        return new Copy(
                TerrainCourseTest.CROSS_COUNTRY.shifted(shift),
                CourseRace.inBox(corner, corner.offset(size).offset(-1, -1, -1)));
    }
}

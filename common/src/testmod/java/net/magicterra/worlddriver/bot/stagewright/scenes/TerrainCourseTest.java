package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.List;
import java.util.Map;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Locks;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseRecorder;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseRun;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseTerrain;
import net.magicterra.worlddriver.bot.stagewright.kit.HumanBest;
import net.magicterra.worlddriver.bot.stagewright.kit.RouteCourse;
import net.magicterra.worlddriver.bot.stagewright.kit.RouteCourse.Goal;
import net.magicterra.worlddriver.testcontent.TestMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * The bot against the human on the benchmark's natural-terrain route ({@code docs/dev/benchmark.md}), on the real
 * client's player. The terrain is the course's box in a world made from the course's seed with default settings, as the
 * bench's save was, with its water settled, saved as {@code stagewright/courses/cross-country.schem} and placed at its
 * own positions in the scene's flat world.
 */
@Scene("wd.crossCountry")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
@ResourceLock(Locks.WORLD_CLOCK)
@ResourceLock(Locks.TICK_RATE)
class TerrainCourseTest {

    /** {@code scripts/bench/courses/cross-country.json}; the shipped settings, no {@code botSettings}. */
    static final RouteCourse CROSS_COUNTRY = new RouteCourse(
            "cross-country",
            new Vec3(1574.5, 66, -101.5),
            160f,
            List.of(),
            new Goal(new Vec3(1385, 116, -625), 3, true),
            Map.of(),
            600 * CourseRecorder.TICKS_PER_SECOND);

    /**
     * The schematic's minimum corner in the seed's world: {@code cross-country}'s {@code terrain.box} in x and z, and
     * from below the deepest water the route swims to above the tallest tree.
     */
    static final BlockPos CROSS_COUNTRY_CORNER = new BlockPos(1370, 40, -640);

    /**
     * {@code cross-country}'s human baseline: the best of its three finished human runs, 142.575 s, which is also the
     * one with the fewest errors, 35 (three stalls, thirty-one bumps and one fall).
     */
    static final HumanBest CROSS_COUNTRY_HUMAN = new HumanBest("cross-country", 142.575, 35);

    /**
     * About 620 blocks over hills to the top of a cliff, with the route kit and every move the bot ships with: the bot
     * is faster than the human's best run and makes no more errors than the human's fewest.
     */
    @Test
    void crossCountryBeatsTheHumanBest(Game game, Client client, Player player) {
        long began = System.nanoTime();
        CourseTerrain.placeSchematic(game, CROSS_COUNTRY.name(), CROSS_COUNTRY_CORNER);
        TestMod.LOG.info("[course] cross-country: placed the course in {} ms", (System.nanoTime() - began) / 1_000_000);
        CourseRun run = CROSS_COUNTRY.runBot(game, client, player);
        CROSS_COUNTRY_HUMAN.judge(game, run, CROSS_COUNTRY.score(run));
    }
}

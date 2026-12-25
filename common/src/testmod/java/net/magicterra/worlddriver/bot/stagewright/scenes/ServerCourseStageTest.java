package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Locks;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseBody;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseKit;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/** A server bot staged on a course takes its order at once, wherever the course lies. */
@Scene("wd.scenes")
@ResourceLock(Locks.TICK_RATE)
class ServerCourseStageTest {

    /** Far from anything another test keeps loaded. */
    private static final BlockPos FIRST = new BlockPos(60000, 200, 60000);

    private static final int SPACING = 800;

    /** Several, as the ticks in which an order was refused do not always fall right after the stage. */
    private static final int COURSES = 6;

    @Test
    void serverBotStagedFarOutTakesItsOrder(Game game) {
        Settings.pin(game);
        for (int i = 0; i < COURSES; i++) {
            BlockPos start = FIRST.offset(i * SPACING, 0, 0);
            game.runOnServer(s -> {
                for (BlockPos c : BlockPos.betweenClosed(start.offset(-1, -1, -1), start.offset(4, -1, 1))) {
                    s.overworld().setBlockAndUpdate(c, Blocks.STONE.defaultBlockState());
                }
            });
            CourseBody.ServerBody body = CourseBody.server(game);
            body.stage(game, CourseKit.route(), Vec3.atBottomCenterOf(start), -90f, Map.of());
            Map<String, Object> goal = Map.of("x", start.getX() + 3, "y", start.getY(), "z", start.getZ());
            Map<String, Object> reply =
                    body.call("mc.bot.goto", Map.of("target", Map.of("kind", "position", "pos", goal)));
            assertEquals("accepted", reply.get("outcome"), "course " + i + ": " + reply);
            body.bot().remove();
        }
    }
}

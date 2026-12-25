package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.NavWalk;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

/**
 * A bridge one block wide whose far end jogs one block aside, as a nether bridge a bot fell off does: standing at the
 * near end, half a body to the jog's side, it took the bridge as walked and set off for the block after the jog.
 */
@Scene("wd.scenes")
@Execution(ExecutionMode.SAME_THREAD)
class BridgeJogTest {

    /** The dy of the bridge's blocks, over a floor a survivable drop below. */
    private static final int DECK = 0;

    private static final int FEET = DECK + 1;

    private static final int FAR_END = 5;

    private static final int TICKS = 200;

    /** The far end stays the node walked to until the bot is there, and the bot crosses without leaving the deck. */
    @Test
    void serverWalksTheWholeBridgeBeforeItsJog(
            Game game, @Plot.Centered @Plot.Size(x = 24, y = 24, z = 16) Plot plot, TestReporter reporter) {
        Settings.pin(game).set("allowBreak", false).set("allowPlace", false);
        plot.fill(-10, DECK - 8, -6, 11, DECK - 8, 6, Blocks.STONE);
        plot.fill(-6, DECK, -2, -2, DECK, 2, Blocks.STONE); // the near bank
        plot.fill(-1, DECK, 0, FAR_END, DECK, 0, Blocks.STONE); // the bridge
        plot.place(FAR_END, DECK, -1, Blocks.STONE); // its jog
        plot.fill(FAR_END + 1, DECK - 1, 0, FAR_END + 1, FEET + 2, 0, Blocks.STONE); // no cutting past the jog
        plot.fill(FAR_END + 1, DECK - 1, -1, FAR_END + 5, DECK - 1, -1, Blocks.STONE); // a step down past it
        SceneBot bot = SceneBot.spawn(game, plot.at(-2, FEET, 0));
        String jog = plot.at(FAR_END, FEET, -1).toShortString();
        double[] run = game.onServer(s -> {
            ServerPlayer fp = bot.player();
            BlockPos near = plot.at(-2, FEET, 0);
            fp.setPos(near.getX() + 0.156, near.getY(), near.getZ() - 0.065);
            bot.goTo(Targets.near(plot.at(FAR_END + 4, FEET - 1, -1), 1));
            double jogFrom = Double.MAX_VALUE;
            double lowest = fp.getY();
            for (int t = 0; t < TICKS && bot.busy(); t++) {
                bot.tick();
                lowest = Math.min(lowest, fp.getY());
                if (NavWalk.trace(bot.navigator(), "lastTickTrace").endsWith("node=" + jog)) {
                    jogFrom = Math.min(jogFrom, fp.getX() - plot.at(0, 0, 0).getX());
                }
            }
            return new double[] {jogFrom, lowest - near.getY()};
        });
        String end = NavWalk.step(bot);
        reporter.publishEntry("jog from x/lowest/end", String.format(Locale.ROOT, "%.2f/%.2f/%s", run[0], run[1], end));
        assertTrue(run[0] < Double.MAX_VALUE, "THE RIG: the walk never had the jog for its node, " + end);
        assertTrue(run[0] > FAR_END - 1.5, "the bot made for the jog from x " + run[0] + ", short of the far end");
        assertTrue(
                run[1] > -1.5 && end.startsWith("REACHED"), "the bot left the bridge: lowest " + run[1] + ", " + end);
    }
}

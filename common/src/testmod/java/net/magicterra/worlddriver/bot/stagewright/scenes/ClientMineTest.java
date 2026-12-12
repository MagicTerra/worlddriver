package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.methods.shared.Responses.SELF;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.GatherContracts;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A mine on the client's real player turns the camera to its next block instead of jumping to it. The dig's exact aim
 * bypasses the camera slew, and between two blocks mined from one stand it turned the whole way inside a tick, which a
 * watcher saw as the game stuttering.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientMineTest {

    /**
     * Largest turn in one server tick that still reads as a turn. The slew allows 30 degrees a client tick, and the
     * server's copy of the player can take two client ticks' turns in one of its own; the jump it replaces was 180.
     */
    private static final float MAX_TURN_PER_TICK = 90f;

    /** Two blocks of iron ore and their drops, with the turn between them, at a stone pickaxe's pace. */
    private static final int MINE_TICKS = 200;

    @Test
    void clientMineTurnsToTheBlockBehind(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 8, y = 8, z = 8) Plot plot,
            TestReporter reporter) {
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        // One block in front of the eye and one behind it, so the second dig needs a half turn.
        BlockPos front = plot.at(0, 2, -1);
        BlockPos behind = plot.at(0, 2, 1);
        plot.place(0, 2, -1, Blocks.IRON_ORE);
        plot.place(0, 2, 1, Blocks.IRON_ORE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), 180f);
        rig.hold(new ItemStack(Items.STONE_PICKAXE));
        rig.sync(20);

        Calls.started(
                "mine two iron ore",
                rig.tasks()
                        .mine(new GatherContracts.MineParams(
                                SELF,
                                List.of("minecraft:iron_ore"),
                                Optional.empty(),
                                2,
                                3,
                                RouteContracts.PlacePolicy.ALLOW,
                                List.of(),
                                false,
                                0)));
        float[] last = {rig.onServer(p -> p.getYRot())};
        float[] largest = {0f};
        ClientRig.End end = rig.awaitIdle(MINE_TICKS, tick -> {
            float yaw = rig.onServer(p -> p.getYRot());
            largest[0] = Math.max(largest[0], Math.abs(Mth.wrapDegrees(yaw - last[0])));
            last[0] = yaw;
        });

        reporter.publishEntry("mine.ticks", String.valueOf(end.ticks()));
        reporter.publishEntry("mine.largestTurnPerTick", String.format(Locale.ROOT, "%.1f", largest[0]));
        game.check(end.ended(), "the mine did not finish within " + MINE_TICKS + " ticks: " + end.status());
        boolean bothGone = rig.onServer(p -> p.level().getBlockState(front).isAir()
                && p.level().getBlockState(behind).isAir());
        game.check(bothGone, "both ore blocks are broken");
        game.check(
                largest[0] <= MAX_TURN_PER_TICK,
                String.format(
                        Locale.ROOT,
                        "the camera turned %.1f degrees in one tick, more than %.0f: it jumped to the block behind",
                        largest[0],
                        MAX_TURN_PER_TICK));
    }
}

package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.BuildContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * {@code mc.bot.escape} on the client's real player, whose digs land only on the block under its crosshair: a stair cut
 * up out of a closed pocket in stone and one cut down through deepslate, also past blocks only the client has, each
 * with a stone pickaxe. The server scenes of the same verb break blocks by position and cannot see a cell that rock
 * hides from the eye.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientEscapeTest {

    /** Five stair steps of stone at a stone pickaxe's pace, three blocks each, with the steps between. */
    private static final int CLIMB_TICKS = 1200;

    /** Eight stair steps of deepslate at a stone pickaxe's pace, three blocks each, with the steps between. */
    private static final int DESCENT_TICKS = 2400;

    /**
     * Each step up opens the cell over the next tread before the one above it, which the eye cannot see past the cell
     * below; the climb ends on top of the stone.
     */
    @Test
    void clientEscapeClimbsOutOfAPocketInStone(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(16) Plot plot, TestReporter reporter) {
        plot.fill(-7, -7, -7, 7, -1, 7, Blocks.STONE);
        plot.fill(0, -5, 0, 0, -4, 0, Blocks.AIR);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, -5, 0), 180f);
        rig.settings().set("allowBreak", true);
        rig.hold(new ItemStack(Items.STONE_PICKAXE));
        rig.sync(20);
        int top = plot.at(0, 0, 0).getY();

        ClientRig.End end = escape(rig, top, CLIMB_TICKS);

        reporter.publishEntry("climb.ticks", String.valueOf(end.ticks()));
        reporter.publishEntry("climb.end", rig.where());
        game.check(end.ended(), "the climb did not end within " + CLIMB_TICKS + " ticks: " + end.status());
        game.check(
                rig.feetY() >= top,
                "the climb stopped at " + rig.where() + ", below the top of the stone at y=" + top + ": "
                        + end.status());
    }

    /** Each step down opens the head, feet and landing cells of the next stair and steps onto it. */
    @Test
    void clientEscapeDigsAStairDownThroughDeepslate(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(20) Plot plot, TestReporter reporter) {
        plot.fill(-9, -9, -9, 9, 2, 9, Blocks.DEEPSLATE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 3, 0), 180f);
        rig.settings().set("allowBreak", true);
        rig.hold(new ItemStack(Items.STONE_PICKAXE));
        rig.sync(20);
        int bottom = plot.at(0, -5, 0).getY();

        ClientRig.End end = escape(rig, bottom, DESCENT_TICKS);

        reporter.publishEntry("descent.ticks", String.valueOf(end.ticks()));
        reporter.publishEntry("descent.end", rig.where());
        game.check(end.ended(), "the descent did not end within " + DESCENT_TICKS + " ticks: " + end.status());
        game.check(
                Math.floor(rig.feetY()) <= bottom,
                "the descent stopped at " + rig.where() + ", above y=" + bottom + ": " + end.status());
    }

    /**
     * Two steps down the client is told a block stands in the player's head cell, where the server has air. The player
     * crawls under it, and from the crawling eye the next stair's top cell hides behind its middle one, so the cells
     * are dug in the order the eye reaches them.
     */
    @Test
    void clientEscapeDigsOnDownWhileCrawlingUnderABlockOnlyTheClientHas(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(20) Plot plot, TestReporter reporter) {
        descendPastBlocksOnlyTheClientHas(game, client, player, plot, reporter, false);
    }

    /**
     * Two steps down the client is told blocks stand in both the head and the feet cell, where the server has air. With
     * no room to crawl the eye is inside the head block, and breaking it only brings it back, so the server is asked to
     * send it again before the stair goes on.
     */
    @Test
    void clientEscapeDigsOnDownWithItsEyeInABlockOnlyTheClientHas(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(20) Plot plot, TestReporter reporter) {
        descendPastBlocksOnlyTheClientHas(game, client, player, plot, reporter, true);
    }

    private static void descendPastBlocksOnlyTheClientHas(
            Game game, Client client, Player player, Plot plot, TestReporter reporter, boolean feetToo) {
        plot.fill(-9, -9, -9, 9, 2, 9, Blocks.DEEPSLATE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 3, 0), 180f);
        rig.settings().set("allowBreak", true);
        // The suffocation reflex digs the eye's block too; off, the stair has to deal with it alone.
        rig.settings().set("antiSuffocate", false);
        rig.hold(new ItemStack(Items.STONE_PICKAXE));
        rig.sync(20);
        int bottom = plot.at(0, -1, 0).getY();
        int walledAt = plot.at(0, 1, 0).getY();
        BlockPos[] walled = {null};

        Calls.started(
                "escape to y=" + bottom,
                rig.tasks().escape(new BuildContracts.EscapeParams(ClientRig.SELF, Optional.of(bottom), false, 0)));
        ClientRig.End end = rig.awaitIdle(DESCENT_TICKS, tick -> {
            if (walled[0] == null) {
                walled[0] = rig.onServer(p -> {
                    if (p.getBlockY() != walledAt || !p.onGround()) {
                        return null;
                    }
                    BlockPos feet = p.blockPosition();
                    p.connection.send(
                            new ClientboundBlockUpdatePacket(feet.above(), Blocks.DEEPSLATE.defaultBlockState()));
                    if (feetToo) {
                        p.connection.send(new ClientboundBlockUpdatePacket(feet, Blocks.DEEPSLATE.defaultBlockState()));
                    }
                    return feet.above();
                });
            }
        });

        reporter.publishEntry("walled.head", walled[0] == null ? "-" : walled[0].toShortString());
        reporter.publishEntry("walled.end", rig.where());
        game.check(walled[0] != null, "staging: the descent never stood two steps down at y=" + walledAt);
        game.check(end.ended(), "the descent did not end within " + DESCENT_TICKS + " ticks: " + end.status());
        game.check(
                Math.floor(rig.feetY()) <= bottom,
                "the descent stopped at " + rig.where() + ", above y=" + bottom + ": " + end.status());
    }

    private static ClientRig.End escape(ClientRig rig, int targetY, int ticks) {
        Calls.started(
                "escape to y=" + targetY,
                rig.tasks().escape(new BuildContracts.EscapeParams(ClientRig.SELF, Optional.of(targetY), false, 0)));
        return rig.awaitIdle(ticks, null);
    }
}

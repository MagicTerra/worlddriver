package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

/**
 * What a walk breaks on its way: a tube of bedrock with one plug across it, so the only way through is through the
 * plug. A plug of stone is dug and listed in the walk's result; a chest is never dug, so that walk finds no way.
 */
@Scene("wd.scenes")
class WalkEditsTest {

    /** A walk that tunnels through two stone cells says so in its result. */
    @Test
    void walkListsTheBlocksItDug(Game game, @Plot.Centered Plot plot) {
        SceneBot bot = tube(game, plot, Blocks.STONE);
        String id = game.onServer(s -> bot.goTo(Targets.block(plot.at(5, 1, 0))).actionId());
        game.await().within(600).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        List<GotoContracts.BlockAt> dug =
                ended instanceof Responses.Succeeded<Object> done && done.result() instanceof GotoContracts.Trip trip
                        ? trip.dug()
                        : List.of();
        assertTrue(ended instanceof Responses.Succeeded<?>, "the walk did not get through the stone: " + ended);
        for (BlockPos cell : List.of(plot.at(0, 1, 0), plot.at(0, 2, 0))) {
            assertTrue(
                    dug.contains(new GotoContracts.BlockAt(Targets.pos(cell), "minecraft:stone")),
                    "the result does not list the stone dug at " + cell.toShortString() + ": " + dug);
        }
    }

    /** A chest across the only way is left whole: the walk fails rather than dig it. */
    @Test
    void walkNeverDigsAChest(Game game, @Plot.Centered Plot plot) {
        SceneBot bot = tube(game, plot, Blocks.CHEST);
        String id = game.onServer(s -> bot.goTo(Targets.block(plot.at(5, 1, 0))).actionId());
        game.await().within(600).as("the walk ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(id));
        boolean chest =
                game.onServer(s -> bot.level().getBlockState(plot.at(0, 1, 0)).is(Blocks.CHEST));
        assertTrue(chest, "the walk dug the chest: " + ended);
        assertFalse(ended instanceof Responses.Succeeded<?>, "the walk arrived past a chest it may not dig: " + ended);
    }

    /**
     * A one-wide, two-high tube of bedrock from x = -5 to 5 with {@code plug} across it at x = 0, its upper cell stone,
     * and a bot with a pickaxe and an axe at the west end, free to dig and not to place.
     */
    private static SceneBot tube(Game game, Plot plot, Block plug) {
        // The last-node hold is on as a player's walk has it; the scene baseline turns it off.
        Settings.pin(game)
                .set("navigatorDebug", false)
                .set("allowBreak", true)
                .set("allowPlace", false)
                .set("navigatorHoldLastNodeUntilStanding", true);
        plot.fill(-7, 0, -1, 7, 3, 1, Blocks.BEDROCK);
        plot.fill(-6, 1, 0, 6, 2, 0, Blocks.AIR);
        plot.place(0, 1, 0, plug);
        plot.place(0, 2, 0, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot, -5, 1, 0);
        bot.give(Items.IRON_PICKAXE, 1).give(Items.IRON_AXE, 1);
        return bot;
    }
}

package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

/**
 * The walk's edge guards on the lip of a shaft a lava fall comes down, as a deep descent burned to death there: it
 * stood half off its floor beside the fall, the guard closed the shaft under the falling lava, the lava spread into the
 * bot's cell, and the guard's pin held it in the lava for 25 ticks.
 */
@Scene("wd.scenes")
@Execution(ExecutionMode.SAME_THREAD)
class LavaFallGuardTest {

    /** The dy of the floor's top block; the bot's feet are one above. */
    private static final int FLOOR = 4;

    private static final int FEET = FLOOR + 1;

    /** The dy of the source the fall comes from. */
    private static final int SOURCE = FEET + 6;

    /** Over the ticks the guard takes to spend a block on a drop it keeps meeting. */
    private static final int LEAN_TICKS = 30;

    /** Over the ticks the pin outlives the stride that raised it. */
    private static final int PINNED_TICKS = 40;

    private static final BlockState FALLING =
            Fluids.FLOWING_LAVA.getFlowing(8, true).createLegacyBlock();

    /** Leaning toward the fall for as long as it likes, the guard leaves the cell under the falling lava open. */
    @Test
    void serverLeavesTheShaftUnderALavaFallOpen(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 32, z = 16) Plot plot, TestReporter reporter) {
        Settings.pin(game).set("allowPlace", true).set("lavaProximityEscape", false);
        stage(game, plot);
        BlockPos under = plot.at(0, FLOOR, 1);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, FEET, -1)).give(Items.COBBLESTONE, 16);
        String left = game.onServer(s -> {
            bot.goTo(Targets.block(plot.at(-5, FEET, -1)));
            for (int t = 0; t < LEAN_TICKS; t++) {
                lean(bot.player(), plot);
                bot.tick();
            }
            BlockState below = s.getLevel(plot.dimension()).getBlockState(under);
            return below.getFluidState().isEmpty() ? below.toString() : "";
        });
        long fires = bot.navigator().counters().getOrDefault("strideGuardFires", 0L);
        reporter.publishEntry("guard fires", String.valueOf(fires));
        assertTrue(fires >= 12, "THE RIG: the guard fired " + fires + " times, too few to spend a block");
        assertTrue(left.isEmpty(), "the guard closed the shaft under the falling lava with " + left);
    }

    /** Lava reaching the bot while the pin still holds it lets go of the pin, so the bot can climb out. */
    @Test
    void serverIsNotPinnedInTheLavaThatReachesIt(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 32, z = 16) Plot plot, TestReporter reporter) {
        Settings.pin(game).set("allowPlace", false).set("lavaProximityEscape", false);
        stage(game, plot);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, FEET, -1));
        int[] run = game.onServer(s -> {
            ServerPlayer fp = bot.player();
            bot.goTo(Targets.block(plot.at(-5, FEET, -1)));
            boolean pinned = false;
            for (int t = 0; t < LEAN_TICKS && !pinned; t++) {
                lean(fp, plot);
                bot.tick();
                pinned = fp.isShiftKeyDown();
            }
            ServerLevel level = s.getLevel(plot.dimension());
            level.setBlockAndUpdate(
                    plot.at(0, FEET, 0),
                    Fluids.FLOWING_LAVA.getFlowing(6, false).createLegacyBlock());
            int inLava = 0;
            int held = 0;
            for (int t = 0; t < PINNED_TICKS; t++) {
                bot.tick();
                if (fp.isInLava()) {
                    inLava++;
                    held += fp.isShiftKeyDown() ? 1 : 0;
                }
            }
            return new int[] {pinned ? 1 : 0, inLava, held};
        });
        reporter.publishEntry("pinned/inLava/held", run[0] + "/" + run[1] + "/" + run[2]);
        assertTrue(run[0] == 1 && run[1] > 0, "THE RIG: the bot was not pinned, or the lava never reached it");
        assertTrue(
                run[2] <= 1, "the pin held the bot in the lava for " + run[2] + " of its " + run[1] + " ticks there");
    }

    /** A body lava cannot hurt keeps its guards while it stands in some: the drop beside it is as deadly as ever. */
    @Test
    void serverFireproofInLavaIsStillKeptOffTheDrop(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 32, z = 16) Plot plot, TestReporter reporter) {
        Settings.pin(game).set("allowPlace", false).set("lavaProximityEscape", false);
        stage(game, plot);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, FEET, -1));
        int inLava = game.onServer(s -> {
            ServerPlayer fp = bot.player();
            fp.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 1200));
            s.getLevel(plot.dimension())
                    .setBlockAndUpdate(
                            plot.at(0, FEET, 0),
                            Fluids.FLOWING_LAVA.getFlowing(6, false).createLegacyBlock());
            bot.goTo(Targets.block(plot.at(-5, FEET, -1)));
            int ticks = 0;
            for (int t = 0; t < LEAN_TICKS; t++) {
                lean(fp, plot);
                bot.tick();
                ticks += fp.isInLava() ? 1 : 0;
            }
            return ticks;
        });
        long fires = bot.navigator().counters().getOrDefault("strideGuardFires", 0L);
        reporter.publishEntry("in lava/guard fires", inLava + "/" + fires);
        assertTrue(inLava > LEAN_TICKS / 2, "THE RIG: the bot stood in lava for only " + inLava + " ticks");
        // Not merely once: on the first tick the body has not yet read the lava it stands in.
        assertTrue(fires > inLava / 2, "the guard fired " + fires + " times in " + inLava + " ticks in lava");
    }

    /**
     * A floor ending at {@code z = 0}'s near side, open below from there on, and a lava fall one cell further out. The
     * catch basin keeps the lava in the plot.
     */
    private static void stage(Game game, Plot plot) {
        plot.fill(-7, 0, -7, 7, 0, 7, Blocks.STONE);
        plot.fill(-7, 1, -7, 7, FLOOR, -1, Blocks.STONE);
        plot.fill(-1, 1, 2, 1, FLOOR, 2, Blocks.STONE); // the shaft's far wall, which a block can be set against
        plot.place(0, SOURCE + 1, 1, Blocks.STONE);
        plot.place(0, SOURCE, 1, Blocks.STONE);
        game.runOnServer(s -> {
            ServerLevel level = s.getLevel(plot.dimension());
            for (int dy = 1; dy < SOURCE; dy++) {
                level.setBlockAndUpdate(plot.at(0, dy, 1), FALLING);
            }
        });
    }

    /** Stands the body with a sliver of its sole on the floor and all the rest over the shaft, drifting at the fall. */
    private static void lean(ServerPlayer fp, Plot plot) {
        BlockPos over = plot.at(0, FEET, 0);
        fp.setPos(over.getX() + 0.5, over.getY(), over.getZ() + 0.29);
        fp.setDeltaMovement(0.0, 0.0, 0.05);
    }
}

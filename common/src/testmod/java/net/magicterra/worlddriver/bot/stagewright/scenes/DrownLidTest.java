package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts.Baseline;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A staircase cut east into a river bank, one block wide and flooded, copied out of a long run's save where the
 * client's bot drowned under a grass block at the staircase's lower end, one column short of open water.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class DrownLidTest {

    /** The minimum corner of the copied box in the save. */
    private static final BlockPos CORNER = new BlockPos(-80, 56, -213);

    private static final int BOX_X = 21;

    private static final int BOX_Y = 12;

    private static final int BOX_Z = 15;

    /** The flooded cell under the grass block, in the save, where the bot drowned. */
    private static final BlockPos POCKET = new BlockPos(-71, 61, -207);

    /** Where the bot floated in that cell, in the save, pressed up against the grass block. */
    private static final double START_X = -70.714;

    private static final double START_Y = 61.5;

    private static final double START_Z = -206.3;

    /** Air at which the drowning reflex takes over. */
    private static final int STAGED_AIR = 100;

    /** Ticks the bot is watched: the staged air and then most of its health. */
    private static final int TICKS = 300;

    /**
     * Under a grass block one column short of open water, the bot held itself up against the grass block, crouched by
     * the game for want of room to stand, and swam in place against the river's current until it drowned.
     */
    @Test
    void clientDrowningUnderALidNextToOpenWaterReachesAir(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = BOX_X + 2, y = BOX_Y + 2, z = BOX_Z + 2) Plot plot,
            TestReporter reporter) {
        BlockPos shift = placeSealed(game, plot);
        ClientRig rig =
                ClientRig.adopt(game, client, player, Level.OVERWORLD, POCKET.offset(shift), -90f, Baseline.COMPILED);
        rig.settings().set(Map.of("autoDrownEscape", true, "allowBreak", true));
        rig.hold(new ItemStack(Items.IRON_PICKAXE));
        rig.onServer(p -> {
            p.teleportTo(
                    p.serverLevel(),
                    START_X + shift.getX(),
                    START_Y + shift.getY(),
                    START_Z + shift.getZ(),
                    Set.of(),
                    -90f,
                    0f);
            p.setAirSupply(p.getMaxAirSupply());
            return null;
        });
        rig.sync(5);
        rig.onServer(p -> {
            p.setAirSupply(STAGED_AIR);
            return null;
        });
        float fullHealth = rig.onServer(p -> p.getHealth());
        float[] lowestHealth = {fullHealth};
        int[] lowestAir = {STAGED_AIR};
        int[] breathedAt = {-1};
        for (int t = 0; t < TICKS; t++) {
            game.ticks(1);
            int tick = t;
            rig.onServer(p -> {
                lowestHealth[0] = Math.min(lowestHealth[0], p.isAlive() ? p.getHealth() : 0f);
                lowestAir[0] = Math.min(lowestAir[0], p.getAirSupply());
                if (breathedAt[0] < 0 && !p.isEyeInFluid(FluidTags.WATER)) {
                    breathedAt[0] = tick;
                }
                return null;
            });
        }
        String state = rig.onServer(p ->
                String.format(Locale.ROOT, "air=%d health=%.1f", p.getAirSupply(), p.isAlive() ? p.getHealth() : 0f));
        reporter.publishEntry("lid.breathedAt", String.valueOf(breathedAt[0]));
        reporter.publishEntry("lid.lowestAir", String.valueOf(lowestAir[0]));
        reporter.publishEntry("lid.lowestHealth", String.valueOf(lowestHealth[0]));
        reporter.publishEntry("lid.end", rig.where() + " " + state);
        game.check(breathedAt[0] >= 0, "the bot never got its head out of the water in " + TICKS + " ticks, " + state);
        game.check(
                lowestHealth[0] >= fullHealth,
                "the bot drowned down to " + lowestHealth[0] + " health (air " + lowestAir[0]
                        + ") before it breathed at " + breathedAt[0] + ", ending " + rig.where());
    }

    /** Place the box one block in from every side of {@code plot}, wall it in stone, and answer the shift. */
    private static BlockPos placeSealed(Game game, Plot plot) {
        BlockPos shift = CourseTerrain.placeSaved(game, plot, "drown-lid", CORNER, 1, 1, 1);
        int top = BOX_Y + 1;
        plot.fill(0, 0, 0, BOX_X + 1, 0, BOX_Z + 1, Blocks.STONE);
        plot.fill(0, 1, 0, 0, top, BOX_Z + 1, Blocks.STONE);
        plot.fill(BOX_X + 1, 1, 0, BOX_X + 1, top, BOX_Z + 1, Blocks.STONE);
        plot.fill(1, 1, 0, BOX_X, top, 0, Blocks.STONE);
        plot.fill(1, 1, BOX_Z + 1, BOX_X, top, BOX_Z + 1, Blocks.STONE);
        return shift;
    }
}

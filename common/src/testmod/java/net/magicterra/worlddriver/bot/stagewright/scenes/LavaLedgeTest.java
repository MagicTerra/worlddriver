package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.methods.shared.Responses.SELF;

import java.util.Map;
import java.util.Set;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.GatherContracts;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockPosition;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts.Baseline;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A cobblestone bridge three blocks long at the end of a nether tunnel, over a void on both sides and beside a pit five
 * deep with lava at its bottom, copied out of a long run's save where the client's bot was walked off the bridge into
 * the pit by its own lava escape.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class LavaLedgeTest {

    /** The minimum corner of the copied box in the save. */
    private static final BlockPos CORNER = new BlockPos(126, 58, -284);

    private static final int BOX_X = 33;

    private static final int BOX_Y = 23;

    private static final int BOX_Z = 17;

    /** A cell on the bridge, in the save, where the bot is adopted before it is put where it stood. */
    private static final BlockPos BRIDGE = new BlockPos(148, 70, -276);

    /** Where the bot stood on the bridge, in the save, half over the void north of it. */
    private static final double START_X = 149.661;

    private static final double START_Y = 70.0;

    private static final double START_Z = -276.004;

    /**
     * A lava source beside the pit, in the save, keeping the cell south-east of the bridge's end flowing as it was when
     * the escape set off from it; the lava in the save had no source left and drains once placed.
     */
    private static final BlockPos SOURCE = new BlockPos(150, 69, -274);

    /**
     * The cell the bot was sent to mine, along the tunnel west of the bridge, in the save; fire there, netherrack here.
     */
    private static final BlockPos TARGET = new BlockPos(132, 69, -276);

    /** The ticks the pit's old flows take to drain, at ten a level, before the bot sets off. */
    private static final int SETTLE_TICKS = 100;

    /** Twice what the walk to the target takes. */
    private static final int TICKS = 400;

    /** The feet on the tunnel's floor at the target, one below the bridge: the lowest the walk west goes. */
    private static final double TUNNEL_FEET = 69.0;

    /**
     * Sent to mine along the tunnel from the bridge's end, beside a lava cell still flowing into the pit, the bot's
     * lava escape stepped it off the bridge into the pit and it burned to death.
     */
    @Test
    void clientMineFromTheBridgeBesideLavaKeepsOffThePit(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = BOX_X + 2, y = BOX_Y + 2, z = BOX_Z + 2) @Plot.In("minecraft:the_nether") Plot plot,
            TestReporter reporter) {
        BlockPos shift = placeSealed(game, plot);
        BlockPos source = SOURCE.offset(shift);
        BlockPos target = TARGET.offset(shift);
        ClientRig rig =
                ClientRig.adopt(game, client, player, Level.NETHER, BRIDGE.offset(shift), 90f, Baseline.COMPILED);
        rig.settings().set(Map.of("lavaProximityEscape", true, "lavaEscapeWaterRadius", 0));
        rig.onServer(p -> {
            p.level().setBlockAndUpdate(source, Blocks.LAVA.defaultBlockState());
            p.level().setBlockAndUpdate(target, Blocks.NETHERRACK.defaultBlockState());
            return null;
        });
        rig.sync(SETTLE_TICKS);
        rig.onServer(p -> {
            p.teleportTo(
                    p.serverLevel(),
                    START_X + shift.getX(),
                    START_Y + shift.getY(),
                    START_Z + shift.getZ(),
                    Set.of(),
                    90f,
                    0f);
            p.setHealth(16f);
            return null;
        });
        rig.sync(5);
        Calls.started(
                "mine the tunnel's cell",
                rig.tasks()
                        .mine(GatherContracts.MineParams.cell(
                                SELF, new BlockPosition(target.getX(), target.getY(), target.getZ()))));
        double[] lowest = {Double.MAX_VALUE};
        ClientRig.End end = rig.awaitIdle(TICKS, t -> lowest[0] = Math.min(lowest[0], rig.feetY()));
        float health = rig.onServer(p -> p.isAlive() ? p.getHealth() : 0f);
        double floor = TUNNEL_FEET + shift.getY();
        reporter.publishEntry("ledge.lowest", String.format("%.2f", lowest[0] - shift.getY()));
        reporter.publishEntry("ledge.health", String.valueOf(health));
        reporter.publishEntry("ledge.end", rig.where() + " " + end.status().lastProcessEnd());
        game.check(health > 0f, "the bot died beside the pit, " + rig.where() + ": " + end.status());
        game.check(
                lowest[0] >= floor - 0.5,
                "the bot went down to y=" + String.format("%.2f", lowest[0] - shift.getY()) + ", into the pit, ending "
                        + rig.where());
        game.check(end.ended(), "the mine did not finish within " + TICKS + " ticks: " + end.status());
    }

    /** Place the box one block in from every side of {@code plot}, wall it in netherrack, and answer the shift. */
    private static BlockPos placeSealed(Game game, Plot plot) {
        BlockPos shift = CourseTerrain.placeSaved(game, plot, "lava-ledge", CORNER, 1, 1, 1);
        int top = BOX_Y + 1;
        plot.fill(0, 0, 0, BOX_X + 1, 0, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(0, top, 0, BOX_X + 1, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(0, 1, 0, 0, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(BOX_X + 1, 1, 0, BOX_X + 1, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(1, 1, 0, BOX_X, top, 0, Blocks.NETHERRACK);
        plot.fill(1, 1, BOX_Z + 1, BOX_X, top, BOX_Z + 1, Blocks.NETHERRACK);
        return shift;
    }
}

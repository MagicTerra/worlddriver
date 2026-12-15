package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts.Baseline;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.CourseTerrain;
import net.magicterra.worlddriver.bot.stagewright.kit.Routes;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A cobblestone bridge one block wide and six long over a pit seventeen deep in the Nether, copied out of a long run's
 * save where the client's bot fell twice: off the bridge's side halfway across, and later off the top of a tower it had
 * built beside the pit, jumping for a block diagonally above.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class NetherBridgeTest {

    /** The minimum corner of the copied box in the save. */
    private static final BlockPos CORNER = new BlockPos(98, 50, -305);

    private static final int BOX_X = 48;

    private static final int BOX_Y = 46;

    private static final int BOX_Z = 78;

    /** Where the walk set off, in the save, on the nylium west of the bridge. */
    private static final BlockPos START = new BlockPos(110, 71, -238);

    /**
     * A goal far past the bridge, in the save, whose route crosses it and turns north at its east end as the run's did.
     */
    private static final BlockPos GOAL = new BlockPos(133, 69, -260);

    /** The bridge's cells, in the save: x 121 to 126 at z -238, feet at 72 on the cobblestone. */
    private static final int BRIDGE_WEST = 121;

    private static final int BRIDGE_EAST = 126;

    private static final int BRIDGE_Z = -238;

    private static final double BRIDGE_FEET = 72.0;

    /** Blocks the run placed climbing out of the pit after the fall off the bridge, in the save. */
    private static final int[][] PIT_CLIMB = {
        {126, 56, -239},
        {126, 57, -239},
        {125, 55, -239},
        {124, 55, -239},
        {124, 55, -240},
        {124, 55, -241},
        {123, 56, -242}
    };

    /** Blocks the run placed on its next walk, the one that ended in a second fall, in the save. */
    private static final int[][] CAUSEWAY = {
        {106, 63, -264},
        {105, 63, -264},
        {104, 63, -264},
        {104, 63, -263},
        {104, 63, -262},
        {104, 63, -261},
        {104, 63, -260},
        {104, 63, -259},
        {104, 63, -258},
        {104, 63, -257},
        {105, 63, -257},
        {105, 63, -256},
        {106, 63, -256},
        {107, 63, -256},
        {108, 63, -255},
        {109, 63, -255},
        {110, 63, -255},
        {110, 63, -254},
        {111, 63, -254},
        {112, 64, -253},
        {112, 64, -252},
        {113, 64, -252},
        {114, 63, -251},
        {115, 64, -250},
        {116, 64, -250},
        {116, 64, -249},
        {117, 64, -249},
        {118, 64, -249},
        {118, 65, -249},
        {118, 66, -249},
        {118, 67, -249},
        {118, 67, -248},
        {118, 67, -247},
        {118, 67, -246},
        {118, 67, -245},
        {118, 68, -245},
        {118, 69, -245},
        {118, 70, -245},
        {118, 71, -245},
        {118, 72, -245},
        {118, 73, -245},
        {118, 74, -245}
    };

    /** The blocks the run's agent let the bot build with. */
    private static final List<String> BUILD_BLOCKS = List.of(
            "minecraft:dirt",
            "minecraft:cobblestone",
            "minecraft:cobbled_deepslate",
            "minecraft:netherrack",
            "minecraft:stone",
            "minecraft:andesite",
            "minecraft:diorite",
            "minecraft:granite");

    /** Health the bot had when it set off. */
    private static final float HEALTH = 19f;

    /** Three times the walk to the bridge's far end, which takes about ten seconds. */
    private static final int TICKS = 600;

    /** Walking on past a bridge one block wide over a pit, the bot walked off the bridge's side. */
    @Test
    void clientWalkAcrossAOneWideNetherBridgeStaysOnIt(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = BOX_X + 2, y = BOX_Y + 2, z = BOX_Z + 2) @Plot.In("minecraft:the_nether") Plot plot,
            TestReporter reporter) {
        BlockPos shift = placeSealed(game, plot, List.of(PIT_CLIMB, CAUSEWAY));
        ClientRig rig =
                ClientRig.adopt(game, client, player, Level.NETHER, START.offset(shift), -90f, Baseline.COMPILED);
        rig.settings().set("buildBlockWhitelist", BUILD_BLOCKS);
        rig.hold(
                new ItemStack(Items.IRON_PICKAXE),
                new ItemStack(Items.NETHERRACK, Items.NETHERRACK.getDefaultMaxStackSize()),
                new ItemStack(Items.NETHERRACK, Items.NETHERRACK.getDefaultMaxStackSize()));
        rig.onServer(p -> {
            p.setHealth(HEALTH);
            return null;
        });
        rig.sync(5);
        Calls.started(
                "goto past the bridge",
                rig.tasks()
                        .goTo(new GotoContracts.Params(
                                ClientRig.SELF,
                                Optional.of(Targets.near(GOAL.offset(shift), 1)),
                                false,
                                Optional.of(Routes.plain().build()),
                                Optional.empty(),
                                false,
                                Optional.empty(),
                                false,
                                0)));
        // Watched from the bridge's west end to a block past its east end; the walk on beyond is not this test's.
        double[] lowest = {Double.MAX_VALUE};
        boolean[] across = {false};
        for (int t = 0; t < TICKS && !across[0]; t++) {
            game.ticks(1);
            rig.onServer(p -> {
                double x = p.getX() - shift.getX();
                double z = p.getZ() - shift.getZ();
                if (x >= BRIDGE_WEST && x < BRIDGE_EAST + 2 && Math.abs(z - (BRIDGE_Z + 0.5)) < 3) {
                    lowest[0] = Math.min(lowest[0], p.getY() - shift.getY());
                }
                across[0] = x >= BRIDGE_EAST + 1.5 && p.getY() - shift.getY() >= BRIDGE_FEET - 1.5;
                return null;
            });
        }
        rig.cancel();
        float health = rig.onServer(p -> p.isAlive() ? p.getHealth() : 0f);
        reporter.publishEntry("bridge.lowest", String.format("%.2f", lowest[0]));
        reporter.publishEntry("bridge.across", String.valueOf(across[0]));
        reporter.publishEntry("bridge.health", String.valueOf(health));
        reporter.publishEntry("bridge.end", rig.where());
        game.check(
                lowest[0] >= BRIDGE_FEET - 0.5,
                "the bot went down to y=" + String.format("%.2f", lowest[0]) + " beside the bridge, at " + health
                        + " health, ending " + rig.where());
        game.check(across[0], "the bot did not get across the bridge in " + TICKS + " ticks: " + rig.where());
    }

    /** The top of the tower the run built on its next walk, in the save, where it set foot over the void and fell. */
    private static final BlockPos TOWER_TOP = new BlockPos(118, 75, -245);

    /** The goal the run's agent gave, in the save. */
    private static final BlockPos RUN_GOAL = new BlockPos(133, 64, -297);

    /** Health left after the fall off the bridge, which made the tower's sixteen-block drop lethal. */
    private static final float HEALTH_AFTER_FALL = 6f;

    private static final int TOWER_TICKS = 600;

    /**
     * The deepest drop a route plans, four blocks, with a jump's rise on top. The way down to the goal plans such a
     * drop; the run's missed jump off the tower fell thirteen.
     */
    private static final float DEEPEST_PLANNED_FALL = 5.5f;

    /** On top of a tower with one block left in the hand and more in the pack, the bot stepped off into the void. */
    @Test
    void clientStepOffATowerTopWithTheLastBlockInHandStaysUp(
            Game game,
            Client client,
            Player player,
            @Plot.Size(x = BOX_X + 2, y = BOX_Y + 2, z = BOX_Z + 2) @Plot.In("minecraft:the_nether") Plot plot,
            TestReporter reporter) {
        BlockPos shift = placeSealed(game, plot, List.<int[][]>of());
        ClientRig rig =
                ClientRig.adopt(game, client, player, Level.NETHER, TOWER_TOP.offset(shift), 0f, Baseline.COMPILED);
        rig.settings().set("buildBlockWhitelist", BUILD_BLOCKS);
        ItemStack[] slots = new ItemStack[11];
        Arrays.fill(slots, ItemStack.EMPTY);
        slots[0] = new ItemStack(Items.NETHERRACK, 1);
        slots[1] = new ItemStack(Items.IRON_PICKAXE);
        slots[9] = new ItemStack(Items.NETHERRACK, 30);
        slots[10] = new ItemStack(Items.NETHERRACK, 47);
        rig.hold(slots);
        rig.onServer(p -> {
            p.setHealth(HEALTH_AFTER_FALL);
            return null;
        });
        rig.sync(5);
        Calls.started(
                "goto off the tower",
                rig.tasks()
                        .goTo(new GotoContracts.Params(
                                ClientRig.SELF,
                                Optional.of(Targets.near(RUN_GOAL.offset(shift), 3)),
                                false,
                                Optional.of(Routes.plain().build()),
                                Optional.empty(),
                                false,
                                Optional.empty(),
                                false,
                                0)));
        float[] longestFall = {0f};
        ClientRig.End end = rig.awaitIdle(
                TOWER_TICKS,
                t -> rig.onServer(p -> {
                    longestFall[0] = Math.max(longestFall[0], p.fallDistance);
                    return null;
                }));
        rig.cancel();
        float health = rig.onServer(p -> p.isAlive() ? p.getHealth() : 0f);
        reporter.publishEntry("tower.longestFall", String.format("%.2f", longestFall[0]));
        reporter.publishEntry("tower.health", String.valueOf(health));
        reporter.publishEntry("tower.end", rig.where() + " " + end.status().lastProcessEnd());
        game.check(
                longestFall[0] <= DEEPEST_PLANNED_FALL,
                "the bot fell " + String.format("%.2f", longestFall[0]) + " blocks, more than a planned drop, at "
                        + health + " health, ending " + rig.where());
    }

    /**
     * Place the box one block in from every side of {@code plot} with {@code cleared} back to air, wall it in
     * netherrack, and answer the shift.
     */
    private static BlockPos placeSealed(Game game, Plot plot, List<int[][]> cleared) {
        BlockPos shift = CourseTerrain.placeSaved(game, plot, "nether-bridge", CORNER, 1, 1, 1);
        BlockPos origin = plot.at(0, 0, 0);
        for (int[][] blocks : cleared) {
            for (int[] placed : blocks) {
                BlockPos at = new BlockPos(placed[0], placed[1], placed[2])
                        .offset(shift)
                        .subtract(origin);
                plot.place(at.getX(), at.getY(), at.getZ(), Blocks.AIR);
            }
        }
        int top = BOX_Y + 1;
        plot.fill(0, 0, 0, BOX_X + 1, 0, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(0, top, 0, BOX_X + 1, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(0, 1, 0, 0, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(BOX_X + 1, 1, 0, BOX_X + 1, top, BOX_Z + 1, Blocks.NETHERRACK);
        plot.fill(1, 1, 0, BOX_X, top, 0, Blocks.NETHERRACK);
        plot.fill(1, 1, BOX_Z + 1, BOX_X, top, BOX_Z + 1, Blocks.NETHERRACK);
        // A cell cleared back to air can free the gravel above it.
        CourseTerrain.settle(game, plot);
        return shift;
    }
}

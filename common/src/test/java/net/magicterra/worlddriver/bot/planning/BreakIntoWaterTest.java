package net.magicterra.worlddriver.bot.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import net.magicterra.worlddriver.VanillaBoot;
import net.magicterra.worlddriver.bot.rules.Move;
import net.magicterra.worlddriver.bot.rules.moves.StairUpBreak;
import net.magicterra.worlddriver.bot.rules.moves.TraverseBreak;
import net.magicterra.worlddriver.config.BotConfig;
import net.magicterra.worlddriver.config.WorldConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A stair or a tunnel dug through rock never opens a cell to the water over or beside it: the water pours in and runs
 * down the passage, and a stair cut into an aquifer filled from the top and drowned the bot climbing it.
 */
class BreakIntoWaterTest {

    private static final BlockPos FROM = new BlockPos(0, 65, 0);

    private BotConfig.ConfigPin pin;

    @BeforeAll
    static void boot() {
        VanillaBoot.boot();
    }

    @BeforeEach
    void pinBaseline() {
        pin = BotConfig.pinnedBaseline();
        WorldConfig.allowBreak = true;
    }

    @AfterEach
    void restore() {
        pin.close();
    }

    /** Stone all round a cell two high at {@link #FROM}, and an iron pickaxe to dig it with. */
    private static BlockMapView pit() {
        BlockMapView w = new BlockMapView();
        w.fill(-3, 60, -3, 3, 70, 3, Blocks.STONE);
        w.fill(0, FROM.getY(), 0, 0, FROM.getY() + 1, 0, Blocks.AIR);
        w.give(new ItemStack(Items.IRON_PICKAXE));
        return w;
    }

    @Test
    void aStairThroughDryRockDigsItsThreeCells() {
        Move.Edge e = new StairUpBreak(1, 0).eval(pit(), FROM);
        assertNotNull(e, "a step up east through stone");
        assertEquals(List.of(FROM.above(2), FROM.offset(1, 1, 0), FROM.offset(1, 2, 0)), e.toBreak);
    }

    @Test
    void aStairStopsShortOfWaterBesideTheStep() {
        BlockMapView w = pit().set(2, FROM.getY() + 1, 0, Blocks.WATER);
        assertNull(new StairUpBreak(1, 0).eval(w, FROM), "the step's foot cell has water beside it");
    }

    @Test
    void aStairStopsShortOfWaterOverTheStep() {
        BlockMapView w = pit().set(1, FROM.getY() + 3, 0, Blocks.WATER);
        assertNull(new StairUpBreak(1, 0).eval(w, FROM), "the step's head cell has water over it");
    }

    @Test
    void aStairStopsShortOfWaterBesideTheCellOverTheHead() {
        BlockMapView w = pit().set(-1, FROM.getY() + 2, 0, Blocks.WATER);
        assertNull(new StairUpBreak(1, 0).eval(w, FROM), "the cell over the bot's head has water beside it");
    }

    @Test
    void aTunnelStopsShortOfWaterBesideIt() {
        BlockMapView w = pit().set(2, FROM.getY(), 0, Blocks.WATER);
        assertNull(new TraverseBreak(1, 0).eval(w, FROM), "the tunnel's next cell has water beside it");
    }

    @Test
    void theWaterTheBotStandsInIsNoNewLeak() {
        BlockMapView w = pit().set(FROM, Blocks.WATER.defaultBlockState());
        assertNotNull(new TraverseBreak(1, 0).eval(w, FROM), "wading, the bot digs into the bank beside its feet");
    }
}

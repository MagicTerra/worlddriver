package net.magicterra.worlddriver.bot.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import net.magicterra.worlddriver.VanillaBoot;
import net.magicterra.worlddriver.bot.rules.Move;
import net.magicterra.worlddriver.bot.rules.moves.DownBreak;
import net.magicterra.worlddriver.config.BotConfig;
import net.magicterra.worlddriver.config.RulesConfig;
import net.magicterra.worlddriver.config.WorldConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Where a dig straight down comes to rest: on the block two below, or on the floor of a cave under a thin roof. */
class DownBreakLandingTest {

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
        RulesConfig.pathfinderMaxDryFall = 4;
    }

    @AfterEach
    void restore() {
        pin.close();
    }

    /**
     * Stone from the cave floor up to under the feet, with {@code caveHeight} cells of air left open under the roof.
     */
    private static BlockMapView roofOver(int caveHeight) {
        BlockMapView w = new BlockMapView();
        int roof = FROM.getY() - 1;
        int floor = roof - caveHeight - 1;
        w.fill(-2, floor - 2, -2, 2, roof, 2, Blocks.STONE);
        if (caveHeight > 0) {
            w.fill(-2, floor + 1, -2, 2, roof - 1, 2, Blocks.AIR);
        }
        w.give(new ItemStack(Items.IRON_PICKAXE));
        return w;
    }

    @Test
    void aSolidBlockTwoBelowIsLandedOn() {
        Move.Edge e = new DownBreak().eval(roofOver(0), FROM);
        assertNotNull(e, "a dig onto solid ground two below");
        assertEquals(FROM.below(), e.to);
    }

    @Test
    void aCaveUnderAOneBlockRoofIsDroppedInto() {
        Move.Edge e = new DownBreak().eval(roofOver(3), FROM);
        assertNotNull(e, "a dig through a one-block roof onto the floor of a cave three high, a fall of four");
        assertEquals(FROM.below(4), e.to);
        assertEquals(List.of(FROM.below()), e.toBreak);
    }

    @Test
    void aCaveDeeperThanTheDryFallIsRefused() {
        assertNull(new DownBreak().eval(roofOver(4), FROM), "a fall of five is over the dry-fall limit of four");
    }

    @Test
    void waterOnTheWayDownIsRefused() {
        BlockMapView w = roofOver(3);
        w.set(FROM.below(3), Blocks.WATER.defaultBlockState());
        assertNull(new DownBreak().eval(w, FROM), "water in the cave under the roof");
    }
}

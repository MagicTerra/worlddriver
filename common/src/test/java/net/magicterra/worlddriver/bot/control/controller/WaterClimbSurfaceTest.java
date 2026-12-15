package net.magicterra.worlddriver.bot.control.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.magicterra.worlddriver.debug.GridWorldView;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/** The water surface a climb-out measures its exits and risers from, wherever in the bob the feet are. */
class WaterClimbSurfaceTest {

    private static final int SURFACE = 8;

    /** Water three deep over a stone floor, open air above, the bank at x=5. */
    private static GridWorldView pool() {
        GridWorldView g = new GridWorldView(-1, 0, -3, 8, SURFACE + 6, 7);
        g.fill(-1, 0, -3, 6, SURFACE + 1, 3, GridWorldView.SOLID);
        g.fill(0, SURFACE + 1, -2, 4, SURFACE + 5, 2, GridWorldView.AIR);
        g.fill(0, SURFACE - 2, -2, 4, SURFACE, 2, GridWorldView.WATER);
        return g;
    }

    @Test
    void feetInTheTopWaterCellMeasureFromIt() {
        assertEquals(new BlockPos(4, SURFACE, 0), WaterClimb.surfaceCell(pool(), new BlockPos(4, SURFACE, 0)));
    }

    @Test
    void feetLiftedClearOfTheWaterAtTheTopOfABobMeasureFromTheWaterUnderThem() {
        assertEquals(new BlockPos(4, SURFACE, 0), WaterClimb.surfaceCell(pool(), new BlockPos(4, SURFACE + 1, 0)));
    }

    @Test
    void feetSunkUnderTheSurfaceMeasureFromTheTopOfTheColumn() {
        assertEquals(new BlockPos(4, SURFACE, 0), WaterClimb.surfaceCell(pool(), new BlockPos(4, SURFACE - 2, 0)));
    }

    @Test
    void feetOnDryGroundMeasureFromThemselves() {
        assertEquals(new BlockPos(5, SURFACE + 2, 0), WaterClimb.surfaceCell(pool(), new BlockPos(5, SURFACE + 2, 0)));
    }
}

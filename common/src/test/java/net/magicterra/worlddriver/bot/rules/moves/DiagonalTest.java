package net.magicterra.worlddriver.bot.rules.moves;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Set;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.debug.GridWorldView;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/**
 * A diagonal crossing needs something under the body all the way: one end in a vine with no floor and both corners open
 * to a drop leave half of it over nothing.
 */
class DiagonalTest {
    /** {@code grid} with the given cells climbable, as a hanging vine is. */
    private record Vines(GridWorldView grid, Set<BlockPos> vines) implements WorldView {
        @Override
        public boolean isSolid(BlockPos p) {
            return grid.isSolid(p);
        }

        @Override
        public boolean isPassable(BlockPos p) {
            return grid.isPassable(p);
        }

        @Override
        public boolean isHazard(BlockPos p) {
            return grid.isHazard(p);
        }

        @Override
        public boolean isWater(BlockPos p) {
            return grid.isWater(p);
        }

        @Override
        public boolean isClimbable(BlockPos p) {
            return vines.contains(p);
        }
    }

    private static final BlockPos VINE = new BlockPos(2, 10, 1);

    private static final BlockPos LEDGE = new BlockPos(1, 10, 2);

    /**
     * A ledge floored at y=9 diagonal to a vine hanging from y=10 down to y=8 over a pit floored at y=0, the corner
     * cells between them open down to that floor: the nether ledge at 147,71,-277 and the vine at 148,71,-278.
     */
    private static GridWorldView pit() {
        GridWorldView g = new GridWorldView(0, 0, 0, 4, 14, 4);
        g.fill(0, 0, 0, 3, 0, 3, GridWorldView.SOLID);
        g.set(1, 9, 2, GridWorldView.SOLID);
        return g;
    }

    private static Set<BlockPos> vineColumn() {
        return Set.of(VINE, VINE.below(), VINE.below(2));
    }

    @Test
    void noCrossingOutOfAHangingVineOverOpenCorners() {
        assertNull(new Diagonal(-1, 1).eval(new Vines(pit(), vineColumn()), VINE));
    }

    @Test
    void noCrossingIntoAHangingVineOverOpenCorners() {
        // The same pit mirrored: the floor is at the start, the vine hangs at the end.
        GridWorldView g = pit();
        g.set(1, 9, 2, GridWorldView.AIR);
        g.set(2, 9, 1, GridWorldView.SOLID);
        Set<BlockPos> vineAtTheEnd = Set.of(LEDGE, LEDGE.below(), LEDGE.below(2));
        assertNull(new Diagonal(-1, 1).eval(new Vines(g, vineAtTheEnd), VINE));
    }

    @Test
    void aFlooredCornerCarriesTheCrossing() {
        GridWorldView g = pit();
        g.set(1, 9, 1, GridWorldView.SOLID);
        assertNotNull(new Diagonal(-1, 1).eval(new Vines(g, vineColumn()), VINE));
    }
}

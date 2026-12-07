package net.magicterra.worlddriver.bot.behavior;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.magicterra.worlddriver.debug.GridWorldView;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/**
 * A bunker is sealed when the four sides of the foot cell, the four of the head cell and the cell above the head are
 * all solid. Read from the blocks each time, so a pocket breached after it was sealed reads open.
 */
class BunkerEnclosureTest {

    @Test
    void enclosureIsReadFromTheBlocks() {
        int y = 21;
        GridWorldView w = new GridWorldView(0, y - 1, 0, 16, 6, 16);
        BlockPos footCell = new BlockPos(8, y, 8);
        BlockPos headCell = footCell.above();
        for (BlockPos b : new BlockPos[] {
            footCell.north(),
            footCell.south(),
            footCell.east(),
            footCell.west(),
            headCell.north(),
            headCell.south(),
            headCell.east(),
            headCell.west(),
            headCell.above()
        }) {
            w.set(b.getX(), b.getY(), b.getZ(), GridWorldView.SOLID);
        }
        assertTrue(BunkerProcess.enclosed(w, footCell), "a fully enclosed 1×1 pocket reads enclosed");
        w.set(headCell.getX(), headCell.getY() + 1, headCell.getZ(), GridWorldView.AIR);
        assertFalse(BunkerProcess.enclosed(w, footCell), "a pocket with a broken roof reads open");
    }
}

package net.magicterra.worlddriver.bot.behavior;

import static net.magicterra.worlddriver.config.Mod.LOG;

import java.util.HashSet;
import java.util.Set;
import net.magicterra.worlddriver.config.ControlConfig;
import net.magicterra.worlddriver.config.WorldConfig;
import net.magicterra.worlddriver.game.body.BlockInteraction;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.Equipment;
import net.magicterra.worlddriver.game.observe.BuildBlocks;
import net.magicterra.worlddriver.game.observe.CellText;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * The pillar a mine builds up the column of a trunk it has cut from below, and takes down again before it leaves.
 *
 * <p>Cut from its foot, a trunk leaves an open column the bot stands in, and reach ends four logs up: a twelve-log
 * trunk was felled to half and the rest reported unreachable. A person builds up that same column, one block under the
 * feet at a time, of the dirt they carry or of the logs just cut, and fells the rest from the top. The pathfinder's
 * pillar move builds it once the stand is asked for; this class picks that stand, remembers which cells became the
 * pillar, and digs them out from the top down when the mine is done, so no block the bot built is left standing.
 */
final class TrunkPillar {

    /** How far below its block a stand sits when the rise allows: the head then clears the block on the last jump. */
    private static final int STAND_BELOW = 3;

    /** Furthest a stand may sit below its block: the eye is then under four blocks from the block's centre. */
    private static final int MAX_BELOW = 4;

    /** Furthest a stand sits above its column's floor: a rise of four from feet up to two below the floor. */
    private static final int MAX_COLUMN_DEPTH = 7;

    /** Cells of the column the bot has built in, a block it placed in each. */
    private final Set<BlockPos> cells = new HashSet<>();

    /** Ticks spent on the pillar block now being dug out. */
    private int digTicks;

    /** Ticks spent building up to the current stand. */
    private int riseTicks;

    /** The cell the feet left on the last jump, which the next block fills. */
    private BlockPos rung;

    /**
     * A stand under {@code block} in its own column, with the column open from the block down to a floor near
     * {@code foot}, so building up from the floor reaches it; null when the column is closed, the stand would be more
     * than {@code maxRise} above the feet or more than {@link #MAX_BELOW} under the block, or there is nothing to build
     * with ({@code canBuild}, see {@link #canBuild}). Two below the block when the rise allows, where the head cell is
     * the open column itself.
     */
    static BlockPos standBelow(Level lvl, BlockPos block, BlockPos foot, int maxRise, boolean canBuild) {
        // Three below, not two: from two below the jump onto the last rung meets the log with the head and lifts the
        // feet a fifth of a block over the rung, a window a client's placement, waiting on its use delay, missed. A bot
        // that took the first log above its reach from the floor stands lower still.
        int standY = Math.min(block.getY() - STAND_BELOW, foot.getY() + maxRise);
        BlockPos stand = new BlockPos(block.getX(), standY, block.getZ());
        int rise = standY - foot.getY();
        if (!canBuild || !WorldConfig.allowPlace || rise < 1 || block.getY() - standY > MAX_BELOW) {
            return null;
        }
        BlockPos cell = block.below();
        while (!lvl.getBlockState(cell).blocksMotion()) {
            if (cell.getY() < foot.getY() - 1) {
                return null;
            }
            cell = cell.below();
        }
        // The first solid cell under the open column is the floor the pillar starts from; the stand must be above it.
        return cell.getY() < stand.getY() - 1 && cell.getY() >= foot.getY() - 2 ? stand : null;
    }

    /**
     * Whether {@code p} carries a block a pillar may be built of: the dug and other blocks first, the logs and planks
     * it gathered last, as the pillar's own hand picks them.
     */
    static boolean canBuild(Player p) {
        return BuildBlocks.bestFootingSlot(p.getInventory(), true, BuildBlocks.GATHERED) >= 0;
    }

    /**
     * Note the block under the feet as part of the pillar when it stands in a cell this mine broke: whatever is there
     * now the bot put there.
     */
    void noteUnderFeet(Player p, Level lvl, Set<BlockPos> mined) {
        BlockPos under = p.blockPosition().below();
        if (mined.contains(under) && !lvl.getBlockState(under).isAir() && cells.add(under.immutable())) {
            LOG.info("[mine] pillar block at {}", CellText.of(under));
        }
    }

    /** Whether {@code cell} is a block of the pillar, which the scan must not take for a target. */
    boolean contains(BlockPos cell) {
        return cells.contains(cell);
    }

    /**
     * Where the walk to {@code stand} ends: for a stand up {@code block}'s own column, the column's floor, from which
     * {@link #tickRise} builds; otherwise the stand. Handed the stand itself, the navigator pillared toward it from
     * beside the column, stalled a block short and left its pillar standing.
     */
    static BlockPos approach(Level lvl, BlockPos block, BlockPos stand) {
        if (stand.getX() != block.getX() || stand.getZ() != block.getZ() || stand.getY() >= block.getY()) {
            return stand;
        }
        BlockPos cell = stand;
        int lowest = stand.getY() - MAX_COLUMN_DEPTH;
        while (cell.getY() > lowest && !lvl.getBlockState(cell.below()).blocksMotion()) {
            cell = cell.below();
        }
        return cell;
    }

    /**
     * Whether {@link #tickRise} has the climb to {@code stand}: the feet are in its column and not above it. The cell
     * itself counts, as the last jump carries the feet into it a few ticks before they land on the rung; handed back to
     * the navigator then, the bot was walked to the column's floor and the log retired as out of reach.
     */
    static boolean climbsTo(Player p, BlockPos stand) {
        BlockPos foot = p.blockPosition();
        return stand.getX() == foot.getX() && stand.getZ() == foot.getZ() && stand.getY() >= foot.getY();
    }

    /**
     * One tick of building up to {@code stand}, straight above the feet: jump in place and set a block in the cell the
     * feet left once they are clear of it, with no walking and the sneak held while grounded so the bot cannot step off
     * a pillar one block wide. The navigator's pillar steers toward the column's centre between rungs, and on a bare
     * pillar that walk took the bot over the edge five blocks up.
     */
    Rise tickRise(Body a, BlockInteraction blocks, Equipment equipment, Player p, BlockPos stand) {
        BlockPos foot = p.blockPosition();
        a.commandMove(0f, 0f);
        if (p.onGround() && foot.getY() >= stand.getY()) {
            a.commandSneak(false);
            a.commandJump(false);
            riseTicks = 0;
            return Rise.ARRIVED;
        }
        if (foot.getX() != stand.getX()
                || foot.getZ() != stand.getZ()
                || ++riseTicks > ControlConfig.breakTimeoutTicks) {
            a.commandSneak(false);
            a.commandJump(false);
            riseTicks = 0;
            return Rise.STUCK;
        }
        if (!equipment.holdPillarBlock()) {
            a.commandSneak(false);
            return Rise.STUCK;
        }
        if (p.onGround()) {
            a.commandSneak(true);
            rung = foot.immutable();
            a.commandJump(a.turnTowardBlock(foot.below()));
            return Rise.CLIMBING;
        }
        a.commandJump(false);
        if (rung != null
                && p.getY() >= rung.getY() + 1.0
                && p.level().getBlockState(rung).isAir()) {
            blocks.placeOn(rung.below(), Direction.UP);
        }
        return Rise.CLIMBING;
    }

    /** How a tick of {@link #tickRise} left the climb. */
    enum Rise {
        CLIMBING,
        ARRIVED,
        STUCK
    }

    /**
     * One tick of taking the pillar down: dig out the pillar block under the feet once standing on it, and let the bot
     * drop onto the next. True while there is pillar left to dig; false once the bot stands on anything else.
     */
    boolean tickTakeDown(Body a, BlockInteraction blocks, Equipment equipment, Player p, Level lvl) {
        if (cells.isEmpty()) {
            return false;
        }
        a.commandMove(0f, 0f);
        a.commandJump(false);
        if (!p.onGround()) {
            blocks.breakHold(false);
            return true;
        }
        BlockPos under = p.blockPosition().below();
        if (!cells.contains(under)) {
            // Off the column: what is left of the pillar is not under the bot, and a dig from here would reach across.
            cells.clear();
            blocks.breakHold(false);
            return false;
        }
        if (lvl.getBlockState(under).isAir() || ++digTicks > ControlConfig.breakTimeoutTicks) {
            cells.remove(under);
            digTicks = 0;
            blocks.breakHold(false);
            return true;
        }
        if (digTicks == 1) {
            equipment.selectTool(under);
        }
        if (!a.turnTowardBlock(under)) {
            blocks.breakHold(false);
            return true;
        }
        a.aimAtBlock(under);
        blocks.breakHold(true);
        blocks.continueDestroy(under);
        return true;
    }
}

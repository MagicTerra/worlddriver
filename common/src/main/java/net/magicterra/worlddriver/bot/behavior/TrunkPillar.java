package net.magicterra.worlddriver.bot.behavior;

import static net.magicterra.worlddriver.config.Mod.LOG;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.magicterra.worlddriver.bot.control.FootingHand;
import net.magicterra.worlddriver.bot.rules.Constraint;
import net.magicterra.worlddriver.bot.rules.SearchProfile;
import net.magicterra.worlddriver.bot.rules.constraints.FootingOnly;
import net.magicterra.worlddriver.bot.rules.constraints.NoPlace;
import net.magicterra.worlddriver.config.ControlConfig;
import net.magicterra.worlddriver.config.WorldConfig;
import net.magicterra.worlddriver.game.body.BlockEdits;
import net.magicterra.worlddriver.game.body.BlockInteraction;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.Equipment;
import net.magicterra.worlddriver.game.observe.BuildBlocks;
import net.magicterra.worlddriver.game.observe.CellText;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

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
    static final int STAND_BELOW = 3;

    /** Furthest a stand may sit below its block: the eye is then under four blocks from the block's centre. */
    private static final int MAX_BELOW = 4;

    /** Furthest a stand sits above its column's floor: a rise of four from feet up to two below the floor. */
    private static final int MAX_COLUMN_DEPTH = 7;

    /** How far off the column's centre the feet may be for a jump: the box, 0.3 each side, then stays in the column. */
    private static final double CENTRED = 0.1;

    /** Input held while centring, sneaking: slow enough not to overshoot the centre. */
    private static final float CENTRING_SPEED = 0.5f;

    /** The most air under a block for the fall through it to cost no health: three blocks of fall in all. */
    private static final int SAFE_AIR_BELOW = 2;

    /** Whether the mine's order lets it place at all: a {@link NoPlace} in its walk forbids the climb too. */
    private final boolean orderMayPlace;

    /** The only blocks the order lets it place, from its walk's {@link FootingOnly}; empty, any. */
    private final List<Item> footing;

    /** Cells of the column the bot has built in, a block it placed in each. */
    private final Set<BlockPos> cells = new HashSet<>();

    /** Ticks spent on the pillar block now being dug out, {@link #digCell}. */
    private int digTicks;

    /** The pillar block {@link #digTicks} counts for. */
    private BlockPos digCell;

    /** Whether {@link #digCell} timed out from on top, so standing on it no longer takes the pillar down. */
    private boolean digGaveUp;

    /** See {@link #stuckReading()}. */
    private String stuckReading = "";

    /** Ticks spent on the current block of the climb. */
    private int riseTicks;

    /** The feet's cell height when {@link #riseTicks} last started counting. */
    private int riseY = Integer.MIN_VALUE;

    /** Where the body's log of placed blocks stood when {@link #notePlaced} last read it; negative before the first. */
    private long placedSeen = -1;

    /** The cell the feet left on the last jump, which the next block fills. */
    private BlockPos rung;

    /**
     * A pillar under the placing rules of {@code walk}, the mine's own: the climb places outside any walk, and read
     * from the switch alone it built under {@code place:'never'} and of blocks {@code footing} left out.
     */
    TrunkPillar(SearchProfile walk) {
        boolean mayPlace = true;
        List<Item> only = List.of();
        for (Constraint c : walk.constraints()) {
            if (c instanceof NoPlace) {
                mayPlace = false;
            }
            if (c instanceof FootingOnly f) {
                only = f.blocks();
            }
        }
        this.orderMayPlace = mayPlace;
        this.footing = only;
    }

    /** Whether the order and the global switch let this mine place a block. */
    boolean mayPlace() {
        return orderMayPlace && WorldConfig.allowPlace;
    }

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
     * Whether this mine may build a pillar and {@code p} carries a block it may be built of: under the order's
     * {@code footing}, one of those; otherwise the dug and other blocks first, the logs and planks it gathered last, as
     * the pillar's own hand picks them.
     */
    boolean canBuild(Player p) {
        if (!mayPlace()) {
            return false;
        }
        return footing.isEmpty()
                ? BuildBlocks.bestFootingSlot(p.getInventory(), true, BuildBlocks.GATHERED) >= 0
                : FootingHand.carries(p, footing, true);
    }

    /**
     * Take in the blocks {@code p} placed since the last call, every one of them, as blocks to dig out again: the
     * climb's own and the navigator's footing on the way to a stand alike. Read from the body's own log of where its
     * blocks landed, not inferred from what it stands on: a column that held no log was taken for trunk, its blocks cut
     * toward the quantity, and a block the navigator set at the column's foot was never known and stayed.
     */
    void notePlaced(Player p) {
        if (placedSeen < 0) {
            placedSeen = BlockEdits.PLACED.mark(p);
            return;
        }
        for (BlockEdits.Edit e : BlockEdits.PLACED.since(p, placedSeen, Integer.MAX_VALUE)) {
            if (cells.add(e.pos())) {
                LOG.info("[mine] placed block to take back at {}", CellText.of(e.pos()));
            }
        }
        placedSeen = BlockEdits.PLACED.mark(p);
    }

    /**
     * The highest pillar block still standing and not in {@code skip}, for digging out from the ground when the bot is
     * no longer on the pillar; null when none is left. Cells found empty are dropped.
     */
    BlockPos highestStanding(Level lvl, Set<BlockPos> skip) {
        BlockPos highest = null;
        for (BlockPos cell : standing(lvl)) {
            if (!skip.contains(cell) && (highest == null || cell.getY() > highest.getY())) {
                highest = cell;
            }
        }
        return highest;
    }

    /** The placed blocks still standing; cells found empty are dropped. */
    Set<BlockPos> standing(Level lvl) {
        cells.removeIf(cell -> lvl.getBlockState(cell).isAir());
        return Set.copyOf(cells);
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
            rung = null;
            return Rise.ARRIVED;
        }
        // The timeout is per block: a climb of four that took its time on each ran out on the last.
        if (foot.getY() != riseY) {
            riseY = foot.getY();
            riseTicks = 0;
        }
        boolean offColumn = foot.getX() != stand.getX() || foot.getZ() != stand.getZ();
        if (offColumn || ++riseTicks > ControlConfig.breakTimeoutTicks) {
            a.commandSneak(false);
            a.commandJump(false);
            riseTicks = 0;
            rung = null;
            stuckReading = reading(offColumn ? "left the column" : "timed out on one block", p);
            return Rise.STUCK;
        }
        Equipment hands = footing.isEmpty() ? equipment : new FootingHand(equipment, footing);
        if (!mayPlace() || !hands.holdPillarBlock()) {
            a.commandSneak(false);
            rung = null;
            stuckReading = reading(mayPlace() ? "nothing to build with" : "placing is forbidden", p);
            return Rise.STUCK;
        }
        if (p.onGround()) {
            // The sneak keeps the bot on the pillar, and only there: held on the rim of a stump's pit, a block beside
            // the column carrying it by a corner, it kept the bot from stepping down into the column until the climb
            // timed out without a block set.
            a.commandSneak(!p.level().getBlockState(foot.below()).isAir());
            rung = foot.immutable();
            // Centred before the jump: 0.24 off, the box reached into the next column, the head struck a branch log
            // over it at the top of every jump, and the feet never cleared the rung.
            double offX = foot.getX() + 0.5 - p.getX();
            double offZ = foot.getZ() + 0.5 - p.getZ();
            if (Math.abs(offX) > CENTRED || Math.abs(offZ) > CENTRED) {
                a.commandToward(foot.getX() + 0.5, foot.getZ() + 0.5, CENTRING_SPEED);
                a.commandJump(false);
                return Rise.CLIMBING;
            }
            a.commandJump(a.turnTowardBlock(foot.below()));
            return Rise.CLIMBING;
        }
        a.commandJump(false);
        // Only a rung of this climb's own column: one left from an earlier climb that began in the air set a block
        // at the old tree.
        if (rung != null
                && rung.getX() == stand.getX()
                && rung.getZ() == stand.getZ()
                && p.getY() >= rung.getY() + 1.0
                && p.level().getBlockState(rung).isAir()) {
            blocks.placeOn(rung.below(), Direction.UP);
        }
        return Rise.CLIMBING;
    }

    /**
     * What the body read when the climb last gave up, for the retire line: a live climb gave up once with nothing
     * placed and the feet a block up, and the log alone could not say why.
     */
    String stuckReading() {
        return stuckReading;
    }

    private static String reading(String why, Player p) {
        BlockPos foot = p.blockPosition();
        return String.format(
                java.util.Locale.ROOT,
                "%s; feet %.2f %.2f %.2f, %.2f/%.2f off centre, %s, on %s",
                why,
                p.getX(),
                p.getY(),
                p.getZ(),
                p.getX() - (foot.getX() + 0.5),
                p.getZ() - (foot.getZ() + 0.5),
                p.onGround() ? "grounded" : "airborne",
                BuiltInRegistries.BLOCK.getKey(
                        p.level().getBlockState(foot.below()).getBlock()));
    }

    /** How a tick of {@link #tickRise} left the climb. */
    enum Rise {
        CLIMBING,
        ARRIVED,
        STUCK
    }

    /**
     * Whether a body standing on {@code cell} lands without harm once the block is gone: on a floor or in water within
     * {@link #SAFE_AIR_BELOW} of air under it, and never in lava, however short the drop.
     */
    static boolean safeToDropThrough(Level lvl, BlockPos cell) {
        BlockPos c = cell.below();
        for (int air = 0; air <= SAFE_AIR_BELOW; air++, c = c.below()) {
            BlockState bs = lvl.getBlockState(c);
            if (bs.getFluidState().is(FluidTags.LAVA)) {
                return false;
            }
            if (!bs.getCollisionShape(lvl, c).isEmpty() || !bs.getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * One tick of taking the pillar down: dig out the pillar block under the feet once standing on it, and let the bot
     * drop onto the next. True while there is pillar left to dig; false once the bot stands on anything else.
     */
    boolean tickTakeDown(Body a, BlockInteraction blocks, Equipment equipment, Player p, Level lvl) {
        BlockPos under = p.blockPosition().below();
        // Off the column what is left is dug from the ground instead (highestStanding), not forgotten: forgotten, a
        // pillar the bot had walked away from stayed standing after the mine.
        if (!cells.contains(under) && !(cells.contains(under.below()) && !p.onGround())) {
            return false;
        }
        a.commandMove(0f, 0f);
        a.commandJump(false);
        if (!p.onGround()) {
            blocks.breakHold(false);
            return true;
        }
        // A block with a long drop under it is dug from beside instead: dug from on top, a bridge block let the bot
        // fall seven blocks.
        if (!lvl.getBlockState(under).isAir() && !safeToDropThrough(lvl, under)) {
            blocks.breakHold(false);
            return false;
        }
        // The timeout is per block: counted on across a pillar, it ran out a few blocks down and the block then under
        // the feet was dropped as undiggable and left standing.
        if (!under.equals(digCell)) {
            digCell = under.immutable();
            digTicks = 0;
            digGaveUp = false;
        }
        if (lvl.getBlockState(under).isAir()) {
            cells.remove(under);
            digTicks = 0;
            blocks.breakHold(false);
            return true;
        }
        // Out of time on this block: kept, and dug from beside like a pillar walked away from (highestStanding).
        // Forgotten, it stood after the mine.
        if (!digGaveUp && ++digTicks > ControlConfig.breakTimeoutTicks) {
            digGaveUp = true;
            LOG.info("[mine] pillar block {} timed out from on top; left to dig from beside", CellText.of(under));
        }
        if (digGaveUp) {
            blocks.breakHold(false);
            return false;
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

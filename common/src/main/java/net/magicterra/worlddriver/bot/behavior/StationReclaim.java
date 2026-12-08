package net.magicterra.worlddriver.bot.behavior;

import static net.magicterra.worlddriver.config.Mod.LOG;

import net.magicterra.worlddriver.bot.control.Locomotor;
import net.magicterra.worlddriver.bot.control.Navigator;
import net.magicterra.worlddriver.bot.control.NavigatorSettings;
import net.magicterra.worlddriver.bot.rules.Goal;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.BlockInteraction;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.Equipment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Takes back a station block an order placed for itself: breaks it with the best tool carried and waits for the item to
 * reach the bag. It only says how that went; a station it cannot take back is left or lost, never a failed order.
 */
public final class StationReclaim {
    /**
     * Ticks to spend breaking: a crafting table bare-handed takes about 75, a furnace with a wooden pickaxe about 90.
     */
    private static final int BREAK_TIMEOUT = 200;

    /** Ticks to fetch the drop once the block is gone: its 10-tick pickup delay and a walk of a few blocks. */
    private static final int PICKUP_WAIT = 100;

    /** How far from the cell to look for the drop. */
    private static final double DROP_RADIUS = 4.0;

    private final Navigator navigator = new Navigator(NavigatorSettings.named("reclaim"));

    private BlockPos walkingTo;

    private Locomotor.Status walkStatus;

    /**
     * A station an order worked at: where it stands or stood, whether the order placed it, and how taking it back
     * ended, null when nothing tried.
     */
    public record Used(BlockPos pos, boolean placed, Outcome reclaim) {}

    /** How a reclaim ended. */
    public enum Outcome {
        /** The item is back in the bag. */
        RECLAIMED,
        /** The block still stands: no tool that drops it, or it would not break in time. */
        LEFT,
        /** The block broke but its item did not reach the bag. */
        DROPPED
    }

    private final BlockPos cell;

    private final Block block;

    private final Item item;

    private final int before;

    private int breakTicks;

    private int pickupTicks;

    private Outcome outcome;

    private StationReclaim(BlockPos cell, Block block, Item item, int before) {
        this.cell = cell;
        this.block = block;
        this.item = item;
        this.before = before;
    }

    /** A reclaim of the {@code block} at {@code cell}, which comes back as {@code item}, starting with its tool. */
    static StationReclaim start(Player p, Equipment equipment, BlockPos cell, Block block, Item item) {
        equipment.selectTool(cell);
        return new StationReclaim(cell, block, item, p.getInventory().countItem(item));
    }

    /** The station at {@code pos} as an order reports it, {@code reclaim} being the reclaim it ran, or null. */
    static Used used(BlockPos pos, boolean placed, StationReclaim reclaim) {
        return new Used(pos, placed, reclaim != null ? reclaim.outcome : null);
    }

    /** One tick of the reclaim; true once it has ended. */
    boolean tick(Body a, Player p, BlockInteraction blocks, WorldView w) {
        if (outcome != null) {
            return true;
        }
        BlockState state = p.level().getBlockState(cell);
        if (state.is(block)) {
            // A pickaxe-only block broken by hand is gone with nothing to show for it: worse than leaving it.
            if (state.requiresCorrectToolForDrops() && !p.hasCorrectToolForDrops(state) && breakTicks > 1
                    || ++breakTicks > BREAK_TIMEOUT) {
                return end(blocks, Outcome.LEFT);
            }
            a.aimAtBlock(cell);
            // Both actuators: a client nobody clicked into calls stopDestroyBlock every tick unless the key is held,
            // and the key alone never latches the destroy; together they break under a grabbed mouse too.
            blocks.breakHold(true);
            blocks.continueDestroy(cell);
            return false;
        }
        blocks.breakHold(false);
        if (p.getInventory().countItem(item) > before) {
            return end(blocks, Outcome.RECLAIMED);
        }
        if (++pickupTicks >= PICKUP_WAIT) {
            return end(blocks, Outcome.DROPPED);
        }
        walkToDrop(a, p, w);
        return false;
    }

    /**
     * Walks onto the dropped item: it pops out with a random push, often past the reach of a body standing still, and a
     * table that fell into a pit beside the bot lay there for minutes. The drop's own cell, since an adjacent cell can
     * leave the body just outside the pickup box.
     */
    private void walkToDrop(Body a, Player p, WorldView w) {
        ItemEntity drop = null;
        double best = Double.MAX_VALUE;
        for (ItemEntity e : p.level().getEntitiesOfClass(ItemEntity.class, new AABB(cell).inflate(DROP_RADIUS))) {
            double d = e.distanceToSqr(p);
            if (e.isAlive() && e.getItem().is(item) && d < best) {
                best = d;
                drop = e;
            }
        }
        if (drop == null) {
            return;
        }
        BlockPos at = drop.blockPosition();
        if (!at.equals(walkingTo) || walkStatus != Locomotor.Status.MOVING) {
            navigator.start(new Goal.Block(at));
            walkingTo = at;
        }
        walkStatus = navigator.tick(a, w);
    }

    private boolean end(BlockInteraction blocks, Outcome how) {
        if (walkingTo != null) {
            navigator.cancel("station reclaim ended");
        }
        blocks.breakHold(false);
        outcome = how;
        LOG.info("[station] {} at {}: {}", block, cell.toShortString(), how);
        return true;
    }
}

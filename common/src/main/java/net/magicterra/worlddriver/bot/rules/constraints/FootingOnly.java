package net.magicterra.worlddriver.bot.rules.constraints;

import java.util.List;
import net.magicterra.worlddriver.bot.rules.Constraint;
import net.magicterra.worlddriver.bot.rules.Goal;
import net.magicterra.worlddriver.bot.rules.Move;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;

/**
 * The only blocks a walk may place, the first spent first. It prunes no edge itself: the navigator hands the list to
 * the view, whose placeable count then sees only these, so a placing edge is planned exactly while one of them is left,
 * and to the hands, which hold only these. Carried as a constraint so every rebuild of a search profile keeps it.
 */
public record FootingOnly(List<Item> blocks) implements Constraint {

    /** Copies the list, which must name at least one block. */
    public FootingOnly {
        blocks = List.copyOf(blocks);
        if (blocks.isEmpty()) {
            throw new IllegalArgumentException("footing names no block");
        }
    }

    @Override
    public boolean allows(BlockPos from, BlockPos to, Move.Edge edge, Goal goal, WorldView world) {
        return true;
    }
}

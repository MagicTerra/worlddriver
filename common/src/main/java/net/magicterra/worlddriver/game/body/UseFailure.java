package net.magicterra.worlddriver.game.body;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.magicterra.worlddriver.game.observe.RegistryIds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Why a use click did nothing, read off the world just after it, for the client's and the server player's answer alike.
 * The game reports only PASS or FAIL; a caller choosing between "move", "clear the cell" and "use something else" needs
 * to know which of those the click was missing.
 */
public final class UseFailure {
    private UseFailure() {}

    /** {@code why}'s reading when {@code result} did nothing, else empty. */
    public static Optional<String> unless(InteractionResult result, Supplier<String> why) {
        return result.consumesAction() ? Optional.empty() : Optional.of(why.get());
    }

    /** A use with no target, as right-clicking at the sky does. */
    public static String inAir(Player p, ItemStack held) {
        if (held.isEmpty()) {
            return "the hand is empty";
        }
        if (p.getCooldowns().isOnCooldown(held.getItem())) {
            return RegistryIds.itemId(held) + " is cooling down";
        }
        FoodProperties food = held.get(DataComponents.FOOD);
        if (food != null && !p.canEat(food.canAlwaysEat())) {
            return "not hungry enough to eat " + RegistryIds.itemId(held);
        }
        return RegistryIds.itemId(held) + " does nothing used in the air";
    }

    /** A use on {@code pos}'s {@code face}. */
    public static String onBlock(Player p, Level level, ItemStack held, BlockPos pos, Direction face) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return "nothing to click at " + pos.toShortString() + ": the cell is air";
        }
        String block = RegistryIds.blockId(state);
        if (held.getItem() instanceof BlockItem) {
            BlockPos into = state.canBeReplaced() ? pos : pos.relative(face);
            BlockState there = level.getBlockState(into);
            if (!there.canBeReplaced()) {
                return "the cell the block would go in, " + into.toShortString() + ", holds "
                        + RegistryIds.blockId(there);
            }
            List<Entity> inTheWay =
                    level.getEntities((Entity) null, new AABB(into), e -> !e.isSpectator() && e.blocksBuilding);
            if (!inTheWay.isEmpty()) {
                Entity first = inTheWay.get(0);
                return (first == p ? "the bot's own body" : RegistryIds.typeId(first)) + " stands in "
                        + into.toShortString() + ", where the block would go";
            }
        }
        if (held.isEmpty()) {
            return block + " does nothing when clicked with an empty hand";
        }
        return RegistryIds.itemId(held) + " does nothing on " + block;
    }

    /** A use on an entity. */
    public static String onEntity(ItemStack held, Entity target) {
        return RegistryIds.typeId(target) + " does nothing when clicked with "
                + (held.isEmpty() ? "an empty hand" : RegistryIds.itemId(held));
    }
}

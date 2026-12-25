package net.magicterra.worlddriver.bot.control;

import java.util.List;
import net.magicterra.worlddriver.game.body.Equipment;
import net.magicterra.worlddriver.game.observe.BuildBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The navigator's hands on a walk whose route names its footing: a block to stand on is only ever one of those, the
 * first listed that is left, and gathered wood among them is spent like any other since the caller named it. Every
 * other reach is the body's own. Public for the mine's trunk pillar, which builds outside a walk under the same order.
 */
public final class FootingHand implements Equipment {

    private final Equipment body;

    private final List<Item> only;

    /** {@code body}'s hands, holding only the blocks in {@code only} to place. */
    public FootingHand(Equipment body, List<Item> only) {
        this.body = body;
        this.only = only;
    }

    /** Whether {@code p} carries one of {@code only} that a pillar ({@code pillar}) or footing may be built of. */
    public static boolean carries(Player p, List<Item> only, boolean pillar) {
        for (Item item : only) {
            if (BuildBlocks.footingRank(new ItemStack(item), pillar) != BuildBlocks.UNUSABLE && inBag(p, item)) {
                return true;
            }
        }
        return false;
    }

    /** Whether one is where {@link Equipment#holdItem} finds it and the planner counts it, which the offhand is not. */
    private static boolean inBag(Player p, Item item) {
        return p.getInventory().items.stream().anyMatch(stack -> stack.is(item));
    }

    @Override
    public LivingEntity entity() {
        return body.entity();
    }

    @Override
    public boolean holdPlaceable() {
        return holdFirstLeft(false);
    }

    @Override
    public boolean holdPillarBlock() {
        return holdFirstLeft(true);
    }

    @Override
    public boolean holdThrowawayPlaceable() {
        return holdFirstLeft(false);
    }

    private boolean holdFirstLeft(boolean pillar) {
        if (!(body.entity() instanceof Player p)) {
            return false;
        }
        for (Item item : only) {
            ItemStack probe = new ItemStack(item);
            if (BuildBlocks.footingRank(probe, pillar) != BuildBlocks.UNUSABLE && inBag(p, item)) {
                return body.holdItem(item);
            }
        }
        return false;
    }

    @Override
    public void selectTool(BlockPos cell) {
        body.selectTool(cell);
    }

    @Override
    public void setSelectedSlot(int slot) {
        body.setSelectedSlot(slot);
    }

    @Override
    public boolean holdItem(Item item) {
        return body.holdItem(item);
    }

    @Override
    public void commandUseItem(boolean hold) {
        body.commandUseItem(hold);
    }

    @Override
    public InteractionResult useItemInHand() {
        return body.useItemInHand();
    }

    @Override
    public boolean startFallFlying() {
        return body.startFallFlying();
    }
}

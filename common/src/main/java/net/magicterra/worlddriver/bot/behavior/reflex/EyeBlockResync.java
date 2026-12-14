package net.magicterra.worlddriver.bot.behavior.reflex;

import static net.magicterra.worlddriver.config.Mod.LOG;

import net.magicterra.worlddriver.game.body.BlockInteraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.level.Level;

/**
 * The block around a client player's eye, which every aim starts inside, so only that block can be dug. A client can
 * hold a block the server does not have, and digging that one only brings it back: the server's answer to the break
 * restores what the client last knew of the cell. So the first tick the eye is in a cell, the cell is use-clicked on
 * its bottom face, which makes the server send it and the feet cell under it, as a person right-clicks a block that
 * should not be there. A block the server has too stays, and the dig goes on.
 */
public final class EyeBlockResync {

    private final String kind;

    private BlockPos clicked;

    /** {@code kind} names the caller in the log row. */
    public EyeBlockResync(String kind) {
        this.kind = kind;
    }

    /** The cell around a client player's eye when it holds a block, to dig before anything else; else null. */
    public BlockPos blockAtEye(LivingEntity p, BlockInteraction blocks) {
        Level level = p.level();
        BlockPos eye = BlockPos.containing(p.getEyePosition());
        if (!level.isClientSide() || !AntiSuffocateGate.suffocates(level, eye)) {
            clicked = null;
            return null;
        }
        if (!eye.equals(clicked)
                && harmlessToClickWith(p.getMainHandItem())
                && level.getBlockState(eye).getMenuProvider(level, eye) == null) {
            clicked = eye.immutable();
            LOG.info("[{}] the eye is inside {}; asking the server to send it again", kind, eye.toShortString());
            blocks.useBlock(eye, Direction.DOWN);
        }
        return eye;
    }

    /**
     * Whether a use-click with {@code held} on the bottom face changes nothing, whether the server has the block or air
     * there. A block item would be placed, a bucket poured, an axe strips a log and a hoe tills; a pickaxe, a shovel on
     * a bottom face, a sword or an empty hand only reach the block's own use, and the menu check leaves that to blocks
     * without one.
     */
    private static boolean harmlessToClickWith(ItemStack held) {
        return held.isEmpty()
                || held.getItem() instanceof PickaxeItem
                || held.getItem() instanceof ShovelItem
                || held.getItem() instanceof SwordItem;
    }
}

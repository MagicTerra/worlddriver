package net.magicterra.worlddriver.game.observe;

import java.util.Set;
import net.magicterra.worlddriver.config.GameConfig;

/**
 * Which blocks the bot may PLACE, and which it must not spend. Dist-neutral (callable from both client and
 * dedicated-server WorldViews, and from the bodies that pick what to hold). Split out of {@code BotConfig} when that
 * file hit its 3000-line budget — the predicates read {@link GameConfig#buildBlockWhitelist} at call time and touch no
 * class-init state, so the move carries none of the persistence block's clinit trap.
 */
public final class BuildBlocks {
    /** Footing rank of a block the digging itself yields: spent first. */
    public static final int DUG = 0;

    /** Footing rank of any other usable block, wool or glass or bricks: spent once nothing dug is left. */
    public static final int OTHER = 1;

    /** Footing rank of gathered wood: spent only when nothing else is left. */
    public static final int GATHERED = 2;

    /** Not a footing at all. */
    public static final int UNUSABLE = -1;

    private BuildBlocks() {}

    /**
     * Whether {@code block} may be used as a PLACED build block (pillar/bridge/parkour footing). Default heuristic, in
     * body order: not a {@link net.minecraft.world.level.block.FallingBlock}, not an {@link #isInteractiveBlock} (a GUI
     * block placed as filler booby-traps every later place-click), motion-blocking, and — the actual shape test — a
     * STURDY top face. Sturdy, NOT "full collision cube": that older test rejected mud/soul_sand/soul_soil for being
     * 14/16 tall though the bot stands on them fine. It still rejects the thin/partial blocks this exists for (bottom
     * slabs, fences, carpets, bamboo, saplings) that would leave the bot stuck on the path it builds. A non-empty
     * {@link GameConfig#buildBlockWhitelist} overrides the SHAPE test ONLY — the other three still apply.
     */
    public static boolean isUsableBuildBlock(net.minecraft.world.level.block.Block block) {
        if (block instanceof net.minecraft.world.level.block.FallingBlock) {
            return false;
        }
        // Interactive blocks are resources, not dirt. Placing one both spends a
        // crafted station as filler AND booby-traps every later place-click against
        // it: right-click on a menu block OPENS ITS GUI instead of placing, and an
        // open screen swallows all movement input (gap #57/#58 — live death #3:
        // the navigator plugged with the bot's fresh furnace, re-clicked it, and the
        // FurnaceScreen paralysed the engine while a zombie chewed). Safety-class
        // rejection: applies even under a buildBlockWhitelist.
        if (isInteractiveBlock(block)) {
            return false;
        }
        net.minecraft.world.level.block.state.BlockState st = block.defaultBlockState();
        if (!st.blocksMotion()) {
            return false;
        }
        Set<String> wl = GameConfig.buildBlockWhitelist;
        if (!wl.isEmpty()) {
            net.minecraft.resources.ResourceLocation id =
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block);
            return id != null && wl.contains(id.toString());
        }
        // Sturdy top face, not geometric full cube — see the javadoc. The old
        // isCollisionShapeFullBlock rejected mud/soul_sand/soul_soil (14/16 tall) though they
        // are standable: live round69, a bot holding ONLY 17 mud + 9 sand + 37 gravel (sand and
        // gravel fall, rejected above) had no foothold, so the +2 climb-out from water deadlocked.
        return st.isFaceSturdy(
                net.minecraft.world.level.EmptyBlockGetter.INSTANCE,
                net.minecraft.core.BlockPos.ZERO,
                net.minecraft.core.Direction.UP);
    }

    /**
     * How many blocks in {@code items} the bot may place as footing: the stacks whose block passes
     * {@link #isUsableBuildBlock}, summed. Which slots a body reaches is the caller's choice.
     */
    public static int placeableCount(Iterable<net.minecraft.world.item.ItemStack> items) {
        return placeableCount(items, java.util.List.of());
    }

    /** Like {@link #placeableCount(Iterable)}, counting only the items {@code only} names when it names any. */
    public static int placeableCount(
            Iterable<net.minecraft.world.item.ItemStack> items, java.util.List<net.minecraft.world.item.Item> only) {
        int n = 0;
        for (net.minecraft.world.item.ItemStack stk : items) {
            if (stk.isEmpty() || !(stk.getItem() instanceof net.minecraft.world.item.BlockItem bi)) {
                continue;
            }
            if (!only.isEmpty() && !only.contains(bi)) {
                continue;
            }
            if (!isUsableBuildBlock(bi.getBlock())) {
                continue; // falling/thin/non-cube → no footing
            }
            n += stk.getCount();
        }
        return n;
    }

    /**
     * A block whose use-click opens a GUI (block-entity holders + the menu-opening work-station family). Shared by
     * {@link #isUsableBuildBlock} (never place one as filler) and the navigator's place actuator (never CLICK one as a
     * support — the click opens the GUI instead of placing; gap #57/#58).
     */
    public static boolean isInteractiveBlock(net.minecraft.world.level.block.Block block) {
        return block instanceof net.minecraft.world.level.block.EntityBlock
                || block instanceof net.minecraft.world.level.block.CraftingTableBlock
                || block instanceof net.minecraft.world.level.block.SmithingTableBlock
                || block instanceof net.minecraft.world.level.block.CartographyTableBlock
                || block instanceof net.minecraft.world.level.block.FletchingTableBlock
                || block instanceof net.minecraft.world.level.block.LoomBlock;
    }

    /**
     * Like {@link #isUsableBuildBlock} but ALSO accepts FallingBlocks (sand/gravel) — for a strictly VERTICAL pillar-up
     * where the placed block rests ON the solid rung directly below it (supported, so it never falls).
     * {@link #isUsableBuildBlock} excludes falling blocks because a BRIDGE places them over a gap (unsupported → they
     * drop); that hazard does not exist for an in-place pillar. A bot carrying ONLY sand/gravel (deserts, beaches,
     * rivers — very common) otherwise has NO usable foothold and bob-stalls a +2/+3 ascent ram it could trivially
     * pillar out of (live 2026-06-24 -1987,111: holdPlaceable rejected the bot's 11 sand + 8 gravel → 332-tick stall).
     * Use ONLY where the placement is provably supported below (the pillar-recovery actuator); never for
     * bridges/parkour-place.
     */
    public static boolean isUsablePillarBlock(net.minecraft.world.level.block.Block block) {
        if (isUsableBuildBlock(block)) {
            return true;
        }
        if (!(block instanceof net.minecraft.world.level.block.FallingBlock)) {
            return false;
        }
        net.minecraft.world.level.block.state.BlockState st = block.defaultBlockState();
        if (!st.blocksMotion()) {
            return false;
        }
        Set<String> wl = GameConfig.buildBlockWhitelist;
        if (!wl.isEmpty()) {
            net.minecraft.resources.ResourceLocation id =
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block);
            return id != null && wl.contains(id.toString());
        }
        return st.isFaceSturdy(
                net.minecraft.world.level.EmptyBlockGetter.INSTANCE,
                net.minecraft.core.BlockPos.ZERO,
                net.minecraft.core.Direction.UP);
    }

    /**
     * Resources the bot deliberately gathered — must not be spent as disposable pillar/scaffold filler (gap#81).
     * Deliberately NARROW (wood family, the observed waste); extend by adding tags if a run surfaces another wasted
     * resource — do not speculate now.
     */
    public static boolean isValuablePlacementBlock(net.minecraft.world.level.block.Block block) {
        net.minecraft.world.level.block.state.BlockState st = block.defaultBlockState();
        return st.is(net.minecraft.tags.BlockTags.LOGS) || st.is(net.minecraft.tags.BlockTags.PLANKS);
    }

    /**
     * Pure ItemStack-level core of a "throwaway" support block — a usable build block (see {@link #isUsableBuildBlock})
     * that is NOT a gathered resource (see {@link #isValuablePlacementBlock}); gap#81. Hosted here (not in
     * {@code BotInteract}, the client-facing caller) so it stays dist-neutral: {@code BotInteract} mixes in unrelated
     * client-only methods (LocalPlayer/Minecraft), and the NeoForge RuntimeDistCleaner refuses to load THAT class at
     * all on a dedicated server (confirmed live via GameTestServer — "Attempted to load class LocalPlayer for invalid
     * dist DEDICATED_SERVER" — even though this predicate itself never touches a client type), so the gametest matrix
     * calls this dist-neutral entry point instead. {@code BotInteract.isThrowawaySupportBlock} delegates here for
     * production use.
     */
    public static boolean isThrowawaySupportBlock(net.minecraft.world.item.ItemStack stk) {
        if (stk.isEmpty() || !(stk.getItem() instanceof net.minecraft.world.item.BlockItem bi)) {
            return false;
        }
        return isUsableBuildBlock(bi.getBlock()) && !isValuablePlacementBlock(bi.getBlock());
    }

    /**
     * How readily {@code stk} is spent as footing, lower first: {@link #DUG}, {@link #OTHER}, {@link #GATHERED}, or
     * {@link #UNUSABLE}. With {@code pillar} a falling block counts, as a pillar's block rests on the one below.
     */
    public static int footingRank(net.minecraft.world.item.ItemStack stk, boolean pillar) {
        if (stk.isEmpty() || !(stk.getItem() instanceof net.minecraft.world.item.BlockItem bi)) {
            return UNUSABLE;
        }
        net.minecraft.world.level.block.Block block = bi.getBlock();
        if (!(pillar ? isUsablePillarBlock(block) : isUsableBuildBlock(block))) {
            return UNUSABLE;
        }
        if (isValuablePlacementBlock(block)) {
            return GATHERED;
        }
        return isDug(block.defaultBlockState()) ? DUG : OTHER;
    }

    /** What a pick or a shovel brings up from the ground in any dimension, kept by the stack in the thousands. */
    private static boolean isDug(net.minecraft.world.level.block.state.BlockState st) {
        return st.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
                || st.is(net.minecraft.tags.BlockTags.BASE_STONE_NETHER)
                || st.is(net.minecraft.tags.BlockTags.DIRT)
                || st.is(net.minecraft.tags.BlockTags.SAND)
                || st.is(net.minecraft.world.level.block.Blocks.COBBLESTONE)
                || st.is(net.minecraft.world.level.block.Blocks.COBBLED_DEEPSLATE)
                || st.is(net.minecraft.world.level.block.Blocks.GRAVEL)
                || st.is(net.minecraft.world.level.block.Blocks.END_STONE);
    }

    /**
     * The inventory slot (0..35) of the footing to hold, or -1: the lowest {@link #footingRank} at most
     * {@code maxRank}, and among equals the held slot, then the hotbar, then the bag, so a stack already to hand is not
     * swapped for an equal one.
     */
    public static int bestFootingSlot(net.minecraft.world.entity.player.Inventory inv, boolean pillar, int maxRank) {
        int best = -1;
        int bestRank = maxRank + 1;
        int held = inv.selected;
        int heldRank = footingRank(inv.items.get(held), pillar);
        if (heldRank != UNUSABLE && heldRank <= maxRank) {
            best = held;
            bestRank = heldRank;
        }
        for (int slot = 0; slot < inv.items.size() && bestRank > DUG; slot++) {
            int rank = footingRank(inv.items.get(slot), pillar);
            if (rank != UNUSABLE && rank < bestRank) {
                best = slot;
                bestRank = rank;
            }
        }
        return best;
    }
}

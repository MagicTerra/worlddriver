package net.magicterra.worlddriver.bot.rules.moves;

import java.util.List;
import net.magicterra.worlddriver.bot.rules.Move;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.config.RulesConfig;
import net.magicterra.worlddriver.config.WorldConfig;
import net.minecraft.core.BlockPos;

/**
 * Dig straight down one block and drop into the hole — Baritone's mine-down. The block under the feet must be breakable
 * and a safe solid floor must lie under the hole: the block <em>two</em> below, or a cave's floor within the dry fall
 * {@link Fall} would take, with nothing but air on the way (so we don't open a long fall or drop into lava or water).
 * Cost = step + break time, plus what {@link Fall} charges for the extra blocks of drop.
 */
public final class DownBreak extends Move {
    private static final int[][] HORIZ = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** What each block of drop past the first adds, as {@link Fall} prices it. */
    private static final int FALL_COST_PER_BLOCK = 5;

    /** Digs the block below and drops into the opened cell. */
    public DownBreak() {
        super(0, -1, 0, 10);
    }

    @Override
    public boolean valid(WorldView w, BlockPos from) {
        return eval(w, from) != null;
    }

    @Override
    public Edge eval(WorldView w, BlockPos from) {
        if (!WorldConfig.allowBreak) {
            return null;
        }
        BlockPos below = apply(from); // the cell we dig + drop into
        if (!w.isSolid(below)) {
            return null; // air → Fall / StepDown handle it
        }
        double c = w.breakCost(below, from);
        if (Double.isInfinite(c)) {
            return null;
        }
        if (w.isHazard(below)) {
            return null;
        }
        BlockPos land = landing(w, from, below);
        if (land == null) {
            return null;
        }
        // Suffocation guard: a falling block (sand/gravel) above the head
        // cascades into the freshly opened shaft and buries the descending bot.
        if (w.isFallingBlock(from.offset(0, 1, 0))) {
            return null;
        }
        // Flood guard: opening a 1-wide shaft beside water lets it pour in and
        // drown the bot (digging below sea level next to the ocean was lethal).
        // Check both cells the bot occupies after dropping (below = feet,
        // from = head) for horizontally adjacent water.
        for (int[] h : HORIZ) {
            if (w.isWater(below.offset(h[0], 0, h[1]))) {
                return null;
            }
            if (w.isWater(from.offset(h[0], 0, h[1]))) {
                return null;
            }
        }
        int drop = from.getY() - land.getY();
        return new Edge(land, cost + c + FALL_COST_PER_BLOCK * (drop - 1), List.of(below), List.of(), name());
    }

    /**
     * Where the bot comes to rest once {@code below} is dug: {@code below} itself on a floor, or the floor of the cave
     * under it, within the dry fall {@link Fall} would take ({@link RulesConfig#pathfinderMaxDryFall}). Without the
     * second, a shaft dug down onto a cave roof two or three blocks thick ended there. Null when nothing safe is in
     * reach: water or a hazard on the way, or a floor further down than that fall.
     */
    private static BlockPos landing(WorldView w, BlockPos from, BlockPos below) {
        for (BlockPos cell = below.below();
                from.getY() - cell.getY() - 1 <= RulesConfig.pathfinderMaxDryFall;
                cell = cell.below()) {
            // The landing and the cell over it are the dug block or air this loop passed, so the floor is all to check.
            if (w.isSolid(cell)) {
                return w.isHazard(cell) ? null : cell.above();
            }
            if (w.isWater(cell) || w.isHazard(cell)) {
                return null;
            }
        }
        return null;
    }

    @Override
    public String name() {
        return "downBreak";
    }
}

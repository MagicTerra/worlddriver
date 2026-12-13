package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.junit.jupiter.api.Test;

/**
 * A goto to a level a hundred blocks below, from a rock pocket in generated terrain: a goal that names only a height
 * gave the world view no destination, so every cell more than a few blocks under the surface was priced as a trip
 * astray underground, and the search spent its whole budget without committing a step down. The leashed case is
 * {@link DeepDescentLeashedTest}, in a world of its own: a shaft one walk leaves would hand the other its way down.
 */
@Scene("wd.deepDescent")
class DeepDescentTest {

    static final BlockPos START = new BlockPos(-19, 49, -37);

    private static final int TARGET_Y = -54;

    /** Chunks generated round the start before the walk: about what a client standing there has loaded. */
    private static final int CHUNK_RADIUS = 6;

    @Test
    void aDeepLevelGotoDigsDownFromARockPocket(Game game) {
        assertDescends(game, route(Optional.empty(), RouteContracts.Risk.BOLD), "open");
    }

    static void assertDescends(Game game, RouteContracts.Route route, String label) {
        // The shipped settings, budgets and all: the run that failed had them, and a planner with its wall-clock
        // budgets lifted spends seconds a tick on a walk this long until the watchdog stops the server.
        Settings.pin(game, TestHarnessContracts.Baseline.COMPILED, false)
                .set("allowBreak", true)
                .set("allowPlace", true);
        generate(game);
        game.runOnServer(s -> {
            // Feet and head air, stone underfoot: the pocket the bot stood in when it asked.
            s.overworld().setBlockAndUpdate(START, Blocks.AIR.defaultBlockState());
            s.overworld().setBlockAndUpdate(START.above(), Blocks.AIR.defaultBlockState());
        });
        SceneBot bot = SceneBot.spawn(game, START);
        try {
            bot.give(Items.IRON_PICKAXE, 1)
                    .give(Items.WATER_BUCKET, 1)
                    .give(Items.DIRT, 26)
                    .give(Items.COBBLESTONE, 64);
            bot.goTo(Targets.level(TARGET_Y), route);
            game.await().within(3000).as(label + ": the goto ends").until(() -> !bot.busy());
            String seen = game.onServer(s -> "y=" + bot.player().blockPosition().getY() + " error="
                    + bot.gotoSlot().lastError().orElse("none"));
            String under = game.onServer(s -> {
                BlockPos at = bot.player().blockPosition();
                StringBuilder column =
                        new StringBuilder("holding " + bot.player().getMainHandItem() + ", "
                                + bot.player().getInventory().countItem(Items.IRON_PICKAXE) + " iron pickaxe; at "
                                + at.toShortString() + ", under it:");
                for (int dy = 1; dy <= 6; dy++) {
                    column.append(' ')
                            .append(BuiltInRegistries.BLOCK
                                    .getKey(s.overworld()
                                            .getBlockState(at.below(dy))
                                            .getBlock())
                                    .getPath());
                }
                return column.toString();
            });
            assertEquals(
                    "y=" + TARGET_Y + " error=none",
                    seen,
                    label + ": the goto ends at the level it was sent to; " + under);
        } finally {
            bot.remove();
        }
    }

    static RouteContracts.Route route(Optional<RouteContracts.Leash> leash, RouteContracts.Risk risk) {
        return new RouteContracts.Route(
                List.of(),
                Optional.empty(),
                RouteContracts.BreakPolicy.PREFER,
                RouteContracts.PlacePolicy.ALLOW,
                true,
                risk,
                Optional.empty(),
                Optional.empty(),
                leash,
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());
    }

    /** A status at a time, one chunk per server task: a whole area at once holds the server past its watchdog. */
    static void generate(Game game) {
        int cx0 = SectionPos.blockToSectionCoord(START.getX());
        int cz0 = SectionPos.blockToSectionCoord(START.getZ());
        for (ChunkStatus status : ChunkStatus.getStatusList()) {
            for (int cx = cx0 - CHUNK_RADIUS; cx <= cx0 + CHUNK_RADIUS; cx++) {
                for (int cz = cz0 - CHUNK_RADIUS; cz <= cz0 + CHUNK_RADIUS; cz++) {
                    int x = cx;
                    int z = cz;
                    game.runOnServer(s -> s.overworld().getChunk(x, z, status, true));
                }
            }
        }
    }
}

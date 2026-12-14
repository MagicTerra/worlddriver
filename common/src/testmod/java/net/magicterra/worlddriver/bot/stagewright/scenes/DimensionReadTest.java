package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.game.Positions.position;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.observe.ObserveBlockingApi;
import net.magicterra.worlddriver.api.methods.observe.ObserveContracts;
import net.magicterra.worlddriver.api.methods.query.QueryBlockingApi;
import net.magicterra.worlddriver.api.methods.query.QueryContracts;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.BlockRows;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityRows;
import net.magicterra.worlddriver.api.methods.screen.ScreenBlockingApi;
import net.magicterra.worlddriver.api.methods.screen.ScreenContracts;
import net.magicterra.worlddriver.api.schema.ApiException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import org.junit.jupiter.api.Test;

/**
 * The reads that take a cell, pointed at a plot in the nether: {@code mc.query}'s blocks and entities,
 * {@code mc.observe.map}, {@code mc.observe.scene} and {@code mc.observe.container} find what stands there when told
 * its dimension, and the query reading the overworld by default does not find it at the same coordinates. Without the
 * parameter each of them read the overworld, so a player in the nether was told about the overworld under it.
 */
@Scene("wd.scenes")
class DimensionReadTest {

    private static final String NETHER = "minecraft:the_nether";

    private static final int RADIUS = 6;

    @Test
    void cellReadsFindTheNetherWhenToldIt(Game game, @Plot.Centered @Plot.Size(16) @Plot.In(NETHER) Plot nether) {
        nether.fill(-7, 0, -7, 7, 0, 7, Blocks.NETHERRACK);
        BlockPos center = nether.at(0, 1, 0);
        BlockPos gold = nether.at(2, 1, 0);
        BlockPos chest = nether.at(-2, 1, 0);
        nether.place(2, 1, 0, Blocks.GOLD_BLOCK);
        nether.place(-2, 1, 0, Blocks.CHEST);
        game.runOnServer(s -> {
            if (s.getLevel(nether.dimension()).getBlockEntity(chest) instanceof ChestBlockEntity box) {
                box.setItem(0, new ItemStack(Items.BLAZE_ROD, 7));
            }
        });
        Skeleton skeleton = game.onServer(s -> {
            ServerLevel level = s.getLevel(nether.dimension());
            Skeleton k = EntityType.SKELETON.create(level);
            k.setNoAi(true);
            k.setPersistenceRequired();
            BlockPos at = nether.at(0, 1, 3);
            k.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
            level.addFreshEntity(k);
            return k;
        });
        game.afterTest(s -> skeleton.discard());

        QueryBlockingApi query = game.api(QueryBlockingApi::of);
        QueryContracts.Blocks golds =
                QueryContracts.Blocks.around(position(center), RADIUS).ofType("minecraft:gold_block");
        QueryContracts.Rows inNether = query.query(golds.in(NETHER));
        game.check(
                inNether instanceof BlockRows b
                        && b.blocks().stream().anyMatch(r -> r.pos().equals(Optional.of(position(gold)))),
                "A a block query in the nether finds the gold block there: " + inNether);
        QueryContracts.Rows inOverworld = query.query(golds);
        game.check(
                inOverworld instanceof BlockRows b
                        && b.blocks().stream().noneMatch(r -> r.pos().equals(Optional.of(position(gold)))),
                "B the same query without a dimension reads the overworld, which has no such block: " + inOverworld);

        QueryContracts.Rows mobs = query.query(entities(center, Optional.of(NETHER)));
        game.check(
                mobs instanceof EntityRows e
                        && e.entities().stream().anyMatch(r -> r.id().equals(Optional.of(skeleton.getId()))),
                "C an entity query in the nether finds the skeleton there: " + mobs);
        QueryContracts.Rows overworldMobs = query.query(entities(center, Optional.empty()));
        game.check(
                overworldMobs instanceof EntityRows e
                        && e.entities().stream().noneMatch(r -> r.id().equals(Optional.of(skeleton.getId()))),
                "D the same entity query without a dimension does not: " + overworldMobs);

        ObserveBlockingApi observe = game.api(ObserveBlockingApi::of);
        ObserveContracts.AsciiMap map = observe.map(new ObserveContracts.MapParams(
                Optional.of(position(center)), Optional.of(NETHER), RADIUS, 4, ObserveContracts.Plane.XZ));
        game.check(map.threats() >= 1, "E the map of the nether draws the skeleton: " + map);
        ObserveContracts.Scene scene = observe.scene(new ObserveContracts.SceneParams(
                Optional.of(position(center)),
                Optional.of(NETHER),
                RADIUS,
                ObserveContracts.Render.SUMMARY,
                List.of(ObserveContracts.Overlay.MOB_DENSITY),
                Optional.empty()));
        game.check(
                scene.mobDensity().map(d -> d.mobs() >= 1).orElse(false),
                "F the scene of the nether counts the skeleton: " + scene.mobDensity());

        ScreenContracts.ContainerView view = game.api(ScreenBlockingApi::of)
                .container(new ScreenContracts.ContainerParams(
                        Optional.of(position(chest)), Optional.of(NETHER), Optional.empty()));
        game.check(
                view instanceof ScreenContracts.BlockContainer box
                        && box.slots().orElse(List.of()).stream()
                                .anyMatch(slot -> slot.id().equals(Optional.of("minecraft:blaze_rod"))
                                        && slot.count().equals(Optional.of(7))),
                "G the chest in the nether reads with its seven blaze rods: " + view);

        ApiException unknown = assertThrows(
                ApiException.class,
                () -> query.query(golds.in("minecraft:nowhere")),
                "a dimension the server does not have was not refused");
        game.check(
                unknown.error().issues().stream().anyMatch(i -> "/dimension".equals(i.path())),
                "H the refusal of an unknown dimension names the field: " + unknown.error());
    }

    private static QueryContracts.Entities entities(BlockPos center, Optional<String> dimension) {
        return new QueryContracts.Entities(
                Optional.of(position(center)),
                dimension,
                new QueryContracts.EntityFilter(
                        RADIUS, Optional.of("minecraft:skeleton"), Optional.empty(), Optional.empty()),
                Optional.empty(),
                QueryContracts.MAX_ENTITY_ROWS);
    }
}

package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.control.ControlContracts;
import net.magicterra.worlddriver.api.methods.debug.DebugContracts;
import net.magicterra.worlddriver.api.methods.event.EventBlockingApi;
import net.magicterra.worlddriver.api.methods.event.EventContracts;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.Routes;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.junit.jupiter.api.Test;

/**
 * What an order does when something beside it goes on: a look cancelled under a walk, fuel split over the bag, a meal
 * in the other hand, a goal nobody can stand in, a leap over lava, a lost anchor, a drop, a preview; and the events of
 * a break and a pickup at the edge of what an event may carry.
 */
@Scene("wd.scenes")
class OrderEdgeCasesTest {

    /** Sixteen ores burn two coal, which lie in two slots: one load takes both. */
    @Test
    void smeltTakesItsFuelFromTwoSmallStacks(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game);
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        plot.place(1, 1, 0, Blocks.FURNACE);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.onServer(p -> {
            p.getInventory().items.set(9, new ItemStack(Items.RAW_IRON, 16));
            p.getInventory().items.set(12, new ItemStack(Items.COAL, 1));
            p.getInventory().items.set(14, new ItemStack(Items.COAL, 1));
            return true;
        });
        String fuel = game.onServer(s -> {
            Container furnace = (Container) bot.level().getBlockEntity(plot.at(1, 1, 0));
            bot.smelt("minecraft:raw_iron", 16);
            for (int t = 0; t < 80 && furnace.getItem(0).isEmpty(); t++) {
                bot.tick();
            }
            return furnace.getItem(0) + " over " + furnace.getItem(1);
        });
        assertEquals("16 minecraft:raw_iron over 2 minecraft:coal", fuel);
    }

    /** A look held beside a walk, then cancelled by its own id: the walk is still the bot's task, and arrives. */
    @Test
    void cancellingAHeldLookLeavesTheWalkRunning(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game);
        plot.fill(-7, 0, -2, 7, 0, 2, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(-6, 1, 0));
        String look = game.onServer(s -> {
            LivingEntity cow = cow(bot.level(), plot.at(0, 1, 2));
            bot.goTo(Targets.block(plot.at(6, 1, 0)));
            return bot.holdLook(cow.getId(), 0).actionId();
        });
        game.ticks(5);
        game.onServer(s -> bot.control()
                .cancel(new ControlContracts.CancelParams(Optional.of(look), Optional.empty(), Optional.empty())));
        game.ticks(2);
        final boolean busy = bot.busy();
        game.await().within(200).as("the walk ends").until(() -> !bot.busy());
        String end = bot.onServer(p -> "busy=" + busy + " at "
                + p.blockPosition().subtract(plot.at(0, 0, 0)).toShortString());
        assertEquals("busy=true at 6, 1, 0", end);
    }

    /** A pickaxe has no use of its own, so the key eats the offhand's bread; one is what the hold was for. */
    @Test
    void aHoldUntilConsumedEndsWithTheOffhandsMeal(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game);
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        String end = game.onServer(s -> {
            ServerPlayer fp = bot.player();
            fp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            fp.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BREAD, 3));
            fp.getFoodData().setFoodLevel(5);
            String hold = Calls.started(
                            "hold until consumed",
                            bot.interact()
                                    .useItem(new InteractContracts.UseParams(
                                            bot.ref(),
                                            Optional.empty(),
                                            Optional.empty(),
                                            Optional.empty(),
                                            Optional.empty(),
                                            InteractContracts.Hand.MAIN,
                                            false,
                                            false,
                                            Optional.of(new InteractContracts.Hold(Optional.empty(), true, false)),
                                            0)))
                    .actionId();
            bot.tick(60);
            String how = bot.ending(hold) instanceof Responses.Succeeded<Object> done
                            && done.result() instanceof InteractContracts.HeldUse use
                    ? use.ended() + " " + use.item().orElse("nothing")
                    : String.valueOf(bot.ending(hold));
            return how + ", " + fp.getOffhandItem();
        });
        assertEquals("CONSUMED minecraft:bread, 2 minecraft:bread", end);
    }

    /** The cell of a chest is no place to stand, and a walk may not dig it: it ends beside the chest. */
    @Test
    void aWalkToAChestsOwnCellEndsBesideIt(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game).set("allowBreak", true);
        plot.fill(-7, 0, -3, 7, 0, 3, Blocks.STONE);
        plot.place(4, 1, 0, Blocks.CHEST);
        SceneBot bot = SceneBot.spawn(game, plot.at(-4, 1, 0));
        double distance = game.onServer(s -> {
            String walk = bot.goTo(Targets.block(plot.at(4, 1, 0))).actionId();
            bot.tickUntilIdle(200);
            // Short of the goal it was given, but at the end of its route rather than given up searching for a way in.
            String how = String.valueOf(bot.ending(walk));
            if (!how.contains("path-consumed")) {
                throw new AssertionError("the walk did not end on a route beside the chest: " + how);
            }
            return Math.sqrt(bot.player().blockPosition().distSqr(plot.at(4, 1, 0)));
        });
        assertTrue(distance < 2, "the walk ended " + distance + " from the chest");
        boolean standing = bot.onServer(
                p -> p.serverLevel().getBlockState(plot.at(4, 1, 0)).is(Blocks.CHEST));
        assertTrue(standing, "the chest was dug");
    }

    /** A gap of two with lava flush with the floor, and nothing to place: the leap is not braked in the air. */
    @Test
    void aLeapOverLavaIsFlownToTheEnd(Game game, @Plot.Centered @Plot.Size(x = 32, y = 16, z = 16) Plot plot) {
        Settings.pin(game).set("allowBreak", false).set("allowPlace", false);
        plot.fill(-12, 0, -2, 12, 4, 2, Blocks.STONE);
        plot.fill(-11, 3, 0, 11, 4, 0, Blocks.AIR); // a corridor at y 3, so the gap is the only way
        plot.fill(0, 2, 0, 1, 2, 0, Blocks.LAVA);
        plot.fill(-11, 5, 0, 11, 6, 0, Blocks.AIR);
        plot.fill(-12, 5, -1, 12, 6, -1, Blocks.STONE);
        plot.fill(-12, 5, 1, 12, 6, 1, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(-9, 3, 0));
        String end = game.onServer(s -> {
            bot.goTo(Targets.block(plot.at(9, 3, 0)));
            boolean burnt = false;
            for (int t = 0; t < 200 && bot.busy(); t++) {
                bot.tick();
                burnt |= bot.player().isInLava();
            }
            return "burnt=" + burnt + " at "
                    + bot.player().blockPosition().subtract(plot.at(0, 0, 0)).toShortString();
        });
        assertEquals("burnt=false at 9, 3, 0", end);
    }

    /**
     * A chest of 27 full stacks spills more item entities than an event may name: the break is reported all the same.
     */
    @Test
    void breakingAFullChestIsReported(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game);
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        plot.place(1, 1, 0, Blocks.CHEST);
        BlockPos cell = plot.at(1, 1, 0);
        SceneBot bot = SceneBot.spawn(game, plot.at(-1, 1, 0));
        long cursor = cursor(game);
        game.onServer(s -> {
            Container chest = (Container) bot.level().getBlockEntity(cell);
            for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                chest.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
            }
            return bot.player().gameMode.destroyBlock(cell);
        });
        List<Object> broke = ExternalEventsTest.since(game, cursor, "block.break").stream()
                .filter(e -> e.pos().filter(p -> Targets.cell(p).equals(cell)).isPresent())
                .map(ExternalEventsTest::data)
                .toList();
        assertEquals(1, broke.size(), "breaks reported: " + broke);
        assertTrue(
                broke.get(0) instanceof Map<?, ?> m
                        && "minecraft:chest".equals(m.get("block"))
                        && m.get("drops") instanceof List<?> drops
                        && drops.size() == 64,
                "the break: " + broke);
    }

    /** A hopper empties the stack before it discards the item: the pickup still says what and how many it took. */
    @Test
    void aHoppersPickupSaysWhatItTook(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game);
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        plot.place(1, 1, 0, Blocks.HOPPER);
        SceneBot bot = SceneBot.spawn(game, plot.at(-2, 1, 0));
        long cursor = cursor(game);
        int id = game.onServer(s -> {
            BlockPos hopper = plot.at(1, 1, 0);
            ItemEntity item = new ItemEntity(
                    bot.level(),
                    hopper.getX() + 0.5,
                    hopper.getY() + 1.1,
                    hopper.getZ() + 0.5,
                    new ItemStack(Items.WHEAT, 7));
            bot.level().addFreshEntity(item);
            HopperBlockEntity.addItem((Container) bot.level().getBlockEntity(hopper), item);
            return item.getId();
        });
        List<Object> taken = ExternalEventsTest.since(game, cursor, "item.taken").stream()
                .map(ExternalEventsTest::data)
                .filter(d -> d instanceof Map<?, ?> m && m.get("id") instanceof Number n && n.intValue() == id)
                .toList();
        assertTrue(
                taken.size() == 1
                        && taken.get(0) instanceof Map<?, ?> m
                        && "minecraft:wheat".equals(m.get("item"))
                        && ((Number) m.get("count")).intValue() == 7,
                "the hopper's pickup: " + taken);
    }

    /** The leash's stand is gone while the walk waits for it to move: the walk ends and says so. */
    @Test
    void aWalkWaitingForALostAnchorEnds(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game).set("allowBreak", false).set("allowPlace", false);
        plot.fill(-7, 0, -1, 7, 0, 1, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(-6, 1, 0));
        LivingEntity stand = game.onServer(s -> {
            LivingEntity placed = EntityType.ARMOR_STAND.create(bot.level());
            placed.moveTo(
                    plot.at(-5, 1, 1).getX() + 0.5,
                    plot.at(0, 1, 0).getY(),
                    plot.at(0, 1, 1).getZ() + 0.5);
            bot.level().addFreshEntity(placed);
            return placed;
        });
        game.ticks(5);
        String walk = game.onServer(s -> bot.goTo(
                        Targets.block(plot.at(6, 1, 0)),
                        Routes.plain()
                                .leashEntity("minecraft:armor_stand", 3, true, 0)
                                .build())
                .actionId());
        game.ticks(60);
        assertTrue(bot.busy(), "the walk did not wait for its anchor to move");
        game.runOnServer(s -> stand.discard());
        game.await().within(300).as("the walk gives its anchor up").until(() -> !bot.busy());
        String how = String.valueOf(bot.ending(walk));
        assertTrue(how.contains("no longer in reach"), "the walk's ending: " + how);
    }

    /** A floor three below is stepped down to and costs nothing. */
    @Test
    void aDescentTakesADropOfThree(Game game, @Plot.Centered Plot plot) {
        assertEquals("health 20.0, 3 down", descendFrom(game, plot, 3));
    }

    /** A floor four below costs health, so the descent stays where it is. */
    @Test
    void aDescentRefusesADropOfFour(Game game, @Plot.Centered Plot plot) {
        assertEquals("health 20.0, 0 down", descendFrom(game, plot, 4));
    }

    /** Sends a bot down from a ledge {@code drop} above the floor: its lowest health, and how far down it ended. */
    private static String descendFrom(Game game, Plot plot, int drop) {
        Settings.pin(game).set("allowBreak", true).set("allowPlace", false);
        plot.fill(-4, 0, -4, 4, 1, 4, Blocks.STONE);
        plot.fill(-1, 1 + drop, -1, 1, 1 + drop, 1, Blocks.STONE);
        BlockPos start = plot.at(0, 2 + drop, 0);
        SceneBot bot = SceneBot.spawn(game, start);
        return game.onServer(s -> {
            bot.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            bot.escape(plot.at(0, 2, 0).getY());
            float lowest = bot.player().getHealth();
            for (int t = 0; t < 400 && bot.busy(); t++) {
                bot.tick();
                lowest = Math.min(lowest, bot.player().getHealth());
            }
            return "health " + lowest + ", "
                    + (start.getY() - bot.player().blockPosition().getY()) + " down";
        });
    }

    /** A preview counts only the blocks its route's footing names: no wool in the bag, no bridge, whatever dirt is. */
    @Test
    void aPreviewCountsOnlyTheFootingItsRouteNames(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game).set("allowBreak", false).set("allowPlace", true);
        plot.fill(-7, 4, 0, -3, 4, 0, Blocks.STONE);
        plot.fill(3, 4, 0, 7, 4, 0, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(-6, 5, 0)).give(Items.DIRT, 30);
        String dirt = previewOver(bot, plot.at(6, 5, 0), "minecraft:dirt");
        String wool = previewOver(bot, plot.at(6, 5, 0), "minecraft:white_wool");
        assertEquals(
                "dirt: reached=true bridged=true, wool: reached=false bridged=false",
                "dirt: " + dirt + ", wool: " + wool);
    }

    private static String previewOver(SceneBot bot, BlockPos goal, String footing) {
        DebugContracts.SinglePlan plan = bot.plan(DebugContracts.PlanParams.of(bot.ref(), Targets.block(goal))
                .route(Routes.plain().footing(footing).build()));
        return "reached=" + plan.goalReached() + " bridged=" + (plan.places() > 0);
    }

    private static LivingEntity cow(ServerLevel level, BlockPos feet) {
        LivingEntity cow = EntityType.COW.create(level);
        cow.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
        ((Mob) cow).setNoAi(true);
        level.addFreshEntity(cow);
        return cow;
    }

    private static long cursor(Game game) {
        return game.api(EventBlockingApi::of)
                .cursor(new EventContracts.CursorParams())
                .cursor();
    }
}

package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.GatherContracts;
import net.magicterra.worlddriver.api.methods.event.EventBlockingApi;
import net.magicterra.worlddriver.api.methods.event.EventContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Staging;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.Isolated;

/**
 * The one test that lets a furnace actually cook. Every other smelt test drives the bot inside ONE server tick, which
 * is fast and correct for testing slot plumbing and structurally unable to test smelting — so the suite was green over
 * a smelt that produced ingots and delivered none. Needs real ticks (200 per item).
 */
@Scene("wd.scenes")
@Isolated // see ProcessTest: these tests hold the server thread for long spans
@Execution(ExecutionMode.SAME_THREAD)
class SmeltDeliveryTest {

    private static final String FURNACE_HOLDS = " furnaceHolds=";

    /**
     * Smelt an ore end to end and put the ingot in the BAG — then take the bag away and require the process to say so.
     *
     * <p><b>Why this is the first test that can.</b> {@code serverSmeltFurnaceHoleRim} and {@code smeltFuelPolicy} both
     * drive up to 400 bot ticks inside a SINGLE server tick, so no furnace tick ever fires; one asserts the load and
     * the other injects the result by hand and says so in its own javadoc. This one waits on real server ticks — 200
     * per item — so the block entity cooks, and it asks the question the journey's iron rung asks: how many ingots are
     * in the bot's inventory.
     *
     * <p><b>Phase 2 is the bug this test was written for.</b> {@code SmeltProcess.collect()} takes the result back with
     * a shift-click, and {@code AbstractFurnaceMenu.quickMoveStack} → {@code moveItemStackTo(stack, 3, 39, true)} moves
     * NOTHING and returns false when every player slot is taken. The process then reported DONE with {@code lastError}
     * null: ingots made, ingots stranded in the furnace, caller told nothing. Intermittent live for a reason that is
     * not about smelting at all — the bot stands beside the furnace for a thousand ticks with
     * {@code ServerPlayerBody}'s pickup loop running, so the slot its own ore vacated at LOAD refills with whatever the
     * mining rung left on the ground. So phase 2 plugs every free slot at the moment the ore enters the furnace —
     * deterministically, and before the first ingot exists, which is what keeps it out of a race with COLLECT — and
     * requires the run to come back with a reason instead of a silent success.
     *
     * <p>The furnace is PLACED by the bot from its own bag rather than staged by the test, so the place → open → load →
     * cook → collect path is exercised whole; phase 2 then reuses the furnace left standing. (A furnace left loaded is
     * fine: the plot's restore discards whatever its removal drops.)
     */
    /**
     * A smelt with leave ends once the furnace cooks, the furnace says when it is done, and a second smelt of the same
     * item takes the ingots. Waiting it out stood the body beside the furnace for 200 ticks an item.
     */
    @Test
    void serverSmeltLeavesTheFurnaceCooking(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        // Three in the bag for two asked: the load takes exactly two, where a shift-click took the whole stack.
        bot.give(Items.FURNACE, 1).give(Items.RAW_IRON, 3).give(Items.COAL, 1);
        long cursor = game.api(EventBlockingApi::of)
                .cursor(new EventContracts.CursorParams())
                .cursor();

        String left = game.onServer(
                s -> bot.smelt("minecraft:raw_iron", 2, null, false, true).actionId());
        game.await().within(100).as("the smelt ends once the furnace cooks").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(left));
        game.check(
                ended instanceof Responses.Succeeded<Object> ok
                        && ok.result() instanceof GatherContracts.Smelted smelted
                        && smelted.count() == 2
                        && smelted.readyInTicks().equals(Optional.of(400))
                        && smelted.fuelFor().equals(Optional.of(8)),
                "the smelt left the furnace cooking two raw iron on a coal: " + ended);
        int rawLeft = game.onServer(s -> Staging.countItem(bot.player(), Items.RAW_IRON));
        game.check(rawLeft == 1, "the third raw iron stays in the bag, but the bag holds " + rawLeft);

        game.await()
                .within(600)
                .as("the furnace says it is done")
                .until(() ->
                        !ExternalEventsTest.since(game, cursor, "smelt.ended").isEmpty());
        Object said = ExternalEventsTest.data(
                ExternalEventsTest.since(game, cursor, "smelt.ended").get(0));
        game.check(
                said instanceof Map<?, ?> m
                        && "done".equals(m.get("ended"))
                        && "minecraft:iron_ingot".equals(m.get("item"))
                        && m.get("count") instanceof Number n
                        && n.intValue() == 2,
                "smelt.ended says the furnace cooked both: " + said);

        // By the output's name: the bag still holds a raw iron, which a smelt of raw_iron would load instead.
        bot.smelt("minecraft:iron_ingot", 2);
        game.await().within(300).as("the second smelt takes the ingots").until(() -> !bot.busy());
        int ingots = game.onServer(s -> Staging.countItem(bot.player(), Items.IRON_INGOT));
        game.check(ingots == 2, "two iron ingots in the bag after coming back, not " + ingots);
    }

    /**
     * With leave and reclaim both, and a pickaxe that would take the furnace back: the furnace left cooking stays, lit.
     * Reclaim used to break it the tick the fire caught, spilling the ore and the coal.
     */
    @Test
    void serverSmeltLeftCookingKeepsItsFurnaceUnderReclaim(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.give(Items.FURNACE, 1).give(Items.RAW_IRON, 2).give(Items.COAL, 1).give(Items.STONE_PICKAXE, 1);

        String left = game.onServer(
                s -> bot.smelt("minecraft:raw_iron", 2, null, true, true).actionId());
        game.await().within(400).as("the smelt ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> ended = game.onServer(s -> bot.ending(left));
        game.check(
                ended instanceof Responses.Succeeded<Object> ok
                        && ok.result() instanceof GatherContracts.Smelted smelted
                        && smelted.readyInTicks().isPresent(),
                "the smelt left the furnace cooking: " + ended);
        List<String> furnaces = game.onServer(s -> {
            List<String> found = new ArrayList<>();
            for (BlockPos cell : BlockPos.betweenClosed(plot.at(-3, 1, -3), plot.at(3, 3, 3))) {
                var state = bot.level().getBlockState(cell);
                if (state.is(Blocks.FURNACE)) {
                    found.add(cell.toShortString() + " lit=" + state.getValue(AbstractFurnaceBlock.LIT));
                }
            }
            return found;
        });
        game.check(
                furnaces.size() == 1 && furnaces.get(0).endsWith("lit=true"),
                "one furnace stands, lit, after the smelt: " + furnaces);
        int furnacesCarried = game.onServer(s -> Staging.countItem(bot.player(), Items.FURNACE));
        game.check(furnacesCarried == 0, "the furnace came back to the bag: " + furnacesCarried);
    }

    /**
     * Two smelts with leave cook in two furnaces: the second skips the furnace the first left lit and places another,
     * and coming back each furnace is named with pos to take its own output.
     */
    @Test
    void serverSmeltSpreadsLeftLoadsOverFurnaces(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.give(Items.FURNACE, 2).give(Items.RAW_IRON, 4).give(Items.COAL, 2);
        for (int load = 0; load < 2; load++) {
            game.onServer(s -> bot.smelt("minecraft:raw_iron", 2, null, false, true));
            game.await().within(100).as("the smelt ends once the furnace cooks").until(() -> !bot.busy());
        }
        List<BlockPos> lit = game.onServer(s -> {
            List<BlockPos> out = new ArrayList<>();
            for (BlockPos c : BlockPos.betweenClosed(plot.at(-3, 1, -3), plot.at(3, 2, 3))) {
                BlockState st = bot.level().getBlockState(c);
                if (st.is(Blocks.FURNACE) && st.getValue(AbstractFurnaceBlock.LIT)) {
                    out.add(c.immutable());
                }
            }
            return out;
        });
        game.check(lit.size() == 2, "two furnaces cook a share each, but the lit ones are " + lit);

        String refused = game.onServer(s -> bot.smelt("minecraft:iron_ingot", 2, null, plot.at(2, 0, 2), false, false)
                .actionId());
        game.await().within(40).as("a smelt naming a stone cell ends").until(() -> !bot.busy());
        Responses.ActionSnapshot<Object> refusal = game.onServer(s -> bot.ending(refused));
        game.check(
                refusal instanceof Responses.Failed<Object> f && f.message().contains("no furnace at"),
                "naming a cell with no furnace says so: " + refusal);

        game.await()
                .within(600)
                .as("both furnaces finish")
                // The output slot, not the fire: a coal burns on for 1600 ticks after the two ingots are done.
                .until(() -> game.onServer(s -> lit.stream()
                        .allMatch(c -> bot.level().getBlockEntity(c) instanceof Container box
                                && box.getItem(2).getCount() == 2)));
        for (BlockPos furnace : lit) {
            game.onServer(s -> bot.smelt("minecraft:iron_ingot", 2, null, furnace, false, false));
            game.await()
                    .within(300)
                    .as("the output of " + furnace.toShortString())
                    .until(() -> !bot.busy());
        }
        int ingots = game.onServer(s -> Staging.countItem(bot.player(), Items.IRON_INGOT));
        game.check(ingots == 4, "four iron ingots after taking each furnace's output by its position, not " + ingots);
    }

    @Test
    void serverSmeltDeliversTheIngot(Game game, @Plot.Centered Plot plot) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);

        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.give(Items.FURNACE, 1).give(Items.RAW_IRON, 2).give(Items.COAL, 2);

        bot.smelt("minecraft:raw_iron", 2);
        // 200 ticks an item plus the place/open/load round trips; a run that spends the whole of this has found a
        // furnace that never cooked, which the process now names for itself.
        game.await().within(900).as("the first smelt ends").until(() -> !bot.busy());
        BlockPos fpos = game.onServer(s -> findBlockNear(bot.level(), plot, Blocks.FURNACE));
        assertNotNull(fpos, "the bot placed its own furnace and it is still standing");
        int ingots = game.onServer(s -> Staging.countItem(bot.player(), Items.IRON_INGOT));
        String phase1 = game.onServer(s -> "rawIronLeft=" + Staging.countItem(bot.player(), Items.RAW_IRON)
                + " lastError=" + bot.status().slots().smelt().lastError().orElse("null") + FURNACE_HOLDS
                + containerSummary(bot.level(), fpos));
        game.check(
                ingots >= 2,
                "iron ingots in the BOT'S BAG after a smelt that really cooked: " + ingots + "; " + phase1
                        + " (a furnace still holding them is the bug)");

        // ---- phase 2: the same smelt with nowhere to put the result ----
        // Phase 1's ingots have to GO. A full bag is not full for an item it already holds a partial stack of —
        // moveItemStackTo merges before it looks for an empty slot — so leaving them here made the plug below leak:
        // measured, 35 slots plugged and the third ingot still landed, on top of the two. The bot that hits this live
        // is smelting its first iron, which is exactly this arrangement.
        game.runOnServer(s -> {
            takeAll(bot.player(), Items.IRON_INGOT);
            bot.player().getInventory().add(new ItemStack(Items.RAW_IRON, 1));
            bot.smelt("minecraft:raw_iron", 1);
        });
        Container furnace = game.onServer(s -> bot.level().getBlockEntity(fpos) instanceof Container c ? c : null);
        assertNotNull(furnace, "the placed furnace is a container");
        // Plug the bag the moment the ore ENTERS the furnace, not when the ingot appears: the ore leaving the bag is
        // what frees the slot, and doing it now keeps this out of a race with COLLECT (which fires on the same tick the
        // last ingot is made). The plug runs inside the await's own server-thread check, so no tick falls between.
        int[] plugged = {-1};
        game.await()
                .within(300)
                .as("the ore enters the furnace, or the smelt ends")
                .until(() -> {
                    if (furnace.getItem(0).isEmpty() && bot.busy()) {
                        return false;
                    }
                    plugged[0] = fillEveryFreeSlot(bot.player());
                    return true;
                });
        game.check(
                game.onServer(s -> freeSlots(bot.player())) == 0,
                "the bag really is full (plugged " + plugged[0]
                        + ") — a phase that cannot block the delivery proves nothing about reporting one");
        game.await().within(600).as("the second smelt ends").until(() -> !bot.busy());
        String err = game.onServer(s -> bot.status().slots().smelt().lastError().orElse(null));
        int delivered = game.onServer(s -> Staging.countItem(bot.player(), Items.IRON_INGOT));
        int inFurnace = game.onServer(s -> furnace.getItem(2).getCount());
        String holds = game.onServer(s -> containerSummary(bot.level(), fpos));
        // Nothing may EVAPORATE: the ingot is in the bag or still in the furnace.
        game.check(
                delivered >= 1 || inFurnace >= 1,
                "the smelt's ingot is either in the bag or still in the furnace: " + "bag=" + delivered + FURNACE_HOLDS
                        + holds);
        // And the contract this test exists for: hand it back, or say why not. Reporting done with lastError=null while
        // the ingots sit in the furnace is how a smelt that worked reads as a mining failure four rungs downstream.
        game.check(
                delivered >= 1 || err != null,
                "a smelt that cooked an ingot it could not hand back must SAY so: " + "lastError=" + err + FURNACE_HOLDS
                        + holds);
    }

    /**
     * A bot teleported sixty blocks from its furnace mid-smelt must fail the smelt for being away, and must not take
     * the furnace's contents from there: vanilla refuses a container to a player beyond its interaction range plus 4. A
     * collect from sixty blocks away once succeeded.
     *
     * <p>Also published, not asserted: on which tick after the move the bot's open menu first reads as its inventory
     * menu, and whether the smelt was still running then — whether the player's own tick closes a menu out of reach
     * before the smelt notices.
     */
    @Test
    void serverSmeltFailsWhenTheBotLeaves(
            Game game, @Plot.Centered @Plot.Size(x = 80, y = 16, z = 16) Plot plot, TestReporter reporter) {
        Settings.pin(game).set("navigatorDebug", false);
        plot.fill(-33, 0, -3, -27, 0, 3, Blocks.STONE);
        plot.fill(27, 0, -1, 33, 0, 1, Blocks.STONE);
        SceneBot bot = SceneBot.spawn(game, plot.at(-30, 1, 0));
        bot.give(Items.FURNACE, 1).give(Items.RAW_IRON, 3).give(Items.COAL, 2);

        bot.smelt("minecraft:raw_iron", 3);
        BlockPos[] fpos = {null};
        game.await()
                .within(300)
                .as("the ore enters the bot's furnace, or the smelt ends")
                .until(() -> {
                    fpos[0] = findBlockNear(bot.level(), plot, Blocks.FURNACE, -30);
                    return !bot.busy()
                            || (fpos[0] != null
                                    && bot.level().getBlockEntity(fpos[0]) instanceof Container c
                                    && !c.getItem(0).isEmpty());
                });
        assertNotNull(fpos[0], "the bot placed its furnace");
        game.check(
                game.onServer(s -> bot.busy()),
                "the smelt is still running when the ore is in: lastError="
                        + game.onServer(
                                s -> bot.status().slots().smelt().lastError().orElse("null")));

        bot.moveTo(plot.at(30, 1, 0));
        int[] tick = {0};
        int[] menuClosedAt = {-1};
        boolean[] busyWhenClosed = {false};
        game.await().within(900).as("the smelt ends after the bot left").until(() -> {
            tick[0]++;
            if (menuClosedAt[0] < 0 && bot.player().containerMenu == bot.player().inventoryMenu) {
                menuClosedAt[0] = tick[0];
                busyWhenClosed[0] = bot.busy();
            }
            return !bot.busy();
        });
        reporter.publishEntry("menu.closedAtTick", menuClosedAt[0] + " busy=" + busyWhenClosed[0]);

        String err = game.onServer(s -> bot.status().slots().smelt().lastError().orElse(null));
        int bagIngots = game.onServer(s -> Staging.countItem(bot.player(), Items.IRON_INGOT));
        int bagOre = game.onServer(s -> Staging.countItem(bot.player(), Items.RAW_IRON));
        String holds = game.onServer(s -> containerSummary(bot.level(), fpos[0]));
        int inFurnace = game.onServer(s -> bot.level().getBlockEntity(fpos[0]) instanceof Container c
                ? c.getItem(0).getCount() + c.getItem(2).getCount()
                : -1);
        game.check(
                err != null && err.contains("left the furnace"), "the smelt names the bot's absence: lastError=" + err);
        game.check(
                bagIngots == 0 && bagOre == 0,
                "nothing came back from sixty blocks away: bag ingots=" + bagIngots + " ore=" + bagOre + FURNACE_HOLDS
                        + holds);
        game.check(inFurnace == 3, "the three ore, raw or cooked, are still in the furnace: furnaceHolds=" + holds);
    }

    /** First cell of the arena (plot y 0..2, ±3) holding {@code want}, or null. Server thread. */
    private static BlockPos findBlockNear(ServerLevel level, Plot plot, Block want) {
        return findBlockNear(level, plot, want, 0);
    }

    /** {@link #findBlockNear(ServerLevel, Plot, Block)} around plot x {@code cx}. */
    private static BlockPos findBlockNear(ServerLevel level, Plot plot, Block want, int cx) {
        for (int dy = 0; dy <= 2; dy++) {
            for (int dx = cx - 3; dx <= cx + 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos at = plot.at(dx, dy, dz);
                    if (level.getBlockState(at).is(want)) {
                        return at;
                    }
                }
            }
        }
        return null;
    }

    /**
     * What a container at {@code at} is holding — the reading that tells "never smelted" apart from "smelted and never
     * handed over".
     */
    private static String containerSummary(ServerLevel level, BlockPos at) {
        if (!(level.getBlockEntity(at) instanceof Container c)) {
            return "not a container";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            sb.append(i)
                    .append('=')
                    .append(st.isEmpty() ? "-" : st.getCount() + "×" + st.getItem())
                    .append(' ');
        }
        return sb.toString().trim();
    }

    /**
     * Plug every empty inventory slot, so nothing can be shift-clicked back in. Cobblestone because it is what a mining
     * rung is actually carrying when this happens live.
     */
    private static int fillEveryFreeSlot(ServerPlayer fp) {
        int n = 0;
        var items = fp.getInventory().items;
        for (int i = 0; i < items.size(); i++) {
            if (!items.get(i).isEmpty()) {
                continue;
            }
            items.set(i, new ItemStack(Items.COBBLESTONE, 64));
            n++;
        }
        return n;
    }

    private static int freeSlots(ServerPlayer fp) {
        int n = 0;
        for (ItemStack st : fp.getInventory().items) {
            if (st.isEmpty()) {
                n++;
            }
        }
        return n;
    }

    /** Empty the bag of one item, so no partial stack of it survives to absorb a later one. */
    private static void takeAll(ServerPlayer fp, Item item) {
        var items = fp.getInventory().items;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).is(item)) {
                items.set(i, ItemStack.EMPTY);
            }
        }
    }
}

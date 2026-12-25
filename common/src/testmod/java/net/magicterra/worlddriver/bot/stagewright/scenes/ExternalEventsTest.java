package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.BotTaskBlockingApi;
import net.magicterra.worlddriver.api.methods.bot.CombatContracts;
import net.magicterra.worlddriver.api.methods.bot.GatherContracts;
import net.magicterra.worlddriver.api.methods.event.EventBlockingApi;
import net.magicterra.worlddriver.api.methods.event.EventContracts;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockPosition;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.api.schema.JsonValue;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneJson;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

/**
 * The events the server reports about what players and entities do, read back from the server driver's own ring:
 * {@code player.join}, {@code player.leave}, {@code block.break}, {@code block.place} and {@code entity.death}. Each
 * comes from a loader callback (or a mixin where the loader has none), so these are what show a callback is subscribed,
 * fires at the right moment, and fires once.
 *
 * <p>Other tests run in the same game at the same time and do the same things, so every event is matched by where it
 * happened or by the bot's own name, never just counted by type.
 */
@Scene("wd.scenes")
class ExternalEventsTest {

    /** Twice what a dug block's drop takes to land and stop sliding. */
    private static final int DROP_REST_TICKS = 40;

    private static final String REPORTED = " reported ";

    /** A bot joining reports one {@code player.join} with its player's name, and leaving one {@code player.leave}. */
    @Test
    void serverJoinAndLeaveAreReportedOnce(Game game, @Plot.Centered Plot plot) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        Settings.pin(game);
        long cursor = cursor(game);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        // The player's own profile name, which is the bot's roster name.
        String name = bot.onServer(p -> p.getGameProfile().getName());
        List<EventContracts.Event> joined = since(game, cursor, "player.join");
        long joins = joined.stream().filter(e -> name.equals(data(e))).count();
        if (joins != 1) {
            fail("player.join for " + name + REPORTED + joins + " times, expected once; every join: " + joined);
        }

        long beforeLeave = cursor(game);
        bot.remove();
        long leaves = since(game, beforeLeave, "player.leave").stream()
                .filter(e -> name.equals(data(e)))
                .count();
        if (leaves != 1) {
            fail("player.leave for " + name + REPORTED + leaves + " times, expected once");
        }
    }

    /**
     * A bot digging a stone cell reports one {@code block.break} there, naming stone, the bot, and the cobblestone item
     * entity the break dropped: the block is read while it is still in place, since after the removal the cell reads
     * air, and the report waits for the drops. That item is then followed until the bot picks it up.
     */
    @Test
    void serverBreakReportsTheBlockThatWasThere(Game game, @Plot.Centered Plot plot) {
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        plot.place(1, 1, 0, Blocks.STONE);
        BlockPos cell = plot.at(1, 1, 0);
        Settings.pinUntimed(game)
                .set("allowBreak", true)
                .set("allowPlace", false)
                .set("navigatorDebug", false);
        SceneBot bot = SceneBot.spawn(game, plot.at(-1, 1, 0));
        bot.give(Items.WOODEN_PICKAXE, 1); // stone broken by hand drops nothing
        long cursor = cursor(game);
        Object mined = game.onServer(s -> {
            String id = bot.mineCell(cell).actionId();
            bot.tickUntilIdle(200);
            if (!bot.level().getBlockState(cell).isAir()) {
                fail("rig broken: the cell was not dug: " + bot.level().getBlockState(cell));
            }
            return bot.ending(id) instanceof Responses.Succeeded<Object> ok ? ok.result() : bot.ending(id);
        });
        List<EventContracts.Event> at = since(game, cursor, "block.break").stream()
                .filter(e -> at(e, cell))
                .toList();
        if (at.size() != 1) {
            fail("block.break at " + cell.toShortString() + REPORTED + at.size() + " times, expected once: " + at);
        }
        Object broke = data(at.get(0));
        if (!(broke instanceof Map<?, ?> m)
                || !"minecraft:stone".equals(m.get("block"))
                || !(m.get("by") instanceof Map<?, ?> by && "minecraft:player".equals(by.get("type")))
                || !(m.get("drops") instanceof List<?> drops && drops.size() == 1)) {
            fail("block.break at " + cell.toShortString() + " was " + broke
                    + ", expected minecraft:stone broken by the bot, with the one item entity it dropped");
            return;
        }
        Object drop = ((List<?>) m.get("drops")).get(0);
        if (!(mined instanceof GatherContracts.Mined result)
                || !List.of((int) number(drop)).equals(result.drops())
                || !result.drops().containsAll(result.left())) {
            fail("the mine's result should name the one drop block.break named, " + drop + ": " + mined);
        }
        List<Object> spawned = since(game, cursor, "item.spawn").stream()
                .map(ExternalEventsTest::data)
                .filter(d -> d instanceof Map<?, ?> s && drop.equals(s.get("id")))
                .toList();
        if (spawned.size() != 1
                || !"minecraft:cobblestone".equals(((Map<?, ?>) spawned.get(0)).get("item"))
                || number(((Map<?, ?>) spawned.get(0)).get("age")) != 0) {
            fail("item.spawn for the dropped " + drop + " was reported as " + spawned
                    + ", expected one cobblestone of age 0");
        }
        // To where it came to rest: now and then it rolls out of reach of a body that stops in the dug cell.
        game.ticks(DROP_REST_TICKS);
        BlockPos rest = game.onServer(s -> {
            Entity lying = s.getLevel(plot.dimension()).getEntity((int) number(drop));
            return lying == null ? cell : lying.blockPosition();
        });
        bot.goTo(Targets.block(rest));
        game.await()
                .within(200)
                .as("the bot walks onto the cobblestone and picks it up")
                .until(() -> since(game, cursor, "item.taken").stream()
                        .map(ExternalEventsTest::data)
                        .anyMatch(d -> d instanceof Map<?, ?> t
                                && drop.equals(t.get("id"))
                                && number(t.get("remaining")) == 0
                                && t.get("by") instanceof Map<?, ?>));
    }

    /**
     * A bot's two swings at a pig in one tick report a {@code hit} and then a {@code cooldown}, since the pig is still
     * flashing from the first; a swing that kills a second pig gets an {@code entity.death} crediting the bot. A hurt
     * between two mobs, neither of them driven, is not reported.
     */
    @Test
    void serverHurtIsReportedForADrivenBody(Game game, @Plot.Centered Plot plot) {
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        Settings.pin(game).set("navigatorDebug", false);
        SceneBot bot = SceneBot.spawn(game, plot.at(-1, 1, 0));
        bot.give(Items.IRON_SWORD, 1);
        long cursor = cursor(game);
        int[] ids = game.onServer(s -> {
            ServerLevel level = s.getLevel(plot.dimension());
            Pig struck = pig(level, plot.at(0, 1, 0));
            Pig killed = pig(level, plot.at(0, 1, 1));
            Pig bystander = pig(level, plot.at(2, 1, -2));
            bystander.hurt(level.damageSources().mobAttack(struck), 1f);
            bot.player().attack(struck);
            bot.player().attack(struck);
            // A fresh body swings at a fifth of its strength, which a pig at full health survives.
            killed.setHealth(0.1f);
            bot.player().attack(killed);
            return new int[] {struck.getId(), killed.getId(), bystander.getId()};
        });
        List<String> onStruck = new ArrayList<>();
        for (EventContracts.Event e : since(game, cursor, "entity.hurt")) {
            Map<?, ?> h = (Map<?, ?>) data(e);
            long target = number(((Map<?, ?>) h.get("target")).get("id"));
            if (target == ids[2]) {
                fail("a pig hurt by another pig was reported, and no driven body was in it: " + h);
            }
            if (target == ids[0]
                    && h.get("attacker") instanceof Map<?, ?> a
                    && "minecraft:player".equals(a.get("type"))) {
                onStruck.add((String) h.get("outcome"));
            }
        }
        if (!List.of("hit", "cooldown").equals(onStruck)) {
            fail("two swings at one pig in a tick reported " + onStruck + ", expected [hit, cooldown]");
        }
        List<Object> deaths = since(game, cursor, "entity.death").stream()
                .map(ExternalEventsTest::data)
                .filter(d -> d instanceof Map<?, ?> m
                        && m.get("entity") instanceof Map<?, ?> e
                        && number(e.get("id")) == ids[1])
                .toList();
        if (deaths.size() != 1
                || !(((Map<?, ?>) deaths.get(0)).get("by") instanceof Map<?, ?> by)
                || !"minecraft:player".equals(by.get("type"))) {
            fail("the killed pig's entity.death should credit the bot once: " + deaths);
        }
    }

    /**
     * A fight that kills a pig sums up what it did to it: the swings, the ones that landed, the pig's death and the
     * drops its entity.death named.
     */
    @Test
    void serverFightSumsUpWhatItStruck(Game game, @Plot.Centered Plot plot) {
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        Settings.pin(game).set("navigatorDebug", false);
        SceneBot bot = SceneBot.spawn(game, plot.at(-1, 1, 0));
        bot.give(Items.IRON_SWORD, 1);
        long cursor = cursor(game);
        int pigId = game.onServer(
                s -> pig(s.getLevel(plot.dimension()), plot.at(1, 1, 0)).getId());
        String id = game.onServer(s -> Calls.started(
                        "combat",
                        game.api(BotTaskBlockingApi::of)
                                .combat(new CombatContracts.Params(
                                        bot.ref(),
                                        CombatContracts.Mode.KILL,
                                        Optional.of(new CombatContracts.FoeType("minecraft:pig")),
                                        false,
                                        0)))
                .actionId());
        game.await().within(600).as("the fight kills the pig").until(() -> !bot.busy());
        Object ended = game.onServer(s -> bot.ending(id));
        List<Object> deaths = since(game, cursor, "entity.death").stream()
                .map(ExternalEventsTest::data)
                .filter(d -> d instanceof Map<?, ?> m
                        && m.get("entity") instanceof Map<?, ?> e
                        && number(e.get("id")) == pigId)
                .toList();
        if (deaths.size() != 1) {
            fail("the pig should die once: " + deaths + "; the fight ended " + ended);
            return;
        }
        List<Integer> dropped = ((List<?>) ((Map<?, ?>) deaths.get(0)).get("drops"))
                .stream().map(d -> (int) number(d)).toList();
        if (!(ended instanceof Responses.Succeeded<?> ok)
                || !(ok.result() instanceof CombatContracts.Fought fought)
                || fought.struck().size() != 1
                || fought.struck().get(0).id() != pigId
                || !fought.struck().get(0).died()
                || fought.struck().get(0).hits() < 1
                || !dropped.equals(fought.struck().get(0).drops())) {
            fail("the fight should name the pig it struck, its hits, its death and the drops " + dropped + ": "
                    + ended);
        }
    }

    private static Pig pig(ServerLevel level, BlockPos at) {
        Pig pig = EntityType.PIG.create(level);
        if (pig == null) {
            fail("rig broken: no pig");
            throw new IllegalStateException();
        }
        pig.setNoAi(true);
        pig.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        level.addFreshEntity(pig);
        return pig;
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : -1;
    }

    /**
     * A bot towering up reports {@code block.place} for the cobblestone it places, and exactly once per placed cell:
     * two reports for one cell would mean the placement is hooked twice.
     */
    @Test
    void serverPlaceIsReportedOncePerCell(Game game, @Plot.Centered Plot plot) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        Settings.pin(game).set("allowPlace", true).set("allowBreak", false).set("navigatorDebug", false);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.give(Items.COBBLESTONE, 16);
        long cursor = cursor(game);
        BlockPos start = plot.at(0, 1, 0);
        int placed = game.onServer(s -> {
            bot.tower(start.getY() + 2, "minecraft:cobblestone", true);
            bot.tickUntilIdle(300);
            return 16 - bot.count(Items.COBBLESTONE);
        });
        if (placed < 1) {
            fail("rig broken: the tower placed nothing");
        }
        Map<BlockPosition, Integer> perCell = new HashMap<>();
        for (EventContracts.Event e : since(game, cursor, "block.place")) {
            if (e.pos().isEmpty() || !"minecraft:cobblestone".equals(data(e))) {
                continue;
            }
            BlockPosition p = e.pos().get();
            if (p.x() != start.getX() || p.z() != start.getZ() || p.y() < start.getY() || p.y() > start.getY() + 4) {
                continue;
            }
            perCell.merge(p, 1, Integer::sum);
        }
        if (perCell.isEmpty()) {
            fail("the tower placed " + placed + " cobblestone and no block.place was reported in its column");
        }
        for (Map.Entry<BlockPosition, Integer> c : perCell.entrySet()) {
            if (c.getValue() != 1) {
                fail("block.place at " + c.getKey() + REPORTED + c.getValue() + " times, expected once: " + perCell);
            }
        }
        if (perCell.size() != placed) {
            fail("the tower placed " + placed + " cobblestone and " + perCell.size() + " cells reported block.place: "
                    + perCell);
        }
    }

    /** A pig killed by a command reports one {@code entity.death} naming the pig, where it died. */
    @Test
    void serverDeathIsReportedOnce(Game game, @Plot.Centered Plot plot) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        long cursor = cursor(game);
        BlockPos where = game.onServer(s -> {
            ServerLevel level = s.getLevel(plot.dimension());
            Pig pig = EntityType.PIG.create(level);
            if (pig == null) {
                fail("rig broken: no pig");
            }
            BlockPos at = plot.at(0, 1, 0);
            pig.setNoAi(true);
            pig.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            level.addFreshEntity(pig);
            command(s, "kill " + pig.getStringUUID());
            if (pig.isAlive()) {
                fail("rig broken: /kill left the pig alive");
            }
            return pig.blockPosition();
        });
        long deaths = since(game, cursor, "entity.death").stream()
                .filter(e -> at(e, where)
                        && data(e) instanceof Map<?, ?> m
                        && m.get("entity") instanceof Map<?, ?> dead
                        && "minecraft:pig".equals(dead.get("type")))
                .count();
        if (deaths != 1) {
            fail("entity.death for the pig at " + where.toShortString() + REPORTED + deaths + " times, expected once");
        }
    }

    // ---------------------------------------------------------------- helpers

    private static long cursor(Game game) {
        return game.api(EventBlockingApi::of)
                .cursor(new EventContracts.CursorParams())
                .cursor();
    }

    /** Every event of {@code type} after {@code cursor}, oldest first, across as many pages as there are. */
    static List<EventContracts.Event> since(Game game, long cursor, String type) {
        EventBlockingApi events = game.api(EventBlockingApi::of);
        List<EventContracts.Event> out = new ArrayList<>();
        for (long c = cursor; ; ) {
            EventContracts.Page page = events.eventsSince(EventContracts.SinceParams.after(c, type));
            out.addAll(page.events());
            if (page.events().isEmpty() || page.cursor() == c) {
                return out;
            }
            c = page.cursor();
        }
    }

    static Object data(EventContracts.Event e) {
        return SceneJson.plain(e.data().map(JsonValue::json).orElse(null));
    }

    private static boolean at(EventContracts.Event e, BlockPos cell) {
        Predicate<BlockPosition> same = p -> p.x() == cell.getX() && p.y() == cell.getY() && p.z() == cell.getZ();
        return e.pos().filter(same).isPresent();
    }

    private static void command(MinecraftServer server, String command) {
        server.getCommands()
                .performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }
}

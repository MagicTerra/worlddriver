package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.event.EventBlockingApi;
import net.magicterra.worlddriver.api.methods.event.EventContracts;
import net.magicterra.worlddriver.api.schema.JsonValue;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneJson;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * {@code player.death} lists the item entities that death dropped. Only a client hosting its own server has them: the
 * driver records them where the server spawns them. The player keeps its entity id through a respawn, so the second
 * death's drops must not be read as the first's.
 */
@Scene("wd.clientScenesIntegrated")
@Requires({Requires.Capability.CLIENT, Requires.Capability.INTEGRATED_SERVER})
@ResourceLock(ClientWalk.PLAYER)
class ClientDeathDropsTest {

    /** How far around a death its drops are looked for; the two deaths are further apart than twice this. */
    private static final int DROP_REACH = 4;

    @Test
    void clientDeathListsEachDeathsOwnDrops(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 32, y = 16, z = 16) Plot plot) {
        plot.fill(-12, 0, -4, 12, 0, 4, Blocks.STONE);
        BlockPos firstAt = plot.at(-8, 1, 0);
        BlockPos secondAt = plot.at(8, 1, 0);
        ClientRig rig = ClientRig.adopt(game, client, player, firstAt, 0f);
        rig.sync(20);
        EventBlockingApi events = client.api(EventBlockingApi::of);
        long cursor = events.cursor(new EventContracts.CursorParams()).cursor();

        rig.hold(new ItemStack(Items.DIRT, 3), new ItemStack(Items.STONE_PICKAXE));
        Set<Integer> first = die(game, rig, player, events, cursor, firstAt, 1);

        player.runOnServer(p -> p.connection.handleClientCommand(
                new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN)));
        game.await()
                .within(100)
                .as("the player respawns")
                .until(() -> player.<Boolean>onServer(p -> !p.isDeadOrDying()));
        player.moveTo(secondAt);
        rig.sync(20);
        rig.awaitWorldReady();
        rig.hold(new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.IRON_CHESTPLATE), new ItemStack(Items.BREAD));
        Set<Integer> second = die(game, rig, player, events, cursor, secondAt, 2);

        List<Set<Integer>> reported = deathDrops(events, cursor);
        game.check(
                first.size() == 2 && second.size() == 3, "each death dropped what was held: " + first + ", " + second);
        game.check(
                reported.get(0).equals(first),
                "the first death's drops: " + reported.get(0) + ", on the ground " + first);
        game.check(
                reported.get(1).equals(second),
                "the second death's drops: " + reported.get(1) + ", on the ground " + second + "; the first's "
                        + first);
    }

    /** Kill the player at {@code at}, wait for the {@code count}th player.death, and return the item entities there. */
    private static Set<Integer> die(
            Game game, ClientRig rig, Player player, EventBlockingApi events, long cursor, BlockPos at, int count) {
        rig.sync(5);
        player.runOnServer(p -> p.kill());
        game.await()
                .within(100)
                .as("player.death number " + count + " is reported")
                .until(() -> deathDrops(events, cursor).size() == count);
        return player.onServer(p -> {
            Set<Integer> ids = new HashSet<>();
            for (ItemEntity item :
                    p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(DROP_REACH))) {
                ids.add(item.getId());
            }
            return ids;
        });
    }

    /** The drops of each player.death since {@code cursor}, in order. */
    private static List<Set<Integer>> deathDrops(EventBlockingApi events, long cursor) {
        List<Set<Integer>> out = new ArrayList<>();
        for (EventContracts.Event e : events.eventsSince(EventContracts.SinceParams.after(cursor, "player.death"))
                .events()) {
            Set<Integer> ids = new HashSet<>();
            if (SceneJson.plain(e.data().map(JsonValue::json).orElse(null)) instanceof Map<?, ?> m
                    && m.get("drops") instanceof List<?> drops) {
                for (Object id : drops) {
                    ids.add(((Number) id).intValue());
                }
            }
            out.add(ids);
        }
        return out;
    }
}

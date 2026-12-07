package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.List;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.event.EventBlockingApi;
import net.magicterra.worlddriver.api.methods.event.EventContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * The body's state events, on the client's real player: the events that say what happened to the body. The client's
 * player rather than a server bot, because the events are the client's.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class BodySkillTest {

    /**
     * Hunger, burning, breath and a head in a block, each changed on the server: the client sends one event for each
     * change, saying the state it changed to.
     */
    @Test
    void clientStateEventsFollowTheBody(Game game, Client client, Player player, @Plot.Centered Plot plot) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        BlockPos feet = plot.at(0, 1, 0);
        ClientRig rig = ClientRig.adopt(game, client, player, feet, 0f);
        rig.sync(20);
        EventBlockingApi events = client.api(EventBlockingApi::of);
        long cursor = events.cursor(new EventContracts.CursorParams()).cursor();

        player.runOnServer(p -> p.getFoodData().setFoodLevel(11));
        rig.sync(10);
        game.check(
                since(events, cursor, "player.vitals").stream()
                        .anyMatch(e -> e.data().toString().contains("11")),
                "no player.vitals event with food 11: " + since(events, cursor, "player.vitals"));

        player.runOnServer(p -> p.igniteForSeconds(2));
        rig.sync(10);
        player.runOnServer(p -> p.clearFire());
        rig.sync(10);
        List<EventContracts.Event> fire = since(events, cursor, "player.fire");
        game.check(fire.size() == 2, "catching fire and putting it out are two player.fire events: " + fire);

        player.runOnServer(p -> p.setAirSupply(p.getMaxAirSupply() / 2));
        rig.sync(5);
        game.check(!since(events, cursor, "player.breath").isEmpty(), "half the air gone sent no player.breath event");

        // Feet and head both in stone: a free cell beside the player is one the client pushes it into, and a free
        // cell at its feet is one it crawls into, either within a tick.
        plot.fill(-1, 1, -1, 1, 2, 1, Blocks.STONE);
        rig.sync(10);
        plot.fill(-1, 1, -1, 1, 2, 1, Blocks.AIR);
        rig.sync(10);
        List<EventContracts.Event> inWall = since(events, cursor, "player.inWall");
        game.check(inWall.size() == 2, "a head into stone and out again are two player.inWall events: " + inWall);
    }

    private static List<EventContracts.Event> since(EventBlockingApi events, long cursor, String type) {
        return events.eventsSince(EventContracts.SinceParams.after(cursor, type))
                .events();
    }
}

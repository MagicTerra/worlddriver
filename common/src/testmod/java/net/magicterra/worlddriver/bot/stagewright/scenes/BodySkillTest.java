package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.List;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.CombatContracts;
import net.magicterra.worlddriver.api.methods.event.EventBlockingApi;
import net.magicterra.worlddriver.api.methods.event.EventContracts;
import net.magicterra.worlddriver.api.methods.interact.InteractBlockingApi;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.NoParams;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.api.methods.shared.Responses.ImmediateResponse;
import net.magicterra.worlddriver.api.methods.shared.Responses.RefusalReason;
import net.magicterra.worlddriver.api.methods.shared.Responses.Refused;
import net.magicterra.worlddriver.api.methods.shared.Responses.Respawned;
import net.magicterra.worlddriver.api.methods.wait.WaitBlockingApi;
import net.magicterra.worlddriver.api.methods.wait.WaitContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * The body's skills and state events a caller drives itself, on the client's real player: the events that say what
 * happened to the body, eating to the end, a totem put in the offhand, a respawn, and a fight that only hits back. The
 * client's player rather than a server bot, because the events and the respawn are the client's, and the hit-back fight
 * belongs to the client's combat chain.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class BodySkillTest {

    private static final String SELF = "self";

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

    /**
     * Bread in hand and a hunger bar at half: a hold until the item is used up eats one bread to the end and lets go.
     * Then, with hunger full, a hold of ten ticks eats nothing and lets go when the ticks run out.
     */
    @Test
    void clientHeldUseEndsAtItsCondition(
            Game game, Client client, Player player, @Plot.Centered Plot plot, TestReporter reporter) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), 0f);
        rig.hold(new ItemStack(Items.BREAD, 3));
        player.runOnServer(p -> p.getFoodData().setFoodLevel(10));
        rig.sync(20);
        InteractBlockingApi interact = client.api(InteractBlockingApi::of);

        Calls.started(
                "hold until consumed",
                interact.useItem(held(new InteractContracts.Hold(Optional.of(100), true, false))));
        ClientRig.End eaten = rig.awaitIdle(120, null);
        int bread = player.onServer(p -> p.getInventory().countItem(Items.BREAD));
        int food = player.onServer(p -> p.getFoodData().getFoodLevel());
        reporter.publishEntry("eat.ticks/bread/food", eaten.ticks() + "/" + bread + "/" + food);
        game.check(eaten.ended() && eaten.ticks() < 100, "the hold did not let go once the bread was eaten");
        game.check(bread == 2, "one bread eaten, so two left: " + bread);
        game.check(food > 10, "hunger did not rise: " + food);

        player.runOnServer(p -> p.getFoodData().setFoodLevel(20));
        rig.sync(5);
        Calls.started(
                "hold ten ticks", interact.useItem(held(new InteractContracts.Hold(Optional.of(10), true, false))));
        ClientRig.End timed = rig.awaitIdle(40, null);
        game.check(timed.ended(), "a ten-tick hold was still running after 40 ticks");
        game.check(
                player.<Integer>onServer(p -> p.getInventory().countItem(Items.BREAD)) == 2, "a full player ate bread");
    }

    /**
     * A shield in the offhand and a totem in the backpack: equip naming the totem for the offhand swaps it in, and the
     * shield takes the totem's old slot.
     */
    @Test
    void clientEquipPutsATotemInTheOffhand(Game game, Client client, Player player, @Plot.Centered Plot plot) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), 0f);
        player.runOnServer(p -> {
            p.getInventory().offhand.set(0, new ItemStack(Items.SHIELD));
            p.getInventory().items.set(20, new ItemStack(Items.TOTEM_OF_UNDYING));
            p.containerMenu.broadcastChanges();
        });
        rig.sync(20);

        ImmediateResponse r = client.api(InteractBlockingApi::of)
                .equip(new InteractContracts.EquipParams(
                        InteractContracts.Profile.ARMOR,
                        false,
                        Optional.of(java.util.Map.of("offhand", "minecraft:totem_of_undying"))));
        rig.sync(10);
        game.check(!(r instanceof Refused<?>), "equip was refused: " + r);
        game.check(
                player.<Boolean>onServer(p -> p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)),
                "no totem in the offhand: " + r);
        game.check(
                player.<Boolean>onServer(p -> p.getInventory().countItem(Items.SHIELD) == 1),
                "the shield the totem displaced is gone");
    }

    /** Respawn is refused while the player lives, and takes a dead player off the death screen. */
    @Test
    void clientRespawnLeavesTheDeathScreen(Game game, Client client, Player player, @Plot.Centered Plot plot) {
        plot.fill(-2, 0, -2, 2, 0, 2, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), 0f);
        rig.sync(20);
        InteractBlockingApi interact = client.api(InteractBlockingApi::of);

        ImmediateResponse alive = interact.respawn(new NoParams());
        game.check(
                alive instanceof Refused<?> refused && refused.reason() == RefusalReason.INVALID_WORLD_TARGET,
                "a living player's respawn was not refused: " + alive);

        player.runOnServer(p -> p.kill());
        game.await().within(60).as("the player dies").until(() -> player.<Boolean>onServer(p -> p.isDeadOrDying()));
        rig.sync(20);
        ImmediateResponse dead = interact.respawn(new NoParams());
        game.check(dead instanceof Respawned, "a dead player's respawn was refused: " + dead);
        game.await()
                .within(100)
                .as("the player respawns")
                .until(() -> player.<Boolean>onServer(p -> !p.isDeadOrDying()));
    }

    /**
     * A still zombie five blocks off and facing the player has neither hit it nor come within 4.5 blocks: a hitBack
     * order ends with no swing. One three blocks off can see the player close by, and the next hitBack hits it.
     */
    @Test
    void clientHitBackAnswersOnlyTheMobUponIt(
            Game game, Client client, Player player, @Plot.Centered Plot plot, TestReporter reporter) {
        plot.fill(-6, 0, -2, 6, 0, 2, Blocks.STONE);
        BlockPos feet = plot.at(0, 1, 0);
        ClientRig rig = ClientRig.adopt(game, client, player, feet, 0f);
        rig.hold(new ItemStack(Items.IRON_SWORD));
        Zombie far = facing(game, plot.at(0, 1, -5), 0f);
        rig.sync(20);

        String alone = Calls.started(
                        "hitBack with only the far zombie", rig.tasks().combat(hitBack()))
                .actionId();
        rig.sync(40);
        float farHealth = game.onServer(s -> far.getHealth());
        game.check(farHealth == far.getMaxHealth(), "the zombie five blocks off was hit: " + farHealth);
        WaitContracts.Reply ended = client.api(WaitBlockingApi::of).result(new WaitContracts.ActionQuery(alone));
        game.check(
                ended instanceof WaitContracts.ActionReply a && a.action() instanceof Responses.Succeeded<?>,
                "hitBack with nothing upon the player did not end at once: " + ended);

        game.runOnServer(s -> far.discard());
        Zombie near = facing(game, plot.at(0, 1, 3), 180f);
        rig.sync(20);
        Calls.started("hitBack with the near zombie", rig.tasks().combat(hitBack()));
        rig.sync(120);
        float nearHealth = game.onServer(s -> near.isAlive() ? near.getHealth() : 0f);
        reporter.publishEntry("far/near health", farHealth + "/" + nearHealth);
        game.check(nearHealth < near.getMaxHealth(), "the zombie three blocks off was not hit");
        rig.cancel();
    }

    private static CombatContracts.Params hitBack() {
        return new CombatContracts.Params(SELF, CombatContracts.Mode.HIT_BACK, Optional.empty(), false, 0);
    }

    /** A use in the air with {@code hold}. */
    private static InteractContracts.UseParams held(InteractContracts.Hold hold) {
        return new InteractContracts.UseParams(
                SELF,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                InteractContracts.Hand.MAIN,
                false,
                false,
                Optional.of(hold),
                0);
    }

    private static List<EventContracts.Event> since(EventBlockingApi events, long cursor, String type) {
        return events.eventsSince(EventContracts.SinceParams.after(cursor, type))
                .events();
    }

    /** A zombie that neither moves nor attacks, at {@code feet} facing {@code yaw}, removed after the test. */
    private static Zombie facing(Game game, BlockPos feet, float yaw) {
        Zombie mob = game.onServer(s -> {
            ServerLevel level = s.overworld();
            Zombie z = EntityType.ZOMBIE.create(level);
            z.setNoAi(true);
            z.setPersistenceRequired();
            z.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, yaw, 0f);
            z.setYHeadRot(yaw);
            level.addFreshEntity(z);
            return z;
        });
        game.afterTest(s -> mob.discard());
        return mob;
    }
}

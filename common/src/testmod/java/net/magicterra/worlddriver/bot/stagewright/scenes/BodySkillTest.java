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
import net.magicterra.worlddriver.api.methods.bot.GotoContracts;
import net.magicterra.worlddriver.api.methods.control.ControlContracts;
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
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * The body's skills and state events a caller drives itself, on the client's real player: the events that say what
 * happened to the body, eating to the end beside a walk, a walk that waits under a temporary one, a totem put in the
 * offhand, a respawn, and a fight that only hits back. The client's player rather than a server bot, because the events
 * and the respawn are the client's, and the hit-back fight belongs to the client's combat chain.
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
     * A walk along a stone strip with bread in the bag and a sword in hand: a hold that takes the bread eats one to the
     * end and lets go while the walk goes on, and the walk still arrives. Then, with hunger full, a hold of ten ticks
     * eats nothing and lets go when the ticks run out.
     */
    @Test
    void clientHeldUseEatsBesideAWalk(
            Game game, Client client, Player player, @Plot.Centered Plot plot, TestReporter reporter) {
        plot.fill(-7, 0, -2, 7, 0, 2, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(-6, 1, 0), -90f);
        holdLastNode(rig);
        rig.hold(new ItemStack(Items.IRON_SWORD));
        player.runOnServer(p -> {
            p.getInventory().items.set(20, new ItemStack(Items.BREAD, 3));
            p.getFoodData().setFoodLevel(10);
            p.containerMenu.broadcastChanges();
        });
        rig.sync(20);
        InteractBlockingApi interact = client.api(InteractBlockingApi::of);

        String walk = rig.startGoTo(Targets.block(plot.at(6, 1, 0))).actionId();
        rig.sync(5);
        String eat = Calls.started(
                        "eat beside the walk",
                        interact.useItem(held(
                                Optional.of("minecraft:bread"),
                                new InteractContracts.Hold(Optional.of(100), true, false))))
                .actionId();
        rig.sync(3);
        ControlContracts.BotStatus during = rig.status();
        game.check(
                during.hand().map(h -> h.actionId().equals(eat)).orElse(false),
                "the status does not show the hold on the hand: " + during.hand());
        game.check(during.busy(), "the walk stopped when the hold began");

        Responses.ActionSnapshot<Object> eaten = awaitEnd(client, rig, eat, 120, null);
        int bread = player.onServer(p -> p.getInventory().countItem(Items.BREAD));
        int food = player.onServer(p -> p.getFoodData().getFoodLevel());
        reporter.publishEntry("eat/bread/food", eaten + "/" + bread + "/" + food);
        game.check(
                eaten instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof InteractContracts.HeldUse use
                        && use.ended() == InteractContracts.HoldEnd.CONSUMED,
                "the hold did not end with the bread eaten: " + eaten);
        game.check(bread == 2, "one bread eaten, so two left: " + bread);
        game.check(food > 10, "hunger did not rise: " + food);
        Responses.ActionSnapshot<Object> walked = awaitEnd(client, rig, walk, 400, null);
        game.check(walked instanceof Responses.Succeeded<?>, "the walk did not arrive beside the hold: " + walked);
        game.check(rig.status().hand().isEmpty(), "the hand still shows an order after it ended");

        player.runOnServer(p -> p.getFoodData().setFoodLevel(20));
        rig.sync(5);
        String timed = Calls.started(
                        "hold ten ticks",
                        interact.useItem(
                                held(Optional.empty(), new InteractContracts.Hold(Optional.of(10), true, false))))
                .actionId();
        Responses.ActionSnapshot<Object> held = awaitEnd(client, rig, timed, 40, null);
        game.check(
                held instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof InteractContracts.HeldUse use
                        && use.ended() == InteractContracts.HoldEnd.TICKS,
                "a ten-tick hold did not end by its ticks: " + held);
        game.check(
                player.<Integer>onServer(p -> p.getInventory().countItem(Items.BREAD)) == 2, "a full player ate bread");
    }

    /**
     * The action {@code id} once it has ended, waiting up to {@code ticks} ticks and calling {@code each} (may be null)
     * after each one; the running snapshot if it has not.
     */
    private static Responses.ActionSnapshot<Object> awaitEnd(
            Client client, ClientRig rig, String id, int ticks, Runnable each) {
        Responses.ActionSnapshot<Object> last = null;
        for (int i = 0; i <= ticks; i++) {
            if (client.api(WaitBlockingApi::of).result(new WaitContracts.ActionQuery(id))
                    instanceof WaitContracts.ActionReply reply) {
                last = reply.action();
                if (!(last instanceof Responses.Running<?>) || i == ticks) {
                    return last;
                }
            }
            rig.sync(1);
            if (each != null) {
                each.run();
            }
        }
        return last;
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
     * A still zombie five blocks off and facing the player has neither hit it nor come within 4.5 blocks, and a calm
     * enderman two blocks off is not after it: a hitBack order ends with no swing. A zombie three blocks off can see
     * the player close by, and the next hitBack hits it.
     */
    @Test
    void clientHitBackAnswersOnlyTheMobUponIt(
            Game game, Client client, Player player, @Plot.Centered Plot plot, TestReporter reporter) {
        plot.fill(-6, 0, -2, 6, 0, 2, Blocks.STONE);
        BlockPos feet = plot.at(0, 1, 0);
        ClientRig rig = ClientRig.adopt(game, client, player, feet, 0f);
        rig.hold(new ItemStack(Items.IRON_SWORD));
        Zombie far = facing(game, plot.at(0, 1, -5), 0f);
        EnderMan calm = facing(game, EntityType.ENDERMAN, plot.at(2, 1, 0), 90f);
        rig.sync(20);

        String alone = Calls.started(
                        "hitBack with only the far zombie", rig.tasks().combat(hitBack()))
                .actionId();
        rig.sync(40);
        float farHealth = game.onServer(s -> far.getHealth());
        game.check(farHealth == far.getMaxHealth(), "the zombie five blocks off was hit: " + farHealth);
        float calmHealth = game.onServer(s -> calm.getHealth());
        game.check(calmHealth == calm.getMaxHealth(), "the calm enderman was hit: " + calmHealth);
        WaitContracts.Reply ended = client.api(WaitBlockingApi::of).result(new WaitContracts.ActionQuery(alone));
        game.check(
                ended instanceof WaitContracts.ActionReply a && a.action() instanceof Responses.Succeeded<?>,
                "hitBack with nothing upon the player did not end at once: " + ended);

        game.runOnServer(s -> {
            far.discard();
            calm.discard();
        });
        Zombie near = facing(game, plot.at(0, 1, 3), 180f);
        rig.sync(20);
        String fight = Calls.started("hitBack with the near zombie", rig.tasks().combat(hitBack()))
                .actionId();
        int killedAt = -1;
        for (int t = 0; t < 200 && killedAt < 0; t++) {
            rig.sync(1);
            if (game.<Boolean>onServer(s -> !near.isAlive())) {
                killedAt = t;
            }
        }
        float nearHealth = game.onServer(s -> near.isAlive() ? near.getHealth() : 0f);
        // The order sweeps the kill's drops before it ends, for at most 100 ticks.
        int[] after = {0};
        Responses.ActionSnapshot<Object> won = awaitEnd(client, rig, fight, 140, () -> after[0]++);
        reporter.publishEntry(
                "far/near health, killedAt/endedAfter",
                farHealth + "/" + nearHealth + ", " + killedAt + "/" + after[0]);
        game.check(killedAt >= 0, "the zombie three blocks off was not killed: " + nearHealth);
        game.check(won instanceof Responses.Succeeded<?>, "hitBack did not end after its kill: " + won);
        rig.cancel();
    }

    /**
     * A walk the length of a stone corridor that a dirt plug closes, and bread eaten as the body reaches the plug: the
     * walk stands before the dig until the bite is done, so the bread is eaten to the end with the wall still up, and
     * then digs through and arrives.
     */
    @Test
    void clientWalkWaitsForTheHandBeforeADig(
            Game game, Client client, Player player, @Plot.Centered Plot plot, TestReporter reporter) {
        // A closed corridor, so the only way past the plug is to dig it.
        plot.fill(-7, 0, -1, 7, 3, 1, Blocks.STONE);
        plot.fill(-7, 1, 0, 7, 2, 0, Blocks.AIR);
        plot.fill(0, 1, 0, 0, 2, 0, Blocks.DIRT);
        BlockPos wall = plot.at(0, 1, 0);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(-6, 1, 0), -90f);
        holdLastNode(rig);
        rig.settings().set(java.util.Map.of("allowBreak", true, "allowPlace", false));
        player.runOnServer(p -> {
            p.getInventory().items.set(20, new ItemStack(Items.BREAD, 3));
            p.getFoodData().setFoodLevel(10);
            p.containerMenu.broadcastChanges();
        });
        rig.sync(20);
        String walk = rig.startGoTo(Targets.block(plot.at(6, 1, 0))).actionId();
        BlockPos[] reached = {null};
        game.await().within(200).as("the body reaches the wall").until(() -> {
            BlockPos at = player.onServer(p -> p.blockPosition());
            reached[0] = at;
            return at.getX() >= wall.getX() - 1;
        });
        String eat = Calls.started(
                        "eat at the wall",
                        client.api(InteractBlockingApi::of)
                                .useItem(held(
                                        Optional.of("minecraft:bread"),
                                        new InteractContracts.Hold(Optional.of(100), true, false))))
                .actionId();
        Responses.ActionSnapshot<Object> eaten = awaitEnd(client, rig, eat, 120, null);
        boolean wallUp = game.onServer(s -> !s.overworld().getBlockState(wall).isAir());
        Responses.ActionSnapshot<Object> walked = awaitEnd(client, rig, walk, 400, null);
        boolean wallGone = game.onServer(s -> s.overworld().getBlockState(wall).isAir());
        reporter.publishEntry(
                "reached/eat/wallUpAfterEating/walk/wallGone",
                reached[0] + "/" + eaten + "/" + wallUp + "/" + walked + "/" + wallGone);
        game.check(
                eaten instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof InteractContracts.HeldUse use
                        && use.ended() == InteractContracts.HoldEnd.CONSUMED,
                "the bite at the wall was not eaten to the end: " + eaten);
        game.check(wallUp, "the walk dug the wall while the bread was being eaten");
        game.check(walked instanceof Responses.Succeeded<?>, "the walk did not dig through and arrive: " + walked);
        game.check(wallGone, "the walk arrived without digging the wall");
    }

    /**
     * A walk the length of a stone strip, and a temporary walk to the strip's side started on the way: the long walk
     * waits while the short one runs, then carries on from where the body stands and arrives.
     */
    @Test
    void clientTemporaryWalkResumesTheWalkItPaused(
            Game game, Client client, Player player, @Plot.Centered Plot plot, TestReporter reporter) {
        plot.fill(-7, 0, -4, 7, 0, 4, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(-6, 1, 0), -90f);
        holdLastNode(rig);
        rig.sync(20);
        BlockPos side = plot.at(-2, 1, 3);
        BlockPos end = plot.at(6, 1, 0);
        String walk = rig.startGoTo(Targets.block(end)).actionId();
        rig.sync(10);
        String aside = Calls.started(
                        "temporary walk aside",
                        rig.tasks()
                                .goTo(new GotoContracts.Params(
                                        SELF,
                                        Optional.of(Targets.block(side)),
                                        false,
                                        Optional.empty(),
                                        Optional.empty(),
                                        false,
                                        Optional.empty(),
                                        true,
                                        0)))
                .actionId();
        Responses.ActionSnapshot<Object> asideEnd = awaitEnd(client, rig, aside, 200, null);
        BlockPos at = player.onServer(p -> p.blockPosition());
        Responses.ActionSnapshot<Object> walkMidway = awaitEnd(client, rig, walk, 0, null);
        game.check(asideEnd instanceof Responses.Succeeded<?>, "the temporary walk did not arrive: " + asideEnd);
        game.check(at.closerThan(side, 2), "the temporary walk ended away from its goal: " + at);
        game.check(
                walkMidway instanceof Responses.Running<?>,
                "the paused walk ended under the temporary one: " + walkMidway);
        Responses.ActionSnapshot<Object> walkEnd = awaitEnd(client, rig, walk, 300, null);
        BlockPos last = player.onServer(p -> p.blockPosition());
        reporter.publishEntry("aside at / walk end at", at + " / " + last);
        game.check(walkEnd instanceof Responses.Succeeded<?>, "the paused walk did not resume and arrive: " + walkEnd);
        game.check(last.closerThan(end, 2), "the resumed walk ended away from its goal: " + last);
    }

    /**
     * The baseline spends a walk's goal node from 0.67 blocks away, which fails the walk a cell short of its goal; a
     * player's default holds it until the body stands in the cell, and these scenes judge the walk's action.
     */
    private static void holdLastNode(ClientRig rig) {
        rig.settings().set(java.util.Map.of("navigatorHoldLastNodeUntilStanding", true));
    }

    private static CombatContracts.Params hitBack() {
        return new CombatContracts.Params(SELF, CombatContracts.Mode.HIT_BACK, Optional.empty(), false, 0);
    }

    /** A use in the air with {@code hold}, taking {@code item} into the hand first when named. */
    private static InteractContracts.UseParams held(Optional<String> item, InteractContracts.Hold hold) {
        return new InteractContracts.UseParams(
                SELF,
                item,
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
        return facing(game, EntityType.ZOMBIE, feet, yaw);
    }

    /** A still {@code type} with its feet in {@code feet}, facing {@code yaw}, discarded after the test. */
    private static <T extends Mob> T facing(Game game, EntityType<T> type, BlockPos feet, float yaw) {
        T mob = game.onServer(s -> {
            ServerLevel level = s.overworld();
            T z = type.create(level);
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

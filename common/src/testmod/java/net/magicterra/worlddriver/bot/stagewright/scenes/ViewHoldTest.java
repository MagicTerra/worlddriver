package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.Locale;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.CombatContracts;
import net.magicterra.worlddriver.api.methods.control.ControlContracts;
import net.magicterra.worlddriver.api.methods.interact.InteractBlockingApi;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.api.methods.wait.WaitBlockingApi;
import net.magicterra.worlddriver.api.methods.wait.WaitContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A held look beside the body's task, on the client's real player: a walk away from a zombie keeps the view on it and
 * still arrives, up a one-block step on the way; the hold lets go when the zombie is gone or its ticks run out; a fight
 * replaces it. The client's player, because that is the body a caller watching the screen plays.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ViewHoldTest {

    private static final String SELF = "self";

    /** How far off the zombie the view may point on a tick the walk did not take it back, in degrees. */
    private static final double ON_TARGET_DEG = 15.0;

    /**
     * A walk west along a stone strip, from three blocks off a zombie standing to the east, up one block halfway: with
     * the look held on the zombie the walk arrives, and on nearly every tick the walk did not take the view back, the
     * view points at the zombie.
     */
    @Test
    void clientWalkAwayKeepsTheViewOnTheZombie(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 32, y = 8, z = 8) Plot plot,
            TestReporter reporter) {
        plot.fill(-12, 0, -2, 12, 0, 2, Blocks.STONE);
        plot.fill(-12, 1, -2, -6, 1, 2, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(5, 1, 0), -90f);
        // Otherwise the walk ends as it comes within reach of the last node, a block short of the goal cell.
        rig.settings().set(java.util.Map.of("navigatorHoldLastNodeUntilStanding", true));
        Zombie zombie = still(game, plot.at(8, 1, 0));
        rig.sync(20);

        String look = Calls.started(
                        "hold the look on the zombie",
                        client.api(InteractBlockingApi::of).lookAt(held(zombie.getId(), 0)))
                .actionId();
        String walk = rig.startGoTo(Targets.block(plot.at(-10, 2, 0))).actionId();
        int[] counts = new int[3]; // ticks the view was free, of those on the zombie, ticks the walk took it
        double[] worst = {0.0};
        Responses.ActionSnapshot<Object> walked = awaitEnd(client, rig, walk, 400, () -> {
            ControlContracts.BotStatus s = rig.status();
            boolean yielded = s.view().map(ControlContracts.ViewOrder::yielded).orElse(false);
            if (yielded) {
                counts[2]++;
                return;
            }
            double off = player.onServer(p -> offTarget(p.getEyePosition(), p.getYRot(), zombie.getEyePosition()));
            counts[0]++;
            if (off <= ON_TARGET_DEG) {
                counts[1]++;
            }
            worst[0] = Math.max(worst[0], off);
        });
        ControlContracts.BotStatus after = rig.status();
        reporter.publishEntry(
                "free/on target/yielded, worst",
                counts[0] + "/" + counts[1] + "/" + counts[2] + String.format(Locale.ROOT, ", %.1f°", worst[0]));
        reporter.publishEntry("walk", String.valueOf(walked));
        game.check(walked instanceof Responses.Succeeded<?>, "the walk did not arrive under the held look: " + walked);
        game.check(rig.feetY() >= plot.at(0, 2, 0).getY(), "the walk did not climb the step: " + rig.where());
        game.check(counts[1] * 10 >= counts[0] * 9, "the view left the zombie on more than a tenth of the free ticks");
        game.check(
                after.view().map(v -> v.actionId().equals(look)).orElse(false),
                "the held look did not outlast the walk: " + after.view());
        rig.cancel();
    }

    /** A held look lets go by itself: when the zombie it watches is gone, and when its ticks run out. */
    @Test
    void clientHeldLookEndsWithItsTarget(Game game, Client client, Player player, @Plot.Centered Plot plot) {
        plot.fill(-4, 0, -2, 4, 0, 2, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), 0f);
        Zombie zombie = still(game, plot.at(3, 1, 0));
        rig.sync(20);
        InteractBlockingApi interact = client.api(InteractBlockingApi::of);

        String look = Calls.started("hold the look", interact.lookAt(held(zombie.getId(), 0)))
                .actionId();
        rig.sync(5);
        game.runOnServer(s -> zombie.discard());
        Responses.ActionSnapshot<Object> gone = awaitEnd(client, rig, look, 40, null);
        game.check(
                gone instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof InteractContracts.HeldLook h
                        && h.ended() == InteractContracts.LookEnd.TARGET_GONE,
                "the hold did not end when the zombie was gone: " + gone);
        game.check(rig.status().view().isEmpty(), "the view still shows an order after it ended");

        String timed = Calls.started(
                        "hold the look ten ticks",
                        interact.lookAt(new InteractContracts.LookParams(
                                SELF,
                                Optional.empty(),
                                Optional.empty(),
                                Optional.of(90.0),
                                Optional.of(0.0),
                                Optional.of(new InteractContracts.LookHold(Optional.of(10))),
                                0)))
                .actionId();
        Responses.ActionSnapshot<Object> ran = awaitEnd(client, rig, timed, 40, null);
        game.check(
                ran instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof InteractContracts.HeldLook h
                        && h.ended() == InteractContracts.LookEnd.TICKS
                        && h.ticks() == 10,
                "a ten-tick hold did not end by its ticks: " + ran);
    }

    /** A fight needs the view for its own target, so it replaces a held look as a new look would. */
    @Test
    void clientAFightReplacesTheHeldLook(Game game, Client client, Player player, @Plot.Centered Plot plot) {
        plot.fill(-4, 0, -2, 4, 0, 2, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), 0f);
        Zombie zombie = still(game, plot.at(3, 1, 0));
        rig.sync(20);

        String look = Calls.started(
                        "hold the look", client.api(InteractBlockingApi::of).lookAt(held(zombie.getId(), 0)))
                .actionId();
        rig.sync(5);
        String fight = Calls.started(
                        "hitBack",
                        rig.tasks()
                                .combat(new CombatContracts.Params(
                                        SELF, CombatContracts.Mode.HIT_BACK, Optional.empty(), false, 0)))
                .actionId();
        Responses.ActionSnapshot<Object> replaced = awaitEnd(client, rig, look, 5, null);
        game.check(
                replaced instanceof Responses.Superseded<Object> s
                        && s.replacementActionId().equals(fight),
                "the fight did not replace the held look: " + replaced);
        rig.cancel();
    }

    /** How far, in degrees, a view from {@code eye} at {@code yaw} points off {@code target} across the ground. */
    private static double offTarget(Vec3 eye, float yaw, Vec3 target) {
        float bearing = (float) Math.toDegrees(Math.atan2(-(target.x - eye.x), target.z - eye.z));
        return Math.abs(Mth.degreesDifference(yaw, bearing));
    }

    /** A held look at entity {@code id}, for {@code ticks} or (0) until it ends otherwise. */
    private static InteractContracts.LookParams held(int id, int ticks) {
        return new InteractContracts.LookParams(
                SELF,
                Optional.empty(),
                Optional.of(id),
                Optional.empty(),
                Optional.empty(),
                Optional.of(new InteractContracts.LookHold(ticks > 0 ? Optional.of(ticks) : Optional.empty())),
                0);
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

    /** A zombie that neither moves nor attacks, with its feet in {@code feet}, discarded after the test. */
    private static Zombie still(Game game, BlockPos feet) {
        Zombie zombie = game.onServer(s -> {
            ServerLevel level = s.overworld();
            Zombie z = EntityType.ZOMBIE.create(level);
            z.setNoAi(true);
            z.setPersistenceRequired();
            z.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 90f, 0f);
            level.addFreshEntity(z);
            return z;
        });
        game.afterTest(s -> zombie.discard());
        return zombie;
    }
}

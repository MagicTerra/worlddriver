package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.MoveContracts;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts.Baseline;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A walk that starts in a fire before a doorway a block wide in a bedrock wall, a blaze standing in the doorway, as in
 * the nether where the client's bot recovery-hopped in such a fire for 27 seconds and burned to death.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientFireDoorwayTest {

    /** Five seconds: long enough to see whether the bot walks back into the fire it left. */
    private static final int TICKS = 100;

    /** Half a second in the fire: a person who walks into one is out of it by then. */
    private static final int MOST_TICKS_IN_FIRE = 10;

    @Test
    void clientGotoStandingInFireBeforeABlockedDoorwayStepsOutOfIt(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 16, y = 8, z = 12) Plot plot,
            TestReporter reporter) {
        ClientRig rig = adoptInTheFire(game, client, player, plot);
        FireWatch fire = new FireWatch(rig);
        ClientRig.End end = rig.goTo(Targets.near(plot.at(-3, 1, 0), 1), TICKS, fire::tick);
        fire.report(reporter, game, end);
    }

    @Test
    void clientRunAwayStartedInFireStepsOutOfItFirst(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 16, y = 8, z = 12) Plot plot,
            TestReporter reporter) {
        ClientRig rig = adoptInTheFire(game, client, player, plot);
        FireWatch fire = new FireWatch(rig);
        Calls.started(
                "runAway",
                rig.tasks()
                        .runAway(new MoveContracts.RunAwayParams(
                                ClientRig.SELF, Optional.empty(), Optional.empty(), 4, false, 0)));
        fire.report(reporter, game, rig.awaitIdle(TICKS, fire::tick));
    }

    /**
     * A bedrock floor and a bedrock wall across the plot at x = 0, three high, with a doorway a block wide at z = 0, a
     * blaze with no AI standing in it facing east, and fire on netherrack in the two cells east of the doorway's mouth;
     * the client's player is adopted into the fire before the doorway, facing it.
     */
    private static ClientRig adoptInTheFire(Game game, Client client, Player player, Plot plot) {
        plot.fill(-6, 0, -4, 6, 0, 4, Blocks.BEDROCK);
        plot.fill(0, 1, -4, 0, 3, 4, Blocks.BEDROCK);
        plot.fill(0, 1, 0, 0, 2, 0, Blocks.AIR);
        plot.place(1, 0, 0, Blocks.NETHERRACK).place(1, 0, -1, Blocks.NETHERRACK);
        plot.place(1, 1, 0, Blocks.FIRE).place(1, 1, -1, Blocks.FIRE);
        Difficulty was = game.onServer(s -> s.getWorldData().getDifficulty());
        game.afterTest(s -> s.setDifficulty(was, true));
        game.runOnServer(s -> s.setDifficulty(Difficulty.NORMAL, true));
        Blaze blaze = game.onServer(s -> {
            ServerLevel level = s.overworld();
            Blaze b = EntityType.BLAZE.create(level);
            b.setNoAi(true);
            b.setPersistenceRequired();
            BlockPos at = plot.at(0, 1, 0);
            b.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, -90f, 0f);
            level.addFreshEntity(b);
            return b;
        });
        game.afterTest(s -> blaze.discard());
        return ClientRig.adopt(game, client, player, Level.OVERWORLD, plot.at(1, 1, 0), 90f, Baseline.COMPILED);
    }

    /** Counts the ticks the server's copy of the player stands in fire, and its lowest health. */
    private static final class FireWatch {
        private final ClientRig rig;

        private int inFire;

        private int lastInFire = -1;

        private float lowest;

        FireWatch(ClientRig rig) {
            this.rig = rig;
            this.lowest = rig.onServer(p -> p.getHealth());
        }

        void tick(int t) {
            if (rig.onServer(p -> p.level().getBlockState(p.blockPosition()).is(BlockTags.FIRE))) {
                inFire++;
                lastInFire = t;
            }
            lowest = Math.min(lowest, rig.onServer(p -> p.getHealth()));
        }

        void report(TestReporter reporter, Game game, ClientRig.End end) {
            reporter.publishEntry("fire.ticksInFire", String.valueOf(inFire));
            reporter.publishEntry("fire.lastInFire", String.valueOf(lastInFire));
            reporter.publishEntry("fire.lowestHealth", String.valueOf(lowest));
            reporter.publishEntry(
                    "fire.end",
                    end.ended() + " after " + end.ticks() + " ("
                            + end.status().lastProcessEnd().map(String::valueOf).orElse("-") + ") " + rig.where());
            game.check(
                    inFire <= MOST_TICKS_IN_FIRE,
                    "the bot stood in the fire " + inFire + " ticks, the last at " + lastInFire + ", down to " + lowest
                            + " health, ending " + rig.where());
        }
    }
}

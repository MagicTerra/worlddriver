package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.CombatContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;

/**
 * A fight with a bow or a crossbow in hand: the shot is led onto a moving target, a crossbow is loaded and fired, the
 * way back from a near target keeps its footing, and a bow with no arrow gives the fight to the sword. The bot is
 * ticked by the test alone, after the test has moved the target, so it aims at where the target is this tick.
 */
@Scene("wd.scenes")
class RangedFightTest {

    /** A zombie that a few arrows cannot kill, so a fight lasts as long as the test reads it. */
    private static final double TOUGH = 1000.0;

    private static final String SLASH = "/";

    @Test
    void aCrossbowIsLoadedAndFired(
            Game game, @Plot.Centered @Plot.Size(x = 32, y = 8, z = 16) Plot plot, TestReporter reporter) {
        Settings.pin(game);
        floor(plot, 16, 8);
        SceneBot bot = archer(game, plot, Items.CROSSBOW, 8);
        Zombie zombie = zombie(game, plot, plot.at(8, 1, 0), false);
        kill(game, bot);
        int[] t = {0};
        game.await().within(500).as("the zombie dies to bolts").until(() -> {
            bot.tick();
            t[0]++;
            return !zombie.isAlive();
        });
        reporter.publishEntry("ticks/arrows left", t[0] + "/" + bot.count(Items.ARROW));
    }

    @Test
    void aBowLeadsATargetWalkingAcross(
            Game game, @Plot.Centered @Plot.Size(x = 40, y = 8, z = 24) Plot plot, TestReporter reporter) {
        Settings.pinUntimed(game).set("kiteDistance", 16.0);
        floor(plot, 20, 12);
        SceneBot bot = archer(game, plot, Items.BOW, 64);
        Zombie zombie = zombie(game, plot, plot.at(16, 1, 0), true);
        kill(game, bot);
        double[] step = {0.2};
        Set<Integer> shots = new HashSet<>();
        int[] hits = {0};
        float[] health = {(float) TOUGH};
        // Per arrow, its closest pass by the zombie's middle and which side along z it passed on, for a miss's reading.
        Map<Integer, double[]> passes = new TreeMap<>();
        Set<String> seenWalks = new TreeSet<>();
        long startedAt = bot.level().getGameTime();
        int[] callbacks = {0};
        game.await().within(420).as("the archery").until(() -> {
            // A walk across the line of fire, turning back six blocks out each way.
            if (Math.abs(zombie.getZ() + step[0] - plot.at(0, 0, 0).getZ() - 0.5) > 6.0) {
                step[0] = -step[0];
            }
            zombie.setPos(zombie.getX(), zombie.getY(), zombie.getZ() + step[0]);
            seenWalks.add(String.format(Locale.ROOT, "%.2f", zombie.getZ() - zombie.zo));
            bot.tick();
            callbacks[0]++;
            zombie.invulnerableTime = 0;
            Vec3 middle = zombie.getBoundingBox().getCenter();
            for (AbstractArrow arrow : arrows(bot, plot)) {
                shots.add(arrow.getId());
                double[] pass = passes.computeIfAbsent(arrow.getId(), id -> new double[] {Double.MAX_VALUE, 0, 0});
                double d = arrow.position().distanceTo(middle);
                if (d < pass[0]) {
                    pass[0] = d;
                    pass[1] = arrow.getZ() - middle.z;
                    pass[2] = arrow.getY() - middle.y;
                }
            }
            if (zombie.getHealth() < health[0]) {
                hits[0]++;
            }
            health[0] = zombie.getHealth();
            return shots.size() >= 10;
        });
        reporter.publishEntry("shots/hits", shots.size() + SLASH + hits[0]);
        reporter.publishEntry("walk seen by the bot", seenWalks.toString());
        reporter.publishEntry(
                "callbacks/game ticks", callbacks[0] + SLASH + (bot.level().getGameTime() - startedAt));
        StringBuilder read = new StringBuilder();
        passes.forEach(
                (id, v) -> read.append(String.format(Locale.ROOT, "d=%.2f dz=%.2f dy=%.2f; ", v[0], v[1], v[2])));
        reporter.publishEntry("closest passes", read.toString());
        assertTrue(hits[0] * 2 >= shots.size(), "fewer than half the arrows hit the walking zombie: " + hits[0]);
    }

    @Test
    void theWayBackFromANearTargetKeepsItsFooting(
            Game game, @Plot.Centered @Plot.Size(x = 24, y = 8, z = 24) Plot plot, TestReporter reporter) {
        Settings.pin(game);
        floor(plot, 12, 12);
        // Lava straight behind the bot, the way a blind step back from the zombie goes.
        plot.fill(-3, 0, -2, -1, 0, 2, Blocks.LAVA);
        SceneBot bot = archer(game, plot, Items.BOW, 64);
        zombie(game, plot, plot.at(3, 1, 0), true);
        kill(game, bot);
        boolean[] burnt = {false};
        double[] gained = {0.0};
        int[] t = {0};
        game.await().within(160).as("the way back").until(() -> {
            bot.tick();
            burnt[0] |= bot.player().isInLava();
            gained[0] = Math.max(
                    gained[0],
                    bot.player().position().distanceTo(plot.at(3, 1, 0).getBottomCenter()) - 3.0);
            return ++t[0] >= 140;
        });
        reporter.publishEntry("end/backed", bot.player().position() + SLASH + gained[0]);
        assertTrue(!burnt[0], "the bot backed into the lava");
        assertTrue(gained[0] > 1.0, "the bot did not back away from the zombie at all: " + gained[0]);
    }

    @Test
    void aBowWithNoArrowGivesTheFightToTheSword(
            Game game, @Plot.Centered @Plot.Size(x = 16, y = 8, z = 16) Plot plot, TestReporter reporter) {
        Settings.pin(game);
        floor(plot, 8, 8);
        SceneBot bot = archer(game, plot, Items.BOW, 0);
        bot.give(Items.DIAMOND_SWORD, 1);
        Zombie zombie = zombie(game, plot, plot.at(2, 1, 0), false);
        kill(game, bot);
        int[] t = {0};
        game.await().within(400).as("the zombie dies to the sword").until(() -> {
            bot.tick();
            zombie.invulnerableTime = 0;
            t[0]++;
            return !zombie.isAlive();
        });
        reporter.publishEntry("ticks", String.valueOf(t[0]));
    }

    /** A stone floor over the whole of a plot {@code 2 * halfX} by {@code 2 * halfZ}, with air up to its top. */
    private static void floor(Plot plot, int halfX, int halfZ) {
        plot.fill(-halfX, 0, -halfZ, halfX - 1, 0, halfZ - 1, Blocks.STONE);
        plot.fill(-halfX, 1, -halfZ, halfX - 1, 3, halfZ - 1, Blocks.AIR);
    }

    /** An invulnerable bot at the plot's centre facing +x with {@code weapon} in hand and {@code arrows} arrows. */
    private static SceneBot archer(Game game, Plot plot, Item weapon, int arrows) {
        BlockPos o = plot.at(0, 0, 0);
        SceneBot bot = SceneBot.spawn(game, plot.dimension(), o.getX() + 0.5, o.getY() + 1, o.getZ() + 0.5);
        bot.give(weapon, 1);
        if (arrows > 0) {
            bot.give(Items.ARROW, arrows);
        }
        bot.onServer(p -> {
            p.getInventory().selected = 0;
            p.getAbilities().invulnerable = true;
            p.onUpdateAbilities();
            return null;
        });
        return bot;
    }

    /** A zombie standing still with its feet in {@code feet}; {@code tough} gives it {@value #TOUGH} health. */
    private static Zombie zombie(Game game, Plot plot, BlockPos feet, boolean tough) {
        Zombie zombie = game.onServer(s -> {
            ServerLevel level = s.getLevel(plot.dimension());
            Zombie z = new Zombie(EntityType.ZOMBIE, level);
            z.setNoAi(true);
            z.setPersistenceRequired();
            if (tough) {
                z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(TOUGH);
                z.setHealth((float) TOUGH);
            }
            z.setPos(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
            level.addFreshEntity(z);
            return z;
        });
        game.afterTest(s -> zombie.discard());
        return zombie;
    }

    /**
     * Orders the kill, then takes the bot off the world's tick list, which the order puts it on: only the test ticks
     * it, as the world ticking it too ran its brain twice a tick and drew a bow in half the time.
     */
    private static void kill(Game game, SceneBot bot) {
        game.runOnServer(s -> Calls.started(
                "combat kill zombie",
                bot.tasks()
                        .combat(new CombatContracts.Params(
                                bot.ref(),
                                CombatContracts.Mode.KILL,
                                Optional.of(new CombatContracts.FoeType("minecraft:zombie")),
                                false,
                                0))));
        bot.park();
    }

    /** The bot's arrows in flight or stuck anywhere on the plot. */
    private static java.util.List<AbstractArrow> arrows(SceneBot bot, Plot plot) {
        BlockPos o = plot.at(0, 0, 0);
        AABB box = new AABB(o).inflate(40);
        return bot.level().getEntitiesOfClass(AbstractArrow.class, box, a -> a.getOwner() == bot.player());
    }
}

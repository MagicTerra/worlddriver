package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.CombatContracts;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts;
import net.magicterra.worlddriver.api.methods.control.ControlContracts;
import net.magicterra.worlddriver.api.methods.test.TestHarnessContracts.Baseline;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * The client player's threat reflexes against live mobs on normal difficulty, on flat stone: a creeper walking up from
 * twelve blocks east ({@code autoDodge}'s panic run), the same reflex beside an order to kill a creeper with a sword, a
 * skeleton shooting from twelve blocks ({@code autoShield}), and a creeper lit too close to outrun, braced against
 * behind a shield by the fight and by the run. Every reading is taken on the server's copy of the player, where the
 * damage is dealt, so it includes the trip to the client and back. Each reflex has an arm with it off, which says the
 * staging threatens a player who does nothing. The player's maximum health is raised so a blast at point blank is
 * survived and its whole damage read.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientThreatReflexTest {

    /** {@code creeperKeepDistance}'s default: the panic run starts this close, or three further out once lit. */
    private static final double KEEP = 3.5;

    private static final double TOUGH = 100.0;

    private static final int CREEPER_TICKS = 600;

    /** Five arrows: a skeleton on normal difficulty shoots every sixty ticks. */
    private static final int SKELETON_TICKS = 300;

    /**
     * The unshielded staging watches ten arrows. On normal difficulty an arrow scatters enough that one in four misses
     * a player standing twelve blocks off, so half of five fell short in about one run in ten.
     */
    private static final int STAGING_TICKS = 600;

    /** Hits the unshielded staging needs: well over the one the shield test allows, and seldom missed out of ten. */
    private static final int STAGING_HITS = 3;

    /** Fireballs shot into the tunnel's corner, one at a time. */
    private static final int FIREBALLS = 4;

    /** Long enough for a fireball to reach the corner and the shield's hold after it to lapse. */
    private static final int FIREBALL_GAP_TICKS = 40;

    /** A walk of five blocks takes about thirty ticks; this many is a stall. */
    private static final int BLAZE_WALK_TICKS = 200;

    /** Horizontal travel that counts as the body having started to move. */
    private static final double MOVED = 0.25;

    /** The blast reaches six blocks; a run that ends past that took none of it. */
    private static final double BLAST_REACH = 6.0;

    /** A walk of eight blocks, the creeper's fuse and the swings, with room for one escape from the fuse. */
    private static final int FIGHT_TICKS = 400;

    /** Three shots of a skeleton on normal difficulty. */
    private static final int SHOOTING_TICKS = 200;

    /** Twice the walk of eight blocks. */
    private static final int WALK_IN_TICKS = 100;

    /** A creeper's fuse, and the ticks after it that the damage is read in. */
    private static final int FUSE_TICKS = 30;

    private static final int AFTER_BLAST_TICKS = 5;

    /** How far into its fuse the creeper is when the arrow comes: the brace has been up ten ticks by then. */
    private static final float ARROW_AT_SWELL = 0.5f;

    /** Ticks a lit creeper swells before {@code autoDodge} is switched on, leaving it about twelve. */
    private static final int LATE_TICKS = 16;

    @Test
    void clientCreeperHurtsAPlayerWhoStandsStill(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        double damage = creeper(game, client, player, plot, reporter, false);
        game.check(damage > 5, "staging: a creeper blast at a player who stood still did " + fmt(damage) + " damage");
    }

    /** {@code PanicChain}: the run starts about six ticks after the creeper comes within 3.5 blocks. */
    @Test
    void clientAutoDodgeOutrunsACreeperOnOpenGround(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        double damage = creeper(game, client, player, plot, reporter, true);
        game.check(damage < 1, "with autoDodge on the creeper's blast still did " + fmt(damage) + " damage");
    }

    /**
     * An order to kill a creeper with a sword in hand, {@code autoDodge} on: the fight's own creeper tactics let the
     * creeper come and run from its fuse, so the run from every creeper within 3.5 blocks stands aside instead of
     * taking the body back each time the fight closes in.
     */
    @Test
    void clientArmedFightKillsACreeperWithAutoDodgeOn(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        killsTheCreeper(game, client, player, plot, reporter, 8.0);
    }

    /**
     * Alone with a creeper that lights at once, the bot runs far enough for the fuse to go out and comes back for the
     * kill: waited out on the edge of its blast, the creeper blows up, which is no kill and drops nothing.
     */
    @Test
    void clientDuelPutsALitCreeperOutAndKillsIt(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        float swell = killsTheCreeper(game, client, player, plot, reporter, 2.5);
        assertTrue(swell > 0.2f, "THE RIG: the creeper never lit, its fuse got to " + swell);
    }

    /** Waiting for its creeper's fuse to run back, the bot holds its shield up for a skeleton that shoots at it. */
    @Test
    void clientDuelShieldsAgainstASkeletonWhileTheFuseRunsBack(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot) {
        ClientRig rig = duelRig(game, client, player, plot);
        ServerPlayer sp = player.onServer(p -> p);
        Creeper creeper = stillCreeper(game, plot.at(8, 1, 0));
        Skeleton skeleton = game.onServer(s -> {
            Skeleton k = EntityType.SKELETON.create(s.overworld());
            k.setPersistenceRequired();
            k.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            BlockPos at = plot.at(0, 1, 10);
            k.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 180f, 0f);
            s.overworld().addFreshEntity(k);
            k.setTarget(sp);
            return k;
        });
        game.afterTest(s -> skeleton.discard());
        // Lit before the order, so the bot, already clear of it, starts out waiting.
        halfLit(game, creeper);
        Calls.started("kill the creeper", rig.tasks().combat(killOrder(creeper, plot.at(0, 1, 0))));
        int blocking = 0;
        for (int t = 0; t < SHOOTING_TICKS; t++) {
            blocking += player.<Boolean>onServer(p -> p.isBlocking()) ? 1 : 0;
            game.ticks(1);
        }
        double left = game.onServer(s -> Math.sqrt(sp.distanceToSqr(creeper)));
        assertTrue(left > 7.0, "THE RIG: the bot did not wait, it is " + fmt(left) + " from the creeper");
        assertTrue(blocking >= 10, "the shield blocked for " + blocking + " ticks of " + SHOOTING_TICKS);
    }

    /** A creeper lit at somebody else, far off, does not stop the walk in to it. */
    @Test
    void clientDuelWalksInToACreeperLitFarOff(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot) {
        ClientRig rig = duelRig(game, client, player, plot);
        ServerPlayer sp = player.onServer(p -> p);
        Creeper creeper = stillCreeper(game, plot.at(15, 1, 0));
        halfLit(game, creeper);
        Calls.started("kill the creeper", rig.tasks().combat(killOrder(creeper, plot.at(0, 1, 0))));
        double nearest = Double.POSITIVE_INFINITY;
        for (int t = 0; t < WALK_IN_TICKS; t++) {
            nearest = Math.min(nearest, game.<Double>onServer(s -> Math.sqrt(sp.distanceToSqr(creeper))));
            game.ticks(1);
        }
        assertTrue(nearest < 10.0, "the bot came no nearer than " + fmt(nearest));
    }

    private static ClientRig duelRig(Game game, Client client, Player player, Plot plot) {
        plot.fill(-20, 0, -12, 20, 0, 12, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        normal(game);
        tough(game, player);
        rig.hold(new ItemStack(Items.IRON_SWORD));
        player.runOnServer(p -> p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD)));
        rig.sync(20);
        return rig;
    }

    /** Burns {@code creeper}'s fuse half through and stops it there, neither burning on nor running back. */
    private static void halfLit(Game game, Creeper creeper) {
        game.runOnServer(s -> creeper.setSwellDir(1));
        game.ticks(FUSE_TICKS / 2);
        game.runOnServer(s -> creeper.setSwellDir(0));
        game.ticks(2);
    }

    /** Orders the kill of a creeper {@code blocks} away that comes for the player; answers its fuse's furthest. */
    private static float killsTheCreeper(
            Game game, Client client, Player player, Plot plot, TestReporter reporter, double blocks) {
        plot.fill(-20, 0, -12, 20, 0, 12, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        normal(game);
        tough(game, player);
        rig.settings().set("autoDodge", true);
        rig.hold(new ItemStack(Items.IRON_SWORD));
        rig.sync(20);
        ServerPlayer sp = player.onServer(p -> p);
        Creeper creeper = game.onServer(s -> {
            ServerLevel level = s.overworld();
            Creeper c = EntityType.CREEPER.create(level);
            c.setPersistenceRequired();
            BlockPos at = plot.at(0, 1, 0);
            c.moveTo(at.getX() + 0.5 + blocks, at.getY(), at.getZ() + 0.5, 90f, 0f);
            level.addFreshEntity(c);
            c.setTarget(sp);
            return c;
        });
        game.afterTest(s -> creeper.discard());
        float before = sp.getHealth();
        Calls.started("kill the creeper", rig.tasks().combat(killOrder(creeper, plot.at(0, 1, 0))));

        // The fight is the combat chain's, not a task, so the player reads idle throughout: wait on the creeper.
        int[] tick = {0};
        float[] swell = {0f};
        game.await().within(FIGHT_TICKS + 20).as("the creeper dies or blows up").until(() -> {
            swell[0] = Math.max(swell[0], creeper.getSwelling(1f));
            return ++tick[0] >= FIGHT_TICKS || creeper.isRemoved() || creeper.isDeadOrDying();
        });
        boolean killed = game.onServer(s -> creeper.isDeadOrDying());
        boolean blew = game.onServer(s -> creeper.isRemoved() && !creeper.isDeadOrDying());
        double damage = before - sp.getHealth();
        reporter.publishEntry("fight.ticks", String.valueOf(tick[0]));
        reporter.publishEntry("fight.killed", String.valueOf(killed));
        reporter.publishEntry("fight.blewUp", String.valueOf(blew));
        reporter.publishEntry("fight.damage", fmt(damage));
        game.check(
                killed,
                "the sword did not kill the creeper within " + FIGHT_TICKS + " ticks (blew up: " + blew + ", damage "
                        + fmt(damage) + ")");
        return swell[0];
    }

    /**
     * An order for one cow of two, cut short by the run from a creeper in the tick the first cow dies: the fight that
     * goes on once the creeper is gone has made its kill, and the second cow lives. The fight's own creeper tactics are
     * off, so that the run takes the player from it.
     */
    @Test
    void clientFightCutShortKeepsItsKill(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        plot.fill(-20, 0, -12, 20, 0, 12, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        tough(game, player);
        rig.settings().set("autoDodge", true).set("combatCreeperEscape", false);
        rig.sync(20);
        List<Mob> cows = game.onServer(s -> List.of(
                still(EntityType.COW, s.overworld(), plot.at(6, 1, 0)),
                still(EntityType.COW, s.overworld(), plot.at(12, 1, 0))));
        game.afterTest(s -> cows.forEach(Mob::discard));
        rig.sync(10);
        Calls.started(
                "kill one cow",
                rig.tasks()
                        .combat(new CombatContracts.Params(
                                "self",
                                CombatContracts.Mode.KILL,
                                Optional.of(new CombatContracts.FoeType("minecraft:cow")),
                                false,
                                0)));
        rig.sync(8);
        ServerPlayer sp = player.onServer(p -> p);
        Mob creeper = game.onServer(s -> {
            BlockPos at = sp.blockPosition().west(2);
            Mob c = still(EntityType.CREEPER, s.overworld(), at);
            cows.get(0).kill();
            return c;
        });
        game.afterTest(s -> creeper.discard());
        rig.sync(15);
        game.runOnServer(s -> creeper.discard());
        rig.sync(120);
        boolean spared = game.onServer(s ->
                cows.get(1).isAlive() && cows.get(1).getHealth() == cows.get(1).getMaxHealth());
        reporter.publishEntry(
                "the second cow's health", String.valueOf(cows.get(1).getHealth()));
        game.check(spared, "the order for one cow went on to the second");
    }

    private static Mob still(EntityType<? extends Mob> type, ServerLevel level, BlockPos feet) {
        Mob mob = type.create(level);
        mob.setPersistenceRequired();
        mob.setNoAi(true);
        mob.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
        level.addFreshEntity(mob);
        return mob;
    }

    /**
     * An order to kill a creeper that lights two blocks off in a dead end, with iron armour and a shield, and an arrow
     * coming down at the player halfway through the fuse, {@code autoDodge} and {@code autoShield} on: no run clears
     * the blast from there, so the fight braces behind the shield, and keeps the player until the blast. The sidestep
     * from the arrow used to take the player, which dropped the fight, and the run from the creeper that took over then
     * turned the player's back to the blast.
     */
    @Test
    void clientBraceAgainstALitCreeperHoldsThroughAnArrow(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 32, y = 16, z = 16) Plot plot,
            TestReporter reporter) {
        // A corridor one wide along +x, closed behind the player, walled three high on either side and open above.
        plot.fill(-8, 0, -3, 12, 0, 3, Blocks.STONE);
        plot.fill(-1, 1, -1, 9, 3, 1, Blocks.STONE);
        plot.fill(0, 1, 0, 8, 3, 0, Blocks.AIR);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        normal(game);
        tough(game, player);
        ironAndShield(player);
        rig.settings().set("autoDodge", true).set("autoShield", true);
        rig.hold(new ItemStack(Items.IRON_SWORD));
        rig.sync(20);
        ServerPlayer sp = player.onServer(p -> p);
        Creeper creeper = stillCreeper(game, plot.at(4, 1, 0));
        Calls.started("kill the creeper", rig.tasks().combat(killOrder(creeper, plot.at(0, 1, 0))));
        // Out of the run's reach until the fight has taken it as its target; then lit in front of the player.
        rig.sync(3);
        game.runOnServer(s -> {
            creeper.moveTo(sp.getX() + 2.0, sp.getY(), sp.getZ(), 90f, 0f);
            creeper.setSwellDir(1);
        });
        List<String> steering = new ArrayList<>();
        boolean[] shot = {false};
        double damage = blastDamage(game, sp, creeper, t -> {
            String chain = rig.status()
                    .reflexes()
                    .flatMap(ControlContracts.Reflexes::activeChain)
                    .orElse("none");
            if (steering.isEmpty() || !steering.getLast().equals(chain)) {
                steering.add(chain);
            }
            if (!shot[0] && game.<Float>onServer(s -> creeper.getSwelling(1f)) >= ARROW_AT_SWELL) {
                shot[0] = true;
                AbstractArrow arrow = game.onServer(s -> arrowDownAt(sp));
                game.afterTest(s -> arrow.discard());
            }
        });
        reporter.publishEntry("brace.steering", String.join(" -> ", steering));
        reporter.publishEntry("brace.damage", fmt(damage));
        game.check(shot[0], "staging: the creeper blew up before the arrow was shot");
        game.check(
                damage < 1,
                "braced against a creeper two blocks off, the player took " + fmt(damage) + " from its blast; steering "
                        + steering);
        game.check(
                steering.stream().allMatch("combat"::equals),
                "the fight did not keep the player through the fuse: steering " + steering);
    }

    /**
     * A creeper lit two blocks from a player with iron armour and a shield, half its fuse burnt before
     * {@code autoDodge} is switched on: no sprint clears the blast in the ticks left, so the run from it braces behind
     * the shield instead, and takes none of the blast. It used to sprint away and take the blast in the back.
     */
    @Test
    void clientRunFromACreeperBracesWhenTheFuseIsTooShort(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        plot.fill(-20, 0, -12, 20, 0, 12, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        normal(game);
        tough(game, player);
        ironAndShield(player);
        rig.sync(20);
        ServerPlayer sp = player.onServer(p -> p);
        Creeper creeper = stillCreeper(game, plot.at(2, 1, 0));
        game.runOnServer(s -> creeper.setSwellDir(1));
        rig.sync(LATE_TICKS);
        rig.settings().set("autoDodge", true);
        double[] away = {Double.NaN};
        double damage =
                blastDamage(game, sp, creeper, t -> away[0] = game.<Float>onServer(s -> sp.distanceTo(creeper)));
        reporter.publishEntry("late.distanceBeforeBlast", fmt(away[0]));
        reporter.publishEntry("late.damage", fmt(damage));
        game.check(
                damage < 1,
                "with about " + (FUSE_TICKS - LATE_TICKS) + " ticks of fuse left the player took " + fmt(damage)
                        + " from the blast, " + fmt(away[0]) + " blocks from it");
    }

    @Test
    void clientSkeletonHitsAPlayerWithoutAShield(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        int[] shotAndHit = skeleton(game, client, player, plot, reporter, false, STAGING_TICKS);
        game.check(
                shotAndHit[1] >= STAGING_HITS,
                "staging: the skeleton hit a player who stood still with " + shotAndHit[1] + " of " + shotAndHit[0]
                        + " arrows, fewer than " + STAGING_HITS);
    }

    /**
     * {@code AutoShield}: the shield goes up while the bow is drawn and stays up past the loosing, so it is blocking by
     * the time the arrow lands; one raised at the sight of the arrow blocked none.
     */
    @Test
    void clientAutoShieldBlocksASkeletonsArrows(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        int[] shotAndHit = skeleton(game, client, player, plot, reporter, true, SKELETON_TICKS);
        game.check(
                shotAndHit[1] <= 1,
                "with autoShield on the skeleton hit with " + shotAndHit[1] + " of " + shotAndHit[0] + " arrows");
    }

    @Test
    void clientFireballsBurnAPlayerWithoutAShieldInATunnelCorner(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 32, y = 16, z = 16) Plot plot,
            TestReporter reporter) {
        FireWatch shots = fireballs(game, client, player, plot, reporter, false);
        game.check(
                shots.hits * 2 > shots.seen.size(),
                "staging: the fireballs hit a player with neither shield nor sidestep " + shots.hits + " times of "
                        + shots.seen.size());
    }

    /**
     * {@code AutoShield} against a blaze's fireballs coming through a hole into a tunnel's corner, {@code autoDodge}
     * on: a sidestep from the corner runs into its wall. In a recorded run the shield blocked none of them, as a dodge
     * took the body for each one and turned it sideways to it.
     */
    @Test
    void clientAutoShieldBlocksFireballsInATunnelCorner(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 32, y = 16, z = 16) Plot plot,
            TestReporter reporter) {
        FireWatch shots = fireballs(game, client, player, plot, reporter, true);
        game.check(
                shots.hits == 0,
                "with autoShield on the fireballs hit " + shots.hits + " times of " + shots.seen.size() + ", the shield"
                        + " blocking " + shots.blocking + " ticks");
    }

    /**
     * The walk east out of the corner, the shield up against a blaze at the hole's mouth. From where a recorded run
     * stood, against the corner's east wall and a little short of the tunnel's row, the navigator read the tunnel's
     * first cell as reached, drove at the next node down the tunnel into the corner's east wall, and stood there forty
     * seconds while blazes shot it; the hop that was to free it went west, at the blazes.
     */
    @Test
    void clientShieldedPlayerWalksOutOfATunnelCorner(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 32, y = 16, z = 16) Plot plot,
            TestReporter reporter) {
        BlockPos corner = tunnelCorner(plot);
        BlockPos goal = plot.at(5, 1, 0);
        ClientRig rig = threatened(game, client, player, corner, true);
        rig.onServer(p -> {
            p.teleportTo(p.serverLevel(), corner.getX() + 0.70, corner.getY(), corner.getZ() + 0.13, Set.of(), 90f, 0f);
            return null;
        });
        Blaze blaze = stillBlaze(game, plot.at(-2, 1, 1));
        FireWatch watch = new FireWatch(player.onServer(p -> p), blaze, plot);
        rig.sync(20, 0, t -> watch.tick(game));
        ClientRig.End end = rig.goTo(Targets.block(goal), BLAZE_WALK_TICKS, t -> watch.tick(game));
        double off = rig.flatDistance(goal);
        double west = corner.getX() - watch.westmost;
        reporter.publishEntry("corner.walkTicks", String.valueOf(end.ticks()));
        reporter.publishEntry("corner.offGoal", fmt(off));
        reporter.publishEntry("corner.westOfCorner", fmt(west));
        reporter.publishEntry("corner.blockingTicks", String.valueOf(watch.blocking));
        game.check(
                end.ended() && off < 1.0,
                "the walk out of the corner did not reach the tunnel's cell five east in " + end.ticks() + " ticks: "
                        + rig.where());
        game.check(west <= 0, "the player went " + fmt(west) + " west of the corner, out of the hole at the blaze");
    }

    /** The fireballs of one blaze and the player as the server's copy has them, read once a tick. */
    private static final class FireWatch {
        private final ServerPlayer sp;

        private final Blaze blaze;

        private final AABB box;

        private final Set<Integer> seen = new HashSet<>();

        private int hits;

        private int blocking;

        private float lastHealth;

        private double westmost = Double.MAX_VALUE;

        FireWatch(ServerPlayer sp, Blaze blaze, Plot plot) {
            this.sp = sp;
            this.blaze = blaze;
            this.box =
                    new AABB(plot.at(-12, -3, -4).getCenter(), plot.at(10, 6, 6).getCenter()).inflate(2);
            this.lastHealth = sp.getHealth();
        }

        void tick(Game game) {
            game.runOnServer(s -> {
                for (SmallFireball f :
                        sp.serverLevel().getEntitiesOfClass(SmallFireball.class, box, f -> f.getOwner() == blaze)) {
                    seen.add(f.getId());
                }
                blocking += sp.isBlocking() ? 1 : 0;
                float health = sp.getHealth();
                DamageSource source = sp.getLastDamageSource();
                if (health < lastHealth - 0.01f && source != null && source.is(DamageTypes.FIREBALL)) {
                    hits++;
                }
                lastHealth = health;
                westmost = Math.min(westmost, sp.getX());
            });
        }
    }

    /**
     * The corner of a netherrack tunnel one block wide and two high, as a long run dug it: the tunnel runs east, its
     * corner is the cell one south of its west end, and a hole west of the corner opens on a room three blocks lower,
     * where blazes are. The corner's cell.
     */
    private static BlockPos tunnelCorner(Plot plot) {
        plot.fill(-12, -3, -4, 10, 6, 6, Blocks.NETHERRACK);
        plot.fill(-9, -2, -3, -2, 5, 5, Blocks.AIR); // the room, its floor three under the tunnel's
        plot.fill(0, 1, 0, 7, 2, 0, Blocks.AIR); // the tunnel east
        plot.fill(-1, 1, 1, 0, 2, 1, Blocks.AIR); // the corner, and the hole west of it into the room
        return plot.at(0, 1, 1);
    }

    /**
     * The player adopted in {@code cell} facing west, on normal difficulty and tough. With {@code shield}, a shield in
     * the offhand and {@code autoShield}, {@code combatShield} and {@code autoDodge} on as the recorded run had them;
     * without, none of the three.
     */
    private static ClientRig threatened(Game game, Client client, Player player, BlockPos cell, boolean shield) {
        ClientRig rig = ClientRig.adopt(game, client, player, Level.OVERWORLD, cell, 90f, Baseline.COMPILED);
        normal(game);
        tough(game, player);
        if (shield) {
            player.runOnServer(p -> p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD)));
        }
        rig.settings()
                .set("autoShield", shield)
                .set("combatShield", shield)
                .set("autoDodge", shield)
                .set("navigatorDebug", true);
        return rig;
    }

    /** A blaze that neither moves nor shoots nor takes a hit, in the centre of {@code cell}, facing east. */
    private static Blaze stillBlaze(Game game, BlockPos cell) {
        Blaze blaze = game.onServer(s -> {
            ServerLevel level = s.overworld();
            Blaze b = EntityType.BLAZE.create(level);
            b.setNoAi(true);
            b.setInvulnerable(true);
            b.setPersistenceRequired();
            b.moveTo(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5, -90f, 0f);
            b.setYHeadRot(-90f);
            level.addFreshEntity(b);
            return b;
        });
        game.afterTest(s -> blaze.discard());
        return blaze;
    }

    /**
     * The player standing in the middle of the tunnel's corner, facing west into the hole, and a blaze seven blocks
     * west in the room shooting a fireball through the hole at its chest every {@link #FIREBALL_GAP_TICKS}, as a blaze
     * aims its own but without the spread; what the fireballs did.
     */
    private static FireWatch fireballs(
            Game game, Client client, Player player, Plot plot, TestReporter reporter, boolean shield) {
        String arm = "fireballs." + (shield ? "shield" : "off");
        BlockPos corner = tunnelCorner(plot);
        ClientRig rig = threatened(game, client, player, corner, shield);
        rig.sync(20);
        ServerPlayer sp = player.onServer(p -> p);
        Blaze blaze = stillBlaze(game, plot.at(-7, 1, 1));
        FireWatch watch = new FireWatch(sp, blaze, plot);
        for (int shot = 0; shot < FIREBALLS; shot++) {
            game.runOnServer(s -> {
                Vec3 from = new Vec3(blaze.getX(), blaze.getY(0.5) + 0.5, blaze.getZ());
                Vec3 at = new Vec3(sp.getX(), sp.getY(0.5), sp.getZ());
                SmallFireball f = new SmallFireball(
                        sp.serverLevel(), blaze, at.subtract(from).normalize());
                f.setPos(from);
                sp.serverLevel().addFreshEntity(f);
            });
            rig.sync(FIREBALL_GAP_TICKS, 0, t -> watch.tick(game));
        }
        reporter.publishEntry(arm + ".fireballs", String.valueOf(watch.seen.size()));
        reporter.publishEntry(arm + ".hits", String.valueOf(watch.hits));
        reporter.publishEntry(arm + ".blockingTicks", String.valueOf(watch.blocking));
        return watch;
    }

    /** A creeper walks up to the player until it blows up; the damage it did. */
    private static double creeper(
            Game game, Client client, Player player, Plot plot, TestReporter reporter, boolean dodge) {
        String arm = "creeper." + (dodge ? "dodge" : "off");
        plot.fill(-20, 0, -12, 20, 0, 12, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        normal(game);
        tough(game, player);
        rig.settings().set("autoDodge", dodge);
        rig.sync(20);
        ServerPlayer sp = player.onServer(p -> p);
        Creeper creeper = game.onServer(s -> {
            ServerLevel level = s.overworld();
            Creeper c = EntityType.CREEPER.create(level);
            c.setPersistenceRequired();
            BlockPos at = plot.at(12, 1, 0);
            c.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 90f, 0f);
            level.addFreshEntity(c);
            c.setTarget(sp);
            return c;
        });
        game.afterTest(s -> creeper.discard());

        // threat, move, blast
        int[] at = {-1, -1, -1};
        double[] from = new double[2];
        // distance at the threat, distance just before the blast, health just before, health after
        double[] read = {Double.NaN, Double.NaN, 0, 0};
        int[] tick = {0};
        game.await()
                .within(CREEPER_TICKS + 20)
                .as(arm + ": the creeper blows up")
                .until(() -> {
                    int t = tick[0]++;
                    if (!creeper.isRemoved() && creeper.isAlive()) {
                        double d = sp.distanceTo(creeper);
                        if (at[0] < 0 && (d <= KEEP || creeper.getSwelling(1f) > 0f && d <= KEEP + 3)) {
                            at[0] = t;
                            read[0] = d;
                            from[0] = sp.getX();
                            from[1] = sp.getZ();
                        }
                        if (at[0] >= 0 && at[1] < 0 && Math.hypot(sp.getX() - from[0], sp.getZ() - from[1]) > MOVED) {
                            at[1] = t;
                        }
                        read[1] = d;
                        read[2] = sp.getHealth();
                        return t >= CREEPER_TICKS;
                    }
                    if (at[2] < 0) {
                        at[2] = t;
                    }
                    read[3] = sp.getHealth();
                    return t >= at[2] + 5;
                });
        game.check(at[2] >= 0, arm + ": staging: the creeper never blew up");
        double damage = read[2] - read[3];
        reporter.publishEntry(arm + ".distanceAtThreat", fmt(read[0]));
        reporter.publishEntry(arm + ".reactionTicks", at[0] >= 0 && at[1] >= 0 ? String.valueOf(at[1] - at[0]) : "-");
        reporter.publishEntry(arm + ".distanceBeforeBlast", fmt(read[1]));
        reporter.publishEntry(arm + ".damage", fmt(damage));
        if (dodge) {
            game.check(
                    read[1] > BLAST_REACH,
                    "with autoDodge on the player was " + fmt(read[1]) + " blocks from the creeper when it blew up");
        }
        return damage;
    }

    /** One arrow the skeleton shot, and when the player did each thing after it, in ticks from the arrow's first. */
    private static final class Shot {
        final AbstractArrow arrow;

        final int spawned;

        int block = -1;

        int landed = -1;

        int hit = -1;

        /** Whether the shield was blocking the tick the arrow landed. */
        boolean blockingAtLanding;

        Shot(AbstractArrow arrow, int spawned) {
            this.arrow = arrow;
            this.spawned = spawned;
        }

        @Override
        public String toString() {
            return "block=" + block + " landed=" + landed + " hit=" + hit + (blockingAtLanding ? " blocking" : "");
        }
    }

    /**
     * A skeleton with a bow shoots at the player for {@code ticks}, a shield in its offhand with {@code shield}; how
     * many arrows it shot and how many hit.
     */
    private static int[] skeleton(
            Game game, Client client, Player player, Plot plot, TestReporter reporter, boolean shield, int ticks) {
        String arm = "skeleton." + (shield ? "shield" : "off");
        plot.fill(-20, 0, -12, 20, 0, 12, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        normal(game);
        tough(game, player);
        if (shield) {
            player.runOnServer(p -> p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD)));
        }
        rig.settings().set("autoShield", shield);
        rig.sync(20);
        ServerPlayer sp = player.onServer(p -> p);
        ServerLevel level = sp.serverLevel();
        Skeleton skeleton = game.onServer(s -> {
            Skeleton k = EntityType.SKELETON.create(level);
            k.setPersistenceRequired();
            k.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            BlockPos at = plot.at(12, 1, 0);
            k.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 90f, 0f);
            level.addFreshEntity(k);
            k.setTarget(sp);
            return k;
        });
        game.afterTest(s -> skeleton.discard());
        AABB box = new AABB(plot.at(-20, 0, -12).getCenter(), plot.at(20, 7, 12).getCenter()).inflate(4);

        Map<Integer, Shot> shots = new LinkedHashMap<>();
        float[] lastHealth = {sp.getHealth()};
        int[] tick = {0};
        game.await().within(ticks + 20).as(arm + ": the skeleton shoots").until(() -> {
            int t = tick[0]++;
            for (AbstractArrow a : level.getEntitiesOfClass(AbstractArrow.class, box, a -> a.getOwner() == skeleton)) {
                shots.computeIfAbsent(a.getId(), id -> new Shot(a, t));
            }
            for (Shot shot : shots.values()) {
                int age = t - shot.spawned;
                if (age > 40) {
                    continue;
                }
                if (shot.block < 0 && sp.isBlocking()) {
                    shot.block = age;
                }
                if (shot.landed < 0
                        && (shot.arrow.isRemoved()
                                || shot.arrow.getDeltaMovement().length() < 0.5)) {
                    shot.landed = age;
                    shot.blockingAtLanding = sp.isBlocking();
                }
            }
            float health = sp.getHealth();
            DamageSource source = sp.getLastDamageSource();
            if (health < lastHealth[0] - 0.01f && source != null && source.is(DamageTypes.ARROW)) {
                for (Shot shot : shots.values()) {
                    if (shot.hit < 0 && t - shot.spawned <= 40) {
                        shot.hit = t - shot.spawned;
                        break;
                    }
                }
            }
            lastHealth[0] = health;
            return t >= ticks;
        });
        // An arrow shot in the last second has not landed yet, and counts neither way.
        List<String> each = new ArrayList<>();
        int fired = 0;
        int hits = 0;
        for (Shot one : shots.values()) {
            each.add(one.toString());
            if (one.spawned <= ticks - 20) {
                fired++;
                hits += one.hit >= 0 ? 1 : 0;
            }
        }
        reporter.publishEntry(arm + ".arrows", String.valueOf(fired));
        reporter.publishEntry(arm + ".hits", String.valueOf(hits));
        reporter.publishEntry(arm + ".shots", String.join("; ", each));
        game.check(fired >= 3, arm + ": staging: the skeleton shot " + fired + " arrows");
        return new int[] {fired, hits};
    }

    /**
     * Ticks until {@code creeper} has blown up, calling {@code watcher} on each tick before it does; the health the
     * player lost to the blast, read the tick before it and a few after.
     */
    private static double blastDamage(Game game, ServerPlayer sp, Creeper creeper, ClientRig.Watcher watcher) {
        float before = Float.NaN;
        for (int t = 0; t < 2 * FUSE_TICKS; t++) {
            if (game.<Boolean>onServer(s -> creeper.isRemoved())) {
                game.ticks(AFTER_BLAST_TICKS);
                return before - game.<Float>onServer(s -> sp.getHealth());
            }
            before = game.<Float>onServer(s -> sp.getHealth());
            watcher.tick(t);
            game.ticks(1);
        }
        return fail("staging: the creeper did not blow up within " + 2 * FUSE_TICKS + " ticks");
    }

    /** A creeper that neither walks nor takes a hit, in the centre of {@code feet}, facing west. */
    private static Creeper stillCreeper(Game game, BlockPos feet) {
        Creeper creeper = game.onServer(s -> {
            ServerLevel level = s.overworld();
            Creeper c = EntityType.CREEPER.create(level);
            c.setNoAi(true);
            c.setInvulnerable(true);
            c.setPersistenceRequired();
            c.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 90f, 0f);
            level.addFreshEntity(c);
            return c;
        });
        game.afterTest(s -> creeper.discard());
        return creeper;
    }

    /** {@code mc.bot.combat} kill on {@code creeper}, leashed sixteen blocks round {@code anchor}. */
    private static CombatContracts.Params killOrder(Creeper creeper, BlockPos anchor) {
        return new CombatContracts.Params(
                ClientRig.SELF,
                CombatContracts.Mode.KILL,
                Optional.of(new CombatContracts.FoeEntity(creeper.getId())),
                false,
                Optional.of(new CombatContracts.Leash(new RouteContracts.PointAnchor(Targets.pos(anchor)), 16)),
                0);
    }

    private static void ironAndShield(Player player) {
        player.runOnServer(p -> {
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
            p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        });
    }

    /** An arrow four blocks over {@code p}'s eyes, coming straight down at them. Server thread. */
    private static AbstractArrow arrowDownAt(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Arrow arrow = EntityType.ARROW.create(level);
        arrow.moveTo(p.getX(), p.getEyeY() + 4.0, p.getZ(), 0f, 90f);
        arrow.setDeltaMovement(0.0, -1.5, 0.0);
        level.addFreshEntity(arrow);
        return arrow;
    }

    private static void normal(Game game) {
        Difficulty was = game.onServer(s -> s.getWorldData().getDifficulty());
        game.afterTest(s -> s.setDifficulty(was, true));
        game.runOnServer(s -> s.setDifficulty(Difficulty.NORMAL, true));
    }

    private static void tough(Game game, Player player) {
        game.afterTest(s -> player.runOnServer(p -> {
            p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20.0);
            p.setHealth(Math.min(p.getHealth(), 20f));
        }));
        player.runOnServer(p -> {
            p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(TOUGH);
            p.setHealth((float) TOUGH);
        });
    }

    private static String fmt(double v) {
        return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%.2f", v);
    }
}

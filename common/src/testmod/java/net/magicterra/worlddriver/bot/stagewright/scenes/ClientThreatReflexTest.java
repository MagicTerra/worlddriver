package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.CombatContracts;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts;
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
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * The client player's threat reflexes against live mobs on normal difficulty, on flat stone: a creeper walking up from
 * twelve blocks east ({@code autoDodge}'s panic run), the same reflex beside an order to kill a creeper with a sword,
 * and a skeleton shooting from twelve blocks ({@code autoShield}). Every reading is taken on the server's copy of the
 * player, where the damage is dealt, so it includes the trip to the client and back. Each reflex has an arm with it
 * off, which says the staging threatens a player who does nothing. The player's maximum health is raised so a blast at
 * point blank is survived and its whole damage read.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientThreatReflexTest {

    /** {@code creeperKeepDistance}'s default: the panic run starts this close, or three further out once lit. */
    private static final double KEEP = 3.5;

    private static final double TOUGH = 100.0;

    private static final int CREEPER_TICKS = 600;

    /** Long enough for six or seven arrows on normal difficulty. */
    private static final int SKELETON_TICKS = 300;

    /** Horizontal travel that counts as the body having started to move. */
    private static final double MOVED = 0.25;

    /** The blast reaches six blocks; a run that ends past that took none of it. */
    private static final double BLAST_REACH = 6.0;

    /** A walk of eight blocks, the creeper's fuse and the swings, with room for one escape from the fuse. */
    private static final int FIGHT_TICKS = 400;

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
            BlockPos at = plot.at(8, 1, 0);
            c.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 90f, 0f);
            level.addFreshEntity(c);
            c.setTarget(sp);
            return c;
        });
        game.afterTest(s -> creeper.discard());
        float before = sp.getHealth();
        Calls.started(
                "kill the creeper",
                rig.tasks()
                        .combat(new CombatContracts.Params(
                                ClientRig.SELF,
                                CombatContracts.Mode.KILL,
                                Optional.of(new CombatContracts.FoeEntity(creeper.getId())),
                                false,
                                Optional.of(new CombatContracts.Leash(
                                        new RouteContracts.PointAnchor(Targets.pos(plot.at(0, 1, 0))), 16)),
                                0)));

        // The fight is the combat chain's, not a task, so the player reads idle throughout: wait on the creeper.
        int[] tick = {0};
        game.await()
                .within(FIGHT_TICKS + 20)
                .as("the creeper dies or blows up")
                .until(() -> ++tick[0] >= FIGHT_TICKS || creeper.isRemoved() || creeper.isDeadOrDying());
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
    }

    @Test
    void clientSkeletonHitsAPlayerWithoutAShield(
            Game game,
            Client client,
            Player player,
            @Plot.Centered @Plot.Size(x = 48, y = 16, z = 32) Plot plot,
            TestReporter reporter) {
        int[] shotAndHit = skeleton(game, client, player, plot, reporter, false);
        game.check(
                shotAndHit[1] * 2 >= shotAndHit[0],
                "staging: the skeleton hit a player who stood still with " + shotAndHit[1] + " of " + shotAndHit[0]
                        + " arrows");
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
        int[] shotAndHit = skeleton(game, client, player, plot, reporter, true);
        game.check(
                shotAndHit[1] <= 1,
                "with autoShield on the skeleton hit with " + shotAndHit[1] + " of " + shotAndHit[0] + " arrows");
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
     * A skeleton with a bow shoots at the player, a shield in its offhand with {@code shield}; how many arrows it shot
     * and how many hit.
     */
    private static int[] skeleton(
            Game game, Client client, Player player, Plot plot, TestReporter reporter, boolean shield) {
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
        game.await()
                .within(SKELETON_TICKS + 20)
                .as(arm + ": the skeleton shoots")
                .until(() -> {
                    int t = tick[0]++;
                    for (AbstractArrow a :
                            level.getEntitiesOfClass(AbstractArrow.class, box, a -> a.getOwner() == skeleton)) {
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
                    return t >= SKELETON_TICKS;
                });
        // An arrow shot in the last second has not landed yet, and counts neither way.
        List<String> each = new ArrayList<>();
        int fired = 0;
        int hits = 0;
        for (Shot one : shots.values()) {
            each.add(one.toString());
            if (one.spawned <= SKELETON_TICKS - 20) {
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

package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.methods.shared.Responses.SELF;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.BuildContracts;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.api.methods.wait.WaitBlockingApi;
import net.magicterra.worlddriver.api.methods.wait.WaitContracts;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.magicterra.worlddriver.bot.stagewright.kit.Routes;
import net.magicterra.worlddriver.bot.stagewright.kit.Targets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * What the client's real player stands on when a walk must build its own way up: a one-wide pit two deep in stone,
 * digging switched off, so the only way out is to place a block and jump up from it. The hotbar used to be the only
 * place the walk looked, so wool there was spent while dirt sat in the bag; and nothing let a caller name what may be
 * spent.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientFootingTest {

    private static final int BAG_SLOT = 20;

    private static final int WALK_TICKS = 400;

    /** Wool in the hotbar, dirt in the bag: the pillar is dirt, the wool stays, and the walk says what it placed. */
    @Test
    void clientPillarSpendsDirtFromTheBagBeforeWoolInHand(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 16, y = 12, z = 16) Plot plot) {
        ClientRig rig =
                pit(game, client, player, plot, new ItemStack(Items.WHITE_WOOL, 6), new ItemStack(Items.DIRT, 30));
        Climbed c = climb(rig, plot, Optional.empty());
        int wool = ClientWalk.count(rig, Items.WHITE_WOOL);
        int dirt = ClientWalk.count(rig, Items.DIRT);
        game.check(c.end().ended() && onTop(rig, plot), "the walk did not climb out: " + c.end() + "; " + rig.where());
        game.check(wool == 6, "wool was spent with dirt in the bag: wool " + wool + ", dirt " + dirt);
        game.check(dirt < 30, "the pillar was not dirt: dirt " + dirt);
        Responses.ActionSnapshot<Object> ended = ending(client, c.actionId());
        List<GotoContracts.BlockAt> placed =
                ended instanceof Responses.Succeeded<Object> done && done.result() instanceof GotoContracts.Trip trip
                        ? trip.placed()
                        : List.of();
        game.check(
                placed.size() == 30 - dirt && placed.stream().allMatch(p -> "minecraft:dirt".equals(p.block())),
                "the result does not list the " + (30 - dirt) + " dirt placed: " + ended);
    }

    /** footing names cobblestone: the pillar is cobblestone, though dirt is in hand and dug first by default. */
    @Test
    void clientPillarTakesOnlyTheNamedFooting(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 16, y = 12, z = 16) Plot plot) {
        ClientRig rig =
                pit(game, client, player, plot, new ItemStack(Items.DIRT, 30), new ItemStack(Items.COBBLESTONE, 10));
        ClientRig.End end = climb(
                        rig,
                        plot,
                        Optional.of(
                                Routes.plain().footing("minecraft:cobblestone").build()))
                .end();
        int dirt = ClientWalk.count(rig, Items.DIRT);
        int cobble = ClientWalk.count(rig, Items.COBBLESTONE);
        game.check(end.ended() && onTop(rig, plot), "the walk did not climb out: " + end + "; " + rig.where());
        game.check(dirt == 30, "dirt was spent though footing named only cobblestone: dirt " + dirt);
        game.check(cobble < 10, "the pillar was not cobblestone: cobblestone " + cobble);
    }

    /** footing names wool and there is none: the walk finds no way out rather than spend the dirt. */
    @Test
    void clientWalkWithNoNamedFootingLeftPlacesNothing(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 16, y = 12, z = 16) Plot plot) {
        ClientRig rig = pit(game, client, player, plot, new ItemStack(Items.DIRT, 30), ItemStack.EMPTY);
        ClientRig.End end = climb(
                        rig,
                        plot,
                        Optional.of(
                                Routes.plain().footing("minecraft:white_wool").build()))
                .end();
        int dirt = ClientWalk.count(rig, Items.DIRT);
        game.check(dirt == 30, "dirt was spent though footing named only wool: dirt " + dirt);
        game.check(!onTop(rig, plot), "the player got out of the pit without a block: " + end + "; " + rig.where());
    }

    /**
     * A bunker on dirt ground with no block carried but logs, and the build whitelist naming dirt and stone only: the
     * plug is the dirt the shaft just gave, which lands as drops a few ticks before it reaches the bag. Choosing the
     * plug block before then found nothing the whitelist allows and ended unsealed, or, with no whitelist, spent logs.
     */
    @Test
    void clientBunkerSealsWithTheDirtItDug(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 16, y = 16, z = 16) Plot plot) {
        plot.fill(-6, -8, -6, 6, -1, 6, Blocks.DIRT);
        plot.fill(-6, 0, -6, 6, 0, 6, Blocks.GRASS_BLOCK);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        rig.hold(new ItemStack(Items.STONE_SWORD), new ItemStack(Items.STONE_PICKAXE), new ItemStack(Items.OAK_LOG, 8));
        rig.settings()
                .set(Map.of(
                        "allowBreak",
                        true,
                        "allowPlace",
                        true,
                        "buildBlockWhitelist",
                        List.of("minecraft:dirt", "minecraft:cobblestone", "minecraft:stone")));
        rig.sync(20);
        String id = Calls.started(
                        "bunker", rig.tasks().bunker(new BuildContracts.BunkerParams(SELF, Optional.empty(), false, 0)))
                .actionId();
        rig.awaitIdle(WALK_TICKS, null);
        Responses.ActionSnapshot<Object> ended = ending(client, id);
        int logs = ClientWalk.count(rig, Items.OAK_LOG);
        game.check(
                ended instanceof Responses.Succeeded<Object> done
                        && done.result() instanceof BuildContracts.Bunkered b
                        && b.sealed(),
                "the bunker did not seal: " + ended + "; " + rig.where());
        game.check(logs == 8, "the plug spent logs: " + logs + " left");
    }

    /**
     * A climb to a height on open ground inside a hard column leash, the only blocks in the bag: the walk used to count
     * the hotbar alone, so with an empty hotbar it reported no path while cobblestone sat a slot away.
     */
    @Test
    void clientLeashedClimbTakesBlocksFromTheBag(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 16, y = 16, z = 16) Plot plot) {
        ClientRig rig = ground(game, client, player, plot, new ItemStack(Items.COBBLESTONE, 16));
        Climbed c = leashedClimb(rig, plot);
        int cobble = ClientWalk.count(rig, Items.COBBLESTONE);
        game.check(
                rig.onServer(p -> p.getY() >= plot.at(0, 6, 0).getY() - 0.05),
                "the climb stopped: " + c.end() + "; " + rig.where());
        game.check(cobble <= 11, "the climb did not spend the bag's cobblestone: cobblestone " + cobble);
    }

    /** The same climb with nothing to place fails, and its message says that is why. */
    @Test
    void clientLeashedClimbWithNoBlockSaysSo(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 16, y = 16, z = 16) Plot plot) {
        ClientRig rig = ground(game, client, player, plot, ItemStack.EMPTY);
        Climbed c = leashedClimb(rig, plot);
        Responses.ActionSnapshot<Object> ended = ending(rig.client(), c.actionId());
        game.check(
                ended instanceof Responses.Failed<Object> failed
                        && failed.message().contains("no block to place"),
                "the failure does not say there was no block: " + ended);
    }

    /** Stone ground with the player on it holding a sword, {@code bag} in a bag slot, digging off. */
    private static ClientRig ground(Game game, Client client, Player player, Plot plot, ItemStack bag) {
        plot.fill(-6, -2, -6, 6, 0, 6, Blocks.STONE);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        ItemStack[] slots = new ItemStack[BAG_SLOT + 1];
        java.util.Arrays.fill(slots, ItemStack.EMPTY);
        slots[0] = new ItemStack(Items.STONE_SWORD);
        slots[BAG_SLOT] = bag;
        rig.hold(slots);
        rig.settings().set(Map.of("allowBreak", false, "allowPlace", true));
        rig.sync(20);
        return rig;
    }

    /** Up five blocks, held within three of the start column. */
    private static Climbed leashedClimb(ClientRig rig, Plot plot) {
        BlockPos start = plot.at(0, 1, 0);
        return climb(
                rig,
                Targets.level(plot.at(0, 6, 0).getY()),
                Optional.of(Routes.plain()
                        .leashColumn(start.getX(), start.getZ(), 3)
                        .build()));
    }

    /** The pit, the player at its bottom holding {@code hand} in slot 0 and {@code bag} in slot 20, digging off. */
    private static ClientRig pit(Game game, Client client, Player player, Plot plot, ItemStack hand, ItemStack bag) {
        plot.fill(-4, 0, -4, 4, 2, 4, Blocks.STONE);
        plot.fill(0, 1, 0, 0, 2, 0, Blocks.AIR);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), -90f);
        ItemStack[] slots = new ItemStack[BAG_SLOT + 1];
        java.util.Arrays.fill(slots, ItemStack.EMPTY);
        slots[0] = hand;
        slots[BAG_SLOT] = bag;
        rig.hold(slots);
        rig.settings().set(Map.of("allowBreak", false, "allowPlace", true, "navigatorHoldLastNodeUntilStanding", true));
        rig.sync(20);
        return rig;
    }

    /** How a climb ended, and its action, whose result says what it placed. */
    private record Climbed(ClientRig.End end, String actionId) {}

    /** What the action {@code id} ended with. */
    private static Responses.ActionSnapshot<Object> ending(Client client, String id) {
        return client.api(WaitBlockingApi::of).result(new WaitContracts.ActionQuery(id))
                        instanceof WaitContracts.ActionReply reply
                ? reply.action()
                : null;
    }

    /** Walk to the rim two cells east of the pit, under {@code route}. */
    private static Climbed climb(ClientRig rig, Plot plot, Optional<RouteContracts.Route> route) {
        return climb(rig, Targets.block(plot.at(2, 3, 0)), route);
    }

    /** Walk to {@code target} under {@code route}. */
    private static Climbed climb(ClientRig rig, GotoContracts.Target target, Optional<RouteContracts.Route> route) {
        String id = Calls.started(
                        "goto " + target,
                        rig.tasks()
                                .goTo(new GotoContracts.Params(
                                        SELF,
                                        Optional.of(target),
                                        false,
                                        route,
                                        Optional.empty(),
                                        false,
                                        Optional.empty(),
                                        false,
                                        0)))
                .actionId();
        return new Climbed(rig.awaitIdle(WALK_TICKS, null), id);
    }

    private static boolean onTop(ClientRig rig, Plot plot) {
        BlockPos rim = plot.at(0, 3, 0);
        return rig.onServer(p -> p.getY() >= rim.getY() - 0.05);
    }
}

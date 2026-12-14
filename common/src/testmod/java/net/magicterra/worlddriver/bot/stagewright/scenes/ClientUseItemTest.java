package net.magicterra.worlddriver.bot.stagewright.scenes;

import static net.magicterra.worlddriver.api.methods.shared.Responses.SELF;

import java.util.Optional;
import java.util.Set;
import net.magicterra.stagewright.test.Client;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Player;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Requires;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.interact.InteractBlockingApi;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.Calls;
import net.magicterra.worlddriver.bot.stagewright.kit.ClientRig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A held use on the client's real player uses the item itself, whatever the crosshair rests on. The use key goes
 * through vanilla's crosshair pass, which clicked the furnace in front of a hungry player on every press, so food in
 * hand was never eaten.
 */
@Scene("wd.clientScenes")
@Requires(Requires.Capability.CLIENT)
@ResourceLock(ClientWalk.PLAYER)
class ClientUseItemTest {

    private static final int HOLD_TICKS = 100;

    /** Long enough for the whole hold, so the call answers with how it ended. */
    private static final int AWAIT_MS = 15_000;

    @Test
    void clientEatsWithAFurnaceUnderTheCrosshair(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 8, y = 8, z = 8) Plot plot) {
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        plot.place(0, 1, -1, Blocks.FURNACE);
        BlockPos feet = plot.at(0, 1, 0);
        ClientRig rig = ClientRig.adopt(game, client, player, feet, 180f);
        rig.hold(ItemStack.EMPTY, new ItemStack(Items.MUTTON, 11));
        rig.onServer(p -> {
            p.getFoodData().setFoodLevel(6);
            p.getFoodData().setSaturation(0f);
            // Looking down onto the furnace's top, as a player standing beside one does.
            p.teleportTo(p.serverLevel(), feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, Set.of(), 180f, 46f);
            return null;
        });
        rig.sync(20);
        Responses.ActionSnapshot<InteractContracts.HeldUse> ended = Calls.started(
                "hold use with mutton",
                client.api(InteractBlockingApi::of)
                        .useItem(new InteractContracts.UseParams(
                                SELF,
                                Optional.of("minecraft:mutton"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                InteractContracts.Hand.MAIN,
                                false,
                                false,
                                Optional.of(new InteractContracts.Hold(Optional.of(HOLD_TICKS), true, false)),
                                AWAIT_MS)));
        int food = rig.onServer(p -> p.getFoodData().getFoodLevel());
        game.check(
                ended instanceof Responses.Succeeded<InteractContracts.HeldUse> done
                        && done.result().ended() == InteractContracts.HoldEnd.CONSUMED,
                "the hold did not end on eating: " + ended);
        game.check(food > 6, "the mutton was not eaten: food " + food);
    }

    /**
     * A bucket clicked on a block from the client's real player: the block passes on the click, and the bucket's own
     * use scoops the source there and then pours against the face clicked, with the server agreeing on both.
     */
    @Test
    void clientBucketClickedOnABlockScoopsAndPours(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 8, y = 8, z = 8) Plot plot) {
        plot.fill(-3, -1, -3, 3, 0, 3, Blocks.STONE);
        plot.place(1, 0, 0, Blocks.WATER);
        BlockPos pool = plot.at(1, 0, 0);
        BlockPos floor = plot.at(-1, 0, 0);
        ClientRig rig = ClientRig.adopt(game, client, player, plot.at(0, 1, 0), 180f);
        rig.hold(new ItemStack(Items.BUCKET));
        rig.sync(20);

        String scooped = clickTop(client, "minecraft:bucket", pool);
        rig.sync(10);
        game.check(scooped.endsWith(" minecraft:water_bucket"), "the bucket did not fill from the pool: " + scooped);
        game.check(
                rig.onServer(p -> p.serverLevel().getBlockState(pool).isAir()),
                "the server still has the source in the pool");

        String poured = clickTop(client, "minecraft:water_bucket", floor);
        rig.sync(10);
        game.check(poured.endsWith(" minecraft:bucket"), "the bucket did not empty onto the floor: " + poured);
        game.check(
                rig.onServer(p -> p.serverLevel().getBlockState(floor.above()).is(Blocks.WATER)),
                "the server has no water on the face clicked");
    }

    /**
     * A bed clicked onto the floor in front of the client's real player, by a use that first turned the player round to
     * it, lies the way the player turned. The server takes the facing from its own copy of the rotation, which learnt
     * of the turn only after the click, and laid the bed with its head in the player's own cell.
     */
    @Test
    void clientBedPlacedAfterTheUseTurnedLiesTheWayItTurned(
            Game game, Client client, Player player, @Plot.Centered @Plot.Size(x = 8, y = 8, z = 8) Plot plot) {
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        BlockPos feet = plot.at(0, 1, 0);
        BlockPos floor = plot.at(1, 0, 0);
        Direction toward =
                Direction.getNearest((double) floor.getX() - feet.getX(), 0.0, (double) floor.getZ() - feet.getZ());
        ClientRig rig =
                ClientRig.adopt(game, client, player, feet, toward.getOpposite().toYRot());
        rig.hold(new ItemStack(Items.WHITE_BED));
        rig.sync(20);

        String placed = clickTop(client, "minecraft:white_bed", floor);
        rig.sync(10);
        BlockState foot = rig.onServer(p -> p.serverLevel().getBlockState(floor.above()));
        game.check(
                foot.getBlock() instanceof BedBlock
                        && foot.getValue(BedBlock.PART) == BedPart.FOOT
                        && foot.getValue(BedBlock.FACING) == toward,
                "the bed does not lie " + toward + " from the cell clicked: " + foot + " after " + placed);
    }

    /** Turns to the top of {@code cell} and clicks it with {@code item}: the result and what the hand holds after. */
    private static String clickTop(Client client, String item, BlockPos cell) {
        Responses.ActionResponse<InteractContracts.HeldUse> answer = client.api(InteractBlockingApi::of)
                .useItem(new InteractContracts.UseParams(
                        SELF,
                        Optional.of(item),
                        Optional.of(new CommonTypes.BlockPosition(cell.getX(), cell.getY(), cell.getZ())),
                        Optional.empty(),
                        Optional.of(InteractContracts.Face.UP),
                        InteractContracts.Hand.MAIN,
                        true,
                        false,
                        Optional.empty(),
                        0));
        return answer instanceof Responses.Used used ? used.result() + " " + used.holding() : String.valueOf(answer);
    }
}

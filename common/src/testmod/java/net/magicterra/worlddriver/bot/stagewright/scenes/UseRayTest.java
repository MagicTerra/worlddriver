package net.magicterra.worlddriver.bot.stagewright.scenes;

import static org.junit.jupiter.api.Assertions.fail;

import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.bot.stagewright.kit.SceneBot;
import net.magicterra.worlddriver.bot.stagewright.kit.Settings;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * An empty bucket's use casts a ray that only a fluid source stops. Aimed through flowing water at the stone under it,
 * the click does nothing, and the answer has to say why: the ray passed the flowing water and hit the stone. That is
 * the case a caller standing in a stream cannot tell from "aimed wrong".
 */
@Scene("wd.scenes")
class UseRayTest {

    @Test
    void serverBucketRaySaysItPassedFlowingWater(Game game, @Plot.Centered Plot plot) {
        plot.fill(-3, 0, -3, 3, 0, 3, Blocks.STONE);
        Settings.pin(game).set("navigatorDebug", false);
        SceneBot bot = SceneBot.spawn(game, plot.at(0, 1, 0));
        bot.give(Items.BUCKET, 1);
        BlockPos water = plot.at(2, 1, 0);
        BlockPos floor = plot.at(2, 0, 0);
        Responses.Used through = game.onServer(s -> {
            if (!bot.hold(Items.BUCKET)) {
                fail("rig broken: the bot cannot hold its bucket");
            }
            ServerLevel level = bot.level();
            level.setBlock(water, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 2), 2);
            bot.player().lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(floor));
            return bot.useInAir();
        });
        if (through == null
                || through.result() != InteractContracts.Interaction.PASS
                        && through.result() != InteractContracts.Interaction.FAIL
                || through.ray().isEmpty()
                || through.ray().get().passed().isEmpty()
                || through.ray().get().passed().get().source()
                || through.ray().get().hit().isEmpty()
                || !"minecraft:stone".equals(through.ray().get().hit().get().block())
                || through.why().isEmpty()
                || !through.why().get().contains("flowing")
                || through.eye().isEmpty()) {
            fail("an empty bucket aimed through flowing water should fail, naming the flowing water it passed and the"
                    + " stone it hit: " + through);
        }
        Responses.Used source = game.onServer(s -> {
            bot.level().setBlock(water, Blocks.WATER.defaultBlockState(), 2);
            bot.player().lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(floor));
            return bot.useInAir();
        });
        if (source == null
                || !"minecraft:water_bucket".equals(source.holding())
                || source.ray().isEmpty()
                || source.ray().get().hit().isEmpty()
                || source.ray().get().hit().get().fluid().isEmpty()
                || !source.ray().get().hit().get().fluid().get().source()) {
            fail("an empty bucket aimed at a water source should fill, its ray naming the source: " + source);
        }
    }
}

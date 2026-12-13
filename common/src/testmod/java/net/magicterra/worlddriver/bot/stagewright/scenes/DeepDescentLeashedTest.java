package net.magicterra.worlddriver.bot.stagewright.scenes;

import java.util.Optional;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Scene;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts;
import org.junit.jupiter.api.Test;

/** {@link DeepDescentTest}'s walk on a hard leash round the column beside the pocket, in a fresh copy of its world. */
@Scene("wd.deepDescentLeashed")
class DeepDescentLeashedTest {

    @Test
    void aDeepLevelGotoDigsDownInsideAHardLeash(Game game) {
        RouteContracts.Leash leash = new RouteContracts.Leash(
                new RouteContracts.ColumnAnchor(DeepDescentTest.START.getX() + 1, DeepDescentTest.START.getZ()),
                1.5,
                true,
                20);
        DeepDescentTest.assertDescends(
                game, DeepDescentTest.route(Optional.of(leash), RouteContracts.Risk.NORMAL), "leashed");
    }
}

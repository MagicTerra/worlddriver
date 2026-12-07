package net.magicterra.worlddriver.bot.behavior;

import net.magicterra.worlddriver.bot.control.Locomotor;
import net.magicterra.worlddriver.bot.control.Navigator;
import net.magicterra.worlddriver.bot.control.NavigatorSettings;
import net.magicterra.worlddriver.bot.rules.Goal;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.observe.CellText;
import net.minecraft.core.BlockPos;

/** Runs from a position until the bot is at least the minimum distance away. */
public final class RunAwayProcess implements BotProcess, Navigating {
    private final BlockPos from;

    private final int minDist;

    private final Navigator navigator;

    private String failure;

    @Override
    public Navigator navigator() {
        return navigator;
    }

    /** Creates a flee from {@code from} to at least {@code minDist} blocks away. */
    public RunAwayProcess(BlockPos from, int minDist) {
        this.from = from;
        this.minDist = minDist;
        this.navigator = new Navigator(NavigatorSettings.named("runAway"));
        navigator.start(new Goal.RunAway(from, minDist));
    }

    @Override
    public String kind() {
        return "runAway";
    }

    @Override
    public void attach(BotState st) {
        st.runAway.beginRun("runAway from=" + CellText.of(from) + " minDist=" + minDist, from);
    }

    @Override
    public boolean tick(Body a, WorldView w, BotState st) {
        // Flee-context: mark this frame as an active flee BEFORE the Navigator runs
        // its A* search, so PlayerWorldView.beginSearch snapshots fleeSearch=true
        // and boosts water/ledge danger (no diving into water / off a cliff while
        // running). Cleared at the start of each bot tick.
        w.signals().fleeing = true;
        BotState.ProcessSlot s = st.runAway;
        Locomotor.Status step = navigator.tick(a, w);
        s.pathLen = navigator.pathLen();
        s.pathStep = navigator.pathStep();
        if (step == Locomotor.Status.MOVING) {
            return false;
        }
        if (step == Locomotor.Status.FAILED) {
            s.lastError = navigator.result().reason();
        }
        s.reset();
        failure = navigator.result().reason();
        return true;
    }

    @Override
    public String failure() {
        return failure;
    }
}

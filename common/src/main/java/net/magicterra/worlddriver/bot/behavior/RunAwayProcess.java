package net.magicterra.worlddriver.bot.behavior;

import net.magicterra.worlddriver.bot.control.Locomotor;
import net.magicterra.worlddriver.bot.control.Navigator;
import net.magicterra.worlddriver.bot.control.NavigatorSettings;
import net.magicterra.worlddriver.bot.rules.Goal;
import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.observe.CellText;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/** Runs from a position, or from an entity wherever it goes, until the bot is at least the minimum distance away. */
public final class RunAwayProcess implements BotProcess, Navigating {
    /**
     * Blocks the entity run from may move before the run is aimed away from where it now is. A route is planned from
     * its cell, so a step or two of a chaser leaves the plan sound, and re-aiming each tick would throw away searches.
     */
    private static final int REAIM_BLOCKS = 3;

    /** The entity run from, or -1 for a fixed position. */
    private final int entityId;

    private final int minDist;

    private final Navigator navigator;

    /** The cell run from: fixed, or the entity's cell when the run was last aimed. */
    private BlockPos from;

    /** Where the entity was last seen, to measure the end against once it is gone. */
    private BlockPos lastSeen;

    private boolean gone;

    private double endDistance = -1;

    private String failure;

    @Override
    public Navigator navigator() {
        return navigator;
    }

    /** Creates a flee from {@code from} to at least {@code minDist} blocks away. */
    public RunAwayProcess(BlockPos from, int minDist) {
        this(from, -1, minDist);
    }

    /**
     * Creates a flee from the entity {@code entityId}, now in the cell {@code from}, until it is {@code minDist} blocks
     * from wherever it then is, or gone; a negative id runs from the fixed cell.
     */
    public RunAwayProcess(BlockPos from, int entityId, int minDist) {
        this.from = from;
        this.lastSeen = from;
        this.entityId = entityId;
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
        String what = entityId >= 0 ? "entity=" + entityId : "from=" + CellText.of(from);
        st.runAway.beginRun("runAway " + what + " minDist=" + minDist, from);
    }

    @Override
    public boolean tick(Body a, WorldView w, BotState st) {
        // Flee-context: mark this frame as an active flee BEFORE the Navigator runs
        // its A* search, so PlayerWorldView.beginSearch snapshots fleeSearch=true
        // and boosts water/ledge danger (no diving into water / off a cliff while
        // running). Cleared at the start of each bot tick.
        w.signals().fleeing = true;
        BotState.ProcessSlot s = st.runAway;
        LivingEntity self = a.entity();
        if (entityId >= 0 && followChaser(self)) {
            s.reset();
            return true;
        }
        Locomotor.Status step = navigator.tick(a, w);
        s.pathLen = navigator.pathLen();
        s.pathStep = navigator.pathStep();
        if (step == Locomotor.Status.MOVING) {
            return false;
        }
        if (entityId >= 0 && step != Locomotor.Status.FAILED) {
            // The walk ended minDist from where the chaser was, and it followed: run on from where it is now, which
            // the body is nearer than minDist to, or the chaser check above would have ended the run.
            from = lastSeen;
            navigator.retarget(new Goal.RunAway(from, minDist));
            return false;
        }
        if (step == Locomotor.Status.FAILED) {
            s.lastError = navigator.result().reason();
        }
        endDistance = distance(self, lastSeen);
        s.reset();
        failure = navigator.result().reason();
        return true;
    }

    /**
     * Reads the chaser: true once it is gone or {@code minDist} away, which ends the run; otherwise aims the run away
     * from its cell when it has moved {@link #REAIM_BLOCKS} from where the run was last aimed.
     */
    private boolean followChaser(LivingEntity self) {
        Entity chaser = self.level().getEntity(entityId);
        if (chaser == null || !chaser.isAlive()) {
            gone = true;
            endDistance = distance(self, lastSeen);
            return true;
        }
        lastSeen = chaser.blockPosition();
        // Cell to cell, the measure the walk's goal reaches: measured between exact positions, a body that had reached
        // a cell minDist away could still be most of a block short, and each arrival re-aimed the same reached goal
        // without moving or ending.
        if (self.blockPosition().distSqr(lastSeen) >= (long) minDist * minDist) {
            endDistance = self.position().distanceTo(chaser.position());
            return true;
        }
        if (lastSeen.distSqr(from) >= REAIM_BLOCKS * REAIM_BLOCKS) {
            from = lastSeen;
            navigator.retarget(new Goal.RunAway(from, minDist));
        }
        return false;
    }

    private static double distance(LivingEntity self, BlockPos cell) {
        return self.position().distanceTo(cell.getBottomCenter());
    }

    @Override
    public String failure() {
        return failure;
    }

    /** The cell run from: fixed, or where the entity was last seen. */
    public BlockPos from() {
        return entityId >= 0 ? lastSeen : from;
    }

    /** Blocks between the body and what it ran from when the run ended; -1 before it ends. */
    public double endDistance() {
        return endDistance;
    }

    /** Whether the entity run from was gone before the distance was reached. */
    public boolean gone() {
        return gone;
    }
}

package net.magicterra.worlddriver.bot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.magicterra.worlddriver.api.action.ActionHandle;
import net.magicterra.worlddriver.api.game.Mover;
import net.magicterra.worlddriver.api.game.Positions;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts.Travel;
import net.magicterra.worlddriver.api.methods.bot.GotoContracts.Trip;
import net.magicterra.worlddriver.api.methods.bot.MoveContracts;
import net.magicterra.worlddriver.api.methods.bot.RouteContracts.Route;
import net.magicterra.worlddriver.api.methods.shared.Responses.RefusalReason;
import net.magicterra.worlddriver.bot.behavior.BotProcess;
import net.magicterra.worlddriver.bot.behavior.Intent;
import net.magicterra.worlddriver.bot.behavior.IntentProcess;
import net.magicterra.worlddriver.bot.behavior.Navigating;
import net.magicterra.worlddriver.bot.behavior.RouteEvents;
import net.magicterra.worlddriver.bot.rules.Goal;
import net.magicterra.worlddriver.game.body.BlockEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * What a goto starts on a body: the walk under the route, or the flight a {@code fly} route asks for. Shared by
 * {@code self} and the named bots; the preview and {@code planId} variants are the client's planner and stay with it.
 *
 * <p>No client type here, for the reason {@link GoalResolver} gives.
 */
public final class GotoOrders {
    /** The most placed or dug blocks a result lists. */
    private static final int EDITS_LISTED = 256;

    private GotoOrders() {}

    /** What a goto request turns into: a process to start, a launch beside the held one, or a refusal. */
    public sealed interface Order permits Start, Launch, Refuse {}

    /** A process to start on the body, with the {@code trip} it reports, read when it ends. */
    public record Start(BotProcess process, Supplier<Trip> trip) implements Order {}

    /**
     * The trip {@code process} walking {@code self} reports: these fields, the blocks {@code self} placed and broke
     * from now until the supplier is read, and where it then stands.
     */
    public static Supplier<Trip> trip(
            LivingEntity self,
            BotProcess process,
            String goal,
            int via,
            Travel travel,
            Optional<GotoContracts.Adoption> plan) {
        Edits edits = Edits.from(self);
        return () -> new Trip(
                goal,
                via,
                travel,
                plan,
                edits.placed(),
                edits.dug(e -> true),
                Positions.position(self.blockPosition()),
                process instanceof Navigating n && n.navigator().result().goalSnapped());
    }

    /** Where {@code body}'s logs of placed and broken blocks stood when an order started. */
    public record Edits(LivingEntity body, long placedMark, long brokenMark) {
        /** {@code body}'s logs as they stand now. */
        public static Edits from(LivingEntity body) {
            return new Edits(body, BlockEdits.PLACED.mark(body), BlockEdits.BROKEN.mark(body));
        }

        /** What the body placed since, as a result lists it. */
        public List<GotoContracts.BlockAt> placed() {
            return listed(BlockEdits.PLACED.since(body, placedMark, EDITS_LISTED), e -> true);
        }

        /** What the body broke since and {@code keep} lets through, as a result lists it. */
        public List<GotoContracts.BlockAt> dug(Predicate<BlockEdits.Edit> keep) {
            return listed(BlockEdits.BROKEN.since(body, brokenMark, Integer.MAX_VALUE), keep);
        }

        /**
         * What the body broke since, as a result lists it, keeping those {@code keep} lets through given whether the
         * break took out a block the body had placed itself ({@link #ownBreaks}).
         */
        public List<GotoContracts.BlockAt> dug(BiPredicate<BlockEdits.Edit, Boolean> keep) {
            List<BlockEdits.Edit> broken = BlockEdits.BROKEN.since(body, brokenMark, Integer.MAX_VALUE);
            boolean[] own = ownBreaks(broken.stream().map(BlockEdits.Edit::pos).toList());
            List<BlockEdits.Edit> kept = new ArrayList<>();
            for (int i = 0; i < broken.size(); i++) {
                if (keep.test(broken.get(i), own[i])) {
                    kept.add(broken.get(i));
                }
            }
            return listed(kept, e -> true);
        }

        /**
         * For each of {@code broken}, oldest first, whether it took out a block the body had placed since: at a cell
         * placed in k times, the last k breaks there. Only a cell's first break can be of the block that stood there
         * before, every later one following a placement; by position alone a trunk's own column, cut and then built up
         * again, lost the logs cut from it.
         */
        public boolean[] ownBreaks(List<BlockPos> broken) {
            Map<BlockPos, Integer> placedTimes = new HashMap<>();
            for (BlockEdits.Edit e : BlockEdits.PLACED.since(body, placedMark, Integer.MAX_VALUE)) {
                placedTimes.merge(e.pos(), 1, Integer::sum);
            }
            Map<BlockPos, Integer> brokenTimes = new HashMap<>();
            for (BlockPos pos : broken) {
                brokenTimes.merge(pos, 1, Integer::sum);
            }
            Map<BlockPos, Integer> seen = new HashMap<>();
            boolean[] own = new boolean[broken.size()];
            for (int i = 0; i < broken.size(); i++) {
                BlockPos pos = broken.get(i);
                int index = seen.merge(pos, 1, Integer::sum) - 1;
                own[i] = index >= brokenTimes.get(pos) - placedTimes.getOrDefault(pos, 0);
            }
            return own;
        }

        private static List<GotoContracts.BlockAt> listed(
                List<BlockEdits.Edit> edits, Predicate<BlockEdits.Edit> keep) {
            List<GotoContracts.BlockAt> out = edits.stream()
                    .filter(keep)
                    .map(e -> new GotoContracts.BlockAt(Positions.position(e.pos()), e.block()))
                    .toList();
            return out.size() <= EDITS_LISTED ? out : List.copyOf(out.subList(out.size() - EDITS_LISTED, out.size()));
        }
    }

    /** Work beside the held process, a preview: {@code launcher} takes the admitted action and ends it. */
    public record Launch(Consumer<ActionHandle> launcher) implements Order {}

    /** A valid request this body or world cannot take now; nothing starts. */
    public record Refuse(RefusalReason reason, String message) implements Order, Resolution {}

    /** The resolved goal and route of a request, or why it cannot be resolved now. */
    public sealed interface Resolution permits Resolved, Refuse {}

    /** A resolved request: the {@code goal} to walk to and the parsed route conditions. */
    public record Resolved(Goal goal, RouteParams.Parsed route) implements Resolution {}

    /** Resolve on the body's thread. */
    public static Resolution resolve(
            GotoContracts.Params p,
            LivingEntity self,
            Map<String, BlockPos> waypoints,
            Function<String, Entity> nearestOfType) {
        RouteParams.Parsed route = RouteParams.parse(p.route().orElse(Route.NONE));
        if (route.requireTool() != null) {
            if (!(self instanceof Player player)) {
                return new Refuse(
                        RefusalReason.UNSUPPORTED_CAPABILITY,
                        "route.requireTool reads an inventory, and this body has none");
            }
            if (!GotoGoalResolver.carries(player, route.requireTool())) {
                return new Refuse(
                        RefusalReason.UNSUPPORTED_CAPABILITY, "required tool not in inventory: " + route.requireTool());
            }
        }
        Goal goal;
        try {
            goal = GotoGoalResolver.resolve(p.target().orElseThrow(), p.invert(), self, waypoints, nearestOfType);
        } catch (GotoGoalResolver.Unavailable e) {
            return new Refuse(RefusalReason.INVALID_WORLD_TARGET, e.getMessage());
        }
        return new Resolved(goal, route);
    }

    /** The goals in walking order: each via cell within one block, then the goal. */
    public static List<Goal> targets(Resolved r) {
        List<Goal> targets = new ArrayList<>();
        for (BlockPos v : r.route().via()) {
            targets.add(new Goal.Near(v, 1));
        }
        targets.add(r.goal());
        return targets;
    }

    /** Walk, fly when the route says so, or hand the trip to the entity's own mover when it has one. */
    public static Order start(Resolved r, LivingEntity self, RouteEvents.Emitter events) {
        if (r.route().fly()) {
            return fly(r.goal(), self);
        }
        RouteParams.Parsed route = r.route();
        Optional<Mover> mover = MobBot.moverOf(self);
        if (mover.isPresent() && MoverProcess.covers(targets(r))) {
            MoverProcess moved = new MoverProcess(mover.get(), targets(r));
            return new Start(
                    moved, trip(self, moved, r.goal().toString(), route.via().size(), Travel.MOVER, Optional.empty()));
        }
        IntentProcess walk = new IntentProcess(
                new Intent(
                        targets(r),
                        route.profile().bias(),
                        route.profile().capability(),
                        route.profile().constraints(),
                        route.entityLeash()),
                events);
        return new Start(
                walk, trip(self, walk, r.goal().toString(), route.via().size(), Travel.WALK, Optional.empty()));
    }

    /**
     * {@code mc.bot.elytraFly}'s order for the goal's cell, walking there when the body wears no usable elytra. The
     * contract already turned away targets with no cell.
     */
    private static Order fly(Goal goal, LivingEntity self) {
        BlockPos target = goal.targetPos();
        if (target == null) {
            return new Refuse(
                    RefusalReason.INVALID_WORLD_TARGET, "flying needs a target cell, and " + goal + " has none");
        }
        MoveContracts.ElytraParams flight = new MoveContracts.ElytraParams(
                BotRegistry.SELF,
                Optional.of(Positions.position(target)),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                40,
                Optional.empty(),
                3.0,
                true,
                1,
                false,
                0);
        return switch (VerbOrders.elytraFly(flight, self)) {
            case VerbOrders.Refuse<?> r -> new Refuse(r.reason(), r.message());
            case VerbOrders.Start<?> s ->
                new Start(
                        s.process(),
                        trip(
                                self,
                                s.process(),
                                goal.toString(),
                                0,
                                s.process() instanceof IntentProcess ? Travel.WALK_WITHOUT_ELYTRA : Travel.FLY,
                                Optional.empty()));
        };
    }
}

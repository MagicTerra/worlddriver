package net.magicterra.worlddriver.application;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.magicterra.worlddriver.api.call.ApiTimers;
import net.magicterra.worlddriver.api.call.CallContext;
import net.magicterra.worlddriver.api.game.Positions;
import net.magicterra.worlddriver.api.methods.interact.InteractApi;
import net.magicterra.worlddriver.api.methods.interact.InteractApiBinding;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts.LookOutcome;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts.LookParams;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts.Looked;
import net.magicterra.worlddriver.api.methods.interact.InteractContracts.OnEntity;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.NoParams;
import net.magicterra.worlddriver.api.methods.shared.Responses.ActionResponse;
import net.magicterra.worlddriver.api.methods.shared.Responses.ImmediateResponse;
import net.magicterra.worlddriver.api.methods.shared.Responses.RefusalReason;
import net.magicterra.worlddriver.api.methods.shared.Responses.Refused;
import net.magicterra.worlddriver.api.methods.shared.Responses.Used;
import net.magicterra.worlddriver.api.registry.ApiMethod;
import net.magicterra.worlddriver.bot.BotApi;
import net.magicterra.worlddriver.bot.BotHooks;
import net.magicterra.worlddriver.bot.BotRegistry;
import net.magicterra.worlddriver.bot.VerbOrders;
import net.magicterra.worlddriver.config.GameConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * The verbs that act within the call, on {@code self} through {@link BotApi} and on a named bot through
 * {@link BodyInteractions}.
 */
final class InteractService implements InteractApi {
    /**
     * How many times, {@link #SETTLE_MS} apart, a use on an entity rereads the vehicle and screen the server answers
     * with.
     */
    private static final int SETTLE_READS = 6;

    private static final long SETTLE_MS = 50;

    private final BodyTaskStarter actions;

    InteractService(BodyTaskStarter actions) {
        this.actions = actions;
    }

    List<ApiMethod<?, ?>> methods() {
        return InteractApiBinding.methods(this);
    }

    @Override
    public CompletionStage<ImmediateResponse> attackEntity(InteractContracts.AttackParams p, CallContext ctx) {
        return actions.within(
                p.bot(),
                ctx,
                r -> r,
                (bot, self) -> bot.attackEntity(p),
                host -> BodyInteractions.attackEntity(host, p));
    }

    @Override
    public CompletionStage<ImmediateResponse> equip(InteractContracts.EquipParams p, CallContext ctx) {
        p.slots()
                .ifPresent(slots -> slots.forEach((slot, id) ->
                        BotTaskService.requireRegistered(BuiltInRegistries.ITEM, "item", "/slots/" + slot, id)));
        return actions.within(BotRegistry.SELF, ctx, r -> r, (bot, self) -> bot.equip(p), host -> {
            throw new IllegalStateException("equip is self's alone");
        });
    }

    @Override
    public CompletionStage<ImmediateResponse> respawn(NoParams p, CallContext ctx) {
        // Not through within(): that refuses a dead body, the one body this is for.
        BotApi bot = BotHooks.impl();
        if (bot == null) {
            return CompletableFuture.completedFuture(
                    new Refused<>(RefusalReason.BOT_UNAVAILABLE, "there is no client here to respawn"));
        }
        return bot.clientHop().submit(bot::respawn, ctx);
    }

    @Override
    public CompletionStage<ActionResponse<LookOutcome>> lookAt(LookParams p, CallContext ctx) {
        if (p.hold().isPresent()) {
            return actions.start(
                    p.bot(), p.awaitMs(), false, ctx, body -> BotTaskService.plan(VerbOrders.holdLook(p, body)));
        }
        if (GameConfig.smoothLook) {
            return actions.start(p.bot(), p.awaitMs(), false, ctx, body -> {
                float[] aim = BodyInteractions.aim(body, p);
                if (aim.length == 0) {
                    return new BodyTaskStarter.Refuse<>(
                            RefusalReason.INVALID_WORLD_TARGET, BodyInteractions.noEntity(p));
                }
                BlockPos track = p.pos().map(Positions::blockPos).orElse(null);
                return BodyTaskStarter.Start.<LookOutcome>reporting(
                        VerbOrders.look(track, aim[0], aim[1]), new Looked(aim[0], aim[1]));
            });
        }
        return actions.<ActionResponse<LookOutcome>, LookOutcome>within(
                p.bot(),
                ctx,
                r -> r,
                (bot, self) -> BodyInteractions.turn(self, p),
                host -> BodyInteractions.turn(host.entity(), p));
    }

    @Override
    public CompletionStage<ImmediateResponse> holdItem(InteractContracts.HoldParams p, CallContext ctx) {
        BotTaskService.requireRegistered(BuiltInRegistries.ITEM, "item", "/item", p.item());
        return actions.within(
                p.bot(), ctx, r -> r, (bot, self) -> bot.holdItem(p), host -> BodyInteractions.holdItem(host, p));
    }

    /**
     * A hold is an action like any body task. On {@code self}, a click on an entity rereads the vehicle and screen
     * until they change or the reads run out: the server mounts or opens the menu on a later tick, and the client
     * applies it on another.
     */
    @Override
    public CompletionStage<ActionResponse<InteractContracts.HeldUse>> useItem(
            InteractContracts.UseParams p, CallContext ctx) {
        p.item().ifPresent(id -> BotTaskService.requireRegistered(BuiltInRegistries.ITEM, "item", "/item", id));
        if (p.hold().isPresent()) {
            InteractContracts.Hold hold = p.hold().get();
            return actions.start(
                    p.bot(),
                    p.awaitMs(),
                    false,
                    ctx,
                    body -> BotTaskService.plan(VerbOrders.holdUse(p.item(), hold, body)));
        }
        CompletionStage<ImmediateResponse> used = actions.within(
                p.bot(), ctx, r -> r, (bot, self) -> bot.useItem(p), host -> BodyInteractions.useItem(host, p));
        if (BotRegistry.isSelf(p.bot())) {
            used = used.thenCompose(r -> r instanceof Used u && u.on() instanceof OnEntity before
                    ? settle(BotHooks.impl(), u, before, 0, ctx)
                    : CompletableFuture.completedFuture(r));
        }
        return used.thenApply(InteractService::asAction);
    }

    /** A click answers {@code done} or refused, both of which an action's answer also is. */
    private static ActionResponse<InteractContracts.HeldUse> asAction(ImmediateResponse r) {
        return switch (r) {
            case Used u -> u;
            case Refused<?> no -> new Refused<>(no.reason(), no.message(), no.unready());
            default -> throw new IllegalStateException("a click answered " + r);
        };
    }

    private static CompletionStage<ImmediateResponse> settle(
            BotApi bot, Used used, OnEntity before, int read, CallContext ctx) {
        CompletableFuture<ImmediateResponse> out = new CompletableFuture<>();
        ApiTimers.schedule(
                () -> bot.clientHop().submit(() -> bot.afterUse(before), ctx).whenComplete((now, t) -> {
                    if (t != null) {
                        out.complete(used);
                        return;
                    }
                    Used latest = new Used(
                            used.hand(),
                            used.item(),
                            used.holding(),
                            used.result(),
                            now,
                            used.why(),
                            used.eye(),
                            used.ray());
                    boolean changed = !now.riding().equals(before.riding())
                            || !now.screen().equals(before.screen());
                    if (changed || read + 1 >= SETTLE_READS) {
                        out.complete(latest);
                    } else {
                        settle(bot, latest, before, read + 1, ctx).thenAccept(out::complete);
                    }
                }),
                read == 0 ? 0 : SETTLE_MS);
        return out;
    }
}

package net.magicterra.worlddriver.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import net.magicterra.worlddriver.api.call.CallContext;
import net.magicterra.worlddriver.api.game.Positions;
import net.magicterra.worlddriver.api.methods.query.QueryApi;
import net.magicterra.worlddriver.api.methods.query.QueryApiBinding;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.Blocks;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.Entities;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityField;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityFilter;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityRow;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityRows;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.Query;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.Rows;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.Point;
import net.magicterra.worlddriver.api.registry.ApiMethod;
import net.magicterra.worlddriver.api.thread.ServerThreadHop;
import net.magicterra.worlddriver.application.client.ClientDriverApi;
import net.magicterra.worlddriver.application.client.ClientHooks;
import net.magicterra.worlddriver.bot.BotApi;
import net.magicterra.worlddriver.bot.BotHooks;
import net.magicterra.worlddriver.game.observe.RegistryIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;

/**
 * {@code mc.query}. The server scans the level the query names, the overworld by default, on the server thread; a
 * client JVM with no server attached (joined to a remote server) scans its own world through
 * {@link ClientQueryFallback}, on the client thread.
 */
final class QueryService implements QueryApi {
    private final DriverApplication app;

    QueryService(DriverApplication app) {
        this.app = app;
    }

    List<ApiMethod<?, ?>> methods() {
        return QueryApiBinding.methods(this);
    }

    @Override
    public CompletionStage<Rows> query(Query q, CallContext ctx) {
        if (app.server == null) {
            BotApi bot = BotHooks.impl();
            ClientDriverApi c = ClientHooks.impl();
            if (bot != null && c != null) {
                return bot.clientHop().submit(() -> ClientQueryFallback.query(c, q), ctx);
            }
        }
        ServerLevel level = app.level(q.dimension());
        ServerThreadHop hop = app.serverHop();
        if (hop == null) {
            throw new IllegalStateException("DriverApplication not attached to a server");
        }
        return switch (q) {
            case Blocks b -> {
                BlockQuery blocks = BlockQuery.of(b);
                BlockPos center = b.center().map(Positions::blockPos).orElse(DriverApplication.ORIGIN);
                yield hop.<Rows>submit(() -> blocks.scan(level, center.getX(), center.getY(), center.getZ()), ctx);
            }
            case Entities e -> {
                BlockPos center = e.center().map(Positions::blockPos).orElse(DriverApplication.ORIGIN);
                yield hop.<Rows>submit(() -> nearest(entities(level, center, e), e), ctx);
            }
        };
    }

    /**
     * The {@code limit} nearest of full rows, projected to the selection. Every row carries its distance until here:
     * both the server scan and the client one measure it.
     */
    static EntityRows nearest(List<EntityRow> rows, Entities q) {
        List<EntityRow> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingDouble(r -> r.distance().orElse(Double.MAX_VALUE)));
        List<EntityRow> out = new ArrayList<>();
        for (EntityRow r : sorted.subList(0, Math.min(q.limit(), sorted.size()))) {
            out.add(select(r, q.select()));
        }
        return new EntityRows(out, sorted.size() > q.limit() ? Optional.of(true) : Optional.empty());
    }

    /** Server thread: every entity overlapping the cube of cells around the center cell, every field filled. */
    private static List<EntityRow> entities(ServerLevel level, BlockPos center, Entities q) {
        EntityFilter f = q.filter();
        String wantType = f.type().map(RegistryIds::qualified).orElse(null);
        List<EntityRow> out = new ArrayList<>();
        for (Entity e : level.getEntities((Entity) null, new AABB(center).inflate(f.inRadius()))) {
            if (f.isHostile().isPresent() && f.isHostile().get() != (e instanceof Enemy)) {
                continue;
            }
            // is_living keeps health-delta assertions free of dropped items and XP orbs.
            if (f.isLiving().isPresent() && f.isLiving().get() != (e instanceof LivingEntity)) {
                continue;
            }
            String type = RegistryIds.typeId(e);
            if (wantType != null && !wantType.equals(type)) {
                continue;
            }
            LivingEntity le = e instanceof LivingEntity l ? l : null;
            BlockPos cell = e.blockPosition();
            out.add(new EntityRow(
                    Optional.of(new Point(e.getX(), e.getY(), e.getZ())),
                    Optional.of(Positions.position(cell)),
                    Optional.of(type),
                    Optional.of(e.getUUID().toString()),
                    Optional.of(e.getId()),
                    le == null ? Optional.empty() : Optional.of((double) le.getHealth()),
                    le == null ? Optional.empty() : Optional.of(PlayerSnapshots.effects(le)),
                    Optional.of(e instanceof Enemy),
                    le == null ? Optional.empty() : Optional.of((double) le.getMaxHealth()),
                    Optional.of(Math.sqrt(e.distanceToSqr(center.getCenter()))),
                    ItemSnap.droppedStack(e),
                    e instanceof ItemEntity drop ? Optional.of(Math.max(0, drop.getAge())) : Optional.empty()));
        }
        return out;
    }

    /** {@code row} with only the selected fields; no selection keeps them all. */
    static EntityRow select(EntityRow r, Optional<List<EntityField>> select) {
        if (select.isEmpty() || select.get().isEmpty()) {
            return r;
        }
        List<EntityField> s = select.get();
        return new EntityRow(
                keep(s, EntityField.POS, r.pos()),
                keep(s, EntityField.BLOCK_POS, r.blockPos()),
                keep(s, EntityField.TYPE, r.type()),
                keep(s, EntityField.UUID, r.uuid()),
                keep(s, EntityField.ID, r.id()),
                keep(s, EntityField.HEALTH, r.health()),
                keep(s, EntityField.EFFECTS, r.effects()),
                keep(s, EntityField.HOSTILE, r.hostile()),
                keep(s, EntityField.MAX_HEALTH, r.maxHealth()),
                keep(s, EntityField.DISTANCE, r.distance()),
                keep(s, EntityField.ITEM, r.item()),
                keep(s, EntityField.AGE, r.age()));
    }

    private static <T> Optional<T> keep(List<EntityField> select, EntityField f, Optional<T> v) {
        return select.contains(f) ? v : Optional.empty();
    }
}

package net.magicterra.worlddriver.application;

import java.util.ArrayList;
import java.util.List;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.Blocks;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.Entities;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityFilter;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityRow;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.Query;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.Rows;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockPosition;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.Point;
import net.magicterra.worlddriver.api.schema.ApiError;
import net.magicterra.worlddriver.api.schema.ApiException;
import net.magicterra.worlddriver.api.schema.ApiIssue;
import net.magicterra.worlddriver.application.client.ClientDriverApi;
import net.magicterra.worlddriver.game.observe.RegistryIds;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * {@code mc.query} on a client JVM with no server attached (connected to a remote dedicated server): scans ClientLevel
 * through the client impl instead of the server level, under the server path's contract. Runs on the client thread,
 * where the client scans run inline.
 */
final class ClientQueryFallback {
    private ClientQueryFallback() {}

    static Rows query(ClientDriverApi c, Query q) {
        q.dimension().ifPresent(d -> requireOwnWorld(c.level(), d));
        return switch (q) {
            case Blocks b -> blocks(c, b);
            case Entities e -> entities(c, e);
        };
    }

    /**
     * The server's scan over ClientLevel, centered on the player's feet when no center is given. ClientLevel holds no
     * chunk the server has not sent, so those are skipped and named, as the server names its unloaded ones.
     */
    private static Rows blocks(ClientDriverApi c, Blocks b) {
        BlockQuery rules = BlockQuery.of(b);
        Level level = c.level();
        BlockPosition center = b.center().orElseGet(() -> feet(c));
        return rules.scan(level, center.x(), center.y(), center.z());
    }

    /** A client holds only the world it is in, so another dimension is refused rather than answered from this one. */
    private static void requireOwnWorld(Level level, String dimension) {
        ResourceLocation asked = ResourceLocation.parse(dimension);
        ResourceLocation here = level.dimension().location();
        if (!asked.equals(here)) {
            throw ApiException.invalidParam(
                    "/dimension",
                    ApiIssue.Code.INVALID_VALUE,
                    "a client with no server reads only the world it is in, " + here + ", not " + asked);
        }
    }

    private static BlockPosition feet(ClientDriverApi c) {
        Point at = c.player()
                .pos()
                .orElseThrow(() ->
                        ApiException.of(ApiError.Code.CAPABILITY_UNAVAILABLE, "no player to centre on; pass a center"));
        return new BlockPosition((int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z()));
    }

    /**
     * The client scan as the server's rows, with the filters the scan itself does not take applied here. The client is
     * not told other entities' effects.
     */
    private static Rows entities(ClientDriverApi c, Entities e) {
        EntityFilter f = e.filter();
        // The cell's middle, as the server measures distance from.
        Point center = e.center()
                .map(p -> new Point(p.x() + 0.5, p.y() + 0.5, p.z() + 0.5))
                .orElse(null);
        List<EntityRow> scan = c.queryEntities(
                f.inRadius(),
                center == null ? null : center.x(),
                center == null ? null : center.y(),
                center == null ? null : center.z(),
                f.isHostile().orElse(null));
        String wantType = f.type().map(RegistryIds::qualified).orElse(null);
        List<EntityRow> out = new ArrayList<>();
        for (EntityRow row : scan) {
            if (wantType != null && !row.type().orElseThrow().equals(wantType)) {
                continue;
            }
            // The client scan puts health on exactly the LivingEntity rows.
            if (f.isLiving().isPresent() && f.isLiving().get() != row.health().isPresent()) {
                continue;
            }
            out.add(row);
        }
        return QueryService.nearest(out, e);
    }
}

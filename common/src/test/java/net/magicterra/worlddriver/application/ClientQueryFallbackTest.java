package net.magicterra.worlddriver.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.magicterra.worlddriver.TestJson;
import net.magicterra.worlddriver.api.methods.query.QueryContracts;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityRow;
import net.magicterra.worlddriver.api.methods.query.QueryContracts.EntityRows;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockPosition;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.Point;
import net.magicterra.worlddriver.api.schema.ApiException;
import net.magicterra.worlddriver.application.client.ClientDriverApi;
import org.junit.jupiter.api.Test;

/**
 * {@code mc.query} on a client with no server attached must answer in the server path's shape and honour the same
 * filters, radius bounds, {@code select} fields, order and limit, or a caller written against one path breaks on the
 * other. The block scan itself reads a real level and is held by the query scenes.
 */
class ClientQueryFallbackTest {

    private static final String ENTITIES = "entities";

    private static final String FILTER = "filter";

    private static final String MINECRAFT_COW = "minecraft:cow";

    private static final String Q = "q";

    private static EntityRow row(int id, String type, boolean hostile, Double health) {
        return new EntityRow(
                Optional.of(new Point(1.5, 64.0, 2.5)),
                Optional.of(new BlockPosition(1, 64, 2)),
                Optional.of(type),
                Optional.of("00000000-0000-0000-0000-00000000000" + id),
                Optional.of(id),
                Optional.ofNullable(health),
                Optional.empty(),
                Optional.of(hostile),
                health == null ? Optional.empty() : Optional.of(20.0),
                Optional.of(1.0 * id),
                Optional.empty(),
                Optional.empty());
    }

    /** A client impl whose entity scan answers the way ClientObserve does: every field but effects. */
    private static ClientDriverApi client() {
        List<EntityRow> rows = List.of(
                row(1, "minecraft:zombie", true, 20.0),
                row(2, "minecraft:item", false, null),
                row(3, MINECRAFT_COW, false, 10.0));
        return (ClientDriverApi) Proxy.newProxyInstance(
                ClientDriverApi.class.getClassLoader(), new Class<?>[] {ClientDriverApi.class}, (proxy, m, args) -> {
                    if ("queryEntities".equals(m.getName())) {
                        return rows;
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
    }

    /** The request as the dispatcher hands it over: decoded by the method's own contract. */
    private static Object query(ClientDriverApi c, Map<String, Object> params) {
        return ClientQueryFallback.query(c, QueryContracts.PARAMS.decode(TestJson.json(params)));
    }

    private static List<EntityRow> entities(Map<String, Object> params) {
        return assertInstanceOf(EntityRows.class, query(client(), params)).entities();
    }

    private static Set<String> types(List<EntityRow> rows) {
        return rows.stream().map(r -> r.type().orElseThrow()).collect(Collectors.toSet());
    }

    @Test
    void entitiesComeBackAsServerRowsPlusWhatOnlyTheClientMeasures() {
        List<EntityRow> rows = entities(Map.of(Q, ENTITIES));
        assertEquals(3, rows.size());
        EntityRow zombie = rows.get(0);
        assertEquals(Optional.of(new BlockPosition(1, 64, 2)), zombie.blockPos());
        assertEquals(Optional.of(true), zombie.hostile());
        assertTrue(zombie.effects().isEmpty(), "a client is not told other entities' effects");
        assertTrue(rows.get(1).health().isEmpty(), "an item is not living");
        // Every row satisfies the reply contract the server's rows do.
        QueryContracts.REPLY.encode(new EntityRows(rows, Optional.empty()));
    }

    @Test
    void filterTypeRestrictsToOneIdAndAcceptsBarePath() {
        assertEquals(
                Set.of("minecraft:zombie"), types(entities(Map.of(Q, ENTITIES, FILTER, Map.of("type", "zombie")))));
        assertEquals(
                Set.of(MINECRAFT_COW), types(entities(Map.of(Q, ENTITIES, FILTER, Map.of("type", MINECRAFT_COW)))));
    }

    @Test
    void filterIsLivingSplitsLivingFromNonLiving() {
        assertEquals(
                Set.of("minecraft:zombie", MINECRAFT_COW),
                types(entities(Map.of(Q, ENTITIES, FILTER, Map.of("is_living", true)))));
        assertEquals(
                Set.of("minecraft:item"), types(entities(Map.of(Q, ENTITIES, FILTER, Map.of("is_living", false)))));
    }

    @Test
    void selectProjectsAndRejectsUnknownFields() {
        for (EntityRow r : entities(Map.of(Q, ENTITIES, "select", List.of("id", "distance")))) {
            assertTrue(r.id().isPresent() && r.distance().isPresent());
            assertTrue(r.type().isEmpty() && r.pos().isEmpty() && r.hostile().isEmpty(), String.valueOf(r));
        }
        ApiException e = assertThrows(
                ApiException.class, () -> query(client(), Map.of(Q, ENTITIES, "select", List.of("bogus"))));
        assertEquals("/select/0", e.error().issues().get(0).path());
    }

    @Test
    void entitiesComeBackNearestFirstAndStopAtTheLimit() {
        List<EntityRow> rows = List.of(
                row(3, MINECRAFT_COW, false, 10.0),
                row(1, "minecraft:zombie", true, 20.0),
                row(2, "minecraft:pig", false, 10.0));
        ClientDriverApi c = (ClientDriverApi) Proxy.newProxyInstance(
                ClientDriverApi.class.getClassLoader(), new Class<?>[] {ClientDriverApi.class}, (proxy, m, args) -> {
                    if ("queryEntities".equals(m.getName())) {
                        return rows;
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
        EntityRows all = assertInstanceOf(EntityRows.class, query(c, Map.of(Q, ENTITIES)));
        assertEquals(
                List.of(1, 2, 3),
                all.entities().stream().map(r -> r.id().orElseThrow()).toList());
        assertTrue(all.truncated().isEmpty(), "every match fits the default limit");

        EntityRows two = assertInstanceOf(EntityRows.class, query(c, Map.of(Q, ENTITIES, "limit", 2)));
        assertEquals(
                List.of(1, 2),
                two.entities().stream().map(r -> r.id().orElseThrow()).toList());
        assertEquals(Optional.of(true), two.truncated());
    }

    @Test
    void blocksRadiusPastTheMaximumIsRefusedBeforeTheClientIsAsked() {
        boolean[] asked = {false};
        ClientDriverApi c = (ClientDriverApi) Proxy.newProxyInstance(
                ClientDriverApi.class.getClassLoader(), new Class<?>[] {ClientDriverApi.class}, (proxy, m, args) -> {
                    asked[0] = true;
                    throw new UnsupportedOperationException(m.getName());
                });
        Map<String, Object> params = new LinkedHashMap<>();
        params.put(Q, "blocks");
        params.put(FILTER, Map.of("in_radius", BlockQuery.MAX_RADIUS + 1));
        ApiException e = assertThrows(ApiException.class, () -> query(c, params));
        assertEquals("/filter/in_radius", e.error().issues().get(0).path());
        assertTrue(!asked[0], "a refused radius must not reach the client");

        // hostile is an entity field; a block query has its own.
        assertThrows(ApiException.class, () -> query(c, Map.of(Q, "blocks", "select", List.of("hostile"))));
    }

    @Test
    void nearestKeepsTheClosestMatchesInOrderAndSaysWhenItDroppedSome() {
        BlockQuery.Nearest nearest = new BlockQuery.Nearest(3);
        int[][] cells = {{5, 0, 0}, {0, 1, 0}, {0, 0, 1}, {1, 0, 0}, {0, 0, 0}, {2, 2, 2}};
        for (int[] cell : cells) {
            long d = (long) cell[0] * cell[0] + (long) cell[1] * cell[1] + (long) cell[2] * cell[2];
            nearest.offer(new BlockQuery.Match(cell[0], cell[1], cell[2], d, null));
        }
        List<String> kept = nearest.sorted().stream()
                .map(m -> m.x() + "," + m.y() + "," + m.z())
                .toList();
        // A tie at distance 1 goes to the lower y, then the lower x, then the lower z.
        assertEquals(List.of("0,0,0", "0,0,1", "1,0,0"), kept);
        assertTrue(nearest.truncated());

        BlockQuery.Nearest roomy = new BlockQuery.Nearest(10);
        roomy.offer(new BlockQuery.Match(0, 0, 0, 0, null));
        assertTrue(!roomy.truncated());
    }
}

package net.magicterra.worlddriver.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.concurrent.ExecutionException;
import net.magicterra.worlddriver.TestJson;
import net.magicterra.worlddriver.api.call.CallContext;
import net.magicterra.worlddriver.api.methods.query.QueryContracts;
import net.magicterra.worlddriver.api.schema.ApiError;
import net.magicterra.worlddriver.api.schema.ApiException;
import org.junit.jupiter.api.Test;

/**
 * {@code mc.query q=blocks} reads a whole cube in one task on the level's thread, so its radius is bounded, and keeps
 * only the {@code limit} nearest rows, so its reply is too. Both checks are the contract's and run before the server is
 * needed, which is what lets a detached {@link DriverApplication} tell a refused query from an accepted one.
 */
class BlockQueryCapTest {

    private static ApiError query(Map<String, Object> params) {
        try {
            new DriverApplication()
                    .registry()
                    .dispatch("mc.query", TestJson.json(params), CallContext.standalone())
                    .toCompletableFuture()
                    .get();
        } catch (ExecutionException e) {
            return ((ApiException) e.getCause()).error();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        throw new AssertionError("a detached application answered a block query");
    }

    private static ApiError radius(int radius) {
        return query(Map.of("q", "blocks", "filter", Map.of("in_radius", radius)));
    }

    @Test
    void radiusPastTheMaximumIsRefusedAndNamesTheLimit() {
        ApiError e = radius(BlockQuery.MAX_RADIUS + 1);
        assertEquals(ApiError.Code.INVALID_PARAMS, e.code(), String.valueOf(e));
        assertEquals("/filter/in_radius", e.issues().get(0).path());
        assertTrue(e.issues().get(0).message().contains(String.valueOf(BlockQuery.MAX_RADIUS)), String.valueOf(e));
    }

    @Test
    void limitPastTheRowCapIsRefused() {
        ApiError e = query(Map.of("q", "blocks", "limit", QueryContracts.MAX_BLOCK_ROWS + 1));
        assertEquals(ApiError.Code.INVALID_PARAMS, e.code(), String.valueOf(e));
        assertEquals("/limit", e.issues().get(0).path());
    }

    @Test
    void theLargestAllowedRadiusPassesValidation() {
        // Accepted: what stops it here is only the missing server.
        ApiError e = radius(BlockQuery.MAX_RADIUS);
        assertEquals(ApiError.Code.CAPABILITY_UNAVAILABLE, e.code(), String.valueOf(e));
        assertTrue(e.message().contains("not attached"), e.message());
    }
}

package net.magicterra.worlddriver.bot.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The order an exploration visits chunks in: ring by ring, each ring walked round rather than across. */
class ExploreOrderTest {

    /** Visits the first {@code n} chunks from the centre and returns the chunk-to-chunk steps walked, in chunks. */
    private static double walk(int n, Set<Long> visited) {
        int fromX = 0;
        int fromZ = 0;
        double walked = 0;
        for (int i = 0; i < n; i++) {
            Long next = ExploreProcess.nextChunk(0, 0, fromX, fromZ, visited::contains);
            int x = (int) (next >> 32);
            int z = (int) (long) next;
            walked += Math.hypot(x - fromX, z - fromZ);
            visited.add(next);
            fromX = x;
            fromZ = z;
        }
        return walked;
    }

    @Test
    void theFirstRingIsWalkedRoundOneChunkAtATime() {
        Set<Long> visited = new HashSet<>();
        double walked = walk(9, visited);
        assertEquals(9, visited.size());
        // The centre, then the eight around it: one step out, seven steps round, none longer than a diagonal.
        assertTrue(walked <= 1 + 7 * Math.sqrt(2) + 1e-9, "the first ring took " + walked + " chunks of walking");
    }

    @Test
    void threeRingsCostOneStepAChunk() {
        double walked = walk(49, new HashSet<>());
        // Row order across the same 49 chunks walks 138 chunks.
        assertEquals(48.0, walked, 1e-9, "three rings took " + walked + " chunks of walking");
    }

    @Test
    void theCentreComesFirst() {
        assertEquals(ExploreProcess.chunkKey(4, -2), ExploreProcess.nextChunk(4, -2, 4, -2, key -> false));
    }
}

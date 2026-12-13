package net.magicterra.worlddriver.api.methods.probe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.NoParams;
import net.magicterra.worlddriver.api.registry.ApiBatch;
import net.magicterra.worlddriver.api.registry.ApiRegistry;
import net.magicterra.worlddriver.api.schema.ApiError;
import net.magicterra.worlddriver.api.schema.ApiException;
import org.junit.jupiter.api.Test;

/** The generated blocking caller answers a stage's value and rethrows a failed stage's {@link ApiException}. */
class ProbeBlockingApiTest {

    private static final ProbeContracts.Version VERSION = new ProbeContracts.Version(
            "worlddriver",
            "0.0.0",
            7,
            "classes",
            "classes",
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());

    private static ProbeBlockingApi blocking(CompletionStage<ProbeContracts.Version> answer) {
        ProbeApi fake = (p, ctx) -> answer;
        ApiRegistry registry = new ApiRegistry();
        registry.registerBatch(new ApiBatch(ApiRegistry.CORE_OWNER, "core", ProbeApiBinding.methods(fake)));
        return ProbeBlockingApi.of(registry);
    }

    @Test
    void answersTheValueItsStageCompletedWith() {
        assertEquals(
                VERSION, blocking(CompletableFuture.completedFuture(VERSION)).version(new NoParams()));
    }

    @Test
    void rethrowsTheApiExceptionOfFailedStage() {
        ApiException e = assertThrows(
                ApiException.class,
                () -> blocking(CompletableFuture.failedFuture(
                                ApiException.of(ApiError.Code.INTERNAL_ERROR, "no version here")))
                        .version(new NoParams()));
        assertEquals(ApiError.Code.INTERNAL_ERROR, e.error().code());
    }
}

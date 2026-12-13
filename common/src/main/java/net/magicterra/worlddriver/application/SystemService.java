package net.magicterra.worlddriver.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.magicterra.worlddriver.api.call.CallContext;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockPosition;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.NoParams;
import net.magicterra.worlddriver.api.methods.system.SystemApi;
import net.magicterra.worlddriver.api.methods.system.SystemApiBinding;
import net.magicterra.worlddriver.api.methods.system.SystemContracts.Version;
import net.magicterra.worlddriver.api.registry.ApiMethod;
import net.magicterra.worlddriver.config.BuildStamp;

/** {@code mc.debug.version} and {@code mc.system.testOrigin}: what answers without a world. */
public final class SystemService implements SystemApi {
    private final DriverApplication api;

    SystemService(DriverApplication api) {
        this.api = api;
    }

    List<ApiMethod<?, ?>> methods() {
        return SystemApiBinding.methods(this);
    }

    @Override
    public CompletionStage<Version> version(NoParams p, CallContext ctx) {
        return CompletableFuture.completedFuture(version());
    }

    /** This build's name, version and uptime, and where its jar was loaded from. */
    public Version version() {
        Map<String, Object> s = BuildStamp.asMap();
        return new Version(
                "worlddriver",
                BuildStamp.version(),
                (System.nanoTime() - api.startNanos) / 1_000_000L,
                String.valueOf(s.get("loadedFrom")),
                String.valueOf(s.get("loadedKind")),
                Optional.ofNullable((String) s.get("builtAt")),
                Optional.ofNullable((Long) s.get("builtMs")),
                Optional.ofNullable((Long) s.get("sizeBytes")),
                Optional.ofNullable((String) s.get("stampError")));
    }

    @Override
    public CompletionStage<BlockPosition> testOrigin(NoParams p, CallContext ctx) {
        return CompletableFuture.completedFuture(testOrigin());
    }

    /** The fixed block (0, 200, 0) that queries and scene reads centre on when given no centre and no player. */
    public static BlockPosition testOrigin() {
        return new BlockPosition(
                DriverApplication.ORIGIN.getX(), DriverApplication.ORIGIN.getY(), DriverApplication.ORIGIN.getZ());
    }
}

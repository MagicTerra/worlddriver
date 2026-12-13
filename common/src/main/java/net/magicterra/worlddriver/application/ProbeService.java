package net.magicterra.worlddriver.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.magicterra.worlddriver.api.call.CallContext;
import net.magicterra.worlddriver.api.methods.probe.ProbeApi;
import net.magicterra.worlddriver.api.methods.probe.ProbeApiBinding;
import net.magicterra.worlddriver.api.methods.probe.ProbeContracts.Version;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.NoParams;
import net.magicterra.worlddriver.api.registry.ApiMethod;
import net.magicterra.worlddriver.config.BuildStamp;

/** {@code mc.debug.version}: which build is running, answered without a world. */
public final class ProbeService implements ProbeApi {
    private final DriverApplication api;

    ProbeService(DriverApplication api) {
        this.api = api;
    }

    List<ApiMethod<?, ?>> methods() {
        return ProbeApiBinding.methods(this);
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
}

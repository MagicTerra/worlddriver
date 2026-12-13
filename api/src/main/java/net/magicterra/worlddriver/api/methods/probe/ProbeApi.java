package net.magicterra.worlddriver.api.methods.probe;

import java.util.concurrent.CompletionStage;
import net.magicterra.worlddriver.api.call.CallContext;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.NoParams;
import net.magicterra.worlddriver.api.registry.ApiRegistry;
import net.magicterra.worlddriver.api.registry.Spec;

/** Which build is running ({@code mc.debug.version}), answered without a world. */
public interface ProbeApi {

    /** A caller that goes through {@code registry}, checked as a request is. */
    static ProbeStubApi of(ApiRegistry registry) {
        return ProbeApiBinding.calls(registry);
    }

    /** {@code mc.debug.version}: the mod's version and the file the running code was loaded from. */
    @Spec(value = ProbeContracts.class, spec = "VERSION")
    CompletionStage<ProbeContracts.Version> version(NoParams p, CallContext ctx);
}

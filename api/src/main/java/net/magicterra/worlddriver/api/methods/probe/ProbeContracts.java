package net.magicterra.worlddriver.api.methods.probe;

import static net.magicterra.worlddriver.api.methods.shared.CommonTypes.NO_PARAMS;

import java.util.Optional;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.NoParams;
import net.magicterra.worlddriver.api.schema.ApiType;
import net.magicterra.worlddriver.api.schema.ApiTypes;
import net.magicterra.worlddriver.api.schema.MethodSpec;
import net.magicterra.worlddriver.api.schema.annotation.Doc;
import net.magicterra.worlddriver.api.schema.annotation.Named;
import net.magicterra.worlddriver.api.schema.annotation.Range;

/**
 * {@code mc.debug.version}, the probe every client calls first: which build is running, answered without a world. Named
 * under {@code mc.debug} but declared outside the debug package, which a release may strip.
 */
public final class ProbeContracts {

    public static final ApiType<Version> VERSION_REPLY = ApiTypes.record(Version.class);

    // Pollable: a constant plus a clock read, no world access.
    public static final MethodSpec<NoParams, Version> VERSION = MethodSpec.of(
                    "mc.debug.version",
                    NO_PARAMS,
                    VERSION_REPLY,
                    "Probe the driver: call it first to confirm it answers. version is pinned; loadedFrom, builtAt and "
                            + "sizeBytes name the file the running code was loaded from, which is what tells two builds "
                            + "apart.")
            .asPollable();

    private ProbeContracts() {}

    /**
     * {@code version} is the mod's version and is the same for two builds of one version; {@code loadedFrom} and the
     * file's time and size are measured from the file the classes were loaded from, which is what tells two builds
     * apart.
     */
    @Named("Version")
    public record Version(
            String modid,

            @Doc("The mod's version, as the mod loader lists it, for example 0.1.0-snapshot+1.21.1.")
            String version,

            @Range(min = 0) long uptimeMs,

            @Doc("The jar or class directory the running code came from.")
            String loadedFrom,

            @Doc("jar, classes, or the URL protocol when no file backs it.")
            String loadedKind,

            @Doc("That file's modification time, ISO-8601 UTC.")
            Optional<String> builtAt,

            Optional<Long> builtMs,
            Optional<@Range(min = 0) Long> sizeBytes,
            @Doc("Why the file could not be read.") Optional<String> stampError) {}
}

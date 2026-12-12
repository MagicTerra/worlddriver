package net.magicterra.worlddriver.game.observe;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.FluidState;

/**
 * Registry lookups by a string id. {@code Registry.get} on a defaulted registry (blocks, items) answers AIR for an id
 * nothing is registered under, so a typo silently becomes "nothing"; these answer empty instead, and a malformed id is
 * empty rather than an exception.
 */
public final class RegistryIds {

    /** How many ids {@link #didYouMean} offers at most. */
    private static final int SUGGESTIONS = 5;

    private RegistryIds() {}

    /** The entry registered under {@code id}; empty when the id is malformed or names nothing. */
    public static <T> Optional<T> lookup(Registry<T> registry, String id) {
        ResourceLocation rl = id == null ? null : ResourceLocation.tryParse(id);
        return rl == null ? Optional.empty() : registry.getOptional(rl);
    }

    /**
     * For an id nothing is registered under, the registered ids it most likely meant, as a clause to append to the
     * refusal ({@code "; did you mean minecraft:white_bed, ..."}), or empty when nothing is close. A bare name that
     * only exists in colours or woods ({@code bed}, {@code planks}) finds the ids that contain it; a misspelling finds
     * the ids within a few letters of it.
     */
    public static String didYouMean(Registry<?> registry, String id) {
        String wanted = path(id == null ? "" : id).toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return "";
        }
        List<String> words = List.of(wanted.split("_"));
        List<String> all =
                registry.keySet().stream().map(ResourceLocation::toString).toList();
        List<String> near = all.stream()
                .filter(k -> Arrays.asList(path(k).split("_")).containsAll(words))
                .sorted(Comparator.comparingInt(String::length).thenComparing(k -> k))
                .limit(SUGGESTIONS)
                .toList();
        if (near.isEmpty()) {
            near = all.stream()
                    .filter(k -> editDistance(path(k), wanted) <= Math.max(1, wanted.length() / 4))
                    .sorted(Comparator.comparingInt((String k) -> editDistance(path(k), wanted))
                            .thenComparing(k -> k))
                    .limit(SUGGESTIONS)
                    .toList();
        }
        return near.isEmpty() ? "" : "; did you mean " + String.join(", ", near);
    }

    /** The fewest one-letter insertions, deletions and replacements turning {@code a} into {@code b}. */
    private static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int replace = prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                cur[j] = Math.min(replace, Math.min(prev[j], cur[j - 1]) + 1);
            }
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return prev[b.length()];
    }

    /** Whether something is registered under {@code id}; false for a malformed id. */
    public static boolean registered(Registry<?> registry, String id) {
        return lookup(registry, id).isPresent();
    }

    /** The namespaced id of the stack's item, such as {@code minecraft:stone}. */
    public static String itemId(ItemStack s) {
        return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    /** The namespaced id of the state's block, such as {@code minecraft:stone}. */
    public static String blockId(BlockState s) {
        return BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
    }

    /**
     * Blockstate properties (lit/facing/half/…) as a /setblock predicate spells them, so callers can verify more than
     * the id; absent for a property-less state, which keeps large scans lean.
     */
    public static Optional<Map<String, String>> stateProperties(BlockState st) {
        if (st.getProperties().isEmpty()) {
            return Optional.empty();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Property<?> prop : st.getProperties()) {
            out.put(prop.getName(), valueName(st, prop));
        }
        return Optional.of(out);
    }

    private static <T extends Comparable<T>> String valueName(BlockState st, Property<T> prop) {
        return prop.getName(st.getValue(prop));
    }

    /** The namespaced id of the fluid's type, such as {@code minecraft:flowing_water}. */
    public static String fluidId(FluidState f) {
        return BuiltInRegistries.FLUID.getKey(f.getType()).toString();
    }

    /** The namespaced id of the entity's type, such as {@code minecraft:zombie}. */
    public static String typeId(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
    }

    /**
     * {@code id} with its namespace spelled out ({@code zombie} → {@code minecraft:zombie}); a malformed id as given.
     */
    public static String qualified(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? id : rl.toString();
    }

    /** {@code id} without its namespace, for messages ({@code minecraft:iron_ore} → {@code iron_ore}). */
    public static String path(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? id : rl.getPath();
    }
}

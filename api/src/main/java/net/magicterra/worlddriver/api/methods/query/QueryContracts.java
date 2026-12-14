package net.magicterra.worlddriver.api.methods.query;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.magicterra.worlddriver.api.methods.client.ClientContracts;
import net.magicterra.worlddriver.api.methods.observe.ObserveContracts.Effect;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockOrTag;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockPosition;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.EntityId;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.Point;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.ResourceId;
import net.magicterra.worlddriver.api.schema.ApiTypes;
import net.magicterra.worlddriver.api.schema.MethodSpec;
import net.magicterra.worlddriver.api.schema.UnionType;
import net.magicterra.worlddriver.api.schema.WireName;
import net.magicterra.worlddriver.api.schema.annotation.Default;
import net.magicterra.worlddriver.api.schema.annotation.Doc;
import net.magicterra.worlddriver.api.schema.annotation.Length;
import net.magicterra.worlddriver.api.schema.annotation.Named;
import net.magicterra.worlddriver.api.schema.annotation.OnlyTrue;
import net.magicterra.worlddriver.api.schema.annotation.Pattern;
import net.magicterra.worlddriver.api.schema.annotation.Range;
import net.magicterra.worlddriver.api.schema.annotation.Tag;
import net.magicterra.worlddriver.api.schema.annotation.Variant;
import net.magicterra.worlddriver.api.schema.annotation.Wire;

/**
 * {@code mc.query}: the blocks or the entities in a cube. Each kind is its own variant, so a filter that only means
 * something for one of them cannot be sent to the other. {@code select} keeps only the named row fields, which is why
 * every row field is optional.
 */
public final class QueryContracts {

    /**
     * The largest block radius: a 129³ cube. Its cost is bounded by reading, not by the reply, which {@code limit}
     * holds; sections without a matching block are skipped whole, so a filtered search reads far less.
     */
    public static final int MAX_BLOCK_RADIUS = 64;

    /** The most rows one block query returns. */
    public static final int MAX_BLOCK_ROWS = 32_768;

    /** The most rows one entity query returns. */
    public static final int MAX_ENTITY_ROWS = 65_536;

    private static final String DIMENSION_DOC = "The dimension the cube is in, such as minecraft:the_nether. Omitted:"
            + " minecraft:overworld; on a client with no server, the world it is in, the only one it can read.";

    // ------------------------------------------------------------------ params

    public static final UnionType<Query> PARAMS = ApiTypes.union(Query.class);

    // ------------------------------------------------------------------ reply

    public static final UnionType<Rows> REPLY = ApiTypes.union(Rows.class);

    // Not pollable: a block query may read a 31³ cube in one tick, which is bulk work for a poller to repeat.
    public static final MethodSpec<Query, Rows> SPEC = MethodSpec.of(
                    "mc.query",
                    PARAMS,
                    REPLY,
                    "The non-air blocks or the entities in a cube around a center, nearest first, at most limit of them."
                            + " Blocks read only loaded chunks: the chunks of the cube that are not loaded are skipped,"
                            + " never loaded, and named in unloaded. On a client with no server attached it scans the"
                            + " client's world, under the same limits.")
            .execution(MethodSpec.ExecutionClass.BULK);

    private QueryContracts() {}

    /** A field of a block row, as named in {@code select}. */
    @Named("BlockField")
    public enum BlockField implements WireName {
        POS("pos"),
        TYPE("type"),
        STATE("state"),
        DISTANCE("distance");

        private final String wire;

        BlockField(String wire) {
            this.wire = wire;
        }

        @Override
        public String wireName() {
            return wire;
        }
    }

    /** The last three only the client fallback measures; selecting them on the server leaves them out. */
    @Named("EntityField")
    public enum EntityField implements WireName {
        POS("pos"),
        BLOCK_POS("blockPos"),
        TYPE("type"),
        UUID("uuid"),
        ID("id"),
        HEALTH("health"),
        EFFECTS("effects"),
        HOSTILE("hostile"),
        MAX_HEALTH("maxHealth"),
        DISTANCE("distance"),
        ITEM("item"),
        AGE("age");

        private final String wire;

        EntityField(String wire) {
            this.wire = wire;
        }

        @Override
        public String wireName() {
            return wire;
        }
    }

    /** The parameters of {@code mc.query}: a block query or an entity query, told apart by {@code q}. */
    @Tag("q")
    @Named("QueryParams")
    public sealed interface Query permits Blocks, Entities {
        /** The dimension the cube is in; omitted, the overworld, or a client's own world when it has no server. */
        Optional<String> dimension();
    }

    /** Which blocks a block query keeps. */
    @Named("BlockQueryFilter")
    public record BlockFilter(
            @Wire("in_radius")
            @Doc("Chebyshev radius; 0 is the center cell alone.")
            @Default("0")
            @Range(min = 0, max = MAX_BLOCK_RADIUS)
            int inRadius,

            @Doc("Only this block, or any block in a #tag.") Optional<@BlockOrTag String> type,

            @Doc("Only blocks whose state has every one of these properties at exactly this value, spelled as"
                    + " /setblock spells them, e.g. {\"level\":\"0\"} for a lava or water source. A block without one"
                    + " of the properties does not match.")
            Optional<@Length(max = 16) Map<String, String>> state) {}

    /** Which entities an entity query keeps. */
    @Named("EntityQueryFilter")
    public record EntityFilter(
            @Wire("in_radius")
            @Doc("Cells around the center cell; an entity overlapping one counts. The client caps it at 32.")
            @Default("16")
            @Range(min = 0, max = 128)
            int inRadius,

            Optional<@EntityTypeId String> type,

            @Wire("is_hostile") @Doc("true: monsters only; false: no monsters.")
            Optional<Boolean> isHostile,

            @Wire("is_living") @Doc("true drops items, XP orbs and the like; false keeps only those.")
            Optional<Boolean> isLiving) {}

    /** A query for the non-air blocks in a cube; answered with {@link BlockRows}. */
    @Variant("blocks")
    public record Blocks(
            @Doc("Omitted: the block 0,200,0; on a client with no server, its player.")
            Optional<BlockPosition> center,

            @Doc(DIMENSION_DOC) Optional<@ResourceId String> dimension,
            @Default("{\"in_radius\":0}") BlockFilter filter,
            @Doc("Keep only these row fields.") Optional<@Length(max = 4) List<BlockField>> select,

            @Doc("Return at most this many, the nearest; truncated says more matched.")
            @Default("32768")
            @Range(min = 1, max = MAX_BLOCK_ROWS)
            int limit)
            implements Query {

        /** Every block within {@code radius} of {@code center} in the overworld, all fields. */
        public static Blocks around(BlockPosition center, int radius) {
            return new Blocks(
                    Optional.of(center),
                    Optional.empty(),
                    new BlockFilter(radius, Optional.empty(), Optional.empty()),
                    Optional.empty(),
                    MAX_BLOCK_ROWS);
        }

        /** This query, in the dimension {@code dimension} names. */
        public Blocks in(String dimension) {
            return new Blocks(center, Optional.of(dimension), filter, select, limit);
        }

        /** This query, kept to blocks of {@code type}. */
        public Blocks ofType(String type) {
            return new Blocks(
                    center,
                    dimension,
                    new BlockFilter(filter.inRadius(), Optional.of(type), filter.state()),
                    select,
                    limit);
        }

        /** This query, kept to blocks whose state has these property values. */
        public Blocks inState(Map<String, String> state) {
            return new Blocks(
                    center,
                    dimension,
                    new BlockFilter(filter.inRadius(), filter.type(), Optional.of(state)),
                    select,
                    limit);
        }

        /** This query, answering only the {@code limit} nearest. */
        public Blocks nearest(int limit) {
            return new Blocks(center, dimension, filter, select, limit);
        }
    }

    /** A query for the entities in a cube; answered with {@link EntityRows}. */
    @Variant("entities")
    public record Entities(
            @Doc("Omitted: the block 0,200,0; on a client with no server, its player.")
            Optional<BlockPosition> center,

            @Doc(DIMENSION_DOC) Optional<@ResourceId String> dimension,
            @Default("{\"in_radius\":16}") EntityFilter filter,
            @Doc("Keep only these row fields.") Optional<@Length(max = 11) List<EntityField>> select,

            @Doc("Return at most this many, the nearest; truncated says more matched.")
            @Default("65536")
            @Range(min = 1, max = MAX_ENTITY_ROWS)
            int limit)
            implements Query {}

    /** One matched block; a field left out of {@code select} is absent. */
    @Named("BlockRow")
    public record BlockRow(
            Optional<BlockPosition> pos,
            Optional<@ResourceId String> type,

            @Doc("Blockstate properties as /setblock spells them; absent for a state without any.")
            Optional<@Length(max = 64) Map<String, String>> state,

            @Doc("Straight-line cells from the center cell; the cube's corners lie farther than its radius.")
            Optional<@Range(min = 0, max = Double.MAX_VALUE) Double> distance) {}

    /** One matched entity; a field left out of {@code select}, or not measured where it ran, is absent. */
    @Named("EntityRow")
    public record EntityRow(
            Optional<Point> pos,
            @Doc("The cell pos is in.") Optional<BlockPosition> blockPos,
            Optional<@ResourceId String> type,
            @Doc("Stable across queries.") Optional<String> uuid,

            @Doc("What mc.bot.attackEntity and goto's entity target take.")
            Optional<@EntityId Integer> id,

            @Doc("Living entities only.") Optional<Double> health,

            @Doc("Living entities, server only: a client is not told other entities' effects.")
            Optional<@Length(max = 256) List<Effect>> effects,

            Optional<Boolean> hostile,
            @Doc("Living entities only.") Optional<Double> maxHealth,

            @Doc("From the center cell's middle, or from the player when a client with no server has no center.")
            Optional<@Range(min = 0, max = Double.MAX_VALUE) Double> distance,

            @Doc("Dropped items only: the stack lying there.")
            Optional<ClientContracts.Stack> item,

            @Doc("Dropped items only, server only: ticks it has lain, which vanilla ends at 6000 by removing it. The"
                    + " count stops while its chunk is unloaded, and a merge keeps the younger of the two.")
            Optional<@Range(min = 0, max = Integer.MAX_VALUE) Integer> age) {}

    /** The reply of {@code mc.query}, tagged with the same {@code q} as the query it answers. */
    @Tag("q")
    @Named("QueryReply")
    public sealed interface Rows permits BlockRows, EntityRows {}

    /** The answer to a block query. */
    @Variant("blocks")
    public record BlockRows(
            @Doc("The non-air cells that matched, nearest first; ties go lower y, then lower x, then lower z.")
            @Length(max = MAX_BLOCK_ROWS)
            List<BlockRow> blocks,

            @Doc("More cells matched than limit; the farther ones were left out.")
            Optional<@OnlyTrue Boolean> truncated,

            @Doc("Chunks of the cube that are not loaded and were not read; a block there may match.")
            Optional<@Length(max = 4096) List<ClientContracts.ChunkRef>> unloaded)
            implements Rows {

        /** Every cell read and every match returned. */
        public static BlockRows complete(List<BlockRow> blocks) {
            return new BlockRows(blocks, Optional.empty(), Optional.empty());
        }
    }

    /** The answer to an entity query. */
    @Variant("entities")
    public record EntityRows(
            @Doc("The entities that matched, nearest first.") @Length(max = MAX_ENTITY_ROWS)
            List<EntityRow> entities,

            @Doc("More entities matched than limit; the farther ones were left out.")
            Optional<@OnlyTrue Boolean> truncated)
            implements Rows {}

    /** An entity type; a bare path is in the minecraft namespace. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE_USE)
    @Pattern(
            value = "([a-z0-9_.-]+:)?[a-z0-9/._-]+",
            expected = "an entity id such as minecraft:zombie; a bare path means minecraft:")
    @Length(max = 256)
    public @interface EntityTypeId {}
}

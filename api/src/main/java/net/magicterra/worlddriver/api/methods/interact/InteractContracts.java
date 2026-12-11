package net.magicterra.worlddriver.api.methods.interact;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.BlockPosition;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.EntityId;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.NoParams;
import net.magicterra.worlddriver.api.methods.shared.CommonTypes.ResourceId;
import net.magicterra.worlddriver.api.methods.shared.Responses;
import net.magicterra.worlddriver.api.methods.shared.Responses.ActionResponse;
import net.magicterra.worlddriver.api.methods.shared.Responses.Attacked;
import net.magicterra.worlddriver.api.methods.shared.Responses.AwaitMs;
import net.magicterra.worlddriver.api.methods.shared.Responses.BotRef;
import net.magicterra.worlddriver.api.methods.shared.Responses.Equipped;
import net.magicterra.worlddriver.api.methods.shared.Responses.Held;
import net.magicterra.worlddriver.api.methods.shared.Responses.ImmediateResponse;
import net.magicterra.worlddriver.api.methods.shared.Responses.Respawned;
import net.magicterra.worlddriver.api.methods.shared.Responses.Turned;
import net.magicterra.worlddriver.api.methods.shared.Responses.Used;
import net.magicterra.worlddriver.api.schema.ApiIssue;
import net.magicterra.worlddriver.api.schema.ApiType;
import net.magicterra.worlddriver.api.schema.ApiTypes;
import net.magicterra.worlddriver.api.schema.DecodeContext;
import net.magicterra.worlddriver.api.schema.MethodSpec;
import net.magicterra.worlddriver.api.schema.SelfChecked;
import net.magicterra.worlddriver.api.schema.UnionType;
import net.magicterra.worlddriver.api.schema.WireName;
import net.magicterra.worlddriver.api.schema.annotation.Default;
import net.magicterra.worlddriver.api.schema.annotation.Doc;
import net.magicterra.worlddriver.api.schema.annotation.Length;
import net.magicterra.worlddriver.api.schema.annotation.Named;
import net.magicterra.worlddriver.api.schema.annotation.OneOf;
import net.magicterra.worlddriver.api.schema.annotation.Range;
import net.magicterra.worlddriver.api.schema.annotation.Tag;
import net.magicterra.worlddriver.api.schema.annotation.Variant;

/**
 * The verbs that act within the call: aim, hold, use, hit, put on armour. Each answers {@code done} with what came of
 * it, or {@code refused} with the reasons a task is refused for; only a smooth look runs long enough to be an action.
 */
public final class InteractContracts {

    public static final ApiType<Hand> HAND = ApiTypes.of(Hand.class);

    public static final ApiType<Face> FACE = ApiTypes.of(Face.class);

    public static final ApiType<Interaction> INTERACTION = ApiTypes.of(Interaction.class);

    public static final ApiType<LookParams> LOOK_PARAMS = ApiTypes.record(LookParams.class);

    public static final UnionType<LookOutcome> LOOK_RESULT =
            ApiTypes.union("LookAtResult", "kind", ApiTypes.record(Looked.class), ApiTypes.record(HeldLook.class));

    public static final MethodSpec<LookParams, ActionResponse<LookOutcome>> LOOK_AT = MethodSpec.of(
                    "mc.bot.lookAt",
                    LOOK_PARAMS,
                    Responses.response("LookAt", LOOK_RESULT, Turned.class),
                    "Aim the view at a block, an entity or explicit angles. Answers done, already facing that way; "
                            + "with the smoothLook setting on it instead pans over the next ticks as an action, which "
                            + "replaces the body's task like any other. On self the server's copy of the player turns a "
                            + "tick later, so mc.observe.player reads the old look until then. With hold the view keeps "
                            + "on the target as an action on the view that runs beside the body's task; a new hold "
                            + "replaces the last one, and so does a fight. It ends at hold's ticks, when the entity "
                            + "dies, unloads or leaves tracking range, or when cancelled (process holdLook). While it "
                            + "holds, a walk steers with the movement keys alone on level ground, drops and one-block "
                            + "steps, without sprinting unless the view faces the way it goes; a step that digs, "
                            + "places, jumps a gap, swims or climbs takes the view back for itself, which "
                            + "mc.bot.status reports as view.yielded.")
            .effects(MethodSpec.Effect.BODY_TASK)
            .mayWait();

    public static final ApiType<HoldParams> HOLD_PARAMS = ApiTypes.record(HoldParams.class);

    public static final MethodSpec<HoldParams, ImmediateResponse> HOLD_ITEM = MethodSpec.of(
                    "mc.bot.holdItem",
                    HOLD_PARAMS,
                    Responses.immediate("HoldItem", ApiTypes.record(Held.class)),
                    "Put an item in the main hand: select its hotbar slot, or swap it up from anywhere in the inventory. "
                            + "minecraft:air empties the hand by selecting an empty hotbar slot. "
                            + "Refused as invalid_world_target when the body has none.")
            .effects(MethodSpec.Effect.INVENTORY_WRITE);

    public static final ApiType<UseParams> USE_PARAMS = ApiTypes.record(UseParams.class);

    public static final UnionType<UsedOn> USED_ON = ApiTypes.union(UsedOn.class);

    public static final UnionType<HeldUse> USE_RESULT =
            ApiTypes.union("UseItemResult", "kind", ApiTypes.record(HeldUse.class));

    public static final MethodSpec<UseParams, ActionResponse<HeldUse>> USE_ITEM = MethodSpec.of(
                    "mc.bot.useItem",
                    USE_PARAMS,
                    Responses.response("UseItem", USE_RESULT, Used.class),
                    "Right-click with the held item, or with item taken into the main hand in the same tick: in the "
                            + "air (eat, throw, draw a bow), on a block face with pos (place, "
                            + "pour, bone-meal), or on an entity with entityId (an empty hand mounts). The reply names "
                            + "the item that was in the hand. A named bot "
                            + "refuses a target out of reach as invalid_world_target; self clicks anyway and the server "
                            + "ignores one out of reach, so read distance in the reply. With hold the use key is held "
                            + "in the air instead, as an action on the hand that runs beside the body's task: eating "
                            + "to the end, a drawn bow, an item that opens its menu on a long press. A new hold "
                            + "replaces the last one. It ends at what hold names, or when cancelled (process holdUse). "
                            + "While it holds, a walk keeps the item in hand: it stands before a step that digs, "
                            + "places, or needs a sprint, and goes on when the hand is free.")
            .effects(MethodSpec.Effect.INVENTORY_WRITE, MethodSpec.Effect.WORLD_WRITE, MethodSpec.Effect.BODY_TASK)
            .mayWait();

    public static final ApiType<AttackParams> ATTACK_PARAMS = ApiTypes.record(AttackParams.class);

    public static final MethodSpec<AttackParams, ImmediateResponse> ATTACK_ENTITY = MethodSpec.of(
                    "mc.bot.attackEntity",
                    ATTACK_PARAMS,
                    Responses.immediate("AttackEntity", ApiTypes.record(Attacked.class)),
                    "One left click on an entity, facing it. Read attack on the player snapshot first: a swing before "
                            + "the weapon recharges lands for a fraction of its damage. A missing entity, or a blast that "
                            + "would take the block underfoot, is refused as invalid_world_target, and so is one out of "
                            + "reach for a named bot; self swings anyway and the server ignores a target out of reach, so "
                            + "read distance and alive in the reply.")
            .effects(MethodSpec.Effect.WORLD_WRITE);

    public static final ApiType<EquipParams> EQUIP_PARAMS = ApiTypes.record(EquipParams.class);

    public static final MethodSpec<EquipParams, ImmediateResponse> EQUIP = MethodSpec.of(
                    "mc.bot.equip",
                    EQUIP_PARAMS,
                    Responses.immediate("Equip", ApiTypes.record(Equipped.class)),
                    "Put on the best armour in every slot and, unless armour only, the best weapon in hand (a sword "
                            + "over an axe) and a shield in an empty offhand, scoring material tier and then "
                            + "enchantments. slots first puts a named item in a named slot, such as a totem in the "
                            + "offhand. lowDurability and missing are what is left to repair or craft. This "
                            + "client's own player only.")
            .effects(MethodSpec.Effect.INVENTORY_WRITE);

    public static final MethodSpec<NoParams, ImmediateResponse> RESPAWN = MethodSpec.of(
                    "mc.bot.respawn",
                    CommonTypes.NO_PARAMS,
                    Responses.immediate("Respawn", ApiTypes.record(Respawned.class)),
                    "Respawn this client's dead player, as the death screen's Respawn button does. Refused as "
                            + "invalid_world_target when no death screen is open.")
            .effects(MethodSpec.Effect.CLIENT_INPUT);

    private InteractContracts() {}

    /** Which hand a use is made with. */
    @Named("Hand")
    public enum Hand implements WireName {
        MAIN,
        OFF;

        @Override
        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** A side of a block, as clicked by a use. */
    @Named("BlockFace")
    public enum Face implements WireName {
        DOWN,
        UP,
        NORTH,
        SOUTH,
        WEST,
        EAST;

        @Override
        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** What the game made of a click; {@code pass} means nothing took it. */
    @Named("Interaction")
    public enum Interaction implements WireName {
        SUCCESS,
        SUCCESS_NO_ITEM_USED,
        CONSUME,
        CONSUME_PARTIAL,
        PASS,
        FAIL;

        @Override
        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    // ------------------------------------------------------------------ lookAt

    /** The parameters of {@code mc.bot.lookAt}: a block or an entity to face, or both yaw and pitch. */
    @Named("LookAtParams")
    public record LookParams(
            @Default("self") @BotRef String bot,
            @Doc("Face the middle of this block.") Optional<BlockPosition> pos,
            @Doc("Face this entity's eyes, instead of pos.") Optional<@EntityId Integer> entityId,
            @Doc("With pitch, instead of pos.") Optional<@Range(min = -360, max = 360) Double> yaw,
            @Doc("With yaw; positive looks down.") Optional<@Range(min = -90, max = 90) Double> pitch,

            @Doc("Keep looking there, as an action on the view that runs beside the body's task.")
            Optional<LookHold> hold,

            @Doc("A smooth look or a hold: wait for it to end.") @Default("0") @AwaitMs
            int awaitMs)
            implements SelfChecked {
        @Override
        public void check(DecodeContext at) {
            if (pos.isPresent() && entityId.isPresent()) {
                at.field("entityId").fail(ApiIssue.Code.INVALID_VALUE, "aim at pos or at an entity, not both");
            }
            if (pos.isPresent() || entityId.isPresent()) {
                if (yaw.isPresent()) {
                    at.field("yaw").fail(ApiIssue.Code.INVALID_VALUE, "aim at a target or at angles, not both");
                }
                if (pitch.isPresent()) {
                    at.field("pitch").fail(ApiIssue.Code.INVALID_VALUE, "aim at a target or at angles, not both");
                }
            } else if (yaw.isEmpty()) {
                at.field(pitch.isPresent() ? "yaw" : "pos")
                        .fail(ApiIssue.Code.REQUIRED, "a pos, an entityId, or both yaw and pitch");
            } else if (pitch.isEmpty()) {
                at.field("pitch").fail(ApiIssue.Code.REQUIRED, "yaw needs a pitch");
            }
        }
    }

    /**
     * When a held use ends: each set condition ends it with success, the first to happen wins; with none set it is held
     * until cancelled.
     */
    @Named("UseHold")
    public record Hold(
            @Doc("Let go after this many ticks; 32 eats most food.")
            Optional<@Range(min = 1, max = 72_000) Integer> ticks,

            @Doc("Let go once the inventory holds fewer of the item that was in hand: eaten, drunk, thrown.")
            @Default("false")
            boolean untilConsumed,

            @Doc("Let go once a screen or another menu opens.") @Default("false")
            boolean untilScreen) {}

    /** Which condition ended a held use. */
    @Named("UseHoldEnd")
    public enum HoldEnd implements WireName {
        TICKS,
        CONSUMED,
        SCREEN;

        @Override
        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The result of a held {@code mc.bot.useItem}: the item that was in hand, how long it was held, and why it ended.
     */
    @Variant("useItem")
    public record HeldUse(
            Optional<@ResourceId String> item,
            @Range(min = 0) int ticks,
            HoldEnd ended) {}

    /** What a look that ran as an action came to: a smooth look's settled aim, or a hold's end. */
    public sealed interface LookOutcome permits Looked, HeldLook {}

    /** The aim a smooth look reached, as its action's result. */
    @Variant("lookAt")
    public record Looked(double yaw, double pitch) implements LookOutcome {}

    /** When a held look lets go by itself; with no ticks it holds until cancelled, replaced or its target is gone. */
    @Named("LookHold")
    public record LookHold(
            @Doc("Let go after this many ticks.") Optional<@Range(min = 1, max = 72_000) Integer> ticks) {}

    /** The result of a held look: what it watched, how long, and why it let go. */
    @Variant("holdLook")
    public record HeldLook(
            Optional<@EntityId Integer> entityId,
            Optional<BlockPosition> pos,
            @Range(min = 0) int ticks,
            LookEnd ended) implements LookOutcome {}

    /** Which condition ended a held look. */
    @Named("LookHoldEnd")
    public enum LookEnd implements WireName {
        TICKS("ticks"),
        TARGET_GONE("targetGone");

        private final String wire;

        LookEnd(String wire) {
            this.wire = wire;
        }

        @Override
        public String wireName() {
            return wire;
        }
    }

    // ------------------------------------------------------------------ holdItem

    /** The parameters of {@code mc.bot.holdItem}; {@code minecraft:air} empties the hand. */
    @Named("HoldItemParams")
    public record HoldParams(
            @Default("self") @BotRef String bot, @ResourceId String item) {}

    // ------------------------------------------------------------------ useItem

    /** The parameters of {@code mc.bot.useItem}: at most one of a block and an entity; neither uses in the air. */
    @Named("UseItemParams")
    public record UseParams(
            @Default("self") @BotRef String bot,

            @Doc("Take this item into the main hand from anywhere in the inventory in the same tick as the use, so "
                    + "nothing can swap the hand between them; omitted, use what is in hand.")
            Optional<@ResourceId String> item,

            @Doc("Use on this block's face; when the block does nothing with the click the item's own use follows, "
                    + "so a bucket fills from the water here or pours against the face. Omit pos and entityId to use "
                    + "in the air.")
            Optional<BlockPosition> pos,

            @Doc("Use on this entity: mount, trade, shear, feed.")
            Optional<@EntityId Integer> entityId,

            @Doc("With pos: the face clicked. Omitted: the one facing the body.")
            Optional<Face> face,

            @Default("main") Hand hand,

            @Doc("Turn toward the block or entity first.") @Default("true")
            boolean lookAt,

            @Doc("With entityId: hold sneak for this click.") @Default("false")
            boolean sneak,

            @Doc("Hold the use key in the air instead of one click: the main hand's item first, then the offhand's, "
                    + "as the key does.")
            Optional<Hold> hold,

            @Default("0") @AwaitMs int awaitMs)
            implements SelfChecked {

        @Override
        public void check(DecodeContext at) {
            if (hold.isPresent() && (pos.isPresent() || entityId.isPresent() || hand != Hand.MAIN)) {
                at.field("hold")
                        .fail(ApiIssue.Code.INVALID_VALUE, "a hold is the use key in the air, with no hand named");
            }
            if (item.isPresent() && hand != Hand.MAIN) {
                at.field("item").fail(ApiIssue.Code.INVALID_VALUE, "the item is taken into the main hand");
            }
            if (pos.isPresent() && entityId.isPresent()) {
                at.field("entityId").fail(ApiIssue.Code.INVALID_VALUE, "use on a block or on an entity, not both");
            }
            if (face.isPresent() && pos.isEmpty()) {
                at.field("face").fail(ApiIssue.Code.INVALID_VALUE, "a face belongs to a pos");
            }
            if (sneak && entityId.isEmpty()) {
                at.field("sneak").fail(ApiIssue.Code.INVALID_VALUE, "sneak is for a use on an entity");
            }
        }
    }

    /** What the item was used on. */
    @Tag("kind")
    @Named("UsedOn")
    public sealed interface UsedOn permits InAir, OnBlock, OnEntity {}

    /** The item was used in the air, on no block or entity. */
    @Variant("air")
    public record InAir() implements UsedOn {}

    /** The item was used on this face of the block at {@code pos}. */
    @Variant("block")
    public record OnBlock(BlockPosition pos, Face face) implements UsedOn {}

    /**
     * {@code riding}: the vehicle afterwards. {@code screen}: the screen open afterwards on this client; {@code menu}:
     * the menu open afterwards on another bot, which has no screen.
     */
    @Variant("entity")
    public record OnEntity(
            @EntityId int entityId,
            @ResourceId String type,
            double distance,
            Optional<@ResourceId String> riding,
            Optional<String> screen,
            Optional<String> menu)
            implements UsedOn {}

    /** Where the body looked from at the click: the eye, the view, and whether the eye was under water. */
    @Named("UseEye")
    public record Eye(CommonTypes.Point pos, double yaw, double pitch, boolean inWater) {}

    /**
     * The ray the item's own use cast from the eye, for an item that casts one: a bucket, a glass bottle, a lily pad, a
     * boat, a spawn egg. Read the instant before the click on the side that clicked; the server casts its own a tick
     * later, from where it then has the player.
     */
    @Named("UseRay")
    public record Ray(
            @Doc("Which fluids stop it: none passes through all fluid (a full bucket), sourceOnly stops at a source and"
                    + " passes flowing fluid (an empty bucket, a bottle), any stops at both (a boat).")
            @OneOf(
                    name = "UseRayFluids",
                    value = {"none", "sourceOnly", "any"})
            String fluids,

            @Doc("How far it reaches, the block interaction range.") @Range(min = 0)
            double reach,

            @Doc("The block it hit; absent when it met nothing within reach.")
            Optional<RayHit> hit,

            @Doc("For a ray that only a source stops: the first flowing fluid it passed before what it hit.")
            Optional<RayFluid> passed) {}

    /** The cell a use's ray hit, the face it entered by, the block there and the fluid in it, if any. */
    @Named("UseRayHit")
    public record RayHit(
            BlockPosition pos, Face face, @ResourceId String block, Optional<RayFluid> fluid) {}

    /** A fluid in a cell: its id, whether it is a source, and its amount, 8 for a source and less as it flows. */
    @Named("UseRayFluid")
    public record RayFluid(
            BlockPosition pos,
            @ResourceId String fluid,
            boolean source,
            @Range(min = 0, max = 8) int amount) {}

    // ------------------------------------------------------------------ attackEntity

    /** The parameters of {@code mc.bot.attackEntity}: who swings, and at which entity. */
    @Named("AttackEntityParams")
    public record AttackParams(
            @Default("self") @BotRef String bot, @EntityId int entityId) {}

    // ------------------------------------------------------------------ equip

    /** What {@code mc.bot.equip} puts on. */
    @Named("EquipProfile")
    public enum Profile implements WireName {
        /** Armour, the best weapon in hand and a shield in an empty offhand. */
        BEST,
        /** The same as best. */
        COMBAT,
        /** Armour only. */
        ARMOR;

        @Override
        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** An armour slot, as named in what {@code mc.bot.equip} reports missing. */
    @Named("ArmorSlot")
    public enum ArmorSlot implements WireName {
        HEAD,
        CHEST,
        LEGS,
        FEET;

        @Override
        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The parameters of {@code mc.bot.equip}. */
    @Named("EquipParams")
    public record EquipParams(
            @Default("best") Profile profile,

            @Doc("The same as profile armor.") @Default("false")
            boolean armorOnly,

            @Doc("Slot id → item to put there first, from anywhere in the inventory; what it displaces takes the "
                    + "item's old slot. Slots: offhand.")
            Optional<@Length(max = 8) Map<String, @ResourceId String>> slots)
            implements SelfChecked {

        /** The slots {@code slots} may name. */
        public static final java.util.Set<String> SLOTS = java.util.Set.of("offhand");

        @Override
        public void check(DecodeContext at) {
            for (String slot : slots.orElse(Map.of()).keySet()) {
                if (!SLOTS.contains(slot)) {
                    at.field("slots").fail(ApiIssue.Code.INVALID_VALUE, "no slot " + slot + "; slots: " + SLOTS);
                }
            }
        }
    }

    /** What each slot holds afterwards; an empty slot is absent. */
    @Named("Loadout")
    public record Loadout(
            Optional<@ResourceId String> head,
            Optional<@ResourceId String> chest,
            Optional<@ResourceId String> legs,
            Optional<@ResourceId String> feet,
            Optional<@ResourceId String> mainHand,
            Optional<@ResourceId String> offHand) {}
}

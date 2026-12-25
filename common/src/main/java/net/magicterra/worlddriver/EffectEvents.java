package net.magicterra.worlddriver;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.magicterra.worlddriver.api.game.DriverHost;
import net.magicterra.worlddriver.api.game.WorldDriver;
import net.magicterra.worlddriver.api.methods.event.EventCatalog;
import net.magicterra.worlddriver.bot.BotRegistry;
import net.magicterra.worlddriver.game.observe.EffectLedger;
import net.magicterra.worlddriver.game.observe.RegistryIds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * The events that say what an action did to the world, fed by the driver's own common mixins rather than by each
 * loader: {@code entity.hurt}, the drops of {@code block.break} and {@code entity.death}, and the life of each item
 * entity near a driven body. Everything here runs on the server thread, so its state is plain fields.
 */
public final class EffectEvents {
    /** How near a driven body an item entity must appear to be followed. */
    private static final double FOLLOW_RANGE = 64;

    /** How many item entities are followed at once; the oldest is let go past this. */
    private static final int MOST_FOLLOWED = 4096;

    /** An item entity lies this many ticks before vanilla removes it. */
    private static final int DESPAWN_AGE = 6000;

    /** Past this many ticks of invulnerability a hit no stronger than the last is refused, as vanilla's hurt does. */
    private static final int FLASHING_TICKS = 10;

    /** How far below the world's floor vanilla removes an entity. */
    private static final int VOID_DEPTH = 64;

    /** What the contracts of the events below allow; one past its limit would not be sent at all. */
    private static final int MOST_BREAK_DROPS = 64;

    private static final int MOST_DEATH_DROPS = 256;

    private static final int LONGEST_NAME = 64;

    /**
     * The followed item entities, each with the last stack it was seen to hold: a hopper that takes one whole empties
     * the stack before it discards the entity.
     */
    private static final Map<Integer, ItemStack> FOLLOWED = new LinkedHashMap<>();

    /** The open drop windows, innermost last: a break or a death collecting the item entities it spawns. */
    private static final Deque<Window> WINDOWS = new ArrayDeque<>();

    /** Deaths decided whose drops have not been made yet, by entity id. */
    private static final Map<Integer, PendingDeath> DEATHS = new LinkedHashMap<>();

    /** The item entity whose pickup or merge is under way: its removal is reported by that, not as gone. */
    private static int explaining = -1;

    /** The item entity being hurt: removed now, it was destroyed. */
    private static int destroying = -1;

    private EffectEvents() {}

    private static final class Window {
        final List<Integer> drops = new ArrayList<>();

        /** The blocks broken, the one the break began with first; the drops are taken for that one's. */
        final List<Broken> broken = new ArrayList<>();
    }

    private record Broken(BlockPos pos, String block) {}

    private record PendingDeath(
            BlockPos pos, EventCatalog.Actor entity, Optional<EventCatalog.Actor> by, String cause) {}

    /** What {@code hurt} met on the way in; null when the attempt is not reported. */
    public record HurtBefore(float health, boolean immune, boolean blocked, boolean flashing) {}

    // ---------------------------------------------------------------- entity.hurt

    /**
     * Read before {@code target.hurt(source, amount)} runs: null unless a driver is attached, the target is alive on
     * the server, and a driven body is the target or the attacker.
     */
    public static @Nullable HurtBefore beforeHurt(LivingEntity target, DamageSource source, float amount) {
        if (target.level().isClientSide() || WorldDriver.host() == null || target.isDeadOrDying()) {
            return null;
        }
        Entity attacker = source.getEntity();
        if (!BotRegistry.drives(target) && (attacker == null || !BotRegistry.drives(attacker))) {
            return null;
        }
        boolean immune = target.isInvulnerableTo(source)
                || source.is(DamageTypeTags.IS_FIRE) && target.hasEffect(MobEffects.FIRE_RESISTANCE);
        boolean blocked = !immune && amount > 0 && target.isDamageSourceBlocked(source);
        return new HurtBefore(
                target.getHealth() + target.getAbsorptionAmount(),
                immune,
                blocked,
                target.invulnerableTime > FLASHING_TICKS);
    }

    /** {@code hurt} returned {@code landed}; report what came of it. */
    public static void afterHurt(
            LivingEntity target, DamageSource source, float amount, HurtBefore before, boolean landed) {
        DriverHost api = WorldDriver.host();
        if (api == null) {
            return;
        }
        String outcome;
        if (before.immune()) {
            outcome = "immune";
        } else if (before.blocked()) {
            outcome = "blocked";
        } else if (landed) {
            outcome = "hit";
        } else {
            outcome = before.flashing() ? "cooldown" : "immune";
        }
        double dealt = Math.max(0, before.health() - target.getHealth() - target.getAbsorptionAmount());
        if (source.getEntity() != null) {
            EffectLedger.hit(
                    source.getEntity().getId(),
                    target.getId(),
                    BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString(),
                    "hit".equals(outcome),
                    dealt);
        }
        api.emitExternal(
                EventCatalog.ENTITY_HURT,
                target.blockPosition(),
                new EventCatalog.Hurt(
                        actor(target),
                        Optional.ofNullable(source.getEntity()).map(EffectEvents::actor),
                        damageType(source),
                        outcome,
                        Math.max(0, amount),
                        dealt,
                        Math.max(0, target.getHealth())));
    }

    // ---------------------------------------------------------------- block.break and entity.death

    /** A player's break begins: the item entities spawned until {@link #endBreak} are its drops. */
    public static void beginBreak() {
        WINDOWS.addLast(new Window());
    }

    /** {@code state} at {@code pos} is about to be broken; a break under way reports it when it ends. */
    static void blockBreaking(Level level, BlockPos pos, BlockState state) {
        DriverHost api = WorldDriver.host();
        if (level.isClientSide() || api == null) {
            return;
        }
        Window w = WINDOWS.peekLast();
        if (w == null) {
            api.emitExternal(EventCatalog.BLOCK_BREAK, pos.immutable(), blockBreak(RegistryIds.blockId(state)));
            return;
        }
        w.broken.add(new Broken(pos.immutable(), RegistryIds.blockId(state)));
    }

    /**
     * The break {@link #beginBreak} opened has ended; report every block broken in it, by {@code player}. The first is
     * the one the player broke, and with {@code broke} false another mod refused it after it was recorded.
     */
    public static void endBreak(ServerPlayer player, boolean broke) {
        Window w = WINDOWS.pollLast();
        DriverHost api = WorldDriver.host();
        if (w == null || api == null) {
            return;
        }
        for (int i = broke ? 0 : 1; i < w.broken.size(); i++) {
            Broken b = w.broken.get(i);
            List<Integer> drops = i == 0 ? w.drops : List.of();
            EffectLedger.broke(player.getId(), b.pos(), b.block(), drops);
            api.emitExternal(
                    EventCatalog.BLOCK_BREAK,
                    b.pos(),
                    new EventCatalog.BlockBreak(
                            b.block(), Optional.of(actor(player)), atMost(MOST_BREAK_DROPS, drops)));
        }
    }

    private static List<Integer> atMost(int limit, List<Integer> ids) {
        return List.copyOf(ids.subList(0, Math.min(limit, ids.size())));
    }

    private static EventCatalog.BlockBreak blockBreak(String block) {
        return new EventCatalog.BlockBreak(block, Optional.empty(), List.of());
    }

    /** {@code entity}'s death is decided; it is reported once its drops are made. */
    static void dying(LivingEntity entity, DamageSource source) {
        if (entity.level().isClientSide() || WorldDriver.host() == null) {
            return;
        }
        Entity credit = source.getEntity() != null ? source.getEntity() : entity.getKillCredit();
        DEATHS.put(
                entity.getId(),
                new PendingDeath(
                        entity.blockPosition(),
                        actor(entity),
                        Optional.ofNullable(credit).map(EffectEvents::actor),
                        damageType(source)));
    }

    /** {@code entity} is about to drop its death loot. */
    public static void beginDeathDrops() {
        WINDOWS.addLast(new Window());
    }

    /** {@code entity} has dropped its death loot: report its death with those drops. */
    public static void endDeathDrops(LivingEntity entity) {
        Window w = WINDOWS.pollLast();
        PendingDeath death = DEATHS.remove(entity.getId());
        if (death != null) {
            reportDeath(death, w == null ? List.of() : w.drops);
        }
    }

    /** End of a server tick: a death that dropped nothing is reported now, with no drops. */
    static void endOfTick() {
        if (DEATHS.isEmpty()) {
            return;
        }
        List<PendingDeath> left = new ArrayList<>(DEATHS.values());
        DEATHS.clear();
        for (PendingDeath d : left) {
            reportDeath(d, List.of());
        }
    }

    /** The world closed: nothing followed or pending carries over. */
    static void clear() {
        FOLLOWED.clear();
        WINDOWS.clear();
        DEATHS.clear();
        explaining = -1;
        destroying = -1;
        EffectLedger.clear();
    }

    private static void reportDeath(PendingDeath d, List<Integer> drops) {
        EffectLedger.died(d.entity().id(), drops);
        DriverHost api = WorldDriver.host();
        if (api != null) {
            api.emitExternal(
                    EventCatalog.ENTITY_DEATH,
                    d.pos(),
                    new EventCatalog.Death(d.entity(), d.by(), d.cause(), atMost(MOST_DEATH_DROPS, drops)));
        }
    }

    // ---------------------------------------------------------------- item.*

    /** {@code item} was added to a server level: follow it if a window collects it or a driven body is near. */
    public static void itemAdded(ItemEntity item) {
        DriverHost api = WorldDriver.host();
        if (api == null || item.level().isClientSide()) {
            return;
        }
        Window w = WINDOWS.peekLast();
        if (w != null) {
            w.drops.add(item.getId());
        } else if (!nearDrivenBody(item)) {
            return;
        }
        follow(item);
        api.emitExternal(
                EventCatalog.ITEM_SPAWN,
                item.blockPosition(),
                new EventCatalog.ItemSpawn(
                        item.getId(), itemId(item), item.getItem().getCount(), Math.max(0, item.getAge())));
    }

    /**
     * Whether {@code item} is followed; the wrappers below skip their work otherwise. Never on the client: in a
     * single-player game the client's copy of an item has the server's id and runs the same hooks on the render thread,
     * and its touch ending cleared the server's mid-pickup marker, so the server's own discard of the emptied stack
     * read as a block taking it whole and failed the event's contract with a count of 0.
     */
    public static boolean followed(ItemEntity item) {
        return !item.level().isClientSide() && FOLLOWED.containsKey(item.getId());
    }

    /** {@code player} is about to touch {@code item}; returns the count before, or -1 when it is not followed. */
    public static int beginTouch(ItemEntity item) {
        if (!followed(item)) {
            return -1;
        }
        explaining = item.getId();
        return item.getItem().getCount();
    }

    /** The touch {@link #beginTouch} began has ended; report what {@code player} took. */
    public static void endTouch(ItemEntity item, Player player, int before) {
        explaining = -1;
        DriverHost api = WorldDriver.host();
        boolean gone = item.isRemoved();
        // A whole pickup puts the count back on the emptied stack after discarding it, so it reads as untouched.
        int remaining = gone ? 0 : item.getItem().getCount();
        int taken = before - remaining;
        if (gone) {
            EffectLedger.ended(item.getId());
        }
        if (api == null || taken <= 0) {
            return;
        }
        api.emitExternal(
                EventCatalog.ITEM_TAKEN,
                item.blockPosition(),
                new EventCatalog.ItemTaken(item.getId(), itemId(item), taken, remaining, Optional.of(actor(player))));
    }

    /** {@code from} is about to merge into another; true when it is followed. */
    public static boolean beginMerge(ItemEntity from) {
        if (!followed(from)) {
            return false;
        }
        explaining = from.getId();
        return true;
    }

    /** The merge {@link #beginMerge} began has ended: the followed source is now inside {@code into}. */
    public static void endMerge(ItemEntity into, ItemEntity from) {
        explaining = -1;
        DriverHost api = WorldDriver.host();
        if (api == null || !from.isRemoved()) {
            return;
        }
        FOLLOWED.remove(from.getId());
        follow(into);
        EffectLedger.merged(from.getId(), into.getId());
        api.emitExternal(
                EventCatalog.ITEM_MERGE,
                into.blockPosition(),
                new EventCatalog.ItemMerge(
                        from.getId(), into.getId(), into.getItem().getCount(), Math.max(0, into.getAge())));
    }

    /** {@code item} is about to be hurt: if this removes it, it was destroyed. */
    public static void beginItemHurt(ItemEntity item) {
        destroying = item.getId();
    }

    /** The hurt {@link #beginItemHurt} began has ended. */
    public static void endItemHurt() {
        destroying = -1;
    }

    /** {@code entity} is being removed for {@code reason}; a followed item that left untaken is reported gone. */
    public static void removed(Entity entity, Entity.RemovalReason reason) {
        if (!(entity instanceof ItemEntity item) || !followed(item)) {
            return;
        }
        final ItemStack last = item.getItem().isEmpty() ? FOLLOWED.get(item.getId()) : item.getItem();
        FOLLOWED.remove(item.getId());
        if (explaining == item.getId()) {
            return;
        }
        EffectLedger.ended(item.getId());
        DriverHost api = WorldDriver.host();
        if (api == null) {
            return;
        }
        String why = why(item, reason);
        if (why == null) {
            // Discarded with no damage, age or fall behind it: a hopper or another block took it whole.
            api.emitExternal(
                    EventCatalog.ITEM_TAKEN,
                    item.blockPosition(),
                    new EventCatalog.ItemTaken(
                            item.getId(), RegistryIds.itemId(last), last.getCount(), 0, Optional.empty()));
            return;
        }
        api.emitExternal(
                EventCatalog.ITEM_GONE,
                item.blockPosition(),
                new EventCatalog.ItemGone(item.getId(), RegistryIds.itemId(last), last.getCount(), why));
    }

    private static @Nullable String why(ItemEntity item, Entity.RemovalReason reason) {
        return switch (reason) {
            case KILLED -> "destroyed";
            case CHANGED_DIMENSION -> "dimension";
            case UNLOADED_TO_CHUNK, UNLOADED_WITH_PLAYER -> "unloaded";
            case DISCARDED -> {
                if (destroying == item.getId()) {
                    yield "destroyed";
                } else if (item.getY() < item.level().getMinBuildHeight() - VOID_DEPTH) {
                    yield "void";
                } else if (item.getAge() >= DESPAWN_AGE) {
                    yield "despawned";
                }
                yield null;
            }
        };
    }

    /** {@code item}'s stack is about to be replaced: remember the one it holds. */
    public static void restacked(ItemEntity item) {
        if (followed(item) && !item.getItem().isEmpty()) {
            FOLLOWED.put(item.getId(), item.getItem().copy());
        }
    }

    private static void follow(ItemEntity item) {
        FOLLOWED.put(item.getId(), item.getItem().copy());
        if (FOLLOWED.size() > MOST_FOLLOWED) {
            Integer eldest = FOLLOWED.keySet().iterator().next();
            FOLLOWED.remove(eldest);
        }
    }

    private static boolean nearDrivenBody(ItemEntity item) {
        for (Entity body : BotRegistry.drivenIn(item.level())) {
            if (body.distanceToSqr(item) <= FOLLOW_RANGE * FOLLOW_RANGE) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- names

    private static EventCatalog.Actor actor(Entity e) {
        Optional<String> name;
        if (e instanceof Player p) {
            name = Optional.of(p.getGameProfile().getName());
        } else {
            name = Optional.ofNullable(e.getCustomName()).map(Component::getString);
        }
        name = name.map(n -> n.substring(0, Math.min(LONGEST_NAME, n.length())));
        return new EventCatalog.Actor(
                e.getId(), BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(), name);
    }

    private static String damageType(DamageSource source) {
        return source.typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("minecraft:generic");
    }

    private static String itemId(ItemEntity item) {
        return RegistryIds.itemId(item.getItem());
    }
}

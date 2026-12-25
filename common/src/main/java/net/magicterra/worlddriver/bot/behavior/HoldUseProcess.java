package net.magicterra.worlddriver.bot.behavior;

import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.Equipment;
import net.magicterra.worlddriver.game.body.Menus;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Holds the use key in the air, as a player keeps the right button down: eating or drinking to the end, a drawn bow, an
 * item that opens its menu on a long press. One click only starts such a use; the game finishes it with the key held
 * the whole time. Ends at the conditions it was given, or when cancelled; with none it holds until then.
 */
public final class HoldUseProcess implements BotProcess {

    /** Why it let go. */
    public enum End {
        TICKS,
        CONSUMED,
        SCREEN
    }

    private final Item take; // taken into the main hand before the hold, or null to hold what is in hand

    private final int maxTicks; // 0: no limit

    private final boolean untilConsumed;

    private final boolean untilScreen;

    private boolean taken;

    private Item item; // what was in hand as the hold began, or null for empty hands; once consumed, what was

    private int countBefore;

    private Item offhand; // what the offhand held then, or null; the game uses it when the main hand's item has no use

    private int offhandBefore;

    private boolean menuBefore;

    private int containerBefore;

    private boolean began;

    private int ticks;

    private End end;

    private String failure;

    /**
     * Takes {@code take} into the main hand when it is not null, then holds for at most {@code maxTicks} (0 for no
     * limit), until the item is used up, or until a menu opens.
     */
    public HoldUseProcess(Item take, int maxTicks, boolean untilConsumed, boolean untilScreen) {
        this.take = take;
        this.maxTicks = maxTicks;
        this.untilConsumed = untilConsumed;
        this.untilScreen = untilScreen;
    }

    @Override
    public String kind() {
        return "holdUse";
    }

    @Override
    public boolean handOnly() {
        return true;
    }

    @Override
    public void attach(BotState st) {
        // No slot: it reports through its action.
    }

    /** The item that was consumed, else the one in hand as the hold began, or null. */
    public Item item() {
        return item;
    }

    /** Ticks the key was held. */
    public int heldTicks() {
        return ticks;
    }

    /** Why it let go, or null while it holds or after a failure. */
    public End end() {
        return end;
    }

    @Override
    public boolean tick(Body a, WorldView w, BotState st) {
        Player p = a.asPlayer();
        Equipment hands = a.equipment().orElse(null);
        Menus menus = a.menus().orElse(null);
        if (p == null || hands == null || menus == null) {
            failure = Readiness.Reason.NO_HANDS;
            return true;
        }
        if (take != null && !taken) {
            if (!hands.holdItem(take)) {
                failure = "no " + BuiltInRegistries.ITEM.getKey(take) + " in the inventory";
                return true;
            }
            // The use waits a tick, so the server sees the new item in hand before the key goes down.
            taken = true;
            return false;
        }
        if (!began) {
            ItemStack inHand = p.getMainHandItem().isEmpty() ? p.getOffhandItem() : p.getMainHandItem();
            item = inHand.isEmpty() ? null : inHand.getItem();
            if (item == null && untilConsumed) {
                failure = "both hands are empty, so there is nothing to consume";
                return true;
            }
            countBefore = item == null ? 0 : p.getInventory().countItem(item);
            offhand = p.getOffhandItem().isEmpty() ? null : p.getOffhandItem().getItem();
            offhandBefore = offhand == null ? 0 : p.getInventory().countItem(offhand);
            menuBefore = menus.menuOpen();
            containerBefore = p.containerMenu.containerId;
            began = true;
        }
        End now = ended(p, menus);
        if (now != null) {
            end = now;
            hands.commandUseItem(false);
            return true;
        }
        hands.commandUseItem(true);
        ticks++;
        return false;
    }

    private End ended(Player p, Menus menus) {
        if (untilConsumed && item != null && p.getInventory().countItem(item) < countBefore) {
            return End.CONSUMED;
        }
        if (untilConsumed && offhand != null && p.getInventory().countItem(offhand) < offhandBefore) {
            item = offhand;
            return End.CONSUMED;
        }
        boolean opened = menus.menuOpen() && (!menuBefore || p.containerMenu.containerId != containerBefore);
        if (untilScreen && opened) {
            return End.SCREEN;
        }
        return maxTicks > 0 && ticks >= maxTicks ? End.TICKS : null;
    }

    @Override
    public void letGo(Body body) {
        body.equipment().ifPresent(h -> h.commandUseItem(false));
    }

    @Override
    public String failure() {
        return failure;
    }
}

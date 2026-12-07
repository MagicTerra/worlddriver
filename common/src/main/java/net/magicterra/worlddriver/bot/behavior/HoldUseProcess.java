package net.magicterra.worlddriver.bot.behavior;

import net.magicterra.worlddriver.bot.world.WorldView;
import net.magicterra.worlddriver.game.body.Body;
import net.magicterra.worlddriver.game.body.Equipment;
import net.magicterra.worlddriver.game.body.Menus;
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

    private final int maxTicks; // 0: no limit

    private final boolean untilConsumed;

    private final boolean untilScreen;

    private Item item; // what was in hand as the hold began, or null for an empty hand

    private int countBefore;

    private boolean menuBefore;

    private int containerBefore;

    private boolean began;

    private int ticks;

    private End end;

    private String failure;

    /** Holds for at most {@code maxTicks} (0 for no limit), until the item is used up, or until a menu opens. */
    public HoldUseProcess(int maxTicks, boolean untilConsumed, boolean untilScreen) {
        this.maxTicks = maxTicks;
        this.untilConsumed = untilConsumed;
        this.untilScreen = untilScreen;
    }

    @Override
    public String kind() {
        return "holdUse";
    }

    @Override
    public void attach(BotState st) {
        // No slot: it reports through its action.
    }

    /** The item that was in hand as the hold began, or null. */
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
        if (!began) {
            ItemStack inHand = p.getMainHandItem().isEmpty() ? p.getOffhandItem() : p.getMainHandItem();
            item = inHand.isEmpty() ? null : inHand.getItem();
            countBefore = item == null ? 0 : p.getInventory().countItem(item);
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

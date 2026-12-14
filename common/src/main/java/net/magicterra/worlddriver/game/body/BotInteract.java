package net.magicterra.worlddriver.game.body;

import static net.magicterra.worlddriver.config.Mod.LOG;

import java.util.Locale;
import java.util.function.Predicate;
import net.magicterra.worlddriver.config.GameConfig;
import net.magicterra.worlddriver.game.observe.BuildBlocks;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Player-facing interaction helpers: aiming, hotbar/tool selection, block placement, key release, and food/hand/face
 * parsing. Extracted from the former {@code BotApiImpl} god-class; pulled in via {@code import static …BotInteract.*}.
 */
public final class BotInteract {

    /** Horizontal distance from a block's centre inside which a vertical ray from the eye still hits its face. */
    private static final double OVERHEAD_AIM_RADIUS = 0.35;

    /** The player tick of the last destroy drive or cooldown tick, so the two never both count one tick. */
    private static int drivenAtTick = -1;

    /** The player tick of the last drive refused because the crosshair was not on its cell, or -1 after a drive. */
    private static int refusedAtTick = -1;

    /** The cell of the refusal streak already logged, so a streak logs once; a drive ends the streak. */
    private static BlockPos refusalLoggedCell;

    /** The right-click delay {@code Minecraft.startUseItem} sets on every use, in ticks. */
    private static final int USE_DELAY_TICKS = 4;

    /** The block and face of the place-refusal streak already logged; a click ends the streak. */
    private static String placeRefusalLogged;

    private BotInteract() {}

    /**
     * Advance the break on {@code cell} for one client tick, and swing for it.
     *
     * <p><b>Why this is a static here instead of two lines at the call site.</b> A chain class lives in the scheduler
     * and is CONSTRUCTED on a dedicated server — the pure-logic gate tests build chains directly to drive their
     * matrices. Those classes may hold {@code LocalPlayer} locals and call methods ON them; that has always been fine.
     * What is NOT fine is naming a client class the chain never named before: writing
     * {@code mc.gameMode.continueDestroyBlock(…)} inline puts an {@code invokevirtual} on {@code MultiPlayerGameMode}
     * into the chain's own bytecode, linking that class pulls {@code LocalPlayer} in with it, and the server's class
     * loader refuses — "Cannot load class net.minecraft.client.player.LocalPlayer in environment type SERVER" on
     * Fabric, "invalid dist DEDICATED_SERVER" on NeoForge. Five gate scenes died at zero ticks, both loaders, the
     * moment that line landed.
     *
     * <p>Routing it through here is the shape that provably survives: this class already names
     * {@code MultiPlayerGameMode} eight times over, and the same chains have always called {@code aimAtBlockSnap} /
     * {@code selectBestToolFor} here without the loader minding — an {@code invokestatic} resolves its owner, not its
     * owner's dependencies.
     *
     * <p><b>The rule this paragraph used to state was not sharp enough, and it cost a day.</b> It said "a scheduler
     * class may pass a client type around, but must not call into one". Calling is not the discriminator: the last
     * green build of {@code DrownEscapeChain} called {@code KeyMapping.setDown}, {@code ClientLevel.getBlockState} and
     * {@code Minecraft.getInstance} and loaded fine. <b>The discriminator is the WIDENING: handing a client type to a
     * parameter declared as a wider type</b> ({@code Player}/{@code Entity}) forces the verifier to LOAD
     * {@code LocalPlayer} to prove the subtype relation, and a dedicated server has no such class. A
     * {@code LocalPlayer} held in a local and called on its own methods was never the problem. Full account in
     * {@code docs/design/drowning-escape.md}.
     *
     * <p>The swing is not decoration — see {@code BlockInteraction#breakHold}. Vanilla swings on every successful
     * {@code continueDestroyBlock} tick, and a dig without one is both visibly armless and, to a third-party server, a
     * mining-without-swinging anticheat signature.
     */
    public static boolean continueDestroy(Minecraft mc, LocalPlayer p, BlockPos cell) {
        if (mc == null || mc.gameMode == null || mc.level == null || p == null || cell == null) {
            return false;
        }
        Direction face = driveFace(mc, p, cell);
        if (face == null) {
            return false;
        }
        // A new dig starts the way a click does (Minecraft.startAttack → startDestroyBlock), not the
        // way a held button does. Only once the 5-tick destroyDelay the LAST break left behind is
        // burned: startDestroyBlock never reads it, so an instant-break block (and every block in
        // creative) would go one per tick where a held button goes one per six. continueDestroyBlock
        // is what counts it down; burning it before the cell is reached is Digging.preDigNextBreak's
        // job (live cliff stair cuts: 9 ticks for a 3-tick grass block).
        BlockState was = mc.level.getBlockState(cell);
        final boolean ok = mc.gameMode.isDestroying() || mc.gameMode.destroyDelay > 0
                ? mc.gameMode.continueDestroyBlock(cell, face)
                : mc.gameMode.startDestroyBlock(cell, face);
        // The client removes the block the moment its break completes, before the server confirms it.
        BlockEdits.dug(p, cell, was, mc.level.getBlockState(cell));
        drivenAtTick = p.tickCount;
        if (ok) {
            p.swing(InteractionHand.MAIN_HAND);
        }
        // Vanilla's next attack pass stands aside for this drive (see ClientIntents) — the
        // per-tick stopDestroyBlock that used to zero the progress never runs while we drive.
        ClientIntents.assertDig(cell);
        return ok;
    }

    /**
     * The block a click would land on now, as vanilla's own crosshair pick finds it, or null when the crosshair is on
     * air, an entity or nothing in reach.
     *
     * <p>Vanilla picks at the start of the client tick and the bot runs at its end, so {@code mc.hitResult} is the pick
     * through last tick's rotation. After an exact aim this tick ({@link LookController#exactAimThisTick}) the pick is
     * taken again here, through the game renderer's own {@code pick}, entities included: that rotation is kept and
     * drawn as it is, so this is the crosshair the next tick's pick will see, and a drive sent now reaches the server
     * when a person's click on that crosshair would. Any other turn is still to be clamped and drawn trailing, so the
     * pick from the start of the tick is the only honest reading. Off the client thread no pick is taken; the frames
     * keep the last one current.
     */
    public static BlockHitResult crosshairBlock(Minecraft mc, LocalPlayer p) {
        if (LookController.exactAimThisTick()
                && mc.isSameThread()
                && mc.gameRenderer != null
                && mc.getCameraEntity() == p) {
            mc.gameRenderer.pick(1.0F);
        }
        return mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    /**
     * The face a drive on {@code cell} passes the game mode, or null when the drive is refused.
     *
     * <p>A person breaks only what the crosshair is on, and the server checks nothing but reach, so under
     * {@link GameConfig#digOnlyUnderCrosshair} the cell has to be the crosshair's own and the face the one it is on:
     * the computed cell let the bot break an ore at its feet while the crosshair sat on the block above it. Refused,
     * the tick drives nothing and asserts no stand-aside, so vanilla's next attack pass aborts the break exactly as it
     * does when a held button's crosshair slips off; the caller's aim is what brings the crosshair back.
     */
    private static Direction driveFace(Minecraft mc, LocalPlayer p, BlockPos cell) {
        if (!GameConfig.digOnlyUnderCrosshair) {
            return BotUtil.faceTowardEye(cell, p);
        }
        BlockHitResult hit = crosshairBlock(mc, p);
        if (hit == null || !hit.getBlockPos().equals(cell)) {
            noteRefusal(p, cell, hit);
            return null;
        }
        refusedAtTick = -1;
        refusalLoggedCell = null;
        return hit.getDirection();
    }

    /** Whether the last dig drive of this player tick was refused because the crosshair was not on its cell. */
    public static boolean digRefused(LocalPlayer p) {
        return p != null && refusedAtTick == p.tickCount;
    }

    /** Record a refused drive, and log the first refusal on each cell so a streak costs one row. */
    private static void noteRefusal(LocalPlayer p, BlockPos cell, BlockHitResult hit) {
        refusedAtTick = p.tickCount;
        if (cell.equals(refusalLoggedCell)) {
            return;
        }
        refusalLoggedCell = cell.immutable();
        LOG.info(
                "[dig] refused {}: the crosshair is on {}",
                cell.toShortString(),
                hit == null ? "no block" : hit.getBlockPos().toShortString() + " " + hit.getDirection());
    }

    /**
     * Count vanilla's post-break {@code destroyDelay} down by one tick while no dig is in flight, as a held attack
     * button on a block in reach does: {@code continueDestroyBlock} only decrements the delay while it is above zero,
     * and never touches the cell. Not when this tick already drove a dig, since vanilla counts it once a tick; not on
     * air or out of reach, where vanilla's own attack pass would not call it either. Under
     * {@link GameConfig#digOnlyUnderCrosshair} the block is the one under the crosshair, whichever it is, as for a held
     * button; {@code cell} is only the block the caller expects there.
     */
    public static boolean burnDigCooldown(Minecraft mc, LocalPlayer p, BlockPos cell) {
        if (mc == null || mc.gameMode == null || mc.level == null || p == null || cell == null) {
            return false;
        }
        if (mc.gameMode.destroyDelay <= 0 || mc.gameMode.isDestroying() || drivenAtTick == p.tickCount) {
            return false;
        }
        BlockPos at = cell;
        Direction face = BotUtil.faceTowardEye(cell, p);
        if (GameConfig.digOnlyUnderCrosshair) {
            BlockHitResult hit = crosshairBlock(mc, p);
            if (hit == null) {
                return false;
            }
            at = hit.getBlockPos();
            face = hit.getDirection();
        } else if (!BotUtil.eyeWithin(p, cell, p.blockInteractionRange())) {
            return false;
        }
        if (mc.level.getBlockState(at).isAir()) {
            return false;
        }
        mc.gameMode.continueDestroyBlock(at, face);
        drivenAtTick = p.tickCount;
        p.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    /**
     * Internal — used by BuildProcess to drive the real placement pipeline instead of the legacy server.setBlock
     * bypass.
     *
     * <p><b>Callable from any thread; the click itself always runs on the client thread.</b> This javadoc used to say
     * "must be called from the client thread", and nothing enforced it, so the journey scenes — which drive a
     * {@code ClientPlayerBody} from the SERVER thread — walked straight through. Everything under
     * {@code mc.gameMode.useItemOn} is client-state mutation: {@code BlockItem.place} → {@code ClientLevel.playSound} →
     * {@code SoundManager.play} → {@code SoundEngine.play} → {@code HashMap.put}, while the Render thread iterates that
     * very map in {@code SoundEngine.tickNonPaused}. On 2026-08-25 the two met and threw a
     * {@link java.util.ConcurrentModificationException} on the Render thread, killing a 45-minute ladder at rung 12
     * (crash-2026-08-25_08.40.53-client.txt). The race is old — j54 already ran 11 placements off-thread and survived.
     * What made it fire was the ramp's PENDING fix landing and roughly doubling placements per run: the same dice,
     * thrown twice as often.
     *
     * <p><b>The off-thread path enqueues and returns; it does NOT wait.</b> Deliberate, and the two halves compose:
     * {@code JourneyRamp}'s {@code Stop.PENDING} already made the placement verdict asynchronous — nobody reads the
     * outcome in the calling tick, they re-read the world {@code PLACE_ROUND_TRIP} ticks later. The caller needs a
     * delivery, not a result. Blocking the server thread on the client's queue would buy nothing and cost two things: a
     * one-frame server stall per placement, and a shutdown/pause deadlock the moment the client thread is itself
     * waiting on the server.
     *
     * <p><b>The off-thread return is {@link InteractionResult#PASS} and means "deferred", never "refused".</b> Nothing
     * may branch on it. All FOUR call sites discard it today ({@code ClientPlayerBody.placeOn} and {@code useBlock} are
     * {@code void}; {@link #navigatorPlace} ignores it; and this method's own {@code mc.execute} re-dispatch below
     * drops the result of the hop by construction) — a caller wanting an outcome must read the world after the round
     * trip, exactly as the ramp does. This said "three" and named three, which is what a grep returning four leaves a
     * reader unable to reconcile; the invariant is unchanged, only the count was short.
     *
     * <p>On the client thread this is byte-identical to the old body: the guard is the only added statement, so
     * BuildProcess / TowerProcess / BridgeProcess / SleepProcess are untouched.
     */
    public static InteractionResult clientUseItemOn(Minecraft mc, LocalPlayer p, BlockPos clickBlock, Direction face) {
        if (!mc.isSameThread()) {
            // A DIFFERENT tag from the [place] row below, on purpose, for two reasons. The criterion
            // that proves this fix is "zero [place] rows printed from the server thread", so the
            // deferral must not print one — a stub row with a fabricated result= would muddy the very
            // instrument by construction. And counting [placeEnqueue] rows against [place] turns a
            // queue that silently drops work into a countable discrepancy instead of a placement that
            // simply never happened.
            LOG.info(
                    "[placeEnqueue] queued for the client thread clicked={} face={} fromThread={}",
                    clickBlock.toShortString(),
                    face,
                    Thread.currentThread().getName());
            mc.execute(() -> clientUseItemOn(mc, p, clickBlock, face));
            return InteractionResult.PASS;
        }
        // A deferred click can land after the world was left, when the game mode is gone.
        if (mc.gameMode == null) {
            return InteractionResult.PASS;
        }
        double cx = clickBlock.getX() + 0.5 + face.getStepX() * 0.5;
        double cy = clickBlock.getY() + 0.5 + face.getStepY() * 0.5;
        double cz = clickBlock.getZ() + 0.5 + face.getStepZ() * 0.5;
        return click(mc, p, new BlockHitResult(new Vec3(cx, cy, cz), face, clickBlock, false));
    }

    /**
     * Place against {@code face} of {@code clickBlock} the way a person does: through the crosshair.
     *
     * <p>Under {@link GameConfig#placeOnlyUnderCrosshair} the aim goes at once to a point of that face the eye can see
     * ({@link BlockSight#visibleFacePoint}), the game's own crosshair pick is taken through that aim, and the click
     * carries the pick: refused when no point of the face shows or the pick lands on another block or face. The server
     * checks only reach, so a computed hit placed blocks against faces a person could not have clicked. Under
     * {@link GameConfig#placeWaitsForUseDelay} the click also waits for vanilla's right-click delay and starts it
     * again, as {@code Minecraft.startUseItem} does. With both off this is {@link #clientUseItemOn}.
     *
     * <p>Off the client thread it is deferred like {@link #clientUseItemOn}; the result then says nothing.
     */
    public static InteractionResult clientPlace(Minecraft mc, LocalPlayer p, BlockPos clickBlock, Direction face) {
        if (!GameConfig.placeOnlyUnderCrosshair && !GameConfig.placeWaitsForUseDelay) {
            return clientUseItemOn(mc, p, clickBlock, face);
        }
        if (!mc.isSameThread()) {
            mc.execute(() -> clientPlace(mc, p, clickBlock, face));
            return InteractionResult.PASS;
        }
        if (mc.gameMode == null || p == null) {
            return InteractionResult.PASS;
        }
        if (!placeReady(mc)) {
            return InteractionResult.PASS;
        }
        BlockHitResult hit;
        if (GameConfig.placeOnlyUnderCrosshair) {
            Vec3 point =
                    BlockSight.visibleFacePoint(p, p.getEyePosition(), clickBlock, face, p.blockInteractionRange());
            if (point == null) {
                notePlaceRefusal(clickBlock, face, null);
                return InteractionResult.FAIL;
            }
            BotUtil.aimAt(p, point.x, point.y, point.z);
            LookController.requestSnap();
            hit = crosshairBlock(mc, p);
            if (hit == null || !hit.getBlockPos().equals(clickBlock) || hit.getDirection() != face) {
                notePlaceRefusal(clickBlock, face, hit);
                return InteractionResult.FAIL;
            }
        } else {
            hit = new BlockHitResult(Vec3.atCenterOf(clickBlock).relative(face, 0.5), face, clickBlock, false);
        }
        placeRefusalLogged = null;
        if (GameConfig.placeWaitsForUseDelay) {
            mc.rightClickDelay = USE_DELAY_TICKS;
        }
        return click(mc, p, hit);
    }

    /**
     * Whether a placement click may go now: always, unless {@link GameConfig#placeWaitsForUseDelay} holds it until
     * vanilla's right-click delay has counted down. The delay counts down once a client tick on its own.
     */
    public static boolean placeReady(Minecraft mc) {
        return !GameConfig.placeWaitsForUseDelay || mc.rightClickDelay <= 0;
    }

    /**
     * Tell the server where {@code p} looks now, ahead of a click on a block. That packet carries no rotation, and one
     * set this tick otherwise reaches the server with the tick's movement, after the click: a bed placed right after a
     * turn took the facing from before it and put its head in the player's own cell. Vanilla's use of an item in the
     * air carries the rotation for the same reason.
     */
    public static void sendLook(Minecraft mc, LocalPlayer p) {
        ClientPacketListener connection = mc.getConnection();
        if (connection != null) {
            connection.send(new ServerboundMovePlayerPacket.Rot(p.getYRot(), p.getXRot(), p.onGround()));
        }
    }

    /** Log the first refused place on each face, so a streak of refusals costs one row. */
    private static void notePlaceRefusal(BlockPos clickBlock, Direction face, BlockHitResult hit) {
        String key = clickBlock.toShortString() + " " + face;
        if (key.equals(placeRefusalLogged)) {
            return;
        }
        placeRefusalLogged = key;
        LOG.info(
                "[place] refused {} {}: the crosshair is on {}",
                clickBlock.toShortString(),
                face,
                hit == null ? "no point of that face" : hit.getBlockPos().toShortString() + " " + hit.getDirection());
    }

    /** Use the held item on {@code hit} through the game mode, swing on success, and log the row below. */
    private static InteractionResult click(Minecraft mc, LocalPlayer p, BlockHitResult hit) {
        BlockPos clickBlock = hit.getBlockPos();
        Direction face = hit.getDirection();
        // Don't touch the sneak state here — placement callers (BuildProcess /
        // TowerProcess / BridgeProcess) deliberately sneak to shrink the player
        // AABB before clicking (Baritone MovementHelper.attemptToPlaceABlock
        // pattern). An unconditional setShiftKeyDown(false) would break the
        // very check vanilla uses to allow the placement. Callers that need to
        // NOT be sneaking (e.g. SleepProcess clicking a bed) should release the
        // shift key themselves before calling.
        ItemStack held = p.getMainHandItem();
        // Read before the click: a stack emptied by it answers air.
        Item heldItem = held.getItem();
        boolean replaceable = p.level().getBlockState(clickBlock).canBeReplaced();
        sendLook(mc, p);
        InteractionResult r = mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
        if (r.consumesAction()) {
            p.swing(InteractionHand.MAIN_HAND);
            if (heldItem instanceof BlockItem bi) {
                // A replaceable cell (grass, snow) takes the block itself; any other gets it on the clicked face.
                BlockPos landed = replaceable ? clickBlock : clickBlock.relative(face);
                if (p.level().getBlockState(landed).is(bi.getBlock())) {
                    BlockEdits.PLACED.record(p, landed, bi.getBlock());
                }
            }
        }
        // UNCONDITIONAL, and that is the point. Without this row a ladder could not answer "the run
        // lost ten cobblestone between two rungs — where?", because the only placement path in the
        // game would log nothing at the verbosity a ladder runs at. A reading that exists only under
        // navigatorDebug is a reading the ladder never takes, and a zero-row log then cannot tell "it
        // never placed" from "it never printed". Placements are rare enough (a tower course is one)
        // that the volume is not worth the blind spot.
        // The row says neighbour→<what is actually there now>, NOT "landing cell". useItemOn is ONE
        // verb for two different acts: placing a block, and interacting with one (opening a chest,
        // using a table — those show up as held=minecraft:air accepted). Calling the neighbour cell a
        // landing cell makes a reader count interactions as placements. The cell's post-call state is
        // the only thing that separates them, and the client predicts a placement in the same tick,
        // so it is readable right here.
        BlockPos target = clickBlock.relative(face);
        LOG.info(
                "[place] {} action={} held={} clicked={} face={} neighbour={}→{} botY={} result={}",
                r.consumesAction() ? "accepted" : "refused",
                heldItem instanceof BlockItem ? "place" : "interact",
                BuiltInRegistries.ITEM.getKey(heldItem) + "×" + held.getCount(),
                clickBlock.toShortString(),
                face,
                target.toShortString(),
                BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(target).getBlock()),
                String.format(Locale.ROOT, "%.3f", p.getY()),
                r);
        return r;
    }

    /**
     * Close any open server-side container (furnace/chest/table) and return to the plain inventory menu. Headless,
     * opening a block container sets {@code player.containerMenu} on both sides but never spawns a client
     * {@code Screen}, so {@code mc.setScreen(null)} is a no-op and the container LEAKS — every later
     * {@code handleInventoryMouseClick} carries the inventory menu's id (0), which the game silently ignores while a
     * different container is "open" (id mismatch). That stranded a furnace from one process and broke the next
     * process's inventory clicks. This sends the real close packet AND resets the local menu, so subsequent
     * inventory-menu clicks land. Safe to call when nothing is open (no-op).
     */
    public static void closeContainer(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p != null && p.containerMenu != p.inventoryMenu) {
            if (p.connection != null) {
                p.connection.send(new ServerboundContainerClosePacket(p.containerMenu.containerId));
            }
            p.closeContainer(); // Player.closeContainer(): containerMenu = inventoryMenu
        }
        if (mc.screen != null) {
            mc.setScreen(null);
        }
    }

    /**
     * The idle release: the seven movement keybinds and the bot's dig latch. The use latch is deliberately not here —
     * the shield/heal/eat arbitration in {@code BotBrain.act} sets it BEFORE this runs on an idle tick, so clearing it
     * here would undo them every tick.
     */
    public static void releaseKeys() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) {
            return;
        }
        for (KeyMapping k : new KeyMapping[] {
            mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft,
            mc.options.keyRight, mc.options.keyJump, mc.options.keySprint,
            mc.options.keyShift
        }) {
            k.setDown(false);
        }
        ClientIntents.holdDig(false);
        // Also reset the player's logical sneak flag — BridgeProcess holds it
        // for the whole sneak-walk; cancel must clear it or the player stays
        // crouched after the process ends.
        if (mc.player != null) {
            mc.player.setShiftKeyDown(false);
        }
    }

    /**
     * Points the crosshair at {@code block} at once, exempt from the camera slew limit for this tick: at its centre,
     * or, under {@link GameConfig#digOnlyUnderCrosshair} with the centre hidden, at a point of it the eye can see
     * ({@link BlockSight}). The centre ray of an ore at the feet beside the stand clips the block above it, and with
     * the dig bound to the crosshair a centre aim there is a dig that never starts. Nothing visible: the centre, and
     * the dig is refused until the caller moves or clears the way.
     */
    public static void aimAtBlockSnap(LocalPlayer p, BlockPos block) {
        HandVerbs.turn(p, blockAim(p, block));
        // Functional exact aim: vanilla's use-item pass / interaction raycasts off
        // the crosshair, so this snap must NOT be rate-limited by the global camera
        // slew (a lagged crosshair would mine/click the wrong block). Exempt this one
        // tick — see LookController. Cosmetic aims (synthetic placement, look-down)
        // do NOT call this, so they stay smoothed.
        LookController.requestSnap();
    }

    /**
     * One camera-slew step toward the aim {@link #aimAtBlockSnap} takes on {@code block}; true, without turning, once
     * the rest of the turn fits in one step or the slew is off. The snap exists so the crosshair is exactly on the
     * block on the tick the dig starts, and for a turn of a hundred degrees or more it drew as a jump; a turn taken
     * this way first leaves the snap no bigger than any slewed turn.
     */
    public static boolean turnTowardBlock(LocalPlayer p, BlockPos block) {
        if (!GameConfig.cameraSlew) {
            return true;
        }
        float[] aim = blockAim(p, block);
        float yawLeft = Mth.wrapDegrees(aim[0] - p.getYRot());
        float pitchLeft = aim[1] - p.getXRot();
        float yawStep = GameConfig.cameraSlewDegPerTick;
        float pitchStep = GameConfig.cameraPitchSlewDegPerTick;
        if (Math.abs(yawLeft) <= yawStep && Math.abs(pitchLeft) <= pitchStep) {
            return true;
        }
        // Added to the current yaw rather than written as the aim's own number, which differs from it by whole turns.
        HandVerbs.turn(p, new float[] {
            p.getYRot() + Mth.clamp(yawLeft, -yawStep, yawStep),
            p.getXRot() + Mth.clamp(pitchLeft, -pitchStep, pitchStep)
        });
        return false;
    }

    /**
     * The yaw and pitch that put the crosshair on {@code block}: at its centre, or, under
     * {@link GameConfig#digOnlyUnderCrosshair} with the centre hidden, at a point of it the eye can see.
     */
    private static float[] blockAim(LocalPlayer p, BlockPos block) {
        Vec3 eye = p.getEyePosition();
        Vec3 centre = Vec3.atCenterOf(block);
        Vec3 point =
                GameConfig.digOnlyUnderCrosshair ? BlockSight.visiblePoint(p, block, p.blockInteractionRange()) : null;
        boolean atCentre = point == null || point.distanceToSqr(centre) < 1.0e-9;
        double dx = centre.x - eye.x;
        double dz = centre.z - eye.z;
        if (GameConfig.aimOverheadKeepsYaw
                && atCentre
                && dx * dx + dz * dz < OVERHEAD_AIM_RADIUS * OVERHEAD_AIM_RADIUS
                && Math.abs(centre.y - eye.y) > 0.5) {
            // Within this radius of the column a vertical ray still lands on the block's face, so the yaw is free;
            // see GameConfig.aimOverheadKeepsYaw for why it must not follow the drift.
            return new float[] {p.getYRot(), centre.y > eye.y ? -90f : 90f};
        }
        Vec3 at = point == null ? centre : point;
        return HandVerbs.anglesTo(eye, at.x, at.y, at.z);
    }

    /** Efficiency as this level's registry has it, or null for a data pack without the vanilla enchantment. */
    private static Holder<Enchantment> efficiency(Level lvl) {
        try {
            return lvl.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY);
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * A stack's destroy speed against {@code bs} including its Efficiency enchant (+level²+1 once the tool already
     * beats bare hand), matching the vanilla Player.getDestroySpeed path the A* breakCost estimates with. {@code eff}
     * may be null (no enchant registry / data pack) → raw tool speed.
     */
    public static float effSpeed(ItemStack stk, BlockState bs, Holder<Enchantment> eff) {
        float sp = stk.getDestroySpeed(bs);
        if (sp > 1f && eff != null) {
            int el = EnchantmentHelper.getItemEnchantmentLevel(eff, stk);
            if (el > 0) {
                sp += el * el + 1;
            }
        }
        return sp;
    }

    /**
     * Swap to the tool {@link ToolPick} ranks first for a block, pulling from the FULL inventory. Scans the hotbar
     * first (a plain select), then the MAIN inventory (menu slots 9-35): a strictly-better tool stranded off-hotbar is
     * SWAPped into the hotbar (prefer an empty slot, else the held slot) — mirrors the pillar-block reach in
     * {@link #ensureHoldingPillarBlock}. Without the main-inventory reach a bot whose crafted pickaxes overflowed the
     * hotbar mines stone BARE-HANDED (5× slower); the slow break trips the Navigator's stall clock, which re-picks and
     * re-aims at an adjacent block before the first finishes — the churn of digging a little here and a little there,
     * with the view moving away before any block breaks (live 2026-07-11: two stone_pickaxes stranded in slots 33/34
     * while the bot held cobblestone; the escape carve then timed out on bare-hand stone).
     */
    public static void selectBestToolFor(Minecraft mc, BlockPos pos) {
        LocalPlayer p = mc.player;
        Level lvl = mc.level;
        if (p == null || lvl == null) {
            return;
        }
        BlockState bs = lvl.getBlockState(pos);
        Inventory inv = p.getInventory();
        // Speeds count Efficiency as the planner's breakCost does, and both rank by ToolPick, so the
        // planner prices the dig this pick makes; a data pack missing the enchant falls back to raw speed.
        Holder<Enchantment> eff = efficiency(lvl);
        // Baseline = currently held item; a candidate wins by ToolPick's order. An empty hotbar slot is the bare hand.
        int bestSlot = -1;
        ItemStack best = inv.getSelected();
        float bestSpeed = effSpeed(best, bs, eff);
        boolean bestCorrect = best.isCorrectToolForDrops(bs);
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stk = inv.items.get(slot);
            if (slot == inv.selected) {
                continue;
            }
            float sp = effSpeed(stk, bs, eff);
            boolean cor = stk.isCorrectToolForDrops(bs);
            if (ToolPick.better(stk, sp, cor, best, bestSpeed, bestCorrect)) {
                bestSlot = slot;
                best = stk;
                bestSpeed = sp;
                bestCorrect = cor;
            }
        }
        // Main inventory (menu slots 9-35): find a tool that beats the best hotbar
        // option, seeded from the post-hotbar-scan best so we only swap when it is a
        // real upgrade (no needless swaps when the hotbar already holds an adequate tool).
        AbstractContainerMenu menu = p.inventoryMenu;
        int bestMainMenuSlot = -1;
        ItemStack mainBest = best;
        float mainSpeed = bestSpeed;
        boolean mainCorrect = bestCorrect;
        for (int ms = 9; ms <= 35; ms++) {
            ItemStack stk = menu.getSlot(ms).getItem();
            if (stk.isEmpty()) {
                continue;
            }
            float sp = effSpeed(stk, bs, eff);
            boolean cor = stk.isCorrectToolForDrops(bs);
            if (ToolPick.better(stk, sp, cor, mainBest, mainSpeed, mainCorrect)) {
                bestMainMenuSlot = ms;
                mainBest = stk;
                mainSpeed = sp;
                mainCorrect = cor;
            }
        }
        if (bestMainMenuSlot >= 0 && mc.gameMode != null) {
            int hb = inv.selected; // default: swap into the held slot
            for (int h = 0; h < 9; h++) {
                if (inv.items.get(h).isEmpty()) {
                    hb = h;
                    break;
                } // prefer empty (keep tools)
            }
            mc.gameMode.handleInventoryMouseClick(menu.containerId, bestMainMenuSlot, hb, ClickType.SWAP, p);
            selectHotbar(p, hb);
            return;
        }
        if (bestSlot >= 0) {
            selectHotbar(p, bestSlot);
        }
    }

    /**
     * Hold the footing {@link BuildBlocks#bestFootingSlot} picks from the whole inventory: dug stone and dirt first,
     * then any other usable block, gathered wood last. False when there is none.
     *
     * <p>The bag counts. A hotbar of wool with dirt in the bag spent the wool, which was what the player was
     * collecting, and a hotbar of logs with cobble in the bag spent the logs a rung existed to collect.
     */
    public static boolean ensureHoldingPlaceableAny(Minecraft mc) {
        return holdFooting(mc, false, BuildBlocks.GATHERED);
    }

    /**
     * Like {@link #ensureHoldingPlaceableAny(Minecraft)}, and with {@code avoidValuable} never gathered wood: false
     * rather than spend it, so the caller's gate skips the placement and the bot keeps its resource.
     */
    public static boolean ensureHoldingPlaceableAny(Minecraft mc, boolean avoidValuable) {
        return holdFooting(mc, false, avoidValuable ? BuildBlocks.OTHER : BuildBlocks.GATHERED);
    }

    /**
     * Like {@link #ensureHoldingPlaceableAny(Minecraft)} but also sand and gravel, for an in-place vertical pillar-up
     * only, where the block rests on the one below.
     */
    public static boolean ensureHoldingPillarBlock(Minecraft mc) {
        return holdFooting(mc, true, BuildBlocks.GATHERED);
    }

    private static boolean holdFooting(Minecraft mc, boolean pillar, int maxRank) {
        LocalPlayer p = mc.player;
        if (p == null) {
            return false;
        }
        int slot = BuildBlocks.bestFootingSlot(p.getInventory(), pillar, maxRank);
        if (slot < 0) {
            return false;
        }
        if (slot < Inventory.getSelectionSize()) {
            selectHotbar(p, slot);
            return true;
        }
        ItemStack want = p.getInventory().items.get(slot);
        return swapFromMainInv(mc, p, stk -> stk == want);
    }

    /** First hotbar slot (0-8) holding {@code item}, or -1: {@link Hotbar#slotOf}. */
    public static int hotbarSlotOf(net.minecraft.world.entity.player.Player p, Item item) {
        return Hotbar.slotOf(p, item);
    }

    /**
     * Hold {@code item}: select it in the hotbar, else pull it from the MAIN inventory via a swap click. The old
     * hotbar-only version made every placement verb silently no-op once the item drifted past slot 8 — the live
     * 2026-07-13 "craft fails with a crafting_table in slot 9" wall, the same #27 family as bare-hand mining with
     * pickaxes stranded in slot 33.
     */
    public static boolean ensureHolding(Minecraft mc, Item item) {
        return ensureHolding(mc, stk -> stk.is(item));
    }

    /**
     * Predicate variant of {@link #ensureHolding(Minecraft, Item)}, with the same hotbar-then- main-inventory reach.
     */
    public static boolean ensureHolding(Minecraft mc, Predicate<ItemStack> want) {
        LocalPlayer p = mc.player;
        if (p == null) {
            return false;
        }
        return holdFromHotbar(p, want)
                || (swapFromMainInv(mc, p, want) && want.test(p.getInventory().getSelected()));
    }

    /** Select hotbar {@code slot} (0..8) and tell the server; nothing is sent when it is already selected. */
    public static void selectHotbar(LocalPlayer p, int slot) {
        Inventory inv = p.getInventory();
        if (slot < 0 || slot >= Inventory.getSelectionSize() || inv.selected == slot) {
            return;
        }
        inv.selected = slot;
        if (p.connection != null) {
            p.connection.send(new ServerboundSetCarriedItemPacket(slot));
        }
    }

    /** True when the held stack is one {@code want} accepts, or a hotbar slot holds one and is now selected. */
    private static boolean holdFromHotbar(LocalPlayer p, Predicate<ItemStack> want) {
        Inventory inv = p.getInventory();
        if (want.test(inv.getSelected())) {
            return true;
        }
        for (int s = 0; s < Inventory.getSelectionSize(); s++) {
            if (want.test(inv.items.get(s))) {
                selectHotbar(p, s);
                return true;
            }
        }
        return false;
    }

    /**
     * Pull the first main-inventory stack matching {@code want} into the hotbar via a SWAP click and select it.
     * InventoryMenu slots: 9-35 = main inventory, 36-44 = hotbar. Prefers an empty hotbar slot so tools are kept.
     */
    public static boolean swapFromMainInv(Minecraft mc, LocalPlayer p, Predicate<ItemStack> want) {
        Inventory inv = p.getInventory();
        AbstractContainerMenu menu = p.inventoryMenu;
        for (int ms = 9; ms <= 35; ms++) {
            if (want.test(menu.getSlot(ms).getItem())) {
                int hb = inv.selected; // default: swap into the held slot
                for (int h = 0; h < 9; h++) {
                    if (inv.items.get(h).isEmpty()) {
                        hb = h;
                        break;
                    } // prefer empty (keep tools)
                }
                if (mc.gameMode != null) {
                    mc.gameMode.handleInventoryMouseClick(menu.containerId, ms, hb, ClickType.SWAP, p);
                }
                selectHotbar(p, hb);
                return want.test(inv.getSelected());
            }
        }
        return false;
    }

    /**
     * Place a block into {@code cell} by clicking the face of a neighbour {@code solid} accepts. Used by the
     * Navigator's bridge actuator.
     */
    public static void navigatorPlace(Minecraft mc, LocalPlayer p, Predicate<BlockPos> solid, BlockPos cell) {
        if (!ensureHoldingPlaceableAny(mc)) {
            return;
        }
        // Prefer placing on top of a block below the cell, then the sides — the
        // support under our feet is adjacent to the gap floor we bridge.
        Direction[] order = {
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP
        };
        for (Direction d : order) {
            BlockPos support = cell.offset(d.getStepX(), d.getStepY(), d.getStepZ());
            if (solid.test(support)) {
                // Never click an interactive support (furnace/table/chest …): the
                // right-click OPENS ITS GUI instead of placing, and the open screen
                // paralyses every input channel (gap #58, live death #3). Try the
                // next face — a plain-block support usually exists.
                if (mc.level != null
                        && BuildBlocks.isInteractiveBlock(
                                mc.level.getBlockState(support).getBlock())) {
                    continue;
                }
                clientUseItemOn(mc, p, support, d.getOpposite()); // face points from support back at cell
                return;
            }
        }
    }
}

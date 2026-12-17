package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.item.ItemBehaviour;
import ac.grim.grimac.utils.item.ItemBehaviourRegistry;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientHeldItemChange;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUseItem;

import java.util.Set;

/**
 * Detects LiquidBounce's NoSlow "Grim2371" / "Grim2360" restart loops
 * (Grim issue #2216).
 *
 * <p>While an item is being used, those modes keep sending fresh {@code USE_ITEM} packets
 * - the same hand every tick for Grim2371, or an off-hand {@code USE_ITEM} every tick for
 * Grim2360 - without ever sending {@code RELEASE_USE_ITEM}. Grim treats each use-item packet
 * as a new use start, resetting the slowed-by-using-item compensation so the player moves at
 * full speed while eating, blocking or drawing a bow.</p>
 *
 * <p>A vanilla client sends {@code USE_ITEM} once when a continuous use begins and then stays
 * silent until it sends {@code RELEASE_USE_ITEM} (or swaps slots/hands). It may send both
 * hands together in the same right-click, hence the {@code min-gap-ms} filter and the
 * requirement for several restarts inside the window. Instant-use items (snowballs, pearls,
 * buckets) never enter the using state and are excluded because the tracking only arms on
 * items that actually slow the player.</p>
 */
@CheckData(name = "UseItemRestart", stableKey = "grim.hardened.use_item_restart", description = "Re-sent USE_ITEM while already using an item without releasing (Grim NoSlow)", setback = 6, decay = 0.15)
public class UseItemRestart extends Check implements PacketReceiveListener {

    private long repeatWindowMs = 1000;
    private long minGapMs = 20;
    private int minRestarts = 3;
    private long flagCooldownMs = 2000;
    private long joinGraceMs = 5000;

    private boolean active;
    private long lastUseAt;
    private int restarts;
    private long windowStart;
    private long lastFlagMs;

    private static final Set<ItemType> CONTINUOUS_ITEMS = Set.of(
            ItemTypes.BOW, ItemTypes.CROSSBOW, ItemTypes.TRIDENT, ItemTypes.SHIELD,
            ItemTypes.POTION, ItemTypes.MILK_BUCKET, ItemTypes.HONEY_BOTTLE,
            ItemTypes.GOLDEN_APPLE, ItemTypes.ENCHANTED_GOLDEN_APPLE,
            ItemTypes.SPYGLASS, ItemTypes.GOAT_HORN
    );

    public UseItemRestart(GrimPlayer player) {
        super(player);
    }

    private boolean isContinuousUse(InteractionHand hand, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ItemType type = stack.getType();
        if (CONTINUOUS_ITEMS.contains(type) || type.hasAttribute(ItemTypes.ItemAttribute.EDIBLE)) {
            return true;
        }
        try {
            ItemBehaviour behaviour = ItemBehaviourRegistry.getItemBehaviour(player, type);
            return behaviour.canUse(stack, player.compensatedWorld, player, hand);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void reset() {
        active = false;
        lastUseAt = 0L;
        restarts = 0;
        windowStart = 0L;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();
        com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon type = event.getPacketType();

        if (type == PacketType.Play.Client.PLAYER_DIGGING) {
            DiggingAction action = new WrapperPlayClientPlayerDigging(event).getAction();
            if (action == DiggingAction.RELEASE_USE_ITEM || action == DiggingAction.SWAP_ITEM_WITH_OFFHAND) {
                reset();
            }
            return;
        }

        if (type == PacketType.Play.Client.HELD_ITEM_CHANGE) {
            int slot = new WrapperPlayClientHeldItemChange(event).getSlot();
            if (slot >= 0 && slot <= 8) {
                reset();
            }
            return;
        }

        InteractionHand hand = null;
        if (type == PacketType.Play.Client.USE_ITEM) {
            hand = new WrapperPlayClientUseItem(event).getHand();
        } else if (type == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            WrapperPlayClientPlayerBlockPlacement place = new WrapperPlayClientPlayerBlockPlacement(event);
            if (place.getFace() == BlockFace.OTHER) {
                hand = place.getHand();
            }
        }

        if (hand == null) {
            return;
        }

        if (now - player.joinTime < joinGraceMs) {
            reset();
            return;
        }

        if (active && lastUseAt != 0L && now - lastUseAt <= repeatWindowMs && now - lastUseAt >= minGapMs) {
            if (windowStart == 0L || now - windowStart > repeatWindowMs) {
                windowStart = now;
                restarts = 0;
            }
            restarts++;
            if (restarts >= minRestarts && now - lastFlagMs >= flagCooldownMs) {
                lastFlagMs = now;
                restarts = 0;
                windowStart = now;
                flagWithSetback("restarts=" + minRestarts + " hand=" + hand);
            }
        } else if (!active || lastUseAt == 0L || now - lastUseAt > repeatWindowMs) {
            restarts = 0;
            windowStart = now;
        }

        ItemStack stack = player.inventory.getItemInHand(hand);
        if (isContinuousUse(hand, stack)) {
            active = true;
        }
        lastUseAt = now;
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        repeatWindowMs = config.getIntElse(prefix + "repeat-window-ms", 1000);
        minGapMs = config.getIntElse(prefix + "min-gap-ms", 20);
        minRestarts = config.getIntElse(prefix + "min-restarts", 3);
        flagCooldownMs = config.getIntElse(prefix + "flag-cooldown-ms", 2000);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
    }
}

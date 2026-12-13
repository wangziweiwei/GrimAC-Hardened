package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;

/**
 * Detects 1.8 clients that put an item into a use/placement packet which is not the item the
 * server believes they are holding.
 *
 * <p>SkidBounce's {@code NoSlow / Grim2.3.65} (and the same trick in several LiquidBounce forks)
 * does this on every pre-motion tick: it walks slots 0-8, finds the first <b>non-usable</b> item
 * (a block), points its local {@code serverSlot} at that slot, sends
 * {@code C08PacketPlayerBlockPlacement(heldItem)} and immediately points {@code serverSlot} back.
 * No {@code C09PacketHeldItemChange} is ever sent, so the server still has the sword selected while
 * the use packet carries a block. The point is that the server processes a "right click" that is
 * not an item use at all, which clears the using-item state and removes the block slowdown without
 * the slot-swap pattern that {@code HeldSlotRoundTripCycle} looks for.
 *
 * <p>From 1.8 the use/place packet carries the full {@link ItemStack} the client thinks it is
 * using. A vanilla client builds that packet from {@code getHeldItem()}, so it can never disagree
 * with the last {@code C09} on the same TCP stream. The packet inventory tracked here is updated
 * from those same {@code C09}s, therefore a different <b>item type</b> is client-side fabrication,
 * not latency: a genuinely delayed slot change delays the use packet too, and TCP keeps the order.
 *
 * <p>Only pre-1.9 clients are judged (1.9+ packets carry no stack), creative/spectator are skipped,
 * the first seconds after join are ignored while the inventory syncs, and one mismatch is not
 * enough - the counter needs several inside a short window.
 */
@CheckData(name = "PlaceItemMismatch", stableKey = "grim.hardened.place_item_mismatch", description = "Use/place packet carries an item that is not held", setback = 8, decay = 0.15)
public class PlaceItemMismatch extends Check implements PacketReceiveListener {

    private int minMismatches;
    private long windowMs;
    private long flagCooldownMs;
    private long joinGraceMs;

    private int mismatches;
    private long windowStart;
    private long lastFlagMs;
    private String lastVerbose = "";

    public PlaceItemMismatch(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            return;
        }

        // 1.9+ has no item stack in this packet, so there is nothing to compare.
        if (!player.getClientVersion().isOlderThan(ClientVersion.V_1_9)) {
            return;
        }

        if (player.gamemode == GameMode.CREATIVE || player.gamemode == GameMode.SPECTATOR) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - player.joinTime < joinGraceMs) {
            return;
        }

        WrapperPlayClientPlayerBlockPlacement place = new WrapperPlayClientPlayerBlockPlacement(event);
        ItemStack inPacket = place.getItemStack().orElse(ItemStack.EMPTY);
        if (inPacket.isEmpty()) {
            return; // empty hand: nothing to disagree with
        }

        ItemStack held = player.inventory.getHeldItem();
        if (held.isEmpty()) {
            return; // inventory not synced yet, or a genuinely empty hand
        }

        if (inPacket.getType() == held.getType()) {
            mismatches = 0;
            return;
        }

        if (windowStart == 0L || now - windowStart > windowMs) {
            windowStart = now;
            mismatches = 0;
        }
        mismatches++;
        lastVerbose = "packet=" + inPacket.getType().getName() + " held=" + held.getType().getName()
                + " face=" + place.getFace();

        if (mismatches < minMismatches || now - lastFlagMs < flagCooldownMs) {
            return;
        }

        if (flag(lastVerbose)) {
            mismatches = 0;
            windowStart = now;
            lastFlagMs = now;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        minMismatches = config.getIntElse(getConfigName() + ".min-mismatches", 4);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 10000);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 2000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

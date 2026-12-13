package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;

/**
 * Detects the "click an inventory slot to cancel the use item state" NoSlow
 * used by AlienV4 ({@code NoSlow: GrimPacket}) and inherited by its forks,
 * including Frog Client V1.
 *
 * The module does not stop eating. It keeps the use-item packet intact and, on
 * the same tick, sends a window click into the currently open container
 * ({@code clickSlot(syncId, 1, ...)}). Grim tracks item usage through the
 * inventory transaction stream, so the click makes the server-side use state
 * desynchronise: the slowdown is dropped while the client keeps its animation
 * and keeps sprinting. The other Astolfo-line variants do the same thing with
 * a window close right after the click.
 *
 * Vanilla cannot produce this sequence. Opening an inventory ends an active
 * item use on the client, and the client sends RELEASE_USE_ITEM before any
 * click. A click that arrives while the server-side use state is still active
 * - within {@code window-ms} of USE_ITEM and with no release in between -
 * therefore means the click was injected to break the state, not performed by
 * a player.
 * Requiring several sessions keeps incidental server-side inventory syncs
 * (plugin menus opening on use) out of the check.
 */
@CheckData(name = "ItemUseInventoryClick", stableKey = "grim.hardened.item_use_inventory_click", description = "Inventory click used to cancel an active item use (NoSlow click bypass)", setback = 6, decay = 0.15)
public class ItemUseInventoryClick extends Check implements PacketReceiveListener {

    private long windowMs = 250;
    private int minCycles = 3;
    private long resetMs = 10000;

    private long lastUse;
    private boolean using;
    private int cycles;
    private long lastCycle;

    public ItemUseInventoryClick(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();

        boolean useItem = event.getPacketType() == PacketType.Play.Client.USE_ITEM;

        if (!useItem && event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            useItem = new WrapperPlayClientPlayerBlockPlacement(event).getFace() == BlockFace.OTHER;
        }

        if (useItem) {
            lastUse = now;
            using = true;
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_DIGGING) {
            DiggingAction action = new WrapperPlayClientPlayerDigging(event).getAction();
            if (action == DiggingAction.RELEASE_USE_ITEM) {
                // Vanilla end of use; the click that may follow is legitimate.
                using = false;
                lastUse = 0;
            }
            return;
        }

        if (event.getPacketType() != PacketType.Play.Client.CLICK_WINDOW) return;
        if (!using) return;

        long sinceUse = now - lastUse;
        using = false;
        lastUse = 0;

        if (sinceUse > windowMs) return;

        if (now - lastCycle > resetMs) cycles = 0;
        cycles++;
        lastCycle = now;

        if (cycles >= minCycles) {
            cycles = 0;
            flagWithSetback("click " + sinceUse + "ms after use");
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 250);
        minCycles = config.getIntElse(getConfigName() + ".min-cycles", 3);
        resetMs = config.getIntElse(getConfigName() + ".reset-ms", 10000);
    }
}

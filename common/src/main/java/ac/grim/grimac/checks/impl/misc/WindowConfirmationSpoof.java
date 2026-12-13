package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.checks.type.PacketSendListener;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientWindowConfirmation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;

/**
 * Detects window-confirmation packets aimed at a container the server never opened.
 *
 * <p>LiquidBounce's "Ordinary" build (module {@code NoSlow2}, mode {@code InvalidC0F})
 * sends {@code CPacketConfirmTransaction(100, 100, true)} every tick while eating or
 * blocking. Window id 100 is never opened and action id 100 was never issued; the
 * packet exists purely to make the server believe the client acknowledged a container
 * transaction, which in 1.8 resets the "item in use" bookkeeping server side.
 *
 * <p>{@link TransactionBypass} cannot see this: it deliberately ignores non-negative
 * action ids because plugins allocate them for their own transactions. The window id,
 * however, is fully deterministic - it is either the player inventory (0), the single
 * container the server opened, or nothing. A confirmation for any other id is a
 * packet the vanilla client is structurally unable to produce.
 *
 * <p>The check keeps a short grace period after a container closes, because a client
 * may have a confirmation in flight when the server closes the window. Negative ids
 * are left alone: 1.8 servers use -1 for "no window" ping transactions.
 */
@CheckData(name = "WindowConfirmationSpoof", stableKey = "grim.hardened.window_confirmation_spoof", description = "Confirmed a transaction for a container that was never opened", setback = 10, decay = 0.2)
public class WindowConfirmationSpoof extends Check implements PacketReceiveListener, PacketSendListener{

    private int minHits;
    private long graceMs;
    private long pairMs;

    private int openContainer = -1;
    private long closedAt;
    private int closedContainer = -1;

    private int lastBadWindow = Integer.MIN_VALUE;
    private long lastBadAt;
    private int hits;

    public WindowConfirmationSpoof(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() == PacketType.Play.Server.OPEN_WINDOW) {
            openContainer = new WrapperPlayServerOpenWindow(event).getContainerId();
            closedContainer = -1;
        } else if (event.getPacketType() == PacketType.Play.Server.CLOSE_WINDOW) {
            if (openContainer != -1) {
                closedContainer = openContainer;
                closedAt = System.currentTimeMillis();
            }
            openContainer = -1;
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.WINDOW_CONFIRMATION) {
            return;
        }

        int windowId = new WrapperPlayClientWindowConfirmation(event).getWindowId();

        // 0 is the player inventory and the id Grim itself uses for ping transactions.
        // Negative ids are 1.8's "no window" marker. Both are legitimate.
        if (windowId == 0 || windowId < 0) {
            hits = 0;
            return;
        }

        if (windowId == openContainer) {
            hits = 0;
            reward();
            return;
        }

        // A confirmation can cross the close packet on the wire; forgive a short window.
        if (windowId == closedContainer && System.currentTimeMillis() - closedAt <= graceMs) {
            hits = 0;
            return;
        }

        // Require the same impossible container twice in quick succession so a single
        // desynced packet during a rapid container switch cannot flag.
        long now = System.currentTimeMillis();
        if (windowId == lastBadWindow && now - lastBadAt <= pairMs) {
            hits++;
        } else {
            hits = 1;
        }
        lastBadWindow = windowId;
        lastBadAt = now;

        if (hits >= minHits) {
            if (flag("window=" + windowId + ", open=" + openContainer + ", hits=" + hits)
                    && shouldModifyPackets()) {
                event.setCancelled(true);
                player.onPacketCancel();
            }
            hits = 0;
            lastBadWindow = Integer.MIN_VALUE;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        minHits = config.getIntElse(getConfigName() + ".min-hits", 2);
        graceMs = config.getIntElse(getConfigName() + ".grace-ms", 750);
        pairMs = config.getIntElse(getConfigName() + ".pair-ms", 1000);
    }
}

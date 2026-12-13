package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PostPredictionListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.PredictionComplete;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;

/**
 * Detects buffered inventory-packet release used by inventory "disablers".
 *
 * Leader Lite's "Disabler" (Prediction mode, Inventory option) intercepts CLICK_WINDOW
 * and client-status packets, holds them in a list, and flushes the whole batch with
 * PacketUtil.sendPacketNoEvent when a CLOSE_WINDOW packet arrives. The point is to
 * desync Grim's latency-compensated inventory timeline: clicks appear long after the
 * player actually made them, so prediction state no longer matches reality.
 *
 * Vanilla cannot click lots of inventory slots in the same tick, and cannot click
 * slots in a window that was already closed. This check flags bursts of CLICK_WINDOW
 * packets arriving in one tick (and immediately after a CLOSE_WINDOW) that exceed
 * humanly achievable click rates.
 */
@CheckData(name = "InventoryPacketDesync", stableKey = "grim.hardened.inventory_packet_desync", description = "Burst / stale inventory clicks", setback = 5, decay = 0.1)
public class InventoryPacketDesync extends Check implements PostPredictionListener, PacketReceiveListener{

    private int maxClicksPerTick;
    private int staleWindowTicks;
    private int buffer;
    private int minBuffer;

    private int clicksThisTick;
    private int ticksSinceClose = Integer.MAX_VALUE;

    public InventoryPacketDesync(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.CLICK_WINDOW) {
            clicksThisTick++;
        } else if (event.getPacketType() == PacketType.Play.Client.CLOSE_WINDOW) {
            ticksSinceClose = 0;
        }
    }

    @Override
    public void onPredictionComplete(PredictionComplete predictionComplete) {
        if (!predictionComplete.isChecked() || predictionComplete.getData().isTeleport()) {
            resetTick();
            return;
        }

        boolean burst = clicksThisTick > maxClicksPerTick;
        boolean stale = ticksSinceClose <= staleWindowTicks && clicksThisTick > 0;

        if (burst || stale) {
            if (++buffer >= minBuffer) {
                flagWithSetback("clicks=" + clicksThisTick
                        + ", ticksSinceClose=" + ticksSinceClose + ", burst=" + burst + ", stale=" + stale);
                buffer = 0;
            }
        } else {
            reward();
            buffer = Math.max(0, buffer - 1);
        }

        if (ticksSinceClose != Integer.MAX_VALUE) {
            ticksSinceClose++;
            if (ticksSinceClose > staleWindowTicks + 2) {
                ticksSinceClose = Integer.MAX_VALUE;
            }
        }

        resetTick();
    }

    private void resetTick() {
        clicksThisTick = 0;
    }

    @Override
    public void onReload(ConfigManager config) {
        maxClicksPerTick = config.getIntElse(getConfigName() + ".max-clicks-per-tick", 2);
        staleWindowTicks = config.getIntElse(getConfigName() + ".stale-window-ticks", 2);
        minBuffer = config.getIntElse(getConfigName() + ".min-buffer", 2);
    }
}

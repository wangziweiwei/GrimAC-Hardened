package ac.grim.grimac.checks.impl.badpackets;

import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;

/**
 * Detects buffered movement-packet replay ("lag" / blink / backtrack style bypasses).
 *
 * NeoRaven (and the clients it merges) exposes FakeLag, LagRange, Blink and Backtrack.
 * All of them stop sending movement (C03 / flying) packets for a period, hold them in
 * a queue, then flush the entire queue in one burst. A vanilla client sends exactly
 * one movement packet per game tick (~50ms apart) with no long silence followed by a
 * multi-packet burst.
 *
 * This check uses wall-clock arrival timing (not CLIENT_TICK_END, which is 1.9+ only),
 * so it also works for 1.8.9 clients connected through ViaVersion. The deterministic
 * signature is: a long silent gap (>= silent-gap-ms) immediately followed by several
 * flying packets arriving inside a very short window (<= burst-window-ms). A buffer
 * accumulates several such bursts before flagging, and healthy cadence rewards it,
 * keeping normal lag spikes / GC pauses from causing false positives.
 */
@CheckData(name = "PacketBufferFlush", stableKey = "grim.hardened.packet_buffer_flush", description = "Burst of buffered movement packets after silence", setback = 6, decay = 0.1)
public class PacketBufferFlush extends Check implements PacketReceiveListener {

    private int burstThreshold;
    private long burstWindowMs;
    private long silentGapMs;
    private int minBursts;

    private long lastMoveArrival;
    private long burstStart;
    private int packetsInBurst;
    private boolean silenceObserved;
    private int buffer;

    public PacketBufferFlush(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        // Teleports/resyncs legitimately break cadence.
        if (player.packetStateData.lastPacketWasTeleport) {
            resetTiming();
            return;
        }

        long now = System.currentTimeMillis();

        if (lastMoveArrival != 0L) {
            long gap = now - lastMoveArrival;

            if (gap >= silentGapMs) {
                // A quiet period just ended: start a potential burst window.
                silenceObserved = true;
                burstStart = now;
                packetsInBurst = 1;
            } else if (silenceObserved && now - burstStart <= burstWindowMs) {
                packetsInBurst++;
                if (packetsInBurst > burstThreshold) {
                    if (++buffer >= minBursts) {
                        flagWithSetback("burst=" + packetsInBurst + ", gap=" + gap + "ms");
                        buffer = 0;
                    }
                    // Count each confirmed burst once, then watch for the next one.
                    silenceObserved = false;
                    packetsInBurst = 0;
                }
            } else {
                // Healthy, steady cadence.
                silenceObserved = false;
                packetsInBurst = 0;
                reward();
            }
        }

        lastMoveArrival = now;
    }

    private void resetTiming() {
        lastMoveArrival = 0L;
        burstStart = 0L;
        packetsInBurst = 0;
        silenceObserved = false;
    }

    @Override
    public void onReload(ConfigManager config) {
        burstThreshold = config.getIntElse(getConfigName() + ".burst-threshold", 3);
        burstWindowMs = config.getIntElse(getConfigName() + ".burst-window-ms", 30);
        silentGapMs = config.getIntElse(getConfigName() + ".silent-gap-ms", 150);
        minBursts = config.getIntElse(getConfigName() + ".min-bursts", 2);
    }
}

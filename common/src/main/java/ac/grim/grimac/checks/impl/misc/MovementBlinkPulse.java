package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;

/**
 * Detects pulse blinking, the pattern produced by Leader Lite's {@code Blink}
 * (PULSE mode) and by every "float" implementation that reuses its packet
 * buffer.
 *
 * A pulse blink stops sending movement packets for a while, keeps them in a
 * local queue, then flushes the whole queue in one netty write and starts the
 * next cycle. On the wire that is unmistakable: a long silence, followed by a
 * clump of position packets microseconds apart, repeating on a fixed timer
 * (Leader's default is 20 ticks). Each flush also releases buffered window
 * confirmations, which is why {@link TransactionBacklogBurst} and this check
 * tend to fire on the same client.
 *
 * Real jitter produces silence and clumps too, but never on a fixed period:
 * the interval between stalls wanders with the network. This check therefore
 * measures the period between consecutive stall-flush pairs and only flags when
 * several periods agree to within a few dozen milliseconds while sitting inside
 * a plausible blink cycle. A single stall never counts, so GC pauses, world
 * loads and server hiccups cannot trigger it.
 */
@CheckData(name = "MovementBlinkPulse", stableKey = "grim.hardened.movement_blink_pulse", description = "Periodic movement stall followed by a packet clump (pulse blink)", setback = 6, decay = 0.15)
public class MovementBlinkPulse extends Check implements PacketReceiveListener {

    private long pauseMs = 150;
    private long burstGapMs = 30;
    private int minPeriods = 4;
    private long minPeriodMs = 400;
    private long maxPeriodMs = 2500;
    private long maxPeriodSpreadMs = 60;

    private long lastMove;
    private long pauseStart;
    private boolean paused;
    private long lastPulse;
    private final long[] periods = new long[8];
    private int periodCount;

    public MovementBlinkPulse(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!isMovement(event)) return;

        long now = System.currentTimeMillis();
        if (lastMove == 0L) {
            lastMove = now;
            return;
        }

        long gap = now - lastMove;
        lastMove = now;

        // The first packet after a silence starts a potential stall.
        if (gap > pauseMs) {
            pauseStart = now;
            paused = true;
            return;
        }

        if (!paused) return;
        paused = false;

        // A packet immediately behind the first one means the queue was flushed,
        // not that the connection recovered smoothly.
        if (gap > burstGapMs) return;

        if (lastPulse != 0L) {
            long period = pauseStart - lastPulse;
            if (period >= minPeriodMs && period <= maxPeriodMs) {
                record(period);
            } else {
                periodCount = 0;
            }
        }
        lastPulse = pauseStart;
    }

    private void record(long period) {
        if (periodCount == periods.length) {
            System.arraycopy(periods, 1, periods, 0, periods.length - 1);
            periodCount--;
        }
        periods[periodCount++] = period;

        if (periodCount < minPeriods) return;

        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        for (int i = 0; i < periodCount; i++) {
            min = Math.min(min, periods[i]);
            max = Math.max(max, periods[i]);
        }

        if (max - min > maxPeriodSpreadMs) return;

        periodCount = 0;
        lastPulse = 0L;
        flagWithSetback("period=" + period + "ms, spread=" + (max - min) + "ms");
    }

    private boolean isMovement(PacketReceiveEvent event) {
        return event.getPacketType() == PacketType.Play.Client.PLAYER_FLYING
                || event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION
                || event.getPacketType() == PacketType.Play.Client.PLAYER_ROTATION
                || event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION;
    }

    @Override
    public void onReload(ConfigManager config) {
        pauseMs = config.getIntElse(getConfigName() + ".pause-ms", 150);
        burstGapMs = config.getIntElse(getConfigName() + ".burst-gap-ms", 30);
        minPeriods = config.getIntElse(getConfigName() + ".min-periods", 4);
        minPeriodMs = config.getIntElse(getConfigName() + ".min-period-ms", 400);
        maxPeriodMs = config.getIntElse(getConfigName() + ".max-period-ms", 2500);
        maxPeriodSpreadMs = config.getIntElse(getConfigName() + ".max-period-spread-ms", 60);
    }
}

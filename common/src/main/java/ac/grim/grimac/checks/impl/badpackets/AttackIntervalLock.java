package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;

/**
 * Detects a locked, jitter-free swing cadence — the signature of Vape v4's
 * {@code RandomClickDelayValue} / {@code ClickEngine} burst phase.
 *
 * <p>Vape computes a per-burst delay of exactly {@code 1000 / selectedCps} milliseconds
 * (an integer, e.g. 1000/13 = 76ms, 1000/10 = 100ms) and holds it constant for the whole
 * burst (1-15 clicks) with zero jitter. On the wire this appears as a run of consecutive
 * swing packets whose inter-arrival gaps are all the SAME integer millisecond value, and
 * that value is an exact {@code 1000/n} divisor. The {@code AutoClickerTimingState} variant
 * adds a small {@code nextInt(35)} micro-jitter, but the legacy/default and SilentAura
 * {@code RandomClickDelayValue} path — the one used by the shipped ghost client — does not.
 *
 * <p>A human clicking at a steady CPS still varies each gap by roughly +/-20ms due to motor
 * noise, and a mechanical auto-clicker has its own physical variance. Neither produces 6+
 * consecutive gaps that all land on the exact same integer millisecond value which is also
 * a clean 1000/n divisor. That combination is a deterministic machine fingerprint and is
 * fully visible on the server as animation packet timing.
 *
 * <p>Only swings are counted (not block-break or item-use), and the run resets on any
 * non-swing packet gap, teleport, or a gap outside the plausible CPS range, so combat
 * sequences, eating and block placing cannot accumulate a false positive.
 */
@CheckData(name = "AttackIntervalLock", stableKey = "grim.hardened.attack_interval_lock", description = "Locked zero-jitter swing cadence (Vape autoclicker burst)", setback = 5, decay = 0.2)
public class AttackIntervalLock extends Check implements PacketReceiveListener {

    private int requiredRun;
    private int minCps;
    private int maxCps;
    private int toleranceMs;

    private long lastSwingMs = -1L;
    private long lockedGap = -1L;
    private int run;

    public AttackIntervalLock(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        // ANIMATION (swing arm) exists on every version. Vape's SilentAura/AutoClicker emit
        // one swing per attack, so the inter-swing gap is the effective click interval.
        if (event.getPacketType() != PacketType.Play.Client.ANIMATION) {
            return;
        }

        // Teleports / setback responses can produce bunched packets that are not clicks.
        if (player.packetStateData.lastPacketWasTeleport) {
            reset();
            return;
        }

        long now = System.currentTimeMillis();
        if (lastSwingMs < 0L) {
            lastSwingMs = now;
            return;
        }

        long gap = now - lastSwingMs;
        lastSwingMs = now;

        int cps = gap > 0L ? (int) Math.round(1000.0 / gap) : 0;
        if (cps < minCps || cps > maxCps) {
            reset();
            reward();
            return;
        }

        // The gap must be a clean 1000/n integer divisor (Vape locks 1000/selectedCps).
        if (!cleanDivisor(gap, toleranceMs)) {
            reset();
            reward();
            return;
        }

        // Consecutive gaps locked to the same value => machine burst.
        if (Math.abs(gap - lockedGap) <= toleranceMs) {
            if (++run >= requiredRun) {
                if (flagWithSetback("gap=" + gap + "ms cps=" + cps + " run=" + run)) {
                    run = 0;
                    lockedGap = -1L;
                }
            }
        } else {
            // A new stable gap starts a fresh run rather than punishing a legitimate change.
            lockedGap = gap;
            run = 1;
            reward();
        }
    }

    /**
     * True when gap is (within tolerance) an integer millisecond value of the form 1000/n
     * for an integer n in [minCps, maxCps]. Uses truncated integer division to match Java's
     * {@code 1000 / selectedCps} exactly.
     */
    private boolean cleanDivisor(long gap, int tolerance) {
        for (int n = minCps; n <= maxCps; n++) {
            long locked = 1000L / n;
            if (Math.abs(gap - locked) <= tolerance) {
                return true;
            }
        }
        return false;
    }

    private void reset() {
        run = 0;
        lockedGap = -1L;
    }

    @Override
    public void onReload(ConfigManager config) {
        String path = getConfigName() + ".";
        requiredRun = config.getIntElse(path + "required-run", 6);
        minCps = config.getIntElse(path + "min-cps", 4);
        maxCps = config.getIntElse(path + "max-cps", 20);
        toleranceMs = config.getIntElse(path + "tolerance-ms", 1);
    }
}

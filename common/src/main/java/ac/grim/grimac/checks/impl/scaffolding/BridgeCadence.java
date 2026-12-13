package ac.grim.grimac.checks.impl.scaffolding;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.BlockPlaceCheck;
import ac.grim.grimac.checks.type.BlockPlaceListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockPlace;

/**
 * Detects machine-regular block placement cadence, the signature of an
 * automatic bridging/telly script such as "Speed Telly".
 *
 * A human placing blocks while bridging produces click intervals with visible
 * jitter: the standard deviation of inter-placement times is a large fraction
 * of the mean. A script computes its contacts from a fixed rate table (e.g.
 * 36/38/39 contacts per second) and fires on a timer, so consecutive placement
 * packets arrive at a near-constant interval even after network jitter. The
 * coefficient of variation (stddev / mean) therefore collapses to a value a
 * human hand cannot sustain across a long run.
 *
 * The check keeps a sliding window of recent placement arrival times and only
 * evaluates once enough placements have been observed at bridging speed. It
 * requires several consecutive regular windows before flagging, so a lucky
 * fast burst by a real player, or a network hiccup, will not trigger it.
 */
@CheckData(name = "BridgeCadence", stableKey = "grim.hardened.bridge_cadence", description = "Machine-regular block placement cadence (auto-bridge)", setback = 5, decay = 0.15)
public class BridgeCadence extends BlockPlaceCheck implements BlockPlaceListener {

    private int minPlacements;
    private double maxVariation;
    private long maxIntervalMs;
    private int minWindows;

    private static final int WINDOW = 10;
    private final long[] arrivals = new long[WINDOW];
    private int filled;
    private int regularWindows;

    public BridgeCadence(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onBlockPlace(BlockPlace place) {
        long now = System.currentTimeMillis();

        if (filled > 0) {
            long gap = now - arrivals[filled - 1];

            // Only consider bridging-speed placements; slow building is ignored.
            if (gap <= 0 || gap > maxIntervalMs) {
                resetWindow(now);
                return;
            }
        }
        if (filled < WINDOW) {
            arrivals[filled++] = now;
        } else {
            System.arraycopy(arrivals, 1, arrivals, 0, WINDOW - 1);
            arrivals[WINDOW - 1] = now;
        }

        if (filled < minPlacements) return;

        double sum = 0;
        for (int i = 1; i < filled; i++) sum += arrivals[i] - arrivals[i - 1];
        double mean = sum / (filled - 1);

        double variance = 0;
        for (int i = 1; i < filled; i++) {
            double diff = (arrivals[i] - arrivals[i - 1]) - mean;
            variance += diff * diff;
        }
        variance /= (filled - 1);
        double cv = Math.sqrt(variance) / mean;

        if (cv <= maxVariation) {
            if (++regularWindows >= minWindows) {
                flagWithSetback("cv=" + String.format("%.4f", cv) + ", mean=" + (long) mean + "ms");
                regularWindows = 0;
                filled = 0;
            }
        } else {
            regularWindows = 0;
            reward();
        }
    }

    private void resetWindow(long now) {
        filled = 0;
        arrivals[0] = now;
        filled = 1;
        regularWindows = 0;
    }

    @Override
    public void onReload(ConfigManager config) {
        super.onReload(config);
        minPlacements = config.getIntElse(getConfigName() + ".min-placements", 12);
        maxVariation = config.getDoubleElse(getConfigName() + ".max-variation", 0.06);
        maxIntervalMs = config.getIntElse(getConfigName() + ".max-interval-ms", 90);
        minWindows = config.getIntElse(getConfigName() + ".min-windows", 3);
    }
}

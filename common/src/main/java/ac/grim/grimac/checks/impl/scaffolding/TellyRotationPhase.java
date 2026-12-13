package ac.grim.grimac.checks.impl.scaffolding;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.BlockPlaceCheck;
import ac.grim.grimac.checks.type.BlockPlaceListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockPlace;

/**
 * Detects scripted "telly" bridging, the OpenMyau {@code Telly} module
 * (Myau-OpenTelly) and the Raven/Flux cadence it was ported from.
 *
 * Those scripts drive the client's rotation from a table instead of the mouse:
 * every placement is issued while the yaw sits exactly on a 45-degree diagonal
 * (or a cardinal axis) and the pitch stays on one fixed downward value for the
 * whole run, because the module computes its angles arithmetically and feeds
 * the same values to move-fix and to the outgoing packet every tick.
 *
 * A human cannot do that. Even a player deliberately aiming at 45 degrees
 * wobbles by tenths of a degree between clicks, and holding the pitch constant
 * to a hundredth of a degree across ten placements while also changing yaw
 * three or more times is not physically possible with a mouse. Requiring the
 * full window (grid-locked yaw, frozen pitch, several distinct headings) keeps
 * ordinary bridging, god-bridging and slow building out of the check; those
 * still pass {@link BridgeCadence} timing tests without ever being grid-locked.
 */
@CheckData(name = "TellyRotationPhase", stableKey = "grim.hardened.telly_rotation_phase", description = "Placements grid-locked to 45-degree yaw with frozen pitch (scripted telly)", setback = 6, decay = 0.15)
public class TellyRotationPhase extends BlockPlaceCheck implements BlockPlaceListener {

    private int minPlacements = 10;
    private double gridTolerance = 0.02;
    private double maxPitchSpread = 0.01;
    private long maxIntervalMs = 250;

    private static final int WINDOW = 16;
    private final double[] yaws = new double[WINDOW];
    private final double[] pitches = new double[WINDOW];
    private final long[] times = new long[WINDOW];
    private int filled;

    public TellyRotationPhase(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onBlockPlace(BlockPlace place) {
        long now = System.currentTimeMillis();
        double yaw = player.yaw;
        double pitch = player.pitch;

        // A pause in the run means a new bridging session; only continuous runs count.
        if (filled > 0 && now - times[filled - 1] > maxIntervalMs) {
            filled = 0;
        }

        if (filled == WINDOW) {
            System.arraycopy(yaws, 1, yaws, 0, WINDOW - 1);
            System.arraycopy(pitches, 1, pitches, 0, WINDOW - 1);
            System.arraycopy(times, 1, times, 0, WINDOW - 1);
            filled--;
        }

        yaws[filled] = yaw;
        pitches[filled] = pitch;
        times[filled] = now;
        filled++;

        if (filled < minPlacements) return;

        double minPitch = Double.MAX_VALUE;
        double maxPitch = -Double.MAX_VALUE;
        int distinct = 0;

        for (int i = 0; i < filled; i++) {
            if (!onGrid(yaws[i])) {
                // One off-grid placement breaks the run entirely.
                filled = 0;
                return;
            }

            minPitch = Math.min(minPitch, pitches[i]);
            maxPitch = Math.max(maxPitch, pitches[i]);

            boolean seen = false;
            for (int j = 0; j < i; j++) {
                if (Math.abs(yaws[j] - yaws[i]) <= 0.05) {
                    seen = true;
                    break;
                }
            }
            if (!seen) distinct++;
        }

        if (maxPitch - minPitch > maxPitchSpread) return;
        if (distinct < 3) return;

        flagWithSetback("yaw-grid, pitch=" + String.format("%.2f", minPitch) + ", headings=" + distinct);
        filled = 0;
    }

    private boolean onGrid(double yaw) {
        double normalized = ((yaw % 360) + 360) % 360;
        double remainder = normalized % 45;
        double offset = Math.min(remainder, 45 - remainder);
        return offset <= gridTolerance;
    }

    @Override
    public void onReload(ConfigManager config) {
        minPlacements = config.getIntElse(getConfigName() + ".min-placements", 10);
        gridTolerance = config.getDoubleElse(getConfigName() + ".grid-tolerance", 0.02);
        maxPitchSpread = config.getDoubleElse(getConfigName() + ".max-pitch-spread", 0.01);
        maxIntervalMs = config.getIntElse(getConfigName() + ".max-interval-ms", 250);
    }
}

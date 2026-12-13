package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.RotationListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.RotationUpdate;
import ac.grim.grimac.utils.data.HeadRotation;

/**
 * Detects the rotation-noise injection used by MoonLight/Rise "Grim2Velocity"
 * (fullRotationFix) and "GrimTestVelocity" (Grim Full mode).
 *
 * Both modes check whether a reported yaw/pitch sits on the 90-degree grid
 * ({@code abs(v % 90) < 0.01} or {@code > 89.99}); if so they rewrite the packet
 * with a random +/- (0.001 .. 0.1) offset on BOTH axes, hoping to defeat
 * exact-value rotation checks. The result is a distinctive pattern: yaw and pitch
 * are simultaneously a hair off a 90-degree multiple (never exactly on it), and the
 * offset flips sign from packet to packet because the jitter is random.
 *
 * A real player may look straight along an axis, but then the value is exactly on
 * the grid (0.0) or wanders smoothly - it does not oscillate within +/-0.2 degrees
 * of the grid on both axes for a sustained run with alternating sign.
 */
@CheckData(name = "RotationGridNoise", stableKey = "grim.hardened.rotation_grid_noise", description = "Both axes micro-offset on the 90-degree grid (rotation noise injection)", setback = 4, decay = 0.15)
public class RotationGridNoise extends Check implements RotationListener {

    private double band;
    private double minOffset;
    private int requiredRun;
    private int requiredFlips;

    private int run;
    private int flips;
    private int lastSign;

    public RotationGridNoise(GrimPlayer player) {
        super(player);
    }

    @Override
    public void process(RotationUpdate rotationUpdate) {
        if (player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate
                || player.compensatedEntities.self.getRiding() != null) {
            reset();
            return;
        }

        double dy = gridOffset(rotationUpdate.newYaw());
        double dp = gridOffset(rotationUpdate.newPitch());

        boolean yawOnGrid = Math.abs(dy) <= band && Math.abs(dy) >= minOffset;
        boolean pitchOnGrid = Math.abs(dp) <= band && Math.abs(dp) >= minOffset;

        if (yawOnGrid && pitchOnGrid) {
            int sign = dy > 0 ? 1 : -1;
            if (lastSign != 0 && sign != lastSign) {
                flips++;
            }
            lastSign = sign;
            if (++run >= requiredRun && flips >= requiredFlips) {
                if (flagWithSetback("run=" + run + " flips=" + flips
                        + " dy=" + String.format("%.3f", dy) + " dp=" + String.format("%.3f", dp))) {
                    reset();
                }
                return;
            }
        } else {
            if (run > 0) {
                reset();
            }
            reward();
        }
    }

    private void reset() {
        run = 0;
        flips = 0;
        lastSign = 0;
    }

    /** Signed distance to the nearest 90-degree multiple, in (-45, 45]. */
    private static double gridOffset(float angle) {
        double m = angle % 90.0;
        if (m < 0.0) m += 90.0;
        return m <= 45.0 ? m : m - 90.0;
    }

    @Override
    public void onReload(ConfigManager config) {
        band = config.getDoubleElse(getConfigName() + ".band", 0.2);
        minOffset = config.getDoubleElse(getConfigName() + ".min-offset", 0.0004);
        requiredRun = config.getIntElse(getConfigName() + ".required-run", 6);
        requiredFlips = config.getIntElse(getConfigName() + ".required-flips", 2);
    }
}

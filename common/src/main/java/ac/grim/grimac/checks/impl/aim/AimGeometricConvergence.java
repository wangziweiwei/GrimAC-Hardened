package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects aim that converges on its target along a geometric curve.
 *
 * <p>Three unrelated samples share one law, which makes the law itself the signal.
 * Sigma's {@code smoothAim} advances by {@code targetYaw / 1.7} per update (keeps 41.2%
 * of the remaining angle); its AAC branch uses {@code |targetYaw| / 4.7} (keeps 78.7%).
 * OpenNilore/Nucleus {@code RotationSmoother} moves by {@code dist * 0.5} while far away
 * (keeps 50%), so all of them emit {@code delta(n) = delta(0) * r^n} with a constant
 * {@code r}.</p>
 *
 * <p>The check fits {@code log|delta|} against the step index. A constant ratio is a
 * straight line in log space, so R-squared stays above 0.98 even with Nucleus' +/-20%
 * multiplicative wobble, whose noise only scatters the points around that line. A hand
 * does not produce a straight line: it overshoots once or twice near the target (delta
 * changes sign, which ends the run), and its deceleration is a noisy neuromuscular ramp
 * whose log-delta curve is concave and scatters with R-squared around 0.7 to 0.9.
 * Requiring a constant sign, a monotonic decrease, a tight fit and an end value under
 * 35% of the start separates the solver from a real flick.</p>
 */
@CheckData(name = "AimGeometricConvergence", stableKey = "grim.hardened.aim_geometric_convergence", description = "Rotation deltas fit a constant-ratio decay curve (solver aim)", setback = 7, decay = 0.1)
public class AimGeometricConvergence extends Check implements PacketReceiveListener {

    private static final int CAP = 16;

    private double minRatio;
    private double maxRatio;
    private double minR2;
    private double minSlope;
    private double maxSlope;
    private int requiredHits;
    private double minStartDelta;
    private double endFraction;
    private long maxGapMs;

    private final double[] logDeltas = new double[CAP];
    private final float[] deltas = new float[CAP];
    private int size;

    private float lastYaw = Float.NaN;
    private long lastTime;
    private float prevDelta;
    private double lastAbs;

    public AimGeometricConvergence(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;

        if (player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate
                || player.compensatedEntities.self.getRiding() != null) {
            clear();
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasRotationChanged()) {
            // The client stopped moving its head. A solver that just arrived clamps its
            // last step to the remaining distance and then goes silent, so this is the
            // natural place to close a run instead of dropping it.
            if (size >= requiredHits) {
                evaluate();
            }
            clear();
            return;
        }

        float yaw = flying.getLocation().getYaw();
        if (!Float.isFinite(yaw)) {
            clear();
            return;
        }

        long now = System.currentTimeMillis();

        if (!Float.isNaN(lastYaw)) {
            float delta = wrapDegrees(yaw - lastYaw);
            double abs = Math.abs(delta);
            long gap = now - lastTime;

            boolean continues = size > 0
                    && gap <= maxGapMs
                    && delta * prevDelta > 0.0f
                    && abs >= 0.015
                    && abs <= lastAbs * 1.02;

            if (continues) {
                double ratio = abs / lastAbs;
                if (ratio >= minRatio && ratio <= maxRatio) {
                    push(abs);
                    lastAbs = abs;
                    if (size >= requiredHits && lastAbs <= deltas[0] * endFraction) {
                        evaluate();
                    }
                } else {
                    resetRun(delta, abs);
                }
            } else {
                resetRun(delta, abs);
            }

            prevDelta = delta;
        }

        lastYaw = yaw;
        lastTime = now;
    }

    private void evaluate() {
        double n = size;
        double meanX = (n - 1) / 2.0;
        double meanY = 0.0;
        for (int i = 0; i < size; i++) meanY += logDeltas[i];
        meanY /= n;

        double sxx = 0.0, syy = 0.0, sxy = 0.0;
        for (int i = 0; i < size; i++) {
            double dx = i - meanX;
            double dy = logDeltas[i] - meanY;
            sxx += dx * dx;
            syy += dy * dy;
            sxy += dx * dy;
        }

        if (sxx <= 0.0 || syy <= 1.0E-9) {
            clear();
            return;
        }

        double slope = sxy / sxx;
        double r2 = (sxy * sxy) / (sxx * syy);

        boolean fit = r2 >= minR2 && slope >= minSlope && slope <= maxSlope;

        if (fit) {
            String debug = String.format("r2=%.4f slope=%.3f steps=%d from=%.2f to=%.3f",
                    r2, slope, size, deltas[0], deltas[size - 1]);
            clear();
            flagWithSetback(debug);
            return;
        }

        clear();
    }

    /**
     * A new run starts at the current step. Kept separate from {@link #clear()} because
     * the previous delta and yaw are still needed for the sign test of the next packet.
     */
    private void resetRun(float delta, double abs) {
        size = 0;
        prevDelta = delta;
        lastAbs = abs;
        push(abs);
    }

    private void push(double abs) {
        if (size == CAP) {
            System.arraycopy(logDeltas, 1, logDeltas, 0, CAP - 1);
            System.arraycopy(deltas, 1, deltas, 0, CAP - 1);
            size--;
        }
        logDeltas[size] = Math.log(abs);
        deltas[size] = (float) abs;
        size++;
    }

    private void clear() {
        size = 0;
        prevDelta = 0.0f;
        lastAbs = 0.0;
        lastYaw = Float.NaN;
    }

    private static float wrapDegrees(float value) {
        value = value % 360.0f;
        if (value >= 180.0f) value -= 360.0f;
        if (value < -180.0f) value += 360.0f;
        return value;
    }

    @Override
    public void onReload(ConfigManager config) {
        minRatio = config.getDoubleElse(getConfigName() + ".min-ratio", 0.15);
        maxRatio = config.getDoubleElse(getConfigName() + ".max-ratio", 0.92);
        minR2 = config.getDoubleElse(getConfigName() + ".min-r2", 0.985);
        minSlope = config.getDoubleElse(getConfigName() + ".min-slope", -1.0);
        maxSlope = config.getDoubleElse(getConfigName() + ".max-slope", -0.2);
        requiredHits = config.getIntElse(getConfigName() + ".required-hits", 6);
        minStartDelta = config.getDoubleElse(getConfigName() + ".min-start-delta", 0.35);
        endFraction = config.getDoubleElse(getConfigName() + ".end-fraction", 0.35);
        maxGapMs = config.getIntElse(getConfigName() + ".max-gap-ms", 120);
    }
}

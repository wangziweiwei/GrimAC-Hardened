package ac.grim.grimac.checks.impl.scaffolding;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.BlockPlaceCheck;
import ac.grim.grimac.checks.type.BlockPlaceListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockPlace;
import com.github.retrooper.packetevents.util.Vector3i;

/**
 * Unified auto-bridge / Scaffold detection based on path geometry rather than a single module's
 * timing. The reverse-engineered Scaffold implementations in B5, Skyrim (Alien), Kevin, Telly
 * and TenSine vary their click delay and rotate the build direction by 45 degrees to dodge
 * cadence- and rotation-based checks, but they cannot escape the geometry of the bridge itself:
 *
 * <ul>
 *   <li>placements arrive in a rapid, unbroken run (a human pauses and looks around);</li>
 *   <li>the bridge Y stays locked - every block sits at the same height (or a fixed +1 stair);</li>
 *   <li>consecutive placements are separated by an almost identical horizontal step;</li>
 *   <li>those steps are collinear - the bridge is a straight line, not a wandering build; and</li>
 *   <li>the player's position follows the line, hovering within a block of the placed path.</li>
 * </ul>
 *
 * <p>Randomising the delay or rotating the whole bridge by 45 degrees leaves every one of those
 * invariants intact, so a single check covers all of those clients. A legit player bridging
 * manually introduces height changes, uneven steps and lateral drift; the tight tolerances and
 * the requirement that several consecutive runs agree keep false positives out.
 */
@CheckData(name = "ScaffoldPathLock", stableKey = "grim.hardened.scaffold_path_lock", description = "Collinear, equal-step, height-locked auto-bridge path", setback = 6, decay = 0.15)
public class ScaffoldPathLock extends BlockPlaceCheck implements BlockPlaceListener {

    private int minPlacements;
    private long maxIntervalMs;
    private double maxStepVariation;
    private double minStep;
    private double maxStep;
    private double maxHeightVariance;
    private double maxCrossProduct;
    private double maxFollowDistance;
    private int requiredRuns;

    private static final int WINDOW = 12;
    private final int[] px = new int[WINDOW];
    private final int[] py = new int[WINDOW];
    private final int[] pz = new int[WINDOW];
    private final long[] pt = new long[WINDOW];
    private int filled;
    private int agreeingRuns;

    public ScaffoldPathLock(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onBlockPlace(BlockPlace place) {
        Vector3i pos = place.getPlacedBlockPos();
        long now = System.currentTimeMillis();

        if (filled > 0) {
            long gap = now - pt[filled - 1];
            if (gap < 0 || gap > maxIntervalMs) reset();
        }

        if (filled == WINDOW) {
            System.arraycopy(px, 1, px, 0, WINDOW - 1);
            System.arraycopy(py, 1, py, 0, WINDOW - 1);
            System.arraycopy(pz, 1, pz, 0, WINDOW - 1);
            System.arraycopy(pt, 1, pt, 0, WINDOW - 1);
            filled = WINDOW - 1;
        }
        px[filled] = pos.getX();
        py[filled] = pos.getY();
        pz[filled] = pos.getZ();
        pt[filled] = now;
        filled++;

        if (filled < minPlacements) return;
        if (matchesMachinePath()) {
            if (++agreeingRuns >= requiredRuns) {
                flagWithSetback("run=" + agreeingRuns + " pts=" + filled);
                agreeingRuns = 0;
                filled = 0;
            }
        } else {
            agreeingRuns = 0;
            reward();
        }
    }

    private boolean matchesMachinePath() {
        // 1. Height lock: the bridge stays on one level (or a uniform stair).
        double yMean = 0;
        for (int i = 0; i < filled; i++) yMean += py[i];
        yMean /= filled;
        double yVar = 0;
        for (int i = 0; i < filled; i++) {
            double d = py[i] - yMean;
            yVar += d * d;
        }
        yVar /= filled;
        if (Math.sqrt(yVar) > maxHeightVariance) return false;

        // 2. Equal horizontal step: every placement is the same distance from the last.
        double[] steps = new double[filled - 1];
        double stepSum = 0;
        for (int i = 1; i < filled; i++) {
            double dx = px[i] - px[i - 1];
            double dz = pz[i] - pz[i - 1];
            double step = Math.sqrt(dx * dx + dz * dz);
            if (step < minStep || step > maxStep) return false;
            steps[i - 1] = step;
            stepSum += step;
        }
        double stepMean = stepSum / steps.length;
        double stepVar = 0;
        for (double step : steps) {
            double d = step - stepMean;
            stepVar += d * d;
        }
        stepVar /= steps.length;
        double cv = stepMean > 0 ? Math.sqrt(stepVar) / stepMean : Double.MAX_VALUE;
        if (cv > maxStepVariation) return false;

        // 3. Collinearity: consecutive direction vectors must point the same way. The 2D cross
        // product of unit-ish steps is ~0 for a straight bridge and large for a wandering build.
        for (int i = 2; i < filled; i++) {
            double ax = px[i - 1] - px[i - 2];
            double az = pz[i - 1] - pz[i - 2];
            double bx = px[i] - px[i - 1];
            double bz = pz[i] - pz[i - 1];
            double cross = Math.abs(ax * bz - az * bx);
            if (cross > maxCrossProduct) return false;
        }

        // 4. Player follows the path: their position is within a block of the newest placement.
        double dx = player.x - px[filled - 1];
        double dz = player.z - pz[filled - 1];
        double follow = Math.sqrt(dx * dx + dz * dz);
        return follow <= maxFollowDistance;
    }

    private void reset() {
        // Clearing the window makes the current placement seed a fresh run at index 0.
        filled = 0;
        agreeingRuns = 0;
    }

    @Override
    public void onReload(ConfigManager config) {
        super.onReload(config);
        String path = getConfigName() + ".";
        minPlacements = config.getIntElse(path + "min-placements", 8);
        maxIntervalMs = config.getIntElse(path + "max-interval-ms", 140);
        maxStepVariation = config.getDoubleElse(path + "max-step-variation", 0.12);
        minStep = config.getDoubleElse(path + "min-step", 0.7);
        maxStep = config.getDoubleElse(path + "max-step", 1.5);
        maxHeightVariance = config.getDoubleElse(path + "max-height-variance", 0.35);
        maxCrossProduct = config.getDoubleElse(path + "max-cross-product", 0.35);
        maxFollowDistance = config.getDoubleElse(path + "max-follow-distance", 1.8);
        requiredRuns = config.getIntElse(path + "required-runs", 2);
    }
}

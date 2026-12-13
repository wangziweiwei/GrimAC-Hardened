package ac.grim.grimac.checks.impl.flight;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PostPredictionListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.PredictionComplete;

/**
 * Detects hovering in mid-air by holding a near-zero downward vertical velocity.
 *
 * MoonLight's Grim191181Flight ("1.19.1 1.8 flight") freezes the player then keeps
 * motionY pinned to a tiny negative value (-1.1e-4 / -2.0e-4) while moving
 * horizontally at fly speed. Gravity would pull a real player down by ~0.08 blocks
 * per tick, so a sustained airborne state with an almost-zero vertical delta is
 * only reachable by directly editing motion - a server-side prediction mismatch.
 *
 * This check watches the prediction-complete vertical delta while airborne and
 * counts consecutive ticks whose downward motion is far below gravity.
 */
@CheckData(name = "HoverMotionY", stableKey = "grim.hardened.hover_motion_y", description = "Near-zero vertical motion while airborne", setback = 6, decay = 0.1)
public class HoverMotionY extends Check implements PostPredictionListener {

    private double minHoverTicks;
    private double maxVerticalMotion;

    private int hoverTicks;
    private double lastY;
    private boolean hasLast;

    public HoverMotionY(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPredictionComplete(PredictionComplete predictionComplete) {
        if (!predictionComplete.isChecked() || predictionComplete.getData().isTeleport()) {
            reset();
            return;
        }

        // Need airborne, non-riding, not in water/ladder where vertical motion is naturally clamped.
        if (player.onGround || player.compensatedEntities.self.getRiding() != null
                || player.wasTouchingWater || player.wasTouchingLava
                || player.packetStateData.lastPacketWasTeleport) {
            reset();
            return;
        }

        double y = player.y;
        if (!hasLast) {
            hasLast = true;
            lastY = y;
            return;
        }
        double delta = y - lastY;
        lastY = y;

        // Falling very slowly (or near-stationary) while not on any surface.
        if (delta > -maxVerticalMotion && delta < maxVerticalMotion) {
            hoverTicks++;
        } else {
            hoverTicks = Math.max(0, hoverTicks - 2);
        }

        if (hoverTicks >= minHoverTicks) {
            if (flagWithSetback("hover-ticks=" + hoverTicks + " dy=" + String.format("%.6f", delta))) {
                hoverTicks = 0;
            }
        } else {
            reward();
        }
    }

    private void reset() {
        hoverTicks = 0;
        hasLast = false;
    }

    @Override
    public void onReload(ConfigManager config) {
        minHoverTicks = config.getIntElse(getConfigName() + ".min-hover-ticks", 12);
        maxVerticalMotion = config.getDoubleElse(getConfigName() + ".max-vertical-motion", 0.01);
    }
}

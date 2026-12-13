package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the alternating Y-rotation jitter emitted by zio's NewGrimElytraFly (and
 * similar scripted aura/elytra rotations).
 *
 * The handler computes the ideal server yaw from the input vector and then adds
 * {@code (negativeYawJitter ? -1 : 1) * ROTATION_JITTER_STEP}, flipping the sign every
 * tick. On the wire this is a sawtooth: consecutive yaw deltas alternate sign while
 * keeping an almost identical magnitude. A human moving a mouse produces deltas whose
 * magnitude varies with speed and acceleration; a constant-magnitude sign flip repeated
 * for many ticks is machine-generated.
 *
 * Only the pattern (sign alternation + near-constant magnitude) is checked, so genuine
 * small mouse jitter, which has irregular magnitudes, is not flagged.
 */
@CheckData(name = "RotationJitterPattern", stableKey = "grim.hardened.rotation_jitter_pattern", description = "Alternating constant-amplitude yaw jitter", setback = 5, decay = 0.15)
public class RotationJitterPattern extends Check implements PacketReceiveListener {

    private double magnitudeTolerance;
    private int requiredFlips;
    private double minStep;
    private double maxStep;

    private float prevYaw = Float.NaN;
    private float prevDelta = Float.NaN;
    private int flips;

    public RotationJitterPattern(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        if (player.packetStateData.lastPacketWasTeleport) {
            flips = 0;
            prevYaw = Float.NaN;
            prevDelta = Float.NaN;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasRotationChanged()) {
            return;
        }

        float yaw = flying.getLocation().getYaw();
        if (!Float.isFinite(yaw)) {
            return;
        }

        if (!Float.isNaN(prevYaw)) {
            float delta = wrap(yaw - prevYaw);
            if (!Float.isNaN(prevDelta)) {
                boolean alternates = delta * prevDelta < 0.0f;
                double magNow = Math.abs(delta);
                double magPrev = Math.abs(prevDelta);
                boolean similar = Math.abs(magNow - magPrev) <= magnitudeTolerance;
                boolean inRange = magNow >= minStep && magNow <= maxStep;

                if (alternates && similar && inRange) {
                    if (++flips >= requiredFlips) {
                        if (flagWithSetback("step=" + String.format("%.3f", magNow)
                                + " flips=" + flips)) {
                            flips = 0;
                        }
                    }
                } else {
                    if (flips > 0) {
                        flips = 0;
                    }
                    reward();
                }
            }
            prevDelta = delta;
        }

        prevYaw = yaw;
    }

    private static float wrap(float deg) {
        float d = deg % 360.0f;
        if (d > 180.0f) {
            d -= 360.0f;
        } else if (d < -180.0f) {
            d += 360.0f;
        }
        return d;
    }

    @Override
    public void onReload(ConfigManager config) {
        magnitudeTolerance = config.getDoubleElse(getConfigName() + ".magnitude-tolerance", 0.02);
        requiredFlips = config.getIntElse(getConfigName() + ".required-flips", 8);
        minStep = config.getDoubleElse(getConfigName() + ".min-step", 0.01);
        maxStep = config.getDoubleElse(getConfigName() + ".max-step", 3.0);
    }
}

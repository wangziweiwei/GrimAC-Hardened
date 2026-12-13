package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the {@code Grim2FullRotationFix} jitter of BetterMyau / xw Velocity.
 *
 * That mode rewrites every outgoing movement packet and adds
 * {@code (random - 0.5) * noise * 2} to both yaw and pitch, with the default
 * {@code xw-grim2-rotation-noise} of 0.001 degrees. The result is a rotation
 * that keeps moving on <b>both</b> axes by a fraction of a degree even when the
 * player is not touching the mouse, and the step is uniform-random rather than
 * the constant-amplitude alternation seen in scripted killauras.
 *
 * Human input cannot reproduce it: one mouse count is 0.03 to 0.15 degrees
 * depending on sensitivity and DPI, and no optical sensor steps by 0.001. A
 * player who holds completely still sends no rotation at all, so a run of
 * packets that each move yaw <i>and</i> pitch by at most {@code max-delta} is a
 * packet rewrite. Two axes are required so that a single-axis float rounding
 * artefact cannot accumulate into a flag.
 */
@CheckData(name = "SubPixelRotationNoise", stableKey = "grim.hardened.sub_pixel_rotation_noise", description = "Both axes drifting by sub-pixel amounts on every packet (rotation noise injector)", setback = 6, decay = 0.1)
public class SubPixelRotationNoise extends Check implements PacketReceiveListener {

    private float maxDelta;
    private int requiredHits;

    private float lastYaw = Float.NaN;
    private float lastPitch = Float.NaN;
    private int hits;

    public SubPixelRotationNoise(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasRotationChanged()) {
            // No rotation in this packet: the player is genuinely idle, not jittering.
            hits = 0;
            return;
        }

        float yaw = flying.getLocation().getYaw();
        float pitch = flying.getLocation().getPitch();

        if (!Float.isNaN(lastYaw)) {
            float dyaw = Math.abs(wrapDegrees(yaw - lastYaw));
            float dpitch = Math.abs(pitch - lastPitch);

            // Both axes moved, and both moved by less than a mouse count.
            if (dyaw > 0.0f && dyaw <= maxDelta && dpitch > 0.0f && dpitch <= maxDelta) {
                if (++hits >= requiredHits) {
                    if (flagWithSetback(String.format("dyaw=%.4f dpitch=%.4f hits=%d", dyaw, dpitch, hits))) {
                        hits = 0;
                    }
                }
            } else {
                hits = 0;
                reward();
            }
        }

        lastYaw = yaw;
        lastPitch = pitch;
    }

    private static float wrapDegrees(float value) {
        value = value % 360.0f;
        if (value >= 180.0f) value -= 360.0f;
        if (value < -180.0f) value += 360.0f;
        return value;
    }

    @Override
    public void onReload(ConfigManager config) {
        maxDelta = (float) config.getDoubleElse(getConfigName() + ".max-delta", 0.003);
        requiredHits = config.getIntElse(getConfigName() + ".required-hits", 12);
    }
}

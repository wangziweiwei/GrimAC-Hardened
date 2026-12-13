package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the "silent-rotate-then-restore" placement / interaction trick used by
 * WurstB+ ({@code LeavesUtils.rotate()} / {@code restoreLook()}) and OpenOpal-style
 * rotation models.
 *
 * The module sends a real rotation packet aimed at the block/entity, performs the
 * interaction or attack, then immediately sends a second rotation packet that snaps
 * the view back to the player's original yaw/pitch. On the wire this is a
 * {@code A -> B -> A} pattern inside a few dozen milliseconds. A legitimate client
 * sends at most one rotation packet per tick (50 ms), so three rotations with a
 * >= min-swing detour and a near-exact return inside a short window is a scripted
 * snap-back, not human input.
 */
@CheckData(name = "RotationSnapBack", stableKey = "grim.hardened.rotation_snap_back", description = "Rotation snaps to a target and back within one tick", setback = 6, decay = 0.1)
public class RotationSnapBack extends Check implements PacketReceiveListener {

    private float minSwing;
    private float returnTolerance;
    private long windowMs;

    private float prevPrevYaw;
    private float prevYaw;
    private float prevPitch;
    private long prevPrevMs;
    private long prevMs;
    private int samples;

    public RotationSnapBack(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        if (player.packetStateData.lastPacketWasTeleport) {
            samples = 0;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasRotationChanged()) {
            return;
        }

        float yaw = flying.getLocation().getYaw();
        float pitch = flying.getLocation().getPitch();
        long now = System.currentTimeMillis();

        // Rotations with pitch pinned to +-90 are client look-lock artefacts; skip them.
        if (Math.abs(pitch) >= 89.9f) {
            push(yaw, pitch, now);
            return;
        }

        if (samples >= 2) {
            float outbound = yawDiff(prevYaw, prevPrevYaw);
            float inbound = yawDiff(yaw, prevYaw);
            boolean swing = Math.abs(outbound) >= minSwing;
            boolean returned = Math.abs(yawDiff(yaw, prevPrevYaw)) <= returnTolerance;
            boolean reversed = outbound * inbound < 0.0f;
            long span = now - prevPrevMs;

            if (swing && returned && reversed && span <= windowMs) {
                if (flagWithSetback("swing=" + String.format("%.1f", outbound)
                        + " return=" + String.format("%.2f", yawDiff(yaw, prevPrevYaw))
                        + " span=" + span + "ms")) {
                    samples = 0;
                    return;
                }
            } else {
                reward();
            }
        }

        push(yaw, pitch, now);
    }

    private void push(float yaw, float pitch, long now) {
        prevPrevYaw = prevYaw;
        prevPrevMs = prevMs;
        prevYaw = yaw;
        prevPitch = pitch;
        prevMs = now;
        if (samples < 2) {
            samples++;
        }
    }

    private static float yawDiff(float a, float b) {
        float d = (a - b) % 360.0f;
        if (d > 180.0f) {
            d -= 360.0f;
        } else if (d < -180.0f) {
            d += 360.0f;
        }
        return d;
    }

    @Override
    public void onReload(ConfigManager config) {
        minSwing = (float) config.getDoubleElse(getConfigName() + ".min-swing", 60.0);
        returnTolerance = (float) config.getDoubleElse(getConfigName() + ".return-tolerance", 2.0);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 120);
    }
}

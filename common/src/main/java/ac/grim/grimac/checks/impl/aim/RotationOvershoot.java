package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the "yaw + 720" trick used by Unfair's Disabler
 * ({@code GrimDuplicateRotPlace}).
 *
 * To break Grim's "duplicate rotation delta on consecutive placements" check, the
 * client adds 720 degrees to the outgoing yaw. 720 is a full multiple of 360, so after
 * wrapping the rotation is identical, but the raw float value on the wire is
 * {@code > 360}. Every vanilla client normalises yaw into [-180, 180]
 * ({@code Entity#setAngles} wraps it), and some clients use [0, 360); neither can ever
 * emit a value beyond +-360. This makes an out-of-range yaw a deterministic, zero
 * false-positive rewrite signal.
 *
 * A small per-axis nudge (e.g. {@code yaw + 0.002}) is also used to desync duplicate
 * deltas; that is covered by {@code AimDuplicateLook} and needs no separate check.
 */
@CheckData(name = "RotationOvershoot", stableKey = "grim.hardened.rotation_overshoot", description = "Yaw outside the possible [-360, 360] range", setback = 8, decay = 0.05)
public class RotationOvershoot extends Check implements PacketReceiveListener {

    private double maxAbsYaw;
    private int requiredHits;

    private int hits;

    public RotationOvershoot(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        if (player.packetStateData.lastPacketWasTeleport) {
            hits = 0;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasRotationChanged()) {
            return;
        }

        float yaw = flying.getLocation().getYaw();
        if (!Float.isFinite(yaw)) {
            // NaN / infinity yaw is handled by BadPackets; do not double-flag here.
            return;
        }

        if (Math.abs(yaw) > maxAbsYaw) {
            if (++hits >= requiredHits) {
                if (flagWithSetback("yaw=" + String.format("%.3f", yaw) + " hits=" + hits)) {
                    hits = 0;
                }
            }
        } else {
            if (hits > 0) {
                hits = 0;
            }
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxAbsYaw = config.getDoubleElse(getConfigName() + ".max-abs-yaw", 360.5);
        requiredHits = config.getIntElse(getConfigName() + ".required-hits", 2);
    }
}

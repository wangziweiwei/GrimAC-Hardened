package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Rotation-feature detection for external aim-assist tools (ScreenFaceMarker style)
 * and LOCK_VIEW style clients.
 *
 * ScreenFaceMarker recognises heads on screen and physically snaps the OS cursor
 * to the head. The packets it produces are structurally legal, but the rotation
 * signature is distinctive: a very large angular jump right before/after an attack
 * (instant lock), followed by unnaturally smooth, sustained tracking of a moving
 * target. A human mouse cannot produce repeatable near-instant multi-degree snaps
 * combined with a long, low-noise tracking run.
 *
 * This check watches rotation deltas in the packet stream and correlates sharp
 * snaps with ATTACK packets, requiring both an instant-lock spike and a sustained
 * high-angular-velocity run before flagging, which keeps false positives low.
 */
@CheckData(name = "AimSnapTracking", stableKey = "grim.hardened.aim_snap_tracking", description = "Instant-lock rotation snaps around attacks", setback = 6, decay = 0.1)
public class AimSnapTracking extends Check implements PacketReceiveListener {

    private double snapDegrees;
    private int trackTicksRequired;
    private double trackDegrees;
    private long attackWindowMs;

    private float lastYaw = Float.NaN;
    private float lastPitch = Float.NaN;
    private long lastAttack;
    private int snapNearAttack;
    private int trackTicks;

    public AimSnapTracking(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (player.packetStateData.lastPacketWasTeleport
                || player.compensatedEntities.self.getRiding() != null) {
            resetRotation();
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
            if (interact.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
                lastAttack = System.currentTimeMillis();
            }
            return;
        }

        if (event.getPacketType() != PacketType.Play.Client.PLAYER_ROTATION
                && event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) return;

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        float yaw = flying.getLocation().getYaw();
        float pitch = flying.getLocation().getPitch();
        if (Float.isNaN(lastYaw)) {
            lastYaw = yaw;
            lastPitch = pitch;
            return;
        }

        float deltaYaw = Math.abs(yaw - lastYaw);
        float deltaPitch = Math.abs(pitch - lastPitch);
        // Normalise wrap-around at the +/-180 boundary.
        if (deltaYaw > 180F) deltaYaw = 360F - deltaYaw;
        lastYaw = yaw;
        lastPitch = pitch;

        long now = System.currentTimeMillis();
        boolean nearAttack = now - lastAttack <= attackWindowMs;

        // Instant-lock spike: a single packet rotates far more than a human flick.
        if (deltaYaw >= snapDegrees || deltaPitch >= snapDegrees) {
            if (nearAttack) {
                snapNearAttack++;
            } else {
                snapNearAttack = Math.max(0, snapNearAttack - 1);
            }
        }

        // Sustained tracking: consecutive packets all rotate above the tracking floor.
        if (deltaYaw >= trackDegrees || deltaPitch >= trackDegrees) {
            trackTicks++;
        } else {
            trackTicks = 0;
        }

        if (snapNearAttack >= 1 && trackTicks >= trackTicksRequired) {
            if (flagWithSetback("snaps=" + snapNearAttack + " track=" + trackTicks
                    + " dyaw=" + String.format("%.1f", deltaYaw))) {
                snapNearAttack = 0;
                trackTicks = 0;
            }
        } else {
            reward();
        }

        // Decay stale attack-correlated snaps.
        if (!nearAttack && snapNearAttack > 0 && now - lastAttack > attackWindowMs * 3L) {
            snapNearAttack = 0;
        }
    }

    private void resetRotation() {
        lastYaw = Float.NaN;
        lastPitch = Float.NaN;
        trackTicks = 0;
    }

    @Override
    public void onReload(ConfigManager config) {
        snapDegrees = config.getDoubleElse(getConfigName() + ".snap-degrees", 40.0);
        trackDegrees = config.getDoubleElse(getConfigName() + ".track-degrees", 3.0);
        trackTicksRequired = config.getIntElse(getConfigName() + ".track-ticks", 5);
        attackWindowMs = config.getIntElse(getConfigName() + ".attack-window-ms", 120);
    }
}

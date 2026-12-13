package ac.grim.grimac.checks.impl.elytra;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects zio's "NewGrimElytraFly" scripted gliding rotation.
 *
 * While gliding the handler pins the server-side pitch to a hard-coded constant
 * ({@code -1.0} for level flight, {@code -45}/{@code -90} when ascending, {@code 45}/
 * {@code 90} when descending), derives yaw straight from the input vector
 * ({@code atan2(...) - 90}), and adds a small alternating +-jitter so the value is not
 * byte-identical every tick. A human gliding with a mouse never holds pitch at exactly
 * {@code -1.000} for a long stretch: the pitch only stays that exact when it is written
 * by code, not sampled from the mouse.
 *
 * The check fires only on the level-flight constant, which is by far the most used
 * branch, and requires many consecutive gliding ticks so ordinary steady gliding
 * cannot trip it.
 */
@CheckData(name = "GlidePitchLock", stableKey = "grim.hardened.glide_pitch_lock", description = "Scripted constant pitch while gliding", setback = 6, decay = 0.1)
public class GlidePitchLock extends Check implements PacketReceiveListener {

    private double targetPitch;
    private double tolerance;
    private int requiredTicks;

    private int ticks;

    public GlidePitchLock(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }

        boolean gliding = player.isGliding || player.wasGliding;
        if (!gliding || player.packetStateData.lastPacketWasTeleport) {
            ticks = 0;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasRotationChanged()) {
            return;
        }

        float pitch = flying.getLocation().getPitch();
        if (Math.abs(pitch - targetPitch) <= tolerance) {
            if (++ticks >= requiredTicks) {
                if (flagWithSetback("pitch=" + String.format("%.3f", pitch) + " ticks=" + ticks)) {
                    ticks = 0;
                }
            }
        } else {
            ticks = 0;
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        targetPitch = config.getDoubleElse(getConfigName() + ".target-pitch", -1.0);
        tolerance = config.getDoubleElse(getConfigName() + ".tolerance", 0.02);
        requiredTicks = config.getIntElse(getConfigName() + ".required-ticks", 15);
    }
}

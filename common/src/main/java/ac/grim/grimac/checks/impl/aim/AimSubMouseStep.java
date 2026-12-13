package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects rotation steps smaller than one mouse count.
 *
 * <p>Minecraft turns a mouse count into {@code step = s^3 * 8 * 0.15} where
 * {@code s = sensitivity * 0.6 + 0.2}. The smallest possible value is 0.0096 degrees at
 * sensitivity 0, and it only grows from there; a packet can therefore never carry a
 * non-zero rotation delta below that, because {@code mouseDelta} is an integer number of
 * counts. Anything in {@code (0, 0.004)} on either axis was written by code, not by the
 * mouse.</p>
 *
 * <p>This is the signature of the "hide the still axis" family. OpenNilore/Nucleus
 * {@code Disabler} nudges the axis that did not move by exactly {@code 1.0E-4} (AimStep),
 * adds {@code 0.001 / 0.0001} when both axes are unchanged (Equal Rotation), and adds
 * {@code nextFloat(1e-4, 1e-3)} when yaw repeats (Duplicate Look). BetterMyau and Rise use
 * the same trick with 0.001. A single such packet is a float artefact; four in a row, with
 * the value stable to a ten-thousandth of a degree, is a rewrite. Requiring the threshold
 * to sit well below one count keeps legitimate float rounding out of the check.</p>
 */
@CheckData(name = "AimSubMouseStep", stableKey = "grim.hardened.aim_sub_mouse_step", description = "Rotation delta smaller than one mouse count (synthetic micro-nudge)", setback = 6, decay = 0.15)
public class AimSubMouseStep extends Check implements PacketReceiveListener {

    private double maxStep;
    private int requiredHits;

    private float lastYaw = Float.NaN;
    private float lastPitch = Float.NaN;
    private int hits;

    public AimSubMouseStep(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;

        if (player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate
                || player.compensatedEntities.self.getRiding() != null) {
            reset();
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasRotationChanged()) {
            hits = 0;
            return;
        }

        float yaw = flying.getLocation().getYaw();
        float pitch = flying.getLocation().getPitch();

        if (!Float.isNaN(lastYaw)) {
            double dyaw = Math.abs(wrapDegrees(yaw - lastYaw));
            double dpitch = Math.abs(pitch - lastPitch);

            boolean yawNudge = dyaw > 0.0 && dyaw < maxStep;
            boolean pitchNudge = dpitch > 0.0 && dpitch < maxStep;

            if (yawNudge || pitchNudge) {
                if (++hits >= requiredHits) {
                    String debug = String.format("dyaw=%.6f dpitch=%.6f hits=%d", dyaw, dpitch, hits);
                    hits = 0;
                    if (flagWithSetback(debug)) {
                        // setback already applied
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

    private void reset() {
        hits = 0;
        lastYaw = Float.NaN;
        lastPitch = Float.NaN;
    }

    private static float wrapDegrees(float value) {
        value = value % 360.0f;
        if (value >= 180.0f) value -= 360.0f;
        if (value < -180.0f) value += 360.0f;
        return value;
    }

    @Override
    public void onReload(ConfigManager config) {
        maxStep = config.getDoubleElse(getConfigName() + ".max-step", 0.004);
        requiredHits = config.getIntElse(getConfigName() + ".required-hits", 4);
    }
}

package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.RotationListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.RotationUpdate;

/**
 * Detects scripted silent-rotation offsets used by MoonLight and Myau.
 *
 * MoonLight's GrimSpeed / Grim30NoSlow call
 *   RotationUtil.setRotation(yaw + 45.0F (+ random), SILENT)
 * to move sideways while the server is told the player still faces forward, and
 * Myau's KillAura SILENT / LOCK_VIEW modes rotate the packet rotation toward a
 * target (with a small random jitter) while attacking with a different facing.
 *
 * The distinctive signal is a large yaw delta (around 45 degrees) that appears
 * for a burst of ticks and then snaps back, often with a per-tick random wobble.
 * Legitimate mouse movement rarely produces a sustained, repeatable ~45 degree
 * offset with jitter. We flag when several large deltas occur in a short run
 * and each delta lands near the configured offset band.
 */
@CheckData(name = "SilentRotationSpoof", stableKey = "grim.hardened.silent_rotation_spoof", description = "Scripted silent rotation offset", setback = 6, decay = 0.1)
public class SilentRotationSpoof extends Check implements RotationListener {

    private double minOffsetDegrees;
    private double maxOffsetDegrees;
    private int requiredBurst;

    private int burst;

    public SilentRotationSpoof(GrimPlayer player) {
        super(player);
    }

    @Override
    public void process(RotationUpdate rotationUpdate) {
        if (player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate
                || player.compensatedEntities.self.getRiding() != null) {
            burst = Math.max(0, burst - 1);
            return;
        }

        float deltaYaw = Math.abs(rotationUpdate.deltaPitch());
        // A 45 degree offset lands here; ±random jitter stays within the band.
        if (deltaYaw >= minOffsetDegrees && deltaYaw <= maxOffsetDegrees) {
            burst++;
        } else if (deltaYaw < 5.0F) {
            // Small legitimate adjustments slowly bleed the burst.
            burst = Math.max(0, burst - 1);
        } else {
            // An unrelated large turn breaks the pattern.
            burst = 0;
        }

        if (burst >= requiredBurst) {
            if (flagWithSetback("yaw=" + String.format("%.1f", deltaYaw) + " burst=" + burst)) {
                burst = 0;
            }
        } else {
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        minOffsetDegrees = config.getDoubleElse(getConfigName() + ".min-offset-degrees", 35.0);
        maxOffsetDegrees = config.getDoubleElse(getConfigName() + ".max-offset-degrees", 60.0);
        requiredBurst = config.getIntElse(getConfigName() + ".required-burst", 4);
    }
}

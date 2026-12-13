package ac.grim.grimac.checks.impl.flight;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects MoonLight "EdgeGrimFlight" flat mode, which locks the player's Y
 * coordinate so that {@code abs(y % 1 - 0.24919) < 1e-4}, then re-sends
 * START_FALL_FLYING every two ticks to hover at that exact height.
 *
 * A real client's airborne Y is the result of gravity + motion integration and is
 * effectively never exactly 0.24919 above a block, let alone held there for several
 * consecutive movement packets. This is a deterministic signature with essentially
 * zero false positives, so it does not depend on prediction completion (a queued
 * PING / transaction cannot postpone the flag).
 */
@CheckData(name = "FlyYSig", stableKey = "grim.hardened.fly_y_sig", description = "Airborne Y locked to the 0.24919 edge-fly signature", setback = 6, decay = 0.1)
public class FlyYSig extends Check implements PacketReceiveListener {

    private double targetFraction;
    private double tolerance;
    private int requiredTicks;

    private int hits;

    public FlyYSig(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        if (player.packetStateData.lastPacketWasTeleport
                || player.compensatedEntities.self.getRiding() != null) {
            hits = 0;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged() || flying.isOnGround()) {
            hits = Math.max(0, hits - 1);
            return;
        }

        double y = flying.getLocation().getY();
        double frac = y - Math.floor(y);
        double diff = Math.abs(frac - targetFraction);
        // Handle the wrap across the integer boundary (e.g. 0.9999 vs 0.0001).
        diff = Math.min(diff, Math.abs(1.0 - diff));

        if (diff <= tolerance) {
            if (++hits >= requiredTicks) {
                if (flagWithSetback("y=" + String.format("%.5f", y) + " hits=" + hits)) {
                    hits = 0;
                }
            }
        } else {
            hits = Math.max(0, hits - 1);
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        targetFraction = config.getDoubleElse(getConfigName() + ".target-fraction", 0.24919);
        tolerance = config.getDoubleElse(getConfigName() + ".tolerance", 0.0002);
        requiredTicks = config.getIntElse(getConfigName() + ".required-ticks", 5);
    }
}

package ac.grim.grimac.checks.impl.elytra;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects WurstB+ "ElytraGrimAccelerate" (ported from LeavesHack).
 *
 * While gliding, the client rewrites the Y of every position packet to
 * {@code realY + 2.5 * ((tick % 3) + 1)} — i.e. it injects a +2.5 / +5.0 / +7.5
 * upward spike so the server keeps feeding elytra physics, while cancelling the
 * server's slowing velocity packets. A real elytra cannot climb 2.4+ blocks in a
 * single tick (its vertical speed is bounded around 0.98/tick even with fireworks),
 * and the injected offsets land exactly on multiples of 2.5.
 */
@CheckData(name = "ElytraYSpike", stableKey = "grim.hardened.elytra_y_spike", description = "Upward Y spike on multiples of 2.5 while gliding", setback = 6, decay = 0.1)
public class ElytraYSpike extends Check implements PacketReceiveListener {

    private double minStep;
    private double quantum;
    private double quantumTolerance;
    private int requiredHits;

    private double lastY = Double.NaN;
    private int hits;

    public ElytraYSpike(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        if (player.packetStateData.lastPacketWasTeleport) {
            lastY = Double.NaN;
            hits = 0;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) {
            return;
        }

        double y = flying.getLocation().getY();
        boolean gliding = player.isGliding || player.wasGliding;

        if (!Double.isNaN(lastY) && gliding) {
            double dy = y - lastY;
            // Only upward spikes; elytra descent is legitimate and can be large.
            if (dy >= minStep && isQuantum(dy)) {
                if (++hits >= requiredHits) {
                    if (flagWithSetback("dy=" + String.format("%.3f", dy) + " hits=" + hits)) {
                        hits = 0;
                    }
                }
            } else {
                hits = 0;
                reward();
            }
        }

        lastY = y;
    }

    private boolean isQuantum(double dy) {
        double q = dy / quantum;
        return Math.abs(q - Math.round(q)) <= quantumTolerance;
    }

    @Override
    public void onReload(ConfigManager config) {
        minStep = config.getDoubleElse(getConfigName() + ".min-step", 2.4);
        quantum = config.getDoubleElse(getConfigName() + ".quantum", 2.5);
        quantumTolerance = config.getDoubleElse(getConfigName() + ".quantum-tolerance", 0.02);
        requiredHits = config.getIntElse(getConfigName() + ".required-hits", 2);
    }
}

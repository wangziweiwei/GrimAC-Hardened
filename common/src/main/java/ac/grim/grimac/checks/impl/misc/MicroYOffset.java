package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the "resync" NoFall / position-fix trick used by MoonLight's
 * GrimResyncNoFall (and similar desync disablers).
 *
 * When the server sends a position correction the client normally acknowledges it.
 * This mode cancels the acknowledgement and re-sends its own position with
 * {@code y + 1.0E-8} and {@code onGround = false} to keep Grim's fall tracking alive
 * without taking fall damage. A real client snaps exactly to the corrected Y; a
 * sub-micrometre positive step that repeats is a direct rewrite of the packet, not
 * physics.
 */
@CheckData(name = "MicroYOffset", stableKey = "grim.hardened.micro_y_offset", description = "Tiny vertical position rewrite while airborne (resync / criticals trick)", setback = 6, decay = 0.1)
public class MicroYOffset extends Check implements PacketReceiveListener {

    private double maxOffset;
    private int requiredHits;

    private double lastY = Double.NaN;
    private int hits;

    public MicroYOffset(GrimPlayer player) {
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
        if (!Double.isNaN(lastY)) {
            double delta = y - lastY;
            // A tiny vertical step (either sign) while not on the ground:
            //   +1e-8 upward  -> MoonLight GrimResyncNoFall
            //   -1e-6 downward -> WurstB+ Criticals "Grim"/"GrimAC" fake fall for crits
            // Both rewrite the packet to keep fall tracking alive; real physics cannot
            // produce a non-zero step this small without also moving horizontally.
            if (delta != 0.0 && Math.abs(delta) <= maxOffset && !flying.isOnGround()) {
                if (++hits >= requiredHits) {
                    if (flagWithSetback("dy=" + String.format("%.2E", delta) + " hits=" + hits)) {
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

    @Override
    public void onReload(ConfigManager config) {
        maxOffset = config.getDoubleElse(getConfigName() + ".max-offset", 1.0E-5);
        requiredHits = config.getIntElse(getConfigName() + ".required-hits", 3);
    }
}

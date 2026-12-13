package ac.grim.grimac.checks.impl.misc;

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
 * Detects WurstB+ "GTpAura" + "TPServerEquivalent".
 *
 * The aura teleports the player next to the target (the path is split into
 * <i>packetDistance</i> blocks per movement packet, default 10, so a 100-block aura
 * sends ~10 position packets inside a single tick), attacks, then teleports back.
 * Splitting the path only fools a per-packet simulation; the horizontal distance a
 * legitimate player can cover inside one 50 ms window is bounded by sprint/elytra
 * speed (well under 1 block), so a burst of 6+ blocks that is directly followed by
 * an attack is the aura signature.
 *
 * Distance is accumulated from packet-to-packet deltas (not against the tick-start
 * position), so repeated packets inside one tick are measured correctly.
 */
@CheckData(name = "TeleportAuraPath", stableKey = "grim.hardened.teleport_aura_path", description = "Huge horizontal teleport followed by an attack", setback = 8, decay = 0.1)
public class TeleportAuraPath extends Check implements PacketReceiveListener {

    private double maxDistance;
    private long windowMs;

    private long windowStart;
    private double distanceInWindow;
    private double lastX = Double.NaN;
    private double lastZ = Double.NaN;

    public TeleportAuraPath(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        // An attack arriving right after a teleport burst confirms the aura.
        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
            if (interact.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK
                    && distanceInWindow >= maxDistance) {
                if (flagWithSetback("path=" + String.format("%.2f", distanceInWindow)
                        + "/" + windowMs + "ms")) {
                    distanceInWindow = 0;
                    windowStart = System.currentTimeMillis();
                }
            }
            return;
        }

        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        if (player.packetStateData.lastPacketWasTeleport
                || player.compensatedEntities.self.getRiding() != null) {
            distanceInWindow = 0;
            windowStart = 0L;
            lastX = Double.NaN;
            lastZ = Double.NaN;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) {
            return;
        }

        double x = flying.getLocation().getX();
        double z = flying.getLocation().getZ();
        long now = System.currentTimeMillis();

        if (windowStart == 0L || now - windowStart > windowMs) {
            windowStart = now;
            distanceInWindow = 0;
        }

        if (!Double.isNaN(lastX)) {
            double dx = x - lastX;
            double dz = z - lastZ;
            double step = Math.sqrt(dx * dx + dz * dz);
            // Ignore teleport-sized single packets (handled by setbacks) so only a
            // multi-packet path accumulates; anything >= 64 is a real teleport.
            if (step < 64.0) {
                distanceInWindow += step;
            }
        }

        lastX = x;
        lastZ = z;
        reward();
    }

    @Override
    public void onReload(ConfigManager config) {
        maxDistance = config.getDoubleElse(getConfigName() + ".max-distance", 6.0);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 50);
    }
}

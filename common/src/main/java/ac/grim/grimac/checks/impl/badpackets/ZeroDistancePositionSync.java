package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPosition;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPositionAndRotation;

/**
 * Detects a run of full position packets whose coordinates never change.
 *
 * Astra Client (dev.Astra, Fabric 1.21.1) injects position packets from native code in
 * several of its modules: Velocity's {@code å()} re-sends the CURRENT coordinates right
 * after cancelling knockback, and AntiPhase's place helper does the same before a
 * packet-place. Both build a {@code PlayerPositionAndRotationC2SPacket} directly from the
 * player's present x/y/z, so the packet carries a full position - yet the displacement
 * relative to the preceding position packet is essentially zero.
 *
 * A vanilla client only emits a position-bearing packet when the coordinates (or the
 * on-ground state) actually change; a stationary player sends look-only or flying
 * packets instead. Repeated zero-displacement full position packets therefore cannot be
 * produced by an unmodified client - they are injected sync packets. {@link FlyingPacketBurst}
 * only counts packet volume and does not look at coordinates, so this check is
 * complementary rather than redundant.
 *
 * Teleports, setback responses, 1.17's legitimate duplicate packet and vehicles are
 * excluded because they can legitimately repeat or hold coordinates.
 */
@CheckData(name = "ZeroDistancePositionSync", stableKey = "grim.hardened.zero_distance_position_sync", description = "Repeated zero-displacement full position packets", setback = 6, decay = 0.15)
public class ZeroDistancePositionSync extends Check implements PacketReceiveListener {

    private double zeroDistSq;
    private long windowMs;
    private int minSyncs;

    private int syncs;
    private long windowStart;

    public ZeroDistancePositionSync(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon type = event.getPacketType();
        if (type != PacketType.Play.Client.PLAYER_POSITION
                && type != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            return;
        }

        // Server teleports, setback responses, 1.17's duplicate packet and vehicles can
        // legitimately repeat coordinates, so they must not be counted.
        if (player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate
                || player.compensatedEntities.self != null && player.compensatedEntities.self.getRiding() != null) {
            return;
        }

        Vector3d pos = type == PacketType.Play.Client.PLAYER_POSITION
                ? new WrapperPlayClientPlayerPosition(event).getPosition()
                : new WrapperPlayClientPlayerPositionAndRotation(event).getPosition();
        double dx = pos.x - player.lastX;
        double dy = pos.y - player.lastY;
        double dz = pos.z - player.lastZ;
        double distSq = dx * dx + dy * dy + dz * dz;

        long now = System.currentTimeMillis();
        if (windowStart == 0L || now - windowStart >= windowMs) {
            windowStart = now;
            syncs = 0;
        }

        if (distSq <= zeroDistSq) {
            syncs++;
            if (syncs >= minSyncs) {
                if (flagWithSetback("syncs=" + syncs + "/" + windowMs + "ms, distSq="
                        + String.format("%.6f", distSq))) {
                    if (shouldModifyPackets()) {
                        event.setCancelled(true);
                        player.onPacketCancel();
                    }
                    syncs = 0;
                    windowStart = now;
                }
            }
        } else {
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        zeroDistSq = config.getDoubleElse(getConfigName() + ".zero-distance-sq", 0.0001);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 1000);
        minSyncs = config.getIntElse(getConfigName() + ".min-syncs", 4);
    }
}

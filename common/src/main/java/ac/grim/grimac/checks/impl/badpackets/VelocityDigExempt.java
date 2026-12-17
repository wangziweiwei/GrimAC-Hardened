package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPosition;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPositionAndRotation;

/**
 * Detects LiquidBounce's {@code VelocityGrim2344} / {@code HachimiVelocity GrimPacket}
 * "duplicate exempt" knockback bypass (Grim issue #1133).
 *
 * <p>Both modules cancel the client-side knockback and immediately send a full position
 * packet carrying the player's CURRENT coordinates (zero displacement), followed by a
 * {@code STOP_DESTROY_BLOCK} dig packet for a block touching the player's own bounding box
 * - a block that was never started with {@code START_DESTROY_BLOCK}. The finish-dig exists
 * only to trip Grim's duplicate-packet exemption; vanilla never finishes a block it never
 * started digging, let alone right after re-sending unchanged coordinates.</p>
 *
 * <p>Server-side signature: a zero-displacement position packet, then within a short window
 * a {@code FINISHED_DIGGING} for a nearby block with no matching active {@code START_DIGGING}.
 * Teleports, 1.17 duplicate packets and vehicles reset the tracking. A single violation is
 * enough because the packet sequence itself is impossible for a vanilla client; a cooldown
 * prevents flooding alerts when a module fires repeatedly.</p>
 */
@CheckData(name = "VelocityDigExempt", stableKey = "grim.hardened.velocity_dig_exempt", description = "Zero-distance position resync followed by finishing an unstarted nearby block (Grim velocity exempt)", setback = 8, decay = 0.15)
public class VelocityDigExempt extends Check implements PacketReceiveListener {

    private double zeroDistSq = 0.0001;
    private long syncWindowMs = 150;
    private double maxBlockDistance = 3.5;
    private long flagCooldownMs = 500;
    private long joinGraceMs = 5000;

    private long lastZeroDistAt = Long.MIN_VALUE;

    private Vector3i activeDigPos;
    private long activeDigAt;

    private long lastFlagMs;

    public VelocityDigExempt(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();

        if (player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate
                || player.inVehicle()) {
            lastZeroDistAt = Long.MIN_VALUE;
            activeDigPos = null;
            return;
        }

        com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon type = event.getPacketType();

        if (type == PacketType.Play.Client.PLAYER_POSITION
                || type == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            Vector3d pos = type == PacketType.Play.Client.PLAYER_POSITION
                    ? new WrapperPlayClientPlayerPosition(event).getPosition()
                    : new WrapperPlayClientPlayerPositionAndRotation(event).getPosition();
            double dx = pos.x - player.lastX;
            double dy = pos.y - player.lastY;
            double dz = pos.z - player.lastZ;
            if (dx * dx + dy * dy + dz * dz <= zeroDistSq) {
                lastZeroDistAt = now;
            }
            return;
        }

        if (type != PacketType.Play.Client.PLAYER_DIGGING) {
            return;
        }

        WrapperPlayClientPlayerDigging dig = new WrapperPlayClientPlayerDigging(event);
        DiggingAction action = dig.getAction();
        Vector3i pos = dig.getBlockPosition();

        if (action == DiggingAction.START_DIGGING) {
            activeDigPos = pos;
            activeDigAt = now;
            return;
        }

        if (action == DiggingAction.CANCELLED_DIGGING || action == DiggingAction.FINISHED_DIGGING) {
            boolean started = activeDigPos != null && activeDigPos.equals(pos)
                    && now - activeDigAt <= 60000L;
            if (action == DiggingAction.CANCELLED_DIGGING) {
                if (started) activeDigPos = null;
                return;
            }

            // FINISHED_DIGGING for a block with no matching start.
            if (started) {
                activeDigPos = null;
                return;
            }

            if (lastZeroDistAt == Long.MIN_VALUE || now - lastZeroDistAt > syncWindowMs) {
                return;
            }
            if (now - player.joinTime < joinGraceMs) {
                return;
            }

            double bx = pos.getX() + 0.5 - player.x;
            double by = pos.getY() + 0.5 - player.y;
            double bz = pos.getZ() + 0.5 - player.z;
            double distSq = bx * bx + by * by + bz * bz;
            if (distSq > maxBlockDistance * maxBlockDistance) {
                return;
            }

            if (now - lastFlagMs < flagCooldownMs) {
                return;
            }
            lastFlagMs = now;
            lastZeroDistAt = Long.MIN_VALUE;
            flagWithSetback("finish-without-start at " + pos.getX() + "," + pos.getY() + "," + pos.getZ()
                    + " dist=" + String.format("%.2f", Math.sqrt(distSq)));
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        zeroDistSq = config.getDoubleElse(prefix + "zero-distance-sq", 0.0001);
        syncWindowMs = config.getIntElse(prefix + "sync-window-ms", 150);
        maxBlockDistance = config.getDoubleElse(prefix + "max-block-distance", 3.5);
        flagCooldownMs = config.getIntElse(prefix + "flag-cooldown-ms", 500);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
    }
}

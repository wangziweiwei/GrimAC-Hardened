package ac.grim.grimac.checks.impl.velocity;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPosition;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPositionAndRotation;

/**
 * Detects Astra Client's (dev.Astra, Fabric 1.21.1) "Velocity" Grim/GrimV3 knockback
 * cancellation signature.
 *
 * Astra's Velocity module runs the knockback scale in x86 native code and, in its
 * Grim/GrimV3 modes, cancels the incoming EntityVelocityUpdate event outright. To keep
 * the server-side predicted position from drifting (which would expose the ignored
 * knockback), it injects a compensating packet pair right after the knockback:
 *
 *   1. a full PLAYER_POSITION_AND_ROTATION carrying the CURRENT (un-pushed) coordinates,
 *      i.e. zero displacement relative to the previous position packet;
 *   2. immediately after, a START_DESTROY_BLOCK dig packet on the block under the feet
 *      (the native helper reads the block below the player and sends PlayerAction with
 *      Action.START_DESTROY_BLOCK if it is not air).
 *
 * A vanilla client never digs the block directly beneath itself in the exact tick it
 * receives knockback, and it never needs to re-send a zero-displacement full position
 * packet to "confirm" where it stands. Seeing both signals inside the server's
 * knockback bread window is therefore a high-confidence signature of the injected
 * native sync, independent of the offset-based {@link KnockbackHandler}.
 */
@CheckData(name = "KnockbackSyncSpoof", stableKey = "grim.hardened.knockback_sync_spoof", description = "Injected zero-distance position + foot dig during knockback", setback = 8, decay = 0.15)
public class KnockbackSyncSpoof extends Check implements PacketReceiveListener {

    private double zeroDistSq;
    private long syncWindowMs;
    private double footBlockMaxSq;

    // Set when a zero-displacement full position packet arrives during a knockback window.
    private long lastZeroDistPosAt = Long.MIN_VALUE;
    // Set when a foot-level START_DESTROY_BLOCK follows within the window.
    private int windowRemaining;

    public KnockbackSyncSpoof(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon type = event.getPacketType();

        // Server teleports and setback responses legitimately create extra position packets.
        if (player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate) {
            return;
        }

        // The server tracks a pending/in-flight knockback with the transaction bread.
        boolean kbWindow = player.firstBreadKB != null || player.likelyKB != null
                || player.checkManager.processors.getInstance(KnockbackHandler.class).wouldFlag();

        if (!kbWindow) {
            return;
        }

        long now = System.currentTimeMillis();

        if (type == PacketType.Play.Client.PLAYER_POSITION
                || type == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            Vector3d pos = type == PacketType.Play.Client.PLAYER_POSITION
                    ? new WrapperPlayClientPlayerPosition(event).getPosition()
                    : new WrapperPlayClientPlayerPositionAndRotation(event).getPosition();
            double dx = pos.x - player.lastX;
            double dy = pos.y - player.lastY;
            double dz = pos.z - player.lastZ;
            double distSq = dx * dx + dy * dy + dz * dz;

            // Astra injects a full position packet made from the CURRENT coordinates,
            // so the displacement relative to the previous packet is essentially zero.
            if (distSq <= zeroDistSq) {
                lastZeroDistPosAt = now;
            }
            return;
        }

        if (type == PacketType.Play.Client.PLAYER_DIGGING && lastZeroDistPosAt != Long.MIN_VALUE) {
            WrapperPlayClientPlayerDigging dig = new WrapperPlayClientPlayerDigging(event);
            if (dig.getAction() != DiggingAction.START_DIGGING) {
                return;
            }

            // Distance from the player's eye/feet position to the targeted block. Astra
            // targets the block directly under the feet, so the horizontal distance is
            // < 1 block and the vertical gap is about one block.
            com.github.retrooper.packetevents.util.Vector3i bp = dig.getBlockPosition();
            double dx = bp.x - player.lastX;
            double dy = bp.y - player.lastY;
            double dz = bp.z - player.lastZ;
            double footSq = dx * dx + dy * dy + dz * dz;

            if (now - lastZeroDistPosAt <= syncWindowMs && footSq <= footBlockMaxSq) {
                if (flagWithSetback("kb-sync zero-dist pos + foot dig, footSq=" + String.format("%.3f", footSq))) {
                    lastZeroDistPosAt = Long.MIN_VALUE;
                }
            }
        }
    }


    @Override
    public void onReload(ConfigManager config) {
        zeroDistSq = config.getDoubleElse(getConfigName() + ".zero-distance-sq", 0.0001);
        syncWindowMs = config.getIntElse(getConfigName() + ".sync-window-ms", 120);
        footBlockMaxSq = config.getDoubleElse(getConfigName() + ".foot-block-max-sq", 4.0);
    }
}

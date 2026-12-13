package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPositionAndRotation;

/**
 * Detects the "ghost block" landing spoof used by Xylitol's {@code Fly /
 * GrimGhostBlock} mode (and inherited by several 1.8.9 Forge derivatives).
 *
 * <p>On the tick the client fakes a landing it emits three consecutive complete
 * position-and-rotation packets with identical x, z and look:
 * <pre>
 *   A = (x, y,   z, yaw, pitch)
 *   B = (x, y-δ, z, yaw, pitch)   // δ is hard-coded to 0.1
 *   A = (x, y,   z, yaw, pitch)
 * </pre>
 * The brief dip below the collision floor makes the server believe a block was touched
 * (grounding the player / resetting fall distance) while the player actually floats on.
 *
 * <p>This is a deterministic machine signature: a real client never sends three full
 * PosLook packets in one burst whose only difference is a 0.1-block Y dip and return with
 * byte-identical rotation. {@link ZeroDistancePositionSync} does not catch it because the
 * displacement is 0.1, not zero. Teleports, setback responses, vehicles and 1.17's duplicate
 * packet are excluded.
 */
@CheckData(name = "GhostBlockYoyo", stableKey = "grim.hardened.ghost_block_yoyo", description = "A(x,y,z) -> (x,y-0.1,z) -> A full PosLook yoyo (ghost block landing)", setback = 6, decay = 0.2)
public class GhostBlockYoyo extends Check implements PacketReceiveListener {

    private static final int STATE_SEEK_A = 0;
    private static final int STATE_SEEK_DIP = 1;
    private static final int STATE_SEEK_RETURN = 2;

    private double minDip;
    private double maxDip;
    private double coordTolerance;
    private double rotationTolerance;
    private long maxWindowMs;
    private int minSequences;

    private int state = STATE_SEEK_A;
    private double baseX, baseY, baseZ, baseYaw, basePitch;
    private long baseTime;
    private double dipRecorded;
    private int sequences;
    private long windowStart;

    public GhostBlockYoyo(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        PacketTypeCommon type = event.getPacketType();
        if (type != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) return;

        if (player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate
                || player.compensatedEntities.self != null
                && player.compensatedEntities.self.getRiding() != null) {
            reset();
            return;
        }

        WrapperPlayClientPlayerPositionAndRotation packet = new WrapperPlayClientPlayerPositionAndRotation(event);
        Vector3d pos = packet.getPosition();
        float yaw = packet.getYaw();
        float pitch = packet.getPitch();
        long now = System.currentTimeMillis();

        if (windowStart == 0L || now - windowStart >= maxWindowMs) {
            windowStart = now;
            sequences = 0;
        }

        boolean sameXZ = Math.abs(pos.x - baseX) <= coordTolerance
                && Math.abs(pos.z - baseZ) <= coordTolerance;
        boolean sameLook = Math.abs(yaw - baseYaw) <= rotationTolerance
                && Math.abs(pitch - basePitch) <= rotationTolerance;

        switch (state) {
            case STATE_SEEK_A:
                // Seed a candidate A point (any full PosLook starts a possible sequence).
                baseX = pos.x; baseY = pos.y; baseZ = pos.z;
                baseYaw = yaw; basePitch = pitch;
                baseTime = now;
                state = STATE_SEEK_DIP;
                break;

            case STATE_SEEK_DIP: {
                double dip = baseY - pos.y;
                if (sameXZ && sameLook && dip >= minDip && dip <= maxDip && now - baseTime <= maxWindowMs) {
                    dipRecorded = dip;
                    state = STATE_SEEK_RETURN;
                } else {
                    // This packet could itself be a new A.
                    baseX = pos.x; baseY = pos.y; baseZ = pos.z;
                    baseYaw = yaw; basePitch = pitch;
                    baseTime = now;
                }
                break;
            }

            case STATE_SEEK_RETURN: {
                boolean back = sameXZ && sameLook
                        && Math.abs(pos.y - baseY) <= coordTolerance
                        && now - baseTime <= maxWindowMs;
                if (back) {
                    if (++sequences >= minSequences) {
                        flagWithSetback("dip=" + String.format("%.3f", dipRecorded)
                                + ", seq=" + sequences);
                        sequences = 0;
                        windowStart = now;
                    }
                }
                // Whether it matched or not, restart: the current packet may be a new A.
                baseX = pos.x; baseY = pos.y; baseZ = pos.z;
                baseYaw = yaw; basePitch = pitch;
                baseTime = now;
                state = STATE_SEEK_DIP;
                break;
            }

            default:
                reset();
        }
    }

    private void reset() {
        state = STATE_SEEK_A;
        sequences = 0;
        windowStart = 0L;
    }

    @Override
    public void onReload(ConfigManager config) {
        super.onReload(config);
        String path = getConfigName() + ".";
        minDip = config.getDoubleElse(path + "min-dip", 0.05);
        maxDip = config.getDoubleElse(path + "max-dip", 0.15);
        coordTolerance = config.getDoubleElse(path + "coord-tolerance", 0.01);
        rotationTolerance = config.getDoubleElse(path + "rotation-tolerance", 0.01);
        maxWindowMs = config.getIntElse(path + "max-window-ms", 300);
        minSequences = config.getIntElse(path + "min-sequences", 1);
    }
}

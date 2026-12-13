package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects a single movement packet that displaces the player thousands of blocks.
 *
 * <p>Skyrim's {@code Stuck} module sends {@code C04PacketPlayerPosition(x + 10000, y, z, onGround)}
 * once and then cancels every following {@code C03}, so the server keeps the far-away position
 * while the client keeps playing from its real one. Vanilla never produces such a packet: the
 * largest legitimate per-tick displacement is creative flight (~10 blocks), elytra (~30) and
 * server teleports, which Grim marks with {@code lastPacketWasTeleport} and are therefore skipped.
 */
@CheckData(name = "PositionSpike", stableKey = "grim.hardened.position_spike", description = "Single movement packet displacing the player hundreds of blocks", setback = 10, decay = 0.1)
public class PositionSpike extends Check implements PacketReceiveListener {

    private double minBlocks = 256.0;
    private long joinGraceMs = 5000;

    private double prevX, prevZ;
    private boolean hasPrev;

    public PositionSpike(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;

        if (System.currentTimeMillis() - player.joinTime < joinGraceMs) {
            reset();
            return;
        }

        // Server teleports (S08) legitimately move the player any distance; the packet that
        // follows one carries the new position.
        if (player.packetStateData.lastPacketWasTeleport) {
            reset();
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) return;

        Location pos = flying.getLocation();
        double x = pos.getX();
        double z = pos.getZ();

        if (hasPrev) {
            double horizontal = Math.hypot(x - prevX, z - prevZ);

            if (horizontal >= minBlocks) {
                flagWithSetback(String.format("dist=%.0f (dx=%.0f dz=%.0f)",
                        horizontal, x - prevX, z - prevZ));
                prevX = x;
                prevZ = z;
                return;
            }
        }

        prevX = x;
        prevZ = z;
        hasPrev = true;
    }

    private void reset() {
        hasPrev = false;
    }

    @Override
    public void onReload(ConfigManager config) {
        minBlocks = config.getDoubleElse(getConfigName() + ".min-blocks", 256.0);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

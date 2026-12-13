package ac.grim.grimac.checks.impl.flight;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the unloaded-chunk coordinate offset used by LiquidBounce's "FlyGrim2359" mode.
 *
 * That mode sets the local player position to (x + 1152, z + 1152) inside
 * PlayerNetworkMovementTickEvent PRE, lets the movement packet be sent from that
 * temporary position, then restores the original position in POST. Because the
 * offset is applied in a network-movement event rather than in a packet event,
 * Grim's BadPacketsN "unloaded chunk" guard does not see a modified packet, and
 * the simulation skips the player because the chunk is unloaded. The net effect
 * is a gravity-free upward drift while every received movement packet still
 * looks locally consistent to vanilla prediction.
 *
 * Server-side signature: one or more movement packets whose X or Z differs from
 * the previous accepted position by a teleport-sized amount (>= 256 blocks),
 * with no preceding server teleport. Vanilla movement never exceeds a few dozen
 * blocks per tick even with speed potions, so a 1152-block jump is deterministic.
 */
@CheckData(name = "FlyUnloadedChunk", stableKey = "grim.hardened.fly_unloaded_chunk", description = "Teleport-sized coordinate jump into unloaded chunks (Grim fly)", setback = 4, decay = 0.2)
public class FlyUnloadedChunk extends Check implements PacketReceiveListener {

    private double minJumpDistance;
    private int minBuffer;

    private boolean hasLast;
    private double lastX;
    private double lastZ;
    private int buffer;

    public FlyUnloadedChunk(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }

        // Server teleports legitimately reset the coordinate baseline.
        if (player.packetStateData.lastPacketWasTeleport) {
            hasLast = false;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) {
            return;
        }

        Location pos = flying.getLocation();
        double dx = Math.abs(pos.getX() - lastX);
        double dz = Math.abs(pos.getZ() - lastZ);

        if (hasLast && (dx >= minJumpDistance || dz >= minJumpDistance)) {
            if (++buffer >= minBuffer) {
                flagWithSetback("dx=" + (long) dx + ", dz=" + (long) dz);
                buffer = 0;
            }
        } else {
            reward();
        }

        lastX = pos.getX();
        lastZ = pos.getZ();
        hasLast = true;
    }

    @Override
    public void onReload(ConfigManager config) {
        minJumpDistance = config.getDoubleElse(getConfigName() + ".min-jump-distance", 256.0);
        minBuffer = config.getIntElse(getConfigName() + ".min-buffer", 2);
    }
}

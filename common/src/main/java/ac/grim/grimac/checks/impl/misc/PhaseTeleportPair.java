package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the coordinate "teleport pair" used by MoonLight / Rise GrimPhase.
 *
 * On release the phase mode sends the player thousands of blocks away and then
 * back to the original spot within the same second, e.g.
 *   (x-5000, z-5000) -> (x, z)
 *   (x-5000, z-5000) -> (x+5000, z+5000) -> (x, z)
 * to force a server-side position desync. A legitimate teleport (portal, /tp,
 * respawn) moves the player once and never snaps back to the exact previous spot;
 * that return-to-anchor pattern is the signature.
 */
@CheckData(name = "PhaseTeleportPair", stableKey = "grim.hardened.phase_teleport_pair", description = "Large coordinate jump followed by an immediate snap back (phase)", setback = 6, decay = 0.1)
public class PhaseTeleportPair extends Check implements PacketReceiveListener {

    private double minJump;
    private double returnTolerance;
    private long windowMs;

    private double prevX, prevZ;
    private boolean hasPrev;
    private double anchorX, anchorZ;
    private long anchorTime;
    private boolean jumpSeen;

    public PhaseTeleportPair(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }
        if (player.packetStateData.lastPacketWasTeleport) {
            reset();
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) {
            return;
        }

        Location pos = flying.getLocation();
        double x = pos.getX();
        double z = pos.getZ();
        long now = System.currentTimeMillis();

        if (hasPrev) {
            double moved = Math.hypot(x - prevX, z - prevZ);

            if (moved >= minJump) {
                // Remember where we jumped from; the next packet may snap back to it.
                anchorX = prevX;
                anchorZ = prevZ;
                anchorTime = now;
                jumpSeen = true;
            } else if (jumpSeen) {
                double back = Math.hypot(x - anchorX, z - anchorZ);
                if (back <= returnTolerance && now - anchorTime <= windowMs) {
                    if (flagWithSetback("jump=" + String.format("%.0f", Math.hypot(prevX - anchorX, prevZ - anchorZ))
                            + " back=" + String.format("%.2f", back))) {
                        jumpSeen = false;
                    }
                } else if (now - anchorTime > windowMs) {
                    jumpSeen = false;
                }
            }
        }

        if (!jumpSeen) {
            prevX = x;
            prevZ = z;
            hasPrev = true;
        }
    }

    private void reset() {
        hasPrev = false;
        jumpSeen = false;
        anchorTime = 0L;
    }

    @Override
    public void onReload(ConfigManager config) {
        minJump = config.getDoubleElse(getConfigName() + ".min-jump", 1000.0);
        returnTolerance = config.getDoubleElse(getConfigName() + ".return-tolerance", 3.0);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 2000);
    }
}

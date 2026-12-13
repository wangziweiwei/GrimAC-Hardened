package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.data.SetBackData;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects a client that keeps its own position in motion while never finishing the teleport
 * handshake, i.e. it deliberately withholds the serverbound teleport confirmation.
 *
 * <p>Grim asks the vanilla client to acknowledge every {@code PlayerPositionLook} with a
 * position packet that matches the teleport target (1.8: C06) or a teleport confirm (1.9+).
 * Until that happens {@link ac.grim.grimac.manager.SetbackTeleportUtil#shouldBlockMovement()}
 * stays true and {@code SetbackBlocker} cancels every movement packet, so the server-side
 * position is frozen while the client's local position is free to move.
 *
 * <p>That gap is the whole trick behind "block the TeleportConfirm" bypasses: the client walks
 * or flies locally, the server still believes it stands on the old block, and reach is measured
 * from that stale position - which is why these setups can only hit targets within the vanilla
 * six-block envelope. Skyrim/TenSine style disablers keep the handshake pending indefinitely
 * to keep the movement checks disabled.
 *
 * <p>A legitimate client resolves the teleport in one or two ticks: it snaps to the target and
 * the next position packet matches it, clearing {@code isComplete}. The check therefore only
 * fires when the handshake has stayed unresolved for a long time <em>and</em> the packets the
 * client keeps sending are actually drifting away from the teleport target. High latency is
 * covered by the millisecond window; standing still produces no drift and is ignored; vehicles,
 * spectators and the join grace period are excluded.
 */
@CheckData(name = "TeleportConfirmStarve", stableKey = "grim.hardened.teleport_confirm_starve", description = "Client keeps moving locally while refusing to confirm server teleports", setback = 15, decay = 0.1)
public class TeleportConfirmStarve extends Check implements PacketReceiveListener {

    private long maxPendingMs = 2000;
    private int minMoves = 20;
    private double minDrift = 0.5;
    private long joinGraceMs = 8000;

    private long pendingSince = -1L;
    private int driftingMoves;
    private boolean wasPending;

    public TeleportConfirmStarve(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (player.disableGrim) return;
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;

        if (player.inVehicle() || player.gamemode == GameMode.SPECTATOR) {
            clearPending();
            return;
        }

        long now = System.currentTimeMillis();
        if (now - player.joinTime < joinGraceMs) {
            clearPending();
            return;
        }

        SetBackData required = player.getSetbackTeleportUtil().getRequiredSetBack();
        if (required == null || required.isComplete()) {
            if (wasPending) {
                wasPending = false;
                reward();
            }
            pendingSince = -1L;
            driftingMoves = 0;
            return;
        }

        wasPending = true;

        // A look-only packet cannot carry the player away from the teleport target, only
        // position-bearing packets can. They are still useful to measure the pending window,
        // so the window starts on the first flying packet after the teleport was sent.
        if (pendingSince == -1L) pendingSince = now;

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) return;

        Vector3d target = required.getTeleportData().getLocation();
        Location loc = flying.getLocation();
        double dx = loc.getX() - target.getX();
        double dy = loc.getY() - target.getY();
        double dz = loc.getZ() - target.getZ();
        double drift = Math.sqrt(dx * dx + dy * dy + dz * dz);

        if (drift >= minDrift) {
            driftingMoves++;
        }

        long pendingMs = now - pendingSince;
        if (pendingMs >= maxPendingMs && driftingMoves >= minMoves) {
            flag("pending=" + pendingMs + "ms, moves=" + driftingMoves
                    + ", drift=" + String.format("%.2f", drift));
            // SetbackBlocker already holds the player in place; re-arm the window so a
            // persistent abuser produces one alert per window rather than a flood.
            pendingSince = now;
            driftingMoves = 0;
        }
    }

    private void clearPending() {
        if (wasPending) {
            wasPending = false;
            reward();
        }
        pendingSince = -1L;
        driftingMoves = 0;
    }

    @Override
    public void onReload(ConfigManager config) {
        maxPendingMs = config.getIntElse(getConfigName() + ".max-pending-ms", 2000);
        minMoves = config.getIntElse(getConfigName() + ".min-moves", 20);
        minDrift = config.getDoubleElse(getConfigName() + ".min-drift", 0.5);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 8000);
    }
}

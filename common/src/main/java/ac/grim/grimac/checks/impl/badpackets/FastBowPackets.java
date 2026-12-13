package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;

/**
 * Detects 1.8 FastBow / SuperbounceCRK's FastBow: while drawing a bow the client
 * floods the server with C05 look packets (default 20) to fake the time needed to
 * reach full charge, then sends a single RELEASE_USE_ITEM. The bow packet itself
 * stays vanilla, so use-item based checks never see anything.
 *
 * A legitimate client emits at most one rotation packet per tick while aiming;
 * a burst of many rotations immediately followed by RELEASE_USE_ITEM is the
 * deterministic server-side signature.
 */
@CheckData(name = "FastBowPackets", stableKey = "grim.hardened.fast_bow_packets", description = "Flooded look packets to fake bow charge time", setback = 6, decay = 0.15)
public class FastBowPackets extends Check implements PacketReceiveListener {

    private int maxRotations;
    private long windowMs;

    private long windowStart;
    private int rotations;

    public FastBowPackets(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.PLAYER_ROTATION
                || event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            long now = System.currentTimeMillis();
            if (windowStart == 0L || now - windowStart >= windowMs) {
                windowStart = now;
                rotations = 0;
            }
            rotations++;
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_DIGGING) {
            WrapperPlayClientPlayerDigging digging = new WrapperPlayClientPlayerDigging(event);
            if (digging.getAction() == DiggingAction.RELEASE_USE_ITEM) {
                long now = System.currentTimeMillis();
                boolean inWindow = windowStart != 0L && now - windowStart < windowMs;
                int seen = inWindow ? rotations : 0;
                if (seen >= maxRotations) {
                    if (flagWithSetback("rotations=" + seen + "/" + windowMs + "ms")) {
                        if (shouldModifyPackets()) {
                            event.setCancelled(true);
                            player.onPacketCancel();
                        }
                    }
                } else {
                    reward();
                }
                windowStart = 0L;
                rotations = 0;
            }
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxRotations = config.getIntElse(getConfigName() + ".max-rotations", 10);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 100);
    }
}

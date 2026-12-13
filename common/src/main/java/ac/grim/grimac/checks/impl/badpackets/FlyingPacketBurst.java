package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects an abnormal burst of flying packets inside a single tick / short window.
 *
 * MoonLight's Grim2Speed emits a deliberate duplicate pair every other tick
 * (C03(true) followed by C03(false)) with identical coordinates, and GrimLongJump
 * blasts twenty C03(false) packets in one tick to trip the server's motion ticks.
 * A genuine client sends exactly one movement packet per tick (plus an occasional
 * look-only packet), so a tight cluster of position-bearing flying packets is a
 * deterministic, low-false-positive signal.
 */
@CheckData(name = "FlyingPacketBurst", stableKey = "grim.hardened.flying_packet_burst", description = "Too many movement packets in one tick", setback = 6, decay = 0.15)
public class FlyingPacketBurst extends Check implements PacketReceiveListener {

    private int maxPerTick;
    private long windowMs;
    private int maxPerWindow;

    private int perTick;
    private long windowStart;
    private int perWindow;

    public FlyingPacketBurst(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;
        // Only count packets that actually carry a position - look-only packets are legitimate.
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION
                && event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) return;

        // Teleports / setback responses legitimately produce extra packets.
        if (player.packetStateData.lastPacketWasTeleport) return;

        long now = System.currentTimeMillis();
        if (windowStart == 0L || now - windowStart >= windowMs) {
            windowStart = now;
            perWindow = 0;
            perTick = 0;
        }
        perTick++;
        perWindow++;

        if (perTick > maxPerTick || perWindow > maxPerWindow) {
            if (flagWithSetback("tick=" + perTick + " window=" + perWindow + "/" + windowMs + "ms")) {
                if (shouldModifyPackets()) {
                    event.setCancelled(true);
                    player.onPacketCancel();
                }
                perTick = 0;
                perWindow = 0;
                windowStart = now;
            }
        } else {
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxPerTick = config.getIntElse(getConfigName() + ".max-per-tick", 3);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 100);
        maxPerWindow = config.getIntElse(getConfigName() + ".max-per-window", 8);
    }
}

package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;

/**
 * Detects flooding the server with use-item / bow-draw packets to collapse
 * Grim's prediction window.
 *
 * Since 1.19 the client attaches an incrementing sequence id to every
 * ServerboundUseItemPacket (bow draw, eating, blocking) and to block-placement
 * "use item" packets (face OTHER). Grim keeps one prediction entry per
 * sequence and drives item-usage compensation (slowdown, release timing) off
 * these packets. Blasting hundreds of thousands of bow-draw packets in a
 * single tick overflows that queue: prediction results get mismatched, the
 * compensation state desynchronises, and checks that rely on it silently stop
 * firing. The "send 100 million bow packets to bypass" trick is exactly this.
 *
 * A real client can emit at most one use-item action per tick (~20/s), and
 * even an aggressive eater/blocker stays far below the configured ceiling.
 * The deterministic server-side signal is therefore a raw per-window count of
 * use-item packets with no matching gameplay progress.
 */
@CheckData(name = "UseItemFlood", stableKey = "grim.hardened.use_item_flood", description = "Flooded use-item / bow packets to desync prediction", setback = 6, decay = 0.1)
public class UseItemFlood extends Check implements PacketReceiveListener {

    private int maxPerWindow;
    private long windowMs;

    private long windowStart;
    private int count;

    public UseItemFlood(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        boolean useItem = event.getPacketType() == PacketType.Play.Client.USE_ITEM
                || (event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT
                && new WrapperPlayClientPlayerBlockPlacement(event).getFace() == BlockFace.OTHER);
        if (!useItem) return;

        long now = System.currentTimeMillis();
        if (windowStart == 0L || now - windowStart >= windowMs) {
            windowStart = now;
            count = 0;
        }
        count++;

        if (count > maxPerWindow) {
            if (flagWithSetback("use-items=" + count + "/" + windowMs + "ms")) {
                if (shouldModifyPackets()) {
                    event.setCancelled(true);
                    player.onPacketCancel();
                }
                count = 0;
                windowStart = now;
            }
        } else {
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxPerWindow = config.getIntElse(getConfigName() + ".max-per-window", 60);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 1000);
    }
}

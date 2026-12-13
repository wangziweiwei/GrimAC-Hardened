package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUseItem;

import java.util.HashMap;
import java.util.Map;

/**
 * Detects off-hand swap NoSlow abuse (OpenZen "NoSlow / Grim V3", and similar
 * 1.19+ clients). The client cancels its own UseItem packet, swaps the held
 * item to the off-hand, then re-emits the SAME use-item sequence with the other
 * hand so the server believes a new item use started while slowdown never
 * applies. Because the sequence id is reused, Grim's per-sequence prediction
 * entry gets overwritten and the slowdown compensation is skipped.
 *
 * A vanilla client never sends two use-item actions with the same sequence id
 * from different hands. Tracking (sequence -> hand) in a short window and
 * flagging a hand change for the same sequence is deterministic and low-risk.
 * Sequence 0 (1.8 and older) is ignored entirely.
 */
@CheckData(name = "UseItemHandSwap", stableKey = "grim.hardened.use_item_hand_swap", description = "Same use-item sequence re-sent from a different hand", setback = 6, decay = 0.15)
public class UseItemHandSwap extends Check implements PacketReceiveListener {

    private long windowMs;
    private int minSwaps;

    private final Map<Integer, HandStamp> seen = new HashMap<>();
    private int buffer;

    private static final class HandStamp {
        final InteractionHand hand;
        final long time;

        HandStamp(InteractionHand hand, long time) {
            this.hand = hand;
            this.time = time;
        }
    }

    public UseItemHandSwap(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        int sequence = -1;
        InteractionHand hand = null;

        if (event.getPacketType() == PacketType.Play.Client.USE_ITEM) {
            WrapperPlayClientUseItem use = new WrapperPlayClientUseItem(event);
            sequence = use.getSequence();
            hand = use.getHand();
        } else if (event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            WrapperPlayClientPlayerBlockPlacement place = new WrapperPlayClientPlayerBlockPlacement(event);
            // Only the "use item" face (OTHER) carries a meaningful sequence.
            if (place.getFace() != com.github.retrooper.packetevents.protocol.world.BlockFace.OTHER) return;
            sequence = place.getSequence();
            hand = place.getHand();
        }

        // Sequences are per-use actions; 0/-1 means "no sequence" (older clients).
        if (sequence <= 0 || hand == null) return;

        long now = System.currentTimeMillis();
        HandStamp prev = seen.get(sequence);
        if (prev != null && now - prev.time <= windowMs && prev.hand != hand) {
            if (++buffer >= minSwaps) {
                flagWithSetback("seq=" + sequence + " hand=" + prev.hand + "->" + hand);
                buffer = 0;
            }
        } else {
            reward();
            buffer = Math.max(0, buffer - 1);
        }

        seen.put(sequence, new HandStamp(hand, now));

        // Cheap bounded cleanup: drop entries older than the window.
        if ((sequence & 63) == 0) {
            seen.entrySet().removeIf(e -> now - e.getValue().time > windowMs * 4L);
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 400);
        minSwaps = config.getIntElse(getConfigName() + ".min-swaps", 2);
    }
}

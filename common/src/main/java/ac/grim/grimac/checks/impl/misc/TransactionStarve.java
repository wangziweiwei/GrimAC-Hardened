package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.utils.data.ShortToLongPair;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.data.Pair;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;

/**
 * Detects a client that keeps playing while silently ignoring Grim's transactions.
 *
 * <p>Skyrim's {@code Disabler} drops incoming {@code S32PacketConfirmTransaction} in its netty
 * handler and {@code Stuck} cancels every outgoing {@code C0F}. The server therefore sees a
 * connection that happily sends movement packets every tick but never acknowledges a transaction.
 *
 * <p>That is impossible over a single TCP stream: the vanilla client answers each S32 in the same
 * tick it processes it, and a stalled client cannot send movement either - the movement packets and
 * the transaction acknowledgment are produced by the same main-thread tick loop, in order. So if a
 * transaction stays unanswered while a dozen movement packets arrive *after* it was sent, the
 * acknowledgment was suppressed on purpose.
 *
 * <p>Only transactions Grim itself issued are considered ({@code transactionsSent}), and positive
 * action ids (plugins) are ignored entirely by that queue. High-latency players are safe: the
 * check needs {@code min-age-ms} of silence plus {@code min-moves} subsequent ticks, while a reply
 * only has to travel one RTT to reset the counters.
 */
@CheckData(name = "TransactionStarve", stableKey = "grim.hardened.transaction_starve", description = "Movement keeps flowing while Grim transactions are never answered", setback = 10, decay = 0.15)
public class TransactionStarve extends Check implements PacketReceiveListener {

    private long minAgeMs = 800;
    private int minMoves = 12;
    private long joinGraceMs = 5000;

    private short trackedId;
    private int moves;
    private boolean tracking;

    public TransactionStarve(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (isTransaction(event.getPacketType())) {
            // Any answer, valid or not, means the client is still processing inbound packets.
            tracking = false;
            moves = 0;
            return;
        }

        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;

        if (System.currentTimeMillis() - player.joinTime < joinGraceMs) {
            tracking = false;
            moves = 0;
            return;
        }

        ShortToLongPair oldest = player.transactionsSent.peek();
        if (oldest == null) {
            tracking = false;
            moves = 0;
            return;
        }

        if (!tracking || oldest.first() != trackedId) {
            trackedId = oldest.first();
            moves = 0;
            tracking = true;
        }

        long ageMs = (System.nanoTime() - oldest.second()) / 1_000_000L;
        if (ageMs < minAgeMs) {
            moves = 0;
            return;
        }

        if (++moves >= minMoves) {
            moves = 0;
            tracking = false;
            flag("age=" + ageMs + "ms, moves=" + minMoves + ", outstanding=" + player.transactionsSent.size());
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        minAgeMs = config.getIntElse(getConfigName() + ".min-age-ms", 800);
        minMoves = config.getIntElse(getConfigName() + ".min-moves", 12);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.utils.data.ShortToLongPair;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.data.Pair;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPong;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientWindowConfirmation;

/**
 * Detects transaction backlog flushing, the core of the "lag disabler" family
 * (Nattalie's {@code Disabler / GrimPost} + {@code fixC0F}, OpenAstolfo's
 * {@code Disabler (Packet/Ping)}, and the AlienV4 derivatives such as Frog
 * Client V1).
 *
 * Those clients never answer a transaction when it arrives. They park the
 * server's window confirmations in a queue and, once the local queue is deep
 * enough, release the whole backlog in order. Grim sees perfectly valid ids in
 * the perfectly valid order, so neither {@link TransactionBypass} (fabricated
 * ids) nor {@link TransactionOrder} (skipped ids) fires - yet every answer is
 * hundreds of milliseconds old. The point of the trick is the inflated
 * {@code transactionPing}: a client that looks permanently laggy gets every
 * tolerance widened, and post/prediction checks stop flagging.
 *
 * The discriminator against a genuinely laggy player is the second clock the
 * client cannot fake without also freezing itself: its own movement packets.
 * A real lag spike delays positions and transactions together, so an old
 * transaction answer is always accompanied by a silence in movement packets.
 * A disabler answers old transactions while the player is still sending a
 * position packet every tick - the socket is demonstrably healthy, only the
 * confirmation was withheld.
 *
 * The check therefore counts old confirmations that arrive while movement is
 * fresh, inside a short window. A single GC pause or scheduler hiccup cannot
 * reach the threshold because it also stops movement for the same interval.
 */
@CheckData(name = "TransactionBacklogBurst", stableKey = "grim.hardened.transaction_backlog_burst", description = "Answers long-expired transactions while movement packets stay fresh (lag disabler flush)", setback = 15, decay = 0.2)
public class TransactionBacklogBurst extends Check implements PacketReceiveListener {

    private long minAgeMs = 400;
    private long windowMs = 2000;
    private int minBacklog = 6;
    private long maxMoveGapMs = 150;

    private long lastMove;
    private final long[] backlog = new long[32];
    private int backlogCount;

    public TransactionBacklogBurst(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();

        if (isMovement(event)) {
            lastMove = now;
            return;
        }

        short id;

        if (event.getPacketType() == PacketType.Play.Client.PONG) {
            int raw = new WrapperPlayClientPong(event).getId();
            if (raw != (short) raw) return;
            id = (short) raw;
        } else if (event.getPacketType() == PacketType.Play.Client.WINDOW_CONFIRMATION) {
            id = new WrapperPlayClientWindowConfirmation(event).getActionId();
        } else {
            return;
        }

        // Grim-issued transactions are zero or negative; positive ids belong to plugins.
        if (id > 0) return;

        long sentAt = Long.MIN_VALUE;
        for (ShortToLongPair sent : player.transactionsSent) {
            if (sent.first() == id) {
                sentAt = sent.second();
                break;
            }
        }

        // Not in the queue: a fabricated id, which TransactionBypass already owns.
        if (sentAt == Long.MIN_VALUE) return;

        long ageMs = (System.nanoTime() - sentAt) / 1_000_000L;
        if (ageMs < minAgeMs) return;

        // No recent movement: the whole connection is stalled, so this is real lag
        // and Grim's own lag handling applies. Do not attribute it to a disabler.
        if (lastMove == 0L || now - lastMove > maxMoveGapMs) return;

        if (backlogCount == backlog.length) {
            System.arraycopy(backlog, 1, backlog, 0, backlog.length - 1);
            backlogCount--;
        }
        backlog[backlogCount++] = now;

        // Drop entries that fell out of the window.
        int kept = 0;
        for (int i = 0; i < backlogCount; i++) {
            if (now - backlog[i] <= windowMs) backlog[kept++] = backlog[i];
        }
        backlogCount = kept;

        if (backlogCount >= minBacklog) {
            backlogCount = 0;
            flagWithSetback("backlog=" + minBacklog + "/" + windowMs + "ms, age=" + ageMs + "ms");
        }
    }

    private boolean isMovement(PacketReceiveEvent event) {
        return event.getPacketType() == PacketType.Play.Client.PLAYER_FLYING
                || event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION
                || event.getPacketType() == PacketType.Play.Client.PLAYER_ROTATION
                || event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION;
    }

    @Override
    public void onReload(ConfigManager config) {
        minAgeMs = config.getIntElse(getConfigName() + ".min-age-ms", 400);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 2000);
        minBacklog = config.getIntElse(getConfigName() + ".min-backlog", 6);
        maxMoveGapMs = config.getIntElse(getConfigName() + ".max-move-gap-ms", 150);
    }
}

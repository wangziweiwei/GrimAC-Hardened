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
 * Detects transaction (ping/window-confirmation -> pong) manipulation used by disablers.
 *
 * LiquidBounce's "Spectate" disabler delays incoming transactions while replying with
 * fabricated pongs so the server believes the client never lost its flying/abilities
 * state; Leader Lite's "Velocity" delay path buffers and bursts transactions the same way.
 *
 * Server-side signature: a client answers a short transaction id that Grim never issued.
 * Vanilla only ever answers ids the server sent. This check runs at LOW priority, before
 * PacketPingListener (LOWEST) consumes valid ids from {@code transactionsSent}; therefore
 * a legitimate answer is still present in the queue here, while a fabricated answer is not.
 */
@CheckData(name = "TransactionBypass", stableKey = "grim.hardened.transaction_bypass", description = "Answered a transaction that was never sent", setback = 10, decay = 0.2)
public class TransactionBypass extends Check implements PacketReceiveListener {

    private int minBuffer;
    private int buffer;
    private boolean joinedLongAgo;

    public TransactionBypass(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        // Ignore the initial login handshake transactions.
        joinedLongAgo = System.currentTimeMillis() - player.joinTime > 5000;
        if (!joinedLongAgo) return;

        short id = -1;

        if (event.getPacketType() == PacketType.Play.Client.PONG) {
            int raw = new WrapperPlayClientPong(event).getId();
            if (raw == (short) raw) id = (short) raw;
        } else if (event.getPacketType() == PacketType.Play.Client.WINDOW_CONFIRMATION) {
            id = new WrapperPlayClientWindowConfirmation(event).getActionId();
        }

        // Grim issues transactions as -(counter & 0x7FFF), i.e. zero or negative.
        // Positive ids belong to plugins, so skip them to avoid false positives.
        if (id > 0) return;

        boolean outstanding = false;
        for (ShortToLongPair sent : player.transactionsSent) {
            if (sent.first() == id) {
                outstanding = true;
                break;
            }
        }

        if (!outstanding) {
            if (++buffer >= minBuffer) {
                flag("id=" + id + ", outstanding=" + player.transactionsSent.size());
                buffer = 0;
            }
        } else {
            reward();
            buffer = Math.max(0, buffer - 1);
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        minBuffer = config.getIntElse(getConfigName() + ".min-buffer", 5);
    }
}

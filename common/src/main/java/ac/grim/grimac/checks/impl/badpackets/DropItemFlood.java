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
 * Detects the {@code oldGrimConsume} NoSlow of TenSine / B5.7: while the use key
 * is held the client fires {@code DROP_ITEM} on every single tick.
 *
 * The intent is the same as the RELEASE_USE_ITEM family - end the server-side use
 * state so the movement slowdown never applies - but it uses a different action.
 * A genuine drop is an edge: the player presses Q, one packet leaves, and the key
 * has to be released and pressed again before the next one. Human tapping tops
 * out around nine drops per second, so consecutive drops are never closer than
 * about 100 ms.
 *
 * A client that drops from inside the tick loop produces one packet per tick,
 * about 50 ms apart, indefinitely. Requiring eight consecutive drops each within
 * 60 ms of the previous one (400 ms of solid dropping) puts the check an order of
 * magnitude away from the fastest human input and two orders away from tapping,
 * while every per-tick module reaches it in under half a second. A plain rate
 * window backs this up for clients that jitter their send times.
 *
 * {@code DROP_ITEM_STACK} is ignored: on 1.13+ that is a single shift-click and
 * carries no timing information.
 */
@CheckData(name = "DropItemFlood", stableKey = "grim.hardened.drop_item_flood", description = "DROP_ITEM fired once per tick while using an item", setback = 6, decay = 0.15)
public class DropItemFlood extends Check implements PacketReceiveListener {

    private long maxGapMs = 60;
    private int minStreak = 8;
    private long windowMs = 1000;
    private int minDrops = 16;

    private long lastDrop;
    private int streak;

    private long windowStart;
    private int drops;

    public DropItemFlood(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_DIGGING) return;
        if (new WrapperPlayClientPlayerDigging(event).getAction() != DiggingAction.DROP_ITEM) return;

        long now = System.currentTimeMillis();

        if (lastDrop != 0L && now - lastDrop <= maxGapMs) {
            streak++;
        } else {
            streak = 1;
        }
        lastDrop = now;

        if (windowStart == 0L || now - windowStart >= windowMs) {
            windowStart = now;
            drops = 0;
        }
        drops++;

        if (streak >= minStreak) {
            if (flagWithSetback("streak=" + streak + " gap<=" + maxGapMs + "ms")) {
                streak = 0;
                drops = 0;
                windowStart = now;
            }
            return;
        }

        if (drops >= minDrops) {
            if (flagWithSetback("drops=" + drops + "/" + windowMs + "ms")) {
                streak = 0;
                drops = 0;
                windowStart = now;
            }
            return;
        }

        reward();
    }

    @Override
    public void onReload(ConfigManager config) {
        maxGapMs = config.getIntElse(getConfigName() + ".max-gap-ms", 60);
        minStreak = config.getIntElse(getConfigName() + ".min-streak", 8);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 1000);
        minDrops = config.getIntElse(getConfigName() + ".min-drops", 16);
    }
}

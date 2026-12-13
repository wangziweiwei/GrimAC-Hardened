package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;

/**
 * Detects "ping spoof" disablers that delay one of the two independent RTT
 * clocks instead of the whole connection (OpenAstolfo {@code Disabler
 * (Ping)}, AlienV4 and Frog Client derivatives, and the {@code PingSpoofer}
 * module shipped by several Astolfo forks).
 *
 * Grim keeps two latency estimates that are measured over different packets:
 * {@code transactionPing} from the per-tick window confirmations it issues
 * itself, and {@code keepAlivePing} from the vanilla keep-alive exchange. On a
 * real connection both travel the same socket and end up within a few dozen
 * milliseconds of each other, even while the player is lagging or the server
 * is ticking slowly - both degrade together.
 *
 * A ping spoofer breaks that coupling on purpose: only keep-alive (or only
 * transactions) is held back, so one clock reports a healthy connection while
 * the other reports hundreds of milliseconds of lag. The server-side signature
 * is therefore a persistent disagreement between the two clocks, sampled over
 * several seconds so that a single keep-alive interval, a proxy hiccup, or a
 * scheduler spike cannot produce it. The check never sets back, it only raises
 * violations and alerts.
 */
@CheckData(name = "PingClockMismatch", stableKey = "grim.hardened.ping_clock_mismatch", description = "Keep-alive RTT and transaction RTT persistently disagree (ping spoof)", setback = 0, decay = 0.1)
public class PingClockMismatch extends Check implements PacketReceiveListener {

    private long sampleIntervalMs = 2000;
    private int minDisagreementMs = 500;
    private int minSamples = 4;
    private int maxPlausiblePingMs = 3000;

    private long lastSample;
    private int streak;

    public PingClockMismatch(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();
        if (lastSample != 0L && now - lastSample < sampleIntervalMs) return;
        lastSample = now;

        int transactionPing = player.getTransactionPing();
        int keepAlivePing = player.getKeepAlivePing();

        // Not enough data yet, or the platform cannot report a keep-alive ping.
        if (transactionPing <= 0 || keepAlivePing <= 0) return;

        // Above this the connection is simply broken; real timeouts are handled elsewhere.
        if (transactionPing > maxPlausiblePingMs || keepAlivePing > maxPlausiblePingMs) return;

        if (Math.abs(keepAlivePing - transactionPing) >= minDisagreementMs) {
            if (++streak >= minSamples) {
                streak = 0;
                flag("keepalive=" + keepAlivePing + "ms, transaction=" + transactionPing + "ms");
            }
        } else {
            streak = 0;
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        sampleIntervalMs = config.getIntElse(getConfigName() + ".sample-interval-ms", 2000);
        minDisagreementMs = config.getIntElse(getConfigName() + ".min-disagreement-ms", 500);
        minSamples = config.getIntElse(getConfigName() + ".min-samples", 4);
        maxPlausiblePingMs = config.getIntElse(getConfigName() + ".max-plausible-ping-ms", 3000);
    }
}

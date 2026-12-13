package ac.grim.grimac.checks.impl.scaffolding;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.BlockPlaceCheck;
import ac.grim.grimac.checks.type.BlockPlaceListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockPlace;
import com.github.retrooper.packetevents.protocol.player.GameMode;

/**
 * Detects block placement faster than the 1.8 client can physically repeat it.
 *
 * <p>Ported from NoCheatPlus' {@code blockplace.fastPlace}, which counts placements inside a
 * short tick window and normalises by server lag. Grim's {@code MultiPlace} only fires when two
 * placements land in the <i>same</i> tick with a different face, cursor or position; a Scaffold
 * or FastPlace cheat that places exactly one block per tick (50 ms apart) slides between
 * {@code MultiPlace} and the rotation/scaffold checks, because every individual placement is
 * well-formed.
 *
 * <p>The vanilla 1.8 client gates placements behind {@code rightClickDelayTimer}, which is set
 * to 4 ticks after every click that reaches {@code clickMouse}. At 20 TPS that is a hard floor
 * of roughly 200 ms between two placements, no matter how fast the player clicks. A run of
 * consecutive placements below 120 ms therefore cannot come from an unmodified 1.8 client. The
 * threshold sits well under 200 ms so that jitter, client tick drift and a packet arriving late
 * cannot produce a false positive, and four consecutive fast placements are required.
 *
 * <p>Placements in the same millisecond are skipped: those are the same-tick bursts that
 * {@code MultiPlace} already owns. Spectators and the first seconds after join are ignored, and
 * any gap longer than {@code max-interval-ms} breaks the run, so ordinary building, tower
 * resets and combat interruptions can never accumulate.
 */
@CheckData(name = "FastPlace", stableKey = "grim.hardened.fast_place", description = "Consecutive block placements faster than the 1.8 client click delay", setback = 6, decay = 0.15)
public class FastPlace extends BlockPlaceCheck implements BlockPlaceListener {

    private long minIntervalMs;
    private long maxIntervalMs;
    private int requiredFast;
    private long flagCooldownMs;
    private long joinGraceMs;

    private long lastPlaceMs;
    private int streak;
    private long lastFlagMs;
    private String lastVerbose = "";

    public FastPlace(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onBlockPlace(final BlockPlace place) {
        if (player.gamemode == GameMode.SPECTATOR) return;

        long now = System.currentTimeMillis();
        if (now - player.joinTime < joinGraceMs) {
            lastPlaceMs = now;
            return;
        }

        long delta = now - lastPlaceMs;
        lastPlaceMs = now;

        // Same-tick burst: MultiPlace's territory, not a repeat interval.
        if (delta < 10) return;

        if (delta > maxIntervalMs) {
            streak = 0;
            return;
        }

        if (delta > minIntervalMs) {
            streak = 0;
            return;
        }

        streak++;
        lastVerbose = "interval=" + delta + "ms, streak=" + streak;

        if (streak < requiredFast || now - lastFlagMs < flagCooldownMs) return;

        if (flag(lastVerbose)) {
            lastFlagMs = now;
            streak = 0;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        minIntervalMs = config.getIntElse(getConfigName() + ".min-interval-ms", 120);
        maxIntervalMs = config.getIntElse(getConfigName() + ".max-interval-ms", 1500);
        requiredFast = config.getIntElse(getConfigName() + ".required-fast", 4);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 2000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

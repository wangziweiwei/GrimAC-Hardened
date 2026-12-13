package ac.grim.grimac.manager;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.platform.api.player.PlatformPlayer;
import ac.grim.grimac.platform.api.scheduler.TaskHandle;
import ac.grim.grimac.platform.api.sender.Sender;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.LogUtil;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Tiered suspicion system.
 *
 * <p>Aggregates the VL of every check into a single per-session score. Once the score climbs into
 * a configured tier the tier's countdown starts. When the countdown runs out the tier's punishment
 * command is dispatched (temporary ban for 1h / 1d / 30d). Escalating to a higher tier restarts the
 * countdown at the new tier, so a player that keeps cheating is punished at the higher tier instead
 * of waiting out the lower one.
 *
 * <p>The score is peak based: violations decay out of the punishment window after
 * {@code remove-violations-after} seconds, and using the current value only would let a cheater
 * drop below the threshold by simply pausing. Reaching a tier is permanent for the session.
 *
 * <p>Platform note: the floating name tag that used to be mounted on the player's head required
 * {@code org.bukkit.entity.ArmorStand}, which no longer exists in the shared module after the
 * upstream multi-module restructure. The tier state machine, console logging and command dispatch
 * are kept here and work on every platform through the platform abstraction.
 */
public class SuspicionTierManager {

    private static final long CONFIG_TTL_MS = 2_000L;
    private static final String BYPASS_PERMISSION = "grim.suspicion.bypass";

    private final GrimPlayer player;

    private List<Tier> tiers = new ArrayList<>();
    private long configLoadedAt = 0L;
    private boolean enabled = false;

    private volatile TaskHandle task;
    private volatile int tierIndex = -1;
    private int peakVl = 0;
    /** Extra VL contributed by conclusive evidence (e.g. the client-mod audit). */
    private int bonusVl = 0;
    private int remainingSeconds = 0;
    private volatile boolean punished = false;
    private int lastLoggedSecond = -1;

    public SuspicionTierManager(GrimPlayer player) {
        this.player = player;
    }

    /** Drops cached config; the next flag re-reads it. */
    public void invalidateConfig() {
        configLoadedAt = 0L;
    }

    /**
     * Adds VL from conclusive, non-repeating evidence such as a client-mod audit hit.
     * The extra VL is added once and folded into the session peak; it is not subject to
     * per-millisecond de-duplication in PunishmentManager.
     */
    public void addBonusVl(int amount) {
        if (amount <= 0 || punished || player.disableGrim) return;
        bonusVl += amount;
        onFlag();
    }

    /** Called from PunishmentManager#handleViolation for every single flag. */
    public synchronized void onFlag() {
        if (punished || player.disableGrim) return;

        PlatformPlayer platformPlayer = player.platformPlayer;
        if (platformPlayer == null || !platformPlayer.isOnline()) return;

        refreshConfigIfNeeded();
        if (!enabled || tiers.isEmpty()) return;

        int total = player.punishmentManager.getTotalViolations() + bonusVl;
        if (total > peakVl) peakVl = total;

        final Tier tier = tierFor(peakVl);
        if (tier == null) return;

        handleTier(tier, platformPlayer);
    }

    private void handleTier(Tier tier, PlatformPlayer platformPlayer) {
        if (punished) return;
        if (platformPlayer.hasPermission(BYPASS_PERMISSION)) return;

        if (tier.index < tierIndex) {
            // Score decayed back down; the session keeps its peak tier.
            return;
        }

        if (tier.index == tierIndex) {
            // Same tier: never reset the countdown, otherwise a player flagging continuously
            // would never get punished.
            return;
        }

        // New tier (or first hit) -> restart the countdown.
        tierIndex = tier.index;
        remainingSeconds = Math.max(0, tier.displaySeconds);

        if (remainingSeconds == 0) {
            punish(tier, platformPlayer);
            return;
        }

        startClock();

        LogUtil.console("&e[GrimAC-Hardened] &f" + platformPlayer.getName() + " &7reached &c"
                + tier.id + " &7(VL &f" + peakVl + "&7) - &f" + remainingSeconds
                + "s &7until &c" + tier.duration + " &7ban");
    }

    private synchronized void startClock() {
        if (task != null && !task.isCancelled()) return;
        task = GrimAPI.INSTANCE.getScheduler().getAsyncScheduler()
                .runAtFixedRate(GrimAPI.INSTANCE.getGrimPlugin(), this::tick, 20L, 20L);
    }

    private synchronized void tick() {
        int index = tierIndex;
        if (punished || index < 0) {
            stopClock();
            return;
        }

        PlatformPlayer platformPlayer = player.platformPlayer;
        if (platformPlayer == null || !platformPlayer.isOnline()) {
            cleanup();
            return;
        }
        if (index >= tiers.size()) {
            cleanup();
            return;
        }

        Tier tier = tiers.get(index);
        remainingSeconds--;

        if (remainingSeconds <= 0) {
            punish(tier, platformPlayer);
            return;
        }

        // Log every 5 seconds so a long countdown stays visible without spamming the console.
        if (remainingSeconds % 5 == 0 && remainingSeconds != lastLoggedSecond) {
            lastLoggedSecond = remainingSeconds;
            LogUtil.console("&e[GrimAC-Hardened] &f" + platformPlayer.getName() + " &7still &c"
                    + tier.id + " &7- &f" + remainingSeconds + "s &7remaining (VL &f" + peakVl + "&7)");
        }
    }

    private void punish(Tier tier, PlatformPlayer platformPlayer) {
        if (punished) return;
        punished = true;

        String name = platformPlayer != null ? platformPlayer.getName() : String.valueOf(player.uuid);
        String command = tier.command
                .replace("%player%", name)
                .replace("%vl%", Integer.toString(peakVl))
                .replace("%duration%", tier.duration)
                .replace("%tier%", tier.id);

        tierIndex = -1;
        stopClock();

        LogUtil.console("&4[GrimAC-Hardened] &f" + name + " &7hit &c" + tier.id + " &7tier at VL &f"
                + peakVl + " &7- &cban " + tier.duration + " &8| &7command: &f" + command);

        if (player.punishmentManager.isTestMode()) {
            LogUtil.console("&e[GrimAC-Hardened] test-mode is enabled - punishment was NOT executed.");
            return;
        }

        try {
            Sender console = GrimAPI.INSTANCE.getPlatformServer().getConsoleSender();
            GrimAPI.INSTANCE.getPlatformServer().dispatchCommand(console, command);
        } catch (Throwable throwable) {
            LogUtil.console("&e[GrimAC-Hardened] Punishment command for " + name
                    + " could not be dispatched. Check suspicion-tiers.*.command in config.yml"
                    + " (the default uses /tempban from Essentials/LiteBans/CMI).");
            LogUtil.error("Failed to dispatch tier punishment", throwable);
        }
    }

    /** Stops the countdown without punishing. Used on quit/death/reload. */
    public synchronized void cleanup() {
        tierIndex = -1;
        remainingSeconds = 0;
        lastLoggedSecond = -1;
        stopClock();
    }

    private void stopClock() {
        TaskHandle handle = task;
        task = null;
        if (handle != null && !handle.isCancelled()) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // Task may already be gone together with the scheduler.
            }
        }
    }

    private Tier tierFor(int vl) {
        Tier best = null;
        for (Tier tier : tiers) {
            if (vl >= tier.vl) best = tier;
        }
        return best;
    }

    private void refreshConfigIfNeeded() {
        long now = System.currentTimeMillis();
        if (now - configLoadedAt < CONFIG_TTL_MS && configLoadedAt != 0L) return;
        configLoadedAt = now;

        ConfigManager config = GrimAPI.INSTANCE.getConfigManager().getConfig();
        if (config == null) {
            enabled = false;
            return;
        }

        enabled = config.getBooleanElse("suspicion-tiers.enabled", true);

        List<Tier> loaded = new ArrayList<>();
        addTier(loaded, config, "moderate", 40,
                "tempban %player% %duration% [GrimAC] 疑似外挂 VL=%vl%", "1h", 15);
        addTier(loaded, config, "heavy", 90,
                "tempban %player% %duration% [GrimAC] 外挂 VL=%vl%", "1d", 10);
        addTier(loaded, config, "extreme", 200,
                "tempban %player% %duration% [GrimAC] 暴力作弊 VL=%vl%", "30d", 0);

        loaded.sort(Comparator.comparingInt(tier -> tier.vl));
        for (int i = 0; i < loaded.size(); i++) loaded.get(i).index = i;

        tiers = loaded;
        if (tierIndex >= tiers.size()) tierIndex = -1;
    }

    private void addTier(List<Tier> into, ConfigManager config, String id, int defaultVl,
                         String defaultCommand, String defaultDuration, int defaultSeconds) {
        String path = "suspicion-tiers." + id + ".";
        if (!config.getBooleanElse(path + "enabled", true)) return;

        int vl = config.getIntElse(path + "vl", defaultVl);
        if (vl <= 0) return;

        into.add(new Tier(id,
                vl,
                config.getStringElse(path + "command", defaultCommand),
                config.getStringElse(path + "duration", defaultDuration),
                config.getIntElse(path + "display-seconds", defaultSeconds)));
    }

    private static final class Tier {
        private final String id;
        private final int vl;
        private final String command;
        private final String duration;
        private final int displaySeconds;
        private int index = 0;

        private Tier(String id, int vl, String command, String duration, int displaySeconds) {
            this.id = id.toLowerCase(Locale.ROOT);
            this.vl = vl;
            this.command = command;
            this.duration = duration;
            this.displaySeconds = displaySeconds;
        }
    }
}

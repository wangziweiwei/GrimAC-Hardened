package ac.grim.grimac.manager;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.LogUtil;
import io.github.retrooper.packetevents.util.folia.FoliaScheduler;
import io.github.retrooper.packetevents.util.folia.TaskWrapper;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Tiered suspicion system.
 *
 * <p>Aggregates the VL of every check into a single per-session score. Once the score climbs
 * into a configured tier, a name tag is mounted on the player's head ("疑似外挂" / "外挂" /
 * "超级暴力") together with a countdown. When the countdown runs out the tier's punishment
 * command is dispatched (temporary ban for 1h / 1d / 30d). Escalating to a higher tier
 * interrupts the running countdown and restarts it at the new tier, so a player that keeps
 * cheating while "on display" is punished at the higher tier instead of waiting out the lower one.
 *
 * <p>The score is peak based: violations decay out of the punishment window after
 * {@code remove-violations-after} seconds, and using the current value only would let a cheater
 * drop below the threshold by simply pausing. Reaching a tier is permanent for the session.
 */
public class SuspicionTierManager {

    private static final long CONFIG_TTL_MS = 2_000L;
    private static final String BYPASS_PERMISSION = "grim.suspicion.bypass";

    private final GrimPlayer player;

    private List<Tier> tiers = new ArrayList<>();
    private long configLoadedAt = 0L;
    private boolean enabled = false;

    private ArmorStand hologram;
    private boolean standalone = false;
    private TaskWrapper task;
    private int tierIndex = -1;
    private int peakVl = 0;
    /** Extra VL contributed by conclusive evidence (e.g. the client-mod audit). */
    private int bonusVl = 0;
    private int remainingSeconds = 0;
    private boolean punished = false;
    private String lastRenderedName = "";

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
    public void onFlag() {
        if (punished || player.disableGrim) return;

        Player bukkitPlayer = player.bukkitPlayer;
        if (bukkitPlayer == null || !bukkitPlayer.isOnline()) return;

        refreshConfigIfNeeded();
        if (!enabled || tiers.isEmpty()) return;

        int total = player.punishmentManager.getTotalViolations() + bonusVl;
        if (total > peakVl) peakVl = total;

        final Tier tier = tierFor(peakVl);
        if (tier == null) return;

        // Entity work must happen on the entity's thread (Folia) / main thread (Bukkit).
        FoliaScheduler.getEntityScheduler().run(bukkitPlayer, GrimAPI.INSTANCE.getPlugin(),
                ignored -> handleOnEntityThread(tier), () -> {
                });
    }

    private void handleOnEntityThread(Tier tier) {
        if (punished) return;
        Player bukkitPlayer = player.bukkitPlayer;
        if (bukkitPlayer == null || !bukkitPlayer.isOnline() || bukkitPlayer.isDead()) return;
        if (bukkitPlayer.hasPermission(BYPASS_PERMISSION)) return;

        if (tier.index < tierIndex) {
            // Score decayed back down; the session keeps its peak tier.
            return;
        }

        if (tier.index == tierIndex) {
            // Same tier, only refresh the VL shown on the tag. Never reset the countdown,
            // otherwise a player flagging continuously would never get punished.
            updateName(tier);
            return;
        }

        // New tier (or first hit) -> restart the display window.
        tierIndex = tier.index;
        remainingSeconds = Math.max(0, tier.displaySeconds);

        if (remainingSeconds == 0) {
            punish(tier);
            return;
        }

        ensureHologram(bukkitPlayer, tier);
        updateName(tier);
        startTask(bukkitPlayer);

        LogUtil.console("&e[GrimAC-Hardened] &f" + bukkitPlayer.getName() + " &7reached &c"
                + tier.id + " &7(VL &f" + peakVl + "&7) - &f" + remainingSeconds
                + "s &7until &c" + tier.duration + " &7ban");
    }

    private void startTask(Player bukkitPlayer) {
        if (task != null && !task.isCancelled()) return;
        task = FoliaScheduler.getEntityScheduler().runAtFixedRate(bukkitPlayer,
                GrimAPI.INSTANCE.getPlugin(),
                ignored -> tick(), () -> {
                }, 20L, 20L);
    }

    private void tick() {
        if (punished || tierIndex < 0) {
            cleanup();
            return;
        }

        Player bukkitPlayer = player.bukkitPlayer;
        if (bukkitPlayer == null || !bukkitPlayer.isOnline() || bukkitPlayer.isDead()) {
            cleanup();
            return;
        }

        if (tierIndex < 0 || tierIndex >= tiers.size()) {
            cleanup();
            return;
        }

        Tier tier = tiers.get(tierIndex);
        remainingSeconds--;

        if (remainingSeconds <= 0) {
            punish(tier);
            return;
        }

        if (isHologramAttached(bukkitPlayer)) {
            if (standalone && hologram != null) {
                hologram.teleport(bukkitPlayer.getLocation().add(0, 2.35, 0));
            }
        } else {
            ensureHologram(bukkitPlayer, tier);
        }
        updateName(tier);
    }

    private void punish(Tier tier) {
        if (punished) return;
        punished = true;

        Player bukkitPlayer = player.bukkitPlayer;
        String name = bukkitPlayer != null ? bukkitPlayer.getName() : String.valueOf(player.uuid);
        String command = tier.command
                .replace("%player%", name)
                .replace("%vl%", Integer.toString(peakVl))
                .replace("%duration%", tier.duration)
                .replace("%tier%", tier.id);

        removeHologram();
        cancelTask();
        tierIndex = -1;

        LogUtil.console("&4[GrimAC-Hardened] &f" + name + " &7hit &c" + tier.id + " &7tier at VL &f"
                + peakVl + " &7- &cban " + tier.duration + " &8| &7command: &f" + command);

        if (player.punishmentManager.isTestMode()) {
            LogUtil.console("&e[GrimAC-Hardened] test-mode is enabled - punishment was NOT executed.");
            return;
        }

        FoliaScheduler.getGlobalRegionScheduler().run(GrimAPI.INSTANCE.getPlugin(), ignored -> {
            boolean dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            if (!dispatched) {
                LogUtil.console("&e[GrimAC-Hardened] Punishment command for " + name
                        + " could not be dispatched. Check suspicion-tiers.*.command in config.yml"
                        + " (the default uses /tempban from Essentials/LiteBans/CMI).");
            }
        });
    }

    private void ensureHologram(Player bukkitPlayer, Tier tier) {
        if (isHologramAttached(bukkitPlayer)) return;

        removeHologram();
        standalone = false;

        ArmorStand stand = (ArmorStand) bukkitPlayer.getWorld()
                .spawnEntity(bukkitPlayer.getLocation(), EntityType.ARMOR_STAND);
        stand.setMarker(true);
        stand.setSmall(true);
        stand.setGravity(false);
        stand.setBasePlate(false);
        stand.setArms(false);
        stand.setVisible(false);
        stand.setInvulnerable(true);
        stand.setSilent(true);
        stand.setPersistent(false);
        stand.setCollidable(false);
        stand.setCanPickupItems(false);
        stand.setCustomNameVisible(true);
        stand.setCustomName(ChatColor.translateAlternateColorCodes('&', format(tier, remainingSeconds)));

        hologram = stand;
        lastRenderedName = stand.getCustomName();

        if (!bukkitPlayer.addPassenger(stand)) {
            // Passenger mounting can be refused (e.g. the player is riding something and another
            // plugin blocks it). Fall back to a stand-alone tag that we re-position every tick.
            standalone = true;
            stand.teleport(bukkitPlayer.getLocation().add(0, 2.35, 0));
        }
    }

    private void updateName(Tier tier) {
        ArmorStand stand = hologram;
        if (stand == null || !stand.isValid()) return;

        String name = ChatColor.translateAlternateColorCodes('&', format(tier, remainingSeconds));
        if (name.equals(lastRenderedName)) return;

        lastRenderedName = name;
        stand.setCustomName(name);
    }

    private String format(Tier tier, int seconds) {
        return tier.label
                .replace("%vl%", Integer.toString(peakVl))
                .replace("%seconds%", Integer.toString(Math.max(0, seconds)))
                .replace("%duration%", tier.duration)
                .replace("%tier%", tier.id);
    }

    private boolean isHologramAttached(Player bukkitPlayer) {
        if (hologram == null || !hologram.isValid() || hologram.isDead()) return false;
        // Stand-alone fallback tags are simply re-positioned every tick.
        return standalone || bukkitPlayer.equals(hologram.getVehicle());
    }

    /** Removes the tag (and stops the countdown) without punishing. Used on quit/death/reload. */
    public void cleanup() {
        cancelTask();
        tierIndex = -1;
        remainingSeconds = 0;

        ArmorStand stand = hologram;
        hologram = null;
        lastRenderedName = "";
        standalone = false;
        if (stand == null) return;

        Player bukkitPlayer = player.bukkitPlayer;
        if (bukkitPlayer != null && bukkitPlayer.isOnline()) {
            // Entity removal has to run on the entity's thread on Folia.
            try {
                FoliaScheduler.getEntityScheduler().run(bukkitPlayer, GrimAPI.INSTANCE.getPlugin(),
                        ignored -> removeHologramEntity(stand), () -> removeHologramEntity(stand));
                return;
            } catch (Throwable ignored) {
                // Fall through to the direct removal below.
            }
        }
        removeHologramEntity(stand);
    }

    private void removeHologramEntity(ArmorStand stand) {
        if (stand == null) return;
        try {
            if (stand.getVehicle() instanceof Player) {
                ((Player) stand.getVehicle()).removePassenger(stand);
            }
        } catch (Throwable ignored) {
            // Best effort - the stand is removed right below anyway.
        }
        try {
            if (!stand.isDead()) stand.remove();
        } catch (Throwable ignored) {
            // World/entity already gone (logout, world unload).
        }
    }

    private void removeHologram() {
        ArmorStand stand = hologram;
        hologram = null;
        lastRenderedName = "";
        standalone = false;
        removeHologramEntity(stand);
    }

    private void cancelTask() {
        if (task != null && !task.isCancelled()) {
            try {
                task.cancel();
            } catch (Throwable ignored) {
                // Task may already be gone together with the entity.
            }
        }
        task = null;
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
                "&e&l疑似外挂 &7VL &f%vl% &8| &f%seconds%s",
                "tempban %player% %duration% [GrimAC] 疑似外挂 VL=%vl%", "1h", 15);
        addTier(loaded, config, "heavy", 90,
                "&c&l外挂 &7VL &f%vl% &8| &f%seconds%s",
                "tempban %player% %duration% [GrimAC] 外挂 VL=%vl%", "1d", 10);
        addTier(loaded, config, "extreme", 200,
                "&4&l超级暴力 &7VL &f%vl% &8| &f%seconds%s",
                "tempban %player% %duration% [GrimAC] 暴力作弊 VL=%vl%", "30d", 0);

        loaded.sort(Comparator.comparingInt(tier -> tier.vl));
        for (int i = 0; i < loaded.size(); i++) loaded.get(i).index = i;

        tiers = loaded;
        if (tierIndex >= tiers.size()) tierIndex = -1;
    }

    private void addTier(List<Tier> into, ConfigManager config, String id, int defaultVl,
                         String defaultLabel, String defaultCommand, String defaultDuration,
                         int defaultSeconds) {
        String path = "suspicion-tiers." + id + ".";
        if (!config.getBooleanElse(path + "enabled", true)) return;

        int vl = config.getIntElse(path + "vl", defaultVl);
        if (vl <= 0) return;

        into.add(new Tier(id,
                vl,
                config.getStringElse(path + "label", defaultLabel),
                config.getStringElse(path + "command", defaultCommand),
                config.getStringElse(path + "duration", defaultDuration),
                config.getIntElse(path + "display-seconds", defaultSeconds)));
    }

    private static final class Tier {
        private final String id;
        private final int vl;
        private final String label;
        private final String command;
        private final String duration;
        private final int displaySeconds;
        private int index = 0;

        private Tier(String id, int vl, String label, String command, String duration, int displaySeconds) {
            this.id = id.toLowerCase(Locale.ROOT);
            this.vl = vl;
            this.label = label;
            this.command = command;
            this.duration = duration;
            this.displaySeconds = displaySeconds;
        }
    }
}

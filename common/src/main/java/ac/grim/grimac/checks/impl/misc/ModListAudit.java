package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.configuration.client.WrapperConfigClientPluginMessage;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPluginMessage;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Server-side client audit, the Grim equivalent of KK Craft's "SafeDog".
 *
 * <p>Forge and Fabric clients report their identity during the login/configuration handshake
 * through plugin messages: the client brand ({@code minecraft:brand} / {@code MC|Brand}) and,
 * on Forge, the full mod list ({@code FML|HS} / {@code fml:handshake}, discriminator 2). A
 * hacked client cannot avoid sending its brand, and a Forge-based one cannot avoid enumerating
 * its mods, without breaking the vanilla handshake. Unlike behaviour checks this is a direct
 * fingerprint: no amount of "legit-looking" movement hides a {@code wurst} or {@code meteor}
 * entry in the reported mod list.
 *
 * <p>The payload format varies across Forge generations (UTF-16 short-prefixed strings on
 * 1.7-1.12, varint-prefixed UTF-8 on 1.13+), so rather than hard-code one layout this check
 * extracts every printable ASCII run from the raw payload and matches those runs against a
 * configurable blacklist. That keeps the audit version-agnostic and still catches the mod id
 * and version strings that every handshake carries.
 *
 * <p>Each confirmed hit feeds a number of silent flags into the shared VL pool (so the tiered
 * suspicion manager can escalate to 1h / 1d / 30d bans) while emitting a single alert with the
 * offending brand/mod id for the staff log.
 */
@CheckData(name = "ModListAudit", stableKey = "grim.hardened.mod_list_audit", description = "Audits client brand and Forge mod list for known cheat clients", setback = 10, decay = 0.05)
public class ModListAudit extends Check implements PacketReceiveListener {

    private static final String BRAND_CHANNEL = "minecraft:brand";
    private static final String LEGACY_BRAND_CHANNEL = "MC|Brand";

    private static final List<String> DEFAULT_MODS = Arrays.asList(
            "wurst", "meteor", "liquidbounce", "future", "impact", "rusherhack",
            "huzuni", "aristois", "skyrim", "alien", "astra", "b5client", "telly",
            "kevinclient", "sigma", "novoline", "vape", "tenacity", "exhibition",
            "drip", "entropy", "moonclient", "myau", "yuri", "ordinary", "open-nilore",
            "openzio", "nucleus", "wurstb", "baritone", "freecam", "xray", "worlddownloader",
            "opai", "opalclient", "opal-client", "wtf.opal", "loftily"
    );

    private static final List<String> DEFAULT_BRANDS = Arrays.asList(
            "wurst", "meteor", "liquidbounce", "skyrim", "alien", "astra",
            "vape", "sigma", "novoline", "tenacity", "kevin", "b5", "yuri", "myau",
            "xray", "ghost", "cheat", "hacked", "kkb", "safedog-bypass", "opai", "opal", "loftily"
    );

    // Channels that legitimately appear in a handshake and must never count as a hit.
    private static final Set<String> IGNORED_CHANNELS = new HashSet<>(Arrays.asList(
            "minecraft:brand", "mc|brand", "fml|hs", "fml:handshake", "fml:modlist",
            "minecraft:register", "minecraft:unregister", "mc|channels"
    ));

    private List<String> bannedMods = DEFAULT_MODS;
    private List<String> bannedBrands = DEFAULT_BRANDS;
    private int vlPerHit;
    private int minStringLength;
    private boolean auditChannels;

    /** One report per distinct fingerprint per session, so a retransmit cannot spam alerts. */
    private final Set<String> reported = new HashSet<>();

    public ModListAudit(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.PLUGIN_MESSAGE) {
            WrapperPlayClientPluginMessage packet = new WrapperPlayClientPluginMessage(event);
            handle(packet.getChannelName(), packet.getData());
        } else if (event.getPacketType() == PacketType.Configuration.Client.PLUGIN_MESSAGE) {
            WrapperConfigClientPluginMessage packet = new WrapperConfigClientPluginMessage(event);
            handle(packet.getChannelName(), packet.getData());
        }
    }

    private void handle(String channel, byte[] data) {
        if (channel == null || data == null || data.length == 0) return;

        String lowerChannel = channel.toLowerCase(Locale.ROOT);

        // Brand tells us the client family; the mod list (or a cheat's custom channel) tells us
        // the exact product. Both are checked independently so either one alone is enough.
        if (lowerChannel.equals(BRAND_CHANNEL.toLowerCase(Locale.ROOT))
                || lowerChannel.equals(LEGACY_BRAND_CHANNEL.toLowerCase(Locale.ROOT))) {
            auditPayload("brand", data);
            return;
        }

        boolean forgeHandshake = lowerChannel.startsWith("fml|hs") || lowerChannel.startsWith("fml:")
                || lowerChannel.contains("modlist");
        if (forgeHandshake) {
            auditPayload("modlist", data);
            return;
        }

        // Fabric / modded cheat clients open their own plugin channel. A channel name that
        // contains a blacklisted token is itself a conclusive fingerprint.
        if (auditChannels && !IGNORED_CHANNELS.contains(lowerChannel)) {
            String hit = match(lowerChannel);
            if (hit != null) report("channel " + channel, hit);
        }
    }

    private void auditPayload(String source, byte[] data) {
        for (String run : extractStrings(data, minStringLength)) {
            String lower = run.toLowerCase(Locale.ROOT);
            String hit = match(lower);
            if (hit != null) {
                report(source + " " + truncate(run, 40), hit);
                return; // one alert per payload is enough; the fingerprint is already conclusive
            }
        }
    }

    private String match(String lower) {
        for (String banned : bannedMods) {
            if (lower.contains(banned)) return banned;
        }
        for (String banned : bannedBrands) {
            if (lower.contains(banned)) return banned;
        }
        return null;
    }

    private void report(String detail, String hit) {
        String fingerprint = hit + "@" + detail;
        if (!reported.add(fingerprint)) return; // already reported this session

        // One visible alert carrying the evidence ...
        flag(detail + " matched " + hit);

        // ... plus a one-shot VL contribution that pushes the confirmed cheat into the tiered
        // suspicion manager so it escalates to the configured 1h / 1d / 30d bans. Bonus VL is
        // used instead of repeated flag() calls because PunishmentManager keys violations by
        // the current millisecond, which would collapse a same-tick burst into a single vote.
        player.punishmentManager.getSuspicion().addBonusVl(vlPerHit);
    }

    /** Extracts every printable ASCII run (length >= min) from a raw packet payload. */
    private List<String> extractStrings(byte[] data, int min) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        for (byte value : data) {
            int b = value & 0xFF;
            if (b >= 0x21 && b <= 0x7E) {
                sb.append((char) b);
            } else {
                flush(sb, min, out);
            }
        }
        flush(sb, min, out);
        return out;
    }

    private void flush(StringBuilder sb, int min, List<String> out) {
        if (sb.length() >= min) out.add(new String(sb.toString().getBytes(StandardCharsets.US_ASCII), StandardCharsets.US_ASCII));
        sb.setLength(0);
    }

    private String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "...";
    }

    @Override
    public void onReload(ConfigManager config) {
        super.onReload(config);
        String path = getConfigName() + ".";
        List<String> mods = config.getStringListElse(path + "banned-mods", DEFAULT_MODS);
        List<String> brands = config.getStringListElse(path + "banned-brands", DEFAULT_BRANDS);
        bannedMods = lowercase(mods);
        bannedBrands = lowercase(brands);
        vlPerHit = config.getIntElse(path + "vl-per-hit", 12);
        minStringLength = config.getIntElse(path + "min-string-length", 3);
        auditChannels = config.getBooleanElse(path + "audit-channels", true);
    }

    private List<String> lowercase(List<String> values) {
        List<String> out = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isEmpty()) out.add(value.toLowerCase(Locale.ROOT));
        }
        return out;
    }
}

package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;

/**
 * Detects the {@code GRIM_TICK} sword mode of BetterMyau's NoSlow.
 *
 * While the use key is held that mode fires {@code RELEASE_USE_ITEM} on half of
 * all ticks ({@code ticksExisted % 32 % 4 < 2}), i.e. about sixteen releases per
 * 1.6 seconds, without ever restarting the use afterwards. Each release tears
 * down the server's blocking state so the movement slowdown never applies.
 *
 * Vanilla sends exactly one release per use session: press then let go produces
 * one C08 (use) and one C07 (release), and holding the key down produces none
 * until the key is released. Releases therefore can never outnumber the
 * use-item packets that opened the sessions - a release burst with almost no
 * matching use is a client-side state reset, not player input.
 */
@CheckData(name = "ReleaseUseFlood", stableKey = "grim.hardened.release_use_flood", description = "RELEASE_USE_ITEM burst without matching use-item packets", setback = 6, decay = 0.15)
public class ReleaseUseFlood extends Check implements PacketReceiveListener {

    private long windowMs = 1200;
    private int minReleases = 8;
    private int useRatio = 3;

    private long windowStart;
    private int releases;
    private int uses;

    public ReleaseUseFlood(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        boolean use = event.getPacketType() == PacketType.Play.Client.USE_ITEM
                || (event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT
                && new WrapperPlayClientPlayerBlockPlacement(event).getFace() == BlockFace.OTHER);
        boolean release = event.getPacketType() == PacketType.Play.Client.PLAYER_DIGGING
                && new WrapperPlayClientPlayerDigging(event).getAction() == DiggingAction.RELEASE_USE_ITEM;
        if (!use && !release) return;

        long now = System.currentTimeMillis();
        if (windowStart == 0L || now - windowStart >= windowMs) {
            windowStart = now;
            releases = 0;
            uses = 0;
        }

        if (use) {
            uses++;
            return;
        }

        releases++;
        // Releases far outnumbering the use sessions that could have opened them.
        if (releases >= minReleases && releases > uses * useRatio) {
            if (flagWithSetback("releases=" + releases + " uses=" + uses + "/" + windowMs + "ms")) {
                releases = 0;
                uses = 0;
                windowStart = now;
            }
        } else {
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 1200);
        minReleases = config.getIntElse(getConfigName() + ".min-releases", 8);
        useRatio = config.getIntElse(getConfigName() + ".use-ratio", 3);
    }
}

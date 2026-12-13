package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketCheck;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;

/**
 * Detects the {@code grimPlace} trick used by TenSine / B5.7 (both LiquidBounce
 * 1.8.9 forks) to attack Grim's block-place pipeline.
 *
 * The module cancels every real placement and re-sends it with
 * {@code face = 6 + face * 7}, i.e. 6, 13, 20, 27, 34, 41. Every one of those
 * ids is congruent to the original face modulo 6, so the direction is unchanged,
 * but the raw id is no longer in {@code 0..5} - which is the only range a vanilla
 * client can ever put in the {@code face} field of {@code C08PacketPlayerBlockPlacement}.
 *
 * Vanilla writes the field with a single byte: block faces are 0-5, and the
 * legacy "use held item" form is 255 (read back as -1 by signed parsers). Nothing
 * else exists. A packet whose face id falls outside {@code {0..5, 255, -1}}
 * therefore cannot come from an unmodified client - it is either a hand-written
 * packet or a rewritten one, and both mean the player is trying to desync the
 * placement checks. We flag on the second occurrence of the same impossible id
 * inside a second so a single odd packet from a mod cannot trip the check, and
 * cancel the placement so it never reaches the block-place pipeline.
 */
@CheckData(name = "InvalidPlaceFace", description = "Block placement with a face id no vanilla client can send", setback = 6, decay = 0.15)
public class InvalidPlaceFace extends Check implements PacketCheck {

    private long windowMs = 1000;
    private int minHits = 2;

    private int lastFace = Integer.MIN_VALUE;
    private int hits;
    private long lastHit;

    public InvalidPlaceFace(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) return;

        int faceId = new WrapperPlayClientPlayerBlockPlacement(event).getFaceId();

        // 0..5 = block faces on every version; 255 (and -1 once parsed as a signed
        // byte) = the pre-1.9 "use held item" form that vanilla still sends.
        if ((faceId >= 0 && faceId <= 5) || faceId == 255 || faceId == -1) {
            hits = 0;
            lastFace = Integer.MIN_VALUE;
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastHit > windowMs) {
            hits = 0;
            lastFace = Integer.MIN_VALUE;
        }
        lastHit = now;

        // Count any impossible id, not only a repeated one: grimPlace rotates
        // through 6 / 13 / 20 / 27 / 34 / 41 as the player turns, so a per-id
        // streak would never see the same value twice.
        lastFace = faceId;
        hits++;

        if (hits < minHits) {
            return;
        }

        if (flagAndAlert("face=" + faceId) && shouldModifyPackets()) {
            event.setCancelled(true);
            player.onPacketCancel();
        }
        hits = 0;
        lastFace = Integer.MIN_VALUE;
    }

    @Override
    public void onReload(ConfigManager config) {
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 1000);
        minHits = config.getIntElse(getConfigName() + ".min-hits", 2);
    }
}

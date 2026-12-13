package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects "VelocityGrim2371": right-clicking the block you are standing on, looking straight
 * down, immediately after taking damage.
 *
 * <p>Truppware's {@code VelocityGrim2371} (ported from LiquidBounce) drops the knockback
 * velocity packet, holds every incoming packet, and then, before it freezes the player, sends
 * {@code useItemOn} against the top face of the block under its own feet followed by a look
 * straight down. The click is only there to produce that rotation and to make the server run a
 * block interaction; the block it places into is the player's own position, so the placement
 * itself always fails server-side. It then stops sending position packets until the server
 * answers with the block update and Grim's next ping, up to twenty ticks.
 *
 * <p>Individually each part is ordinary: players tower while being hit and players look straight
 * down. The combination is not. A vanilla client only sends a placement into its own feet block
 * when it is towering, and towering means jumping / moving, with the look direction drifting and
 * the click happening many times a second whether or not damage arrives. The module instead emits
 * <b>exactly one</b> such click per damage event, stationary, with the pitch pinned at the clamp
 * ({@code ±90}) - a packet sequence no human produces. Three of those inside a minute is
 * machine-generated.
 *
 * <p>Guards: creative/spectator are skipped, the first seconds after join are ignored, the click
 * must be on the block directly below the feet with the UP face, the player must be on ground,
 * and the pitch may arrive either in the preceding flying packet or in the rotation packet that
 * follows within a few hundred milliseconds (the client sends the look <i>after</i> the click).
 * A single hit only counts toward the buffer; it never flags on its own.
 */
@CheckData(name = "DamageFootUse", stableKey = "grim.hardened.damage_foot_use", description = "Clicks the block under own feet at pitch 90 right after damage", setback = 8, decay = 0.2)
public class DamageFootUse extends Check implements PacketReceiveListener {

    private long damageWindowMs;
    private long rotationWindowMs;
    private float minPitch;
    private int minHits;
    private long windowMs;
    private long joinGraceMs;

    private long armedAt;
    private int armedX, armedY, armedZ;

    private int hits;
    private long windowStart;
    private String lastVerbose = "";

    public DamageFootUse(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            onPlace(event, now);
            return;
        }

        if (armedAt != 0L && now - armedAt <= rotationWindowMs && WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
            if (!flying.hasRotationChanged()) return;
            float pitch = flying.getLocation().getPitch();
            if (Math.abs(pitch) < minPitch) return;
            armedAt = 0L;
            countHit("rot-pitch=" + String.format("%.2f", pitch), now);
        }
    }

    private void onPlace(PacketReceiveEvent event, long now) {
        if (now - player.lastDamageTakenMs > damageWindowMs) {
            return;
        }
        if (player.gamemode == GameMode.CREATIVE || player.gamemode == GameMode.SPECTATOR) {
            return;
        }
        if (now - player.joinTime < joinGraceMs) {
            return;
        }
        if (!player.packetStateData.packetPlayerOnGround) {
            return;
        }

        WrapperPlayClientPlayerBlockPlacement place = new WrapperPlayClientPlayerBlockPlacement(event);
        if (place.getFace() != BlockFace.UP) {
            return;
        }

        Vector3i pos = place.getBlockPosition();
        int feetX = (int) Math.floor(player.x);
        int feetY = (int) Math.floor(player.y - 0.1);
        int feetZ = (int) Math.floor(player.z);
        if (pos.getX() != feetX || pos.getY() != feetY || pos.getZ() != feetZ) {
            return;
        }

        armedX = pos.getX();
        armedY = pos.getY();
        armedZ = pos.getZ();

        // The look may already be at the clamp from the preceding flying packet.
        if (Math.abs(player.pitch) >= minPitch) {
            armedAt = 0L;
            countHit("pitch=" + String.format("%.2f", player.pitch), now);
            return;
        }

        // Otherwise the client sends the 90-degree rotation right after the click.
        armedAt = now;
    }

    private void countHit(String verbose, long now) {
        if (windowStart == 0L || now - windowStart > windowMs) {
            windowStart = now;
            hits = 0;
        }
        hits++;
        lastVerbose = verbose + " at=" + armedX + "," + armedY + "," + armedZ;

        if (hits >= minHits && flag(lastVerbose)) {
            hits = 0;
            windowStart = now;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        damageWindowMs = config.getIntElse(getConfigName() + ".damage-window-ms", 1500);
        rotationWindowMs = config.getIntElse(getConfigName() + ".rotation-window-ms", 300);
        minPitch = (float) config.getDoubleElse(getConfigName() + ".min-pitch", 89.0);
        minHits = config.getIntElse(getConfigName() + ".min-hits", 3);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 60000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

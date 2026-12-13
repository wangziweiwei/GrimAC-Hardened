package ac.grim.grimac.checks.impl.groundspoof;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects a single "on ground, standing still, yet rising" packet immediately before an
 * attack - the short form of the packet-critical trick.
 *
 * <p>{@link GroundRiseCriticals} needs a burst of at least three micro-jumps before it
 * flags. Several clients (NightX {@code KillAura Crits}, Vapa PVP {@code Criticals
 * Mode=Packet} with its 2-packet variant, older LiquidBounce builds) only need one
 * {@code y + 0.0625 / onGround = true} packet followed by an attack, because the server
 * consumes {@code fallDistance} on the hit itself. Those two-packet sequences never reach
 * the burst threshold.
 *
 * <p>The physical signature is the same and cannot be produced by a real client: a player
 * who reports {@code onGround = true} is standing on a block, so their Y coordinate does
 * not move at all. Ascending by up to 12 cm while still claiming to be on the ground -
 * and without any horizontal displacement - only happens when the packet is rewritten.
 * The attack must follow within the configured window, which absorbs network jitter
 * between the synthetic jump and the attack packet.
 */
@CheckData(name = "CriticalsAttackSync", stableKey = "grim.hardened.criticals_attack_sync", description = "Attack right after an impossible on-ground rise (packet criticals)", setback = 8, decay = 0.15)
public class CriticalsAttackSync extends Check implements PacketReceiveListener {

    private double minRise;
    private double maxRise;
    private double maxHorizontal;
    private long attackWindowMs;
    private long flagCooldownMs;
    private long joinGraceMs;

    private double prevX, prevY, prevZ;
    private boolean hasPrev;
    private long lastRiseMs;
    private long lastFlagMs;

    public CriticalsAttackSync(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            handleMove(event);
            return;
        }

        if (event.getPacketType() != PacketType.Play.Client.INTERACT_ENTITY) {
            return;
        }

        WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
        if (interact.getAction() != WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastRiseMs > attackWindowMs || now - lastFlagMs <= flagCooldownMs) {
            return;
        }

        if (flag(String.format("rise→attack in %dms", now - lastRiseMs))) {
            lastFlagMs = now;
            lastRiseMs = 0L;
        }
    }

    private void handleMove(PacketReceiveEvent event) {
        if (System.currentTimeMillis() - player.joinTime < joinGraceMs) {
            hasPrev = false;
            return;
        }

        if (player.packetStateData.lastPacketWasTeleport) {
            hasPrev = false;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) {
            return;
        }

        Location pos = flying.getLocation();
        double x = pos.getX();
        double y = pos.getY();
        double z = pos.getZ();

        if (!hasPrev) {
            prevX = x;
            prevY = y;
            prevZ = z;
            hasPrev = true;
            return;
        }

        double dy = y - prevY;
        double horizontal = Math.hypot(x - prevX, z - prevZ);

        // Only a packet that claims "on ground", moves up by less than a real jump and
        // does not move horizontally at all is impossible for a vanilla client.
        if (flying.isOnGround() && dy > minRise && dy <= maxRise && horizontal <= maxHorizontal) {
            lastRiseMs = System.currentTimeMillis();
        }

        prevX = x;
        prevY = y;
        prevZ = z;
    }

    @Override
    public void onReload(ConfigManager config) {
        minRise = config.getDoubleElse(getConfigName() + ".min-rise", 0.003);
        maxRise = config.getDoubleElse(getConfigName() + ".max-rise", 0.12);
        maxHorizontal = config.getDoubleElse(getConfigName() + ".max-horizontal", 0.003);
        attackWindowMs = config.getIntElse(getConfigName() + ".attack-window-ms", 500);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 2000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

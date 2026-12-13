package ac.grim.grimac.checks.impl.combat;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.collisions.datatypes.SimpleCollisionBox;
import ac.grim.grimac.utils.data.packetentity.PacketEntity;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.util.Vector3f;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

import java.util.Optional;

/**
 * Detects attacks whose hit point lies outside every position the target can physically be at.
 *
 * <p>This is the 1.8 answer to the open reports #2451 (eye-height desync lets a client expand its
 * own hitbox vertically) and #2802 / #1212 (attacks landing at interpolated positions the server
 * cannot prove). Grim's {@code Reach} only measures the distance from the eye to the
 * <i>nearest point</i> of the tracked box, so an attack aimed two blocks above a player's head
 * still has a short nearest-point distance and passes. The hit vector is never inspected.
 *
 * <p>On 1.8 the client sends the absolute hit position in {@code CPacketUseEntity} (1.9+ sends a
 * 0..1 offset instead, which is why this check is restricted to 1.8 clients). Vanilla produces
 * that vector by ray-tracing its own copy of the target's bounding box, so a hit point outside
 * the union of all server-side possible boxes cannot come from a client that agreed with the
 * server about the entity's size. {@code getPossibleCollisionBoxes()} is already the widest
 * admissible box (every interpolation step, every pose), so exceeding it is not a latency
 * artefact.
 *
 * <p>Guards: only living, non-ridden, non-dead entities; spectator and vehicles skipped; a
 * {@code (0,0,0)} target means "no hit position" on 1.8 and is ignored; a generous tolerance
 * absorbs the one-tick pose difference (sneak/crawl changes the height by 0.15) and float
 * rounding; several hits are required inside a window so a single teleport cannot flag.
 */
@CheckData(name = "AttackHitVec", stableKey = "grim.hardened.attack_hit_vec", description = "Attack hit point outside the target's tracked hitbox", setback = 8, decay = 0.15)
public class AttackHitVec extends Check implements PacketReceiveListener {

    private double tolerance;
    private int minHits;
    private long windowMs;
    private long joinGraceMs;

    private int hits;
    private long windowStart;
    private long lastFlagMs;

    public AttackHitVec(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.INTERACT_ENTITY) {
            return;
        }

        // 1.9+ sends a relative offset in [0,1], not a world position.
        if (!player.getClientVersion().isOlderThanOrEquals(ClientVersion.V_1_8)) {
            return;
        }

        if (player.gamemode == GameMode.SPECTATOR || player.inVehicle()) {
            return;
        }

        WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
        if (interact.getAction() != WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
            return;
        }

        Optional<Vector3f> optional = interact.getTarget();
        if (optional.isEmpty()) {
            return;
        }
        Vector3f hit = optional.get();

        // 1.8 uses (0,0,0) to mean "the client did not send a hit position".
        if (hit.getX() == 0.0f && hit.getY() == 0.0f && hit.getZ() == 0.0f) {
            return;
        }

        PacketEntity entity = player.compensatedEntities.getEntity(interact.getEntityId());
        if (entity == null || entity.isDead || entity.riding != null || !entity.isLivingEntity) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - player.joinTime < joinGraceMs) {
            hits = 0;
            return;
        }

        SimpleCollisionBox box = entity.getPossibleCollisionBoxes();

        boolean outside = hit.getX() < box.minX - tolerance || hit.getX() > box.maxX + tolerance
                || hit.getY() < box.minY - tolerance || hit.getY() > box.maxY + tolerance
                || hit.getZ() < box.minZ - tolerance || hit.getZ() > box.maxZ + tolerance;

        if (!outside) {
            return;
        }

        if (now - windowStart >= windowMs) {
            windowStart = now;
            hits = 0;
        }
        hits++;

        if (hits >= minHits && now - lastFlagMs >= 1000L) {
            String verbose = String.format("hit=(%.2f,%.2f,%.2f) box=[%.2f..%.2f, %.2f..%.2f, %.2f..%.2f]",
                    hit.getX(), hit.getY(), hit.getZ(),
                    box.minX, box.maxX, box.minY, box.maxY, box.minZ, box.maxZ);
            if (flag(verbose)) {
                hits = 0;
                windowStart = now;
                lastFlagMs = now;
            }
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        tolerance = config.getDoubleElse(prefix + "tolerance", 0.25);
        minHits = config.getIntElse(prefix + "min-hits", 3);
        windowMs = config.getIntElse(prefix + "window-ms", 10000);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
    }
}

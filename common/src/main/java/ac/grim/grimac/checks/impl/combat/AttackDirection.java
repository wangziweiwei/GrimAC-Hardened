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
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

/**
 * Detects attacks whose target is behind the attacker's view cone.
 *
 * <p>Borrowed from two places. NoCheatPlus' {@code fight.direction} check
 * ({@code CollisionUtil.directionCheck}) measures how far the player's eye ray misses the
 * victim's hitbox; Intave's {@code AttackRaytrace} does the same thing but re-runs the
 * <i>client's</i> raytrace using the victim position the attacker would have observed. Both
 * exist because the 1.8/1.9 server never validates look direction: {@code USE_ENTITY} is
 * applied no matter where the attacker is facing, and the raytrace that normally gates an
 * attack lives purely in the client.
 *
 * <p>Grim's {@code Reach} measures the distance from the eye to the closest point of the
 * hitbox, which is direction-agnostic: a target directly behind the player is 1.2 blocks from
 * the eye and passes. {@code Hitboxes} is an empty stub. The result is that "no-rotation aura"
 * (KillAura with silent rotations disabled, or a cheat that only needs the damage packet while
 * the player keeps walking forward) has no check at all.
 *
 * <p>This check compares the unit vector from the eyes to the centre of the victim's hitbox
 * against the player's look vector. Vanilla cannot produce an attack whose target centre lies
 * behind the view plane, because the client's {@code getMouseOver} only returns entities in
 * front. A generous threshold (100 degrees by default) absorbs the position error between the
 * two sides and the hitbox centre offset, and a single hit never flags: two hits inside the
 * window are required so that a one-off desync (victim teleporting, chunk reload) cannot
 * accumulate.
 */
@CheckData(name = "AttackDirection", stableKey = "grim.hardened.attack_direction", description = "Attacked a target that was behind the view cone", setback = 10, decay = 0.1)
public class AttackDirection extends Check implements PacketReceiveListener {

    private double maxAngleDeg;
    private double maxDistance;
    private int minHits;
    private long windowMs;
    private long flagCooldownMs;
    private long joinGraceMs;

    private double cosMaxAngle;
    private long windowStart;
    private int hits;
    private long lastFlagMs;
    private String lastVerbose = "";

    public AttackDirection(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.INTERACT_ENTITY) return;
        if (player.gamemode == GameMode.SPECTATOR) return;

        long now = System.currentTimeMillis();
        if (now - player.joinTime < joinGraceMs) return;

        WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
        if (interact.getAction() != WrapperPlayClientInteractEntity.InteractAction.ATTACK) return;

        PacketEntity entity = player.compensatedEntities.getEntity(interact.getEntityId());
        if (entity == null || entity.isDead || !entity.isLivingEntity) return;
        if (player.inVehicle() || entity.riding != null) return;

        SimpleCollisionBox box = entity.getPossibleCollisionBoxes();
        if (box == null) return;

        double eyeX = player.x;
        double eyeY = player.y + player.getEyeHeight();
        double eyeZ = player.z;

        double cx = (box.minX + box.maxX) * 0.5;
        double cy = (box.minY + box.maxY) * 0.5;
        double cz = (box.minZ + box.maxZ) * 0.5;

        double vx = cx - eyeX;
        double vy = cy - eyeY;
        double vz = cz - eyeZ;
        double dist = Math.sqrt(vx * vx + vy * vy + vz * vz);

        // Too close to reason about (inside the target) or beyond combat range, where the
        // victim position error grows with ping and the angle test becomes meaningless.
        if (dist < 0.35 || dist > maxDistance) return;

        double yaw = Math.toRadians(player.yaw);
        double pitch = Math.toRadians(player.pitch);
        double lookX = -Math.sin(yaw) * Math.cos(pitch);
        double lookY = -Math.sin(pitch);
        double lookZ = Math.cos(yaw) * Math.cos(pitch);

        double dot = (vx * lookX + vy * lookY + vz * lookZ) / dist;
        if (dot >= cosMaxAngle) return;

        double angle = Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, dot))));

        if (now - windowStart > windowMs) {
            windowStart = now;
            hits = 0;
        }
        hits++;
        lastVerbose = "angle=" + String.format("%.1f", angle)
                + ", dist=" + String.format("%.2f", dist)
                + ", hits=" + hits;

        if (hits < minHits || now - lastFlagMs < flagCooldownMs) return;

        if (flag(lastVerbose)) {
            lastFlagMs = now;
            hits = 0;
            windowStart = now;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxAngleDeg = config.getDoubleElse(getConfigName() + ".max-angle", 100);
        maxDistance = config.getDoubleElse(getConfigName() + ".max-distance", 4.5);
        minHits = config.getIntElse(getConfigName() + ".min-hits", 2);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 5000);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 3000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
        cosMaxAngle = Math.cos(Math.toRadians(maxAngleDeg));
    }
}

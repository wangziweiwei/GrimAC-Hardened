package ac.grim.grimac.checks.impl.combat;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.collisions.CollisionData;
import ac.grim.grimac.utils.collisions.datatypes.CollisionBox;
import ac.grim.grimac.utils.collisions.datatypes.SimpleCollisionBox;
import ac.grim.grimac.utils.data.packetentity.PacketEntity;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

import java.util.Set;

/**
 * Detects attacks on a target that is completely hidden behind solid blocks.
 *
 * <p>Adapted from NoCheatPlus' {@code fight.visible} check. Its author made one decision that
 * matters: the check is <b>look-agnostic</b>. It never reads yaw or pitch, it only asks whether
 * a straight line from the attacker's eye to the victim is obstructed by world geometry. That
 * makes it immune to rotation spoofing and to the client/server rotation desync that plagues
 * every angle-based combat check, and it is exactly the primitive Grim is missing: {@code Reach}
 * measures distance, {@code Hitboxes} is a stub, so a KillAura with the {@code ThroughWalls}
 * option enabled can hit a player through a wall as long as the distance is legal.
 *
 * <p>The vanilla client raytraces blocks <i>before</i> entities in {@code getMouseOver}; if a
 * block is closer than the entity, the click becomes a block interaction instead of an attack.
 * Therefore an attack whose every sight line is blocked by a full opaque cube cannot come from
 * an unmodified client.
 *
 * <p>False positives are the entire design problem here, so the check is deliberately narrow:
 * <ul>
 *   <li>only blocks whose collision box is a <b>full cube</b> count as occluders - slabs,
 *       stairs, fences, doors, chests, webs and snow layers are excluded by geometry, not by a
 *       name list;</li>
 *   <li>visually transparent full cubes (glass, leaves, ice, beacon, slime) are excluded by
 *       name;</li>
 *   <li>the first 0.6 blocks from the eye and the last 0.3 blocks before the target are
 *       skipped, so the attacker's own body block and the block the victim stands on never
 *       count;</li>
 *   <li>nine sight lines are tested (hitbox centre plus all eight corners); a single clear line
 *       clears the hit, which handles victims standing in a corner;</li>
 *   <li>three fully blocked hits inside ten seconds are required, which rules out the short
 *       window where a block placed by another player exists server-side but not yet on the
 *       attacker's client.</li>
 * </ul>
 */
@CheckData(name = "AttackThroughWall", stableKey = "grim.hardened.attack_through_wall", description = "Attacked a target with every sight line blocked by solid blocks", setback = 10, decay = 0.1)
public class AttackThroughWall extends Check implements PacketReceiveListener {

    /** Full cubes that do not block the client's raytrace. */
    private static final Set<String> SEE_THROUGH = Set.of(
            "minecraft:glass", "minecraft:stained_glass", "minecraft:glass_pane",
            "minecraft:stained_glass_pane", "minecraft:leaves", "minecraft:leaves2",
            "minecraft:ice", "minecraft:packed_ice", "minecraft:beacon", "minecraft:slime",
            "minecraft:barrier", "minecraft:water", "minecraft:flowing_water",
            "minecraft:lava", "minecraft:flowing_lava");

    private double maxDistance;
    private double step;
    private int minHits;
    private long windowMs;
    private long flagCooldownMs;
    private long joinGraceMs;

    private long windowStart;
    private int hits;
    private long lastFlagMs;
    private String lastVerbose = "";

    public AttackThroughWall(GrimPlayer player) {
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

        double dx = cx - eyeX, dy = cy - eyeY, dz = cz - eyeZ;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1.0 || dist > maxDistance) return;

        // Centre first: the overwhelmingly common case is an unobstructed line, so the eight
        // corner samples are only paid for when the centre is already blocked.
        if (!blocked(eyeX, eyeY, eyeZ, cx, cy, cz)) return;

        final double pad = 0.08;
        for (int i = 0; i < 8; i++) {
            double px = ((i & 1) == 0 ? box.minX + pad : box.maxX - pad);
            double py = ((i & 2) == 0 ? box.minY + pad : box.maxY - pad);
            double pz = ((i & 4) == 0 ? box.minZ + pad : box.maxZ - pad);
            if (!blocked(eyeX, eyeY, eyeZ, px, py, pz)) return;
        }

        if (now - windowStart > windowMs) {
            windowStart = now;
            hits = 0;
        }
        hits++;
        lastVerbose = "dist=" + String.format("%.2f", dist) + ", hits=" + hits;

        if (hits < minHits || now - lastFlagMs < flagCooldownMs) return;

        if (flag(lastVerbose)) {
            lastFlagMs = now;
            hits = 0;
            windowStart = now;
        }
    }

    private boolean blocked(double ex, double ey, double ez, double tx, double ty, double tz) {
        double dx = tx - ex, dy = ty - ey, dz = tz - ez;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 0.5) return false;

        int steps = (int) Math.ceil(len / step);
        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps;
            double travelled = t * len;
            // Own body block / the block the victim stands on.
            if (travelled < 0.6 || travelled > len - 0.3) continue;

            int bx = (int) Math.floor(ex + dx * t);
            int by = (int) Math.floor(ey + dy * t);
            int bz = (int) Math.floor(ez + dz * t);

            WrappedBlockState state = player.compensatedWorld.getBlock(bx, by, bz);
            if (state == null) continue;

            StateType type = state.getType();
            if (type == null || type.isAir()) continue;
            if (SEE_THROUGH.contains(type.getName())) continue;

            try {
                CollisionBox cb = CollisionData.getData(type)
                        .getMovementCollisionBox(player, player.getClientVersion(), state, bx, by, bz);
                if (cb != null && cb.isFullBlock()) return true;
            } catch (Exception ignored) {
                // Unknown block state: never let an exception become a flag.
            }
        }
        return false;
    }

    @Override
    public void onReload(ConfigManager config) {
        maxDistance = config.getDoubleElse(getConfigName() + ".max-distance", 4.5);
        step = config.getDoubleElse(getConfigName() + ".step", 0.2);
        minHits = config.getIntElse(getConfigName() + ".min-hits", 3);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 10000);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 3000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

package ac.grim.grimac.manager.honeypot;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.manager.init.start.StartableInitable;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.LogUtil;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnPlayer;
import net.kyori.adventure.text.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Spawns client-only invisible "honeypot" player entities around each online
 * player and keeps them pinned to a fixed angle relative to the player's look
 * direction. Normal players never see the decoy (invisible flag) and never
 * deliberately attack it. KillAura / AntiBot modules enumerate the client
 * entity list and attack anything that looks like a player, so they hit the
 * decoy and reveal themselves.
 *
 * The relative angle is re-randomised on every recycle (front, side, behind...
 * all occur over time), so a hack that only targets a certain cone still gets
 * caught eventually. The decoy tracks the player's movement and turning so it
 * never drifts into a position that a legit player would swing at.
 *
 * The server never creates a real entity, so this is side-effect free.
 */
public class HoneypotManager implements StartableInitable {

    private static final Random RANDOM = new Random();
    /**
     * Entity ids in a plausible server-assigned range. Many AntiBot modules
     * classify any id >= 1_000_000_000 (or negative) as a fake/bot entity, so
     * the decoy must use an ordinary-looking id. We stay in a high-but-normal
     * band to reduce (not eliminate) collision risk with real entities.
     */
    private static final int ID_BASE = 100_000;
    private static final int ID_SPREAD = 200_000;

    @Override
    public void start() {
        LogUtil.info("Registering honeypot decoy scheduler...");

        Runnable task = HoneypotManager::tick;

        GrimAPI.INSTANCE.getScheduler().getAsyncScheduler()
                .runAtFixedRate(GrimAPI.INSTANCE.getGrimPlugin(), task, 1L, 1L);
    }

    private static void tick() {
        if (GrimAPI.INSTANCE.getConfigManager().getConfig() == null) return;

        boolean enabled = GrimAPI.INSTANCE.getConfigManager().getConfig()
                .getBooleanElse("HoneypotBot.enabled", true);
        if (!enabled) {
            for (GrimPlayer player : GrimAPI.INSTANCE.getPlayerDataManager().getEntries()) {
                if (player.user == null) continue;
                Integer id = HoneypotRegistry.getDecoyOf(player.user.getUUID());
                if (id != null) despawn(player, id);
            }
            return;
        }

        int lifespanMs = GrimAPI.INSTANCE.getConfigManager().getConfig()
                .getIntElse("HoneypotBot.decoy-lifespan-ms", 4000);
        double distance = GrimAPI.INSTANCE.getConfigManager().getConfig()
                .getDoubleElse("HoneypotBot.spawn-distance", 2.5);
        double moveEpsilon = GrimAPI.INSTANCE.getConfigManager().getConfig()
                .getDoubleElse("HoneypotBot.follow-epsilon", 0.15);

        long now = System.currentTimeMillis();

        for (GrimPlayer player : GrimAPI.INSTANCE.getPlayerDataManager().getEntries()) {
            if (player.user == null) continue;

            UUID uuid = player.user.getUUID();
            Integer current = HoneypotRegistry.getDecoyOf(uuid);

            // Recycle expired decoys (new id + new random angle) to defeat id
            // blacklists and to cover every directional targeting cone.
            if (current != null) {
                long spawn = HoneypotRegistry.getSpawnTime(current);
                if (spawn < 0 || now - spawn >= lifespanMs) {
                    despawn(player, current);
                    current = null;
                }
            }

            if (current == null) {
                // random angle offset in degrees, full circle around the player
                float angle = (float) (RANDOM.nextDouble() * 360.0);
                double[] target = around(player, angle, distance, now);
                spawnDecoy(player, now, target, angle);
                continue;
            }

            // Keep the decoy pinned to its relative angle as the player moves/turns.
            Float angle = HoneypotRegistry.getAngleOffset(current);
            double[] target = around(player, angle == null ? 180f : angle, distance, now);
            double[] old = HoneypotRegistry.getPosition(current);
            if (old == null || moved(old, target, moveEpsilon)) {
                player.user.sendPacket(new WrapperPlayServerEntityTeleport(
                        current, new Location(target[0], target[1], target[2], 0f, 0f), false));
                HoneypotRegistry.updatePosition(current, target[0], target[1], target[2]);
            }
        }
    }

    /**
     * Position at a fixed angle offset from the player's look direction.
     * yaw 0 faces +Z; look vector = (-sin(yaw), cos(yaw)). Angle offset is
     * applied on top of the player's yaw so the decoy keeps its relative bearing.
     */
    private static double[] around(GrimPlayer player, float angleOffsetDeg, double distance, long now) {
        double yawRad = Math.toRadians(player.yaw + angleOffsetDeg);
        double dirX = -Math.sin(yawRad);
        double dirZ = Math.cos(yawRad);
        double x = player.lastX + dirX * distance;
        double z = player.lastZ + dirZ * distance;

        // Subtle idle motion so the decoy is never perfectly still. Many AntiBot
        // modules flag completely stationary entities as server-spawned bots.
        // A gentle, deterministic sway keeps it looking alive without drifting
        // far from the intended bearing.
        double t = now / 450.0;
        double phase = (player.user.getUUID().hashCode() % 1000) / 1000.0 * Math.PI * 2.0;
        x += 0.07 * Math.sin(t + phase);
        z += 0.07 * Math.cos(t * 0.8 + phase);

        return new double[]{x, player.lastY, z};
    }

    private static boolean moved(double[] a, double[] b, double epsilon) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz) > epsilon;
    }

    private static void spawnDecoy(GrimPlayer player, long now, double[] pos, float angle) {
        int entityId = ID_BASE + RANDOM.nextInt(ID_SPREAD);

        Location location = new Location(pos[0], pos[1], pos[2], 0f, 0f);

        // Build a believable profile (name + skin) and put it in the client's
        // tab list. Most AntiBot modules skip entities that are listed as real
        // players with a skin, so this defeats the common AntiBot checks.
        UserProfile profile = HoneypotProfile.randomProfile();
        WrapperPlayServerPlayerInfo.PlayerData info = new WrapperPlayServerPlayerInfo.PlayerData(
                decoyDisplayName(profile), profile, GameMode.SURVIVAL, 0);
        player.user.sendPacket(new WrapperPlayServerPlayerInfo(
                WrapperPlayServerPlayerInfo.Action.ADD_PLAYER, info));

        // Invisible entity flag (bit 0x20 of the shared "flags" byte, index 0).
        // The entity is still tracked client-side (KillAura can target it) but
        // is not rendered, so a legit player never sees it.
        List<EntityData<?>> metadata = new ArrayList<>();
        metadata.add(new EntityData<>(0, EntityDataTypes.BYTE, (byte) 0x20));

        // Use the SAME uuid as the tab-list profile: AntiBot implementations
        // cross-check the spawned entity uuid against the PlayerInfo entry.
        WrapperPlayServerSpawnPlayer spawn = new WrapperPlayServerSpawnPlayer(
                entityId, profile.getUUID(), location, metadata);

        player.user.sendPacket(spawn);

        // Immediately emit a "swing main arm" animation for the decoy. Several
        // AntiBot modules (e.g. OpenZen) mark players that joined the tab list
        // very recently as bots, and clear that suspicion when they see an
        // animation (serverbound/swing) from the entity. This makes the freshly
        // spawned decoy look like an already-active human player.
        player.user.sendPacket(new WrapperPlayServerEntityAnimation(
                entityId, WrapperPlayServerEntityAnimation.EntityAnimationType.SWING_MAIN_ARM));

        HoneypotRegistry.register(entityId, player.user.getUUID(), now,
                pos[0], pos[1], pos[2], angle, profile);
    }

    /**
     * Tab-list display name for the decoy.
     *
     * <p>OpenNilore's {@code AntiBots} marks every tab-list entry whose display name is a
     * plain component with an empty sibling list (and GameMode.SURVIVAL) as a bot: on the
     * ADD_PLAYER packet it records the UUID, and when the matching player entity spawns it
     * adds the entity id to its bot set, so Aura skips the decoy and Blink ignores it. Real
     * servers almost always send a prefix/suffix tree. Appending an empty sibling keeps the
     * rendered text identical while making {@code getSiblings().isEmpty()} false.</p>
     */
    private static Component decoyDisplayName(UserProfile profile) {
        return Component.text("").append(Component.text(profile.getName()));
    }

    /** Remove a decoy from both the entity list and the client's tab list. */
    private static void despawn(GrimPlayer player, int entityId) {
        player.user.sendPacket(new WrapperPlayServerDestroyEntities(entityId));
        UserProfile profile = HoneypotRegistry.unregister(entityId);
        if (profile != null) {
            WrapperPlayServerPlayerInfo.PlayerData info = new WrapperPlayServerPlayerInfo.PlayerData(
                    decoyDisplayName(profile), profile, GameMode.SURVIVAL, 0);
            player.user.sendPacket(new WrapperPlayServerPlayerInfo(
                    WrapperPlayServerPlayerInfo.Action.REMOVE_PLAYER, info));
        }
    }
}

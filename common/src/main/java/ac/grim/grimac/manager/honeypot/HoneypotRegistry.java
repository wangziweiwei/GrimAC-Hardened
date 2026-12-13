package ac.grim.grimac.manager.honeypot;

import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.protocol.player.UserProfile;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared state between the honeypot spawner and the honeypot attack check.
 *
 * A honeypot decoy is a client-only fake player entity: the server sends a
 * spawn-player packet to a single target, but never registers a real entity.
 * Normal players cannot see it (invisible entity flag) and therefore never
 * deliberately attack it. A KillAura / AntiBot reads the client entity list and
 * attacks anything that looks like a player, revealing itself through the
 * resulting INTERACT_ENTITY (ATTACK) packet.
 */
public final class HoneypotRegistry {

    private HoneypotRegistry() {}

    /** entity id -> owner uuid */
    private static final Map<Integer, UUID> DECOYS = new ConcurrentHashMap<>();
    /** entity id -> spawn timestamp (ms) */
    private static final Map<Integer, Long> SPAWN_TIME = new ConcurrentHashMap<>();
    /** entity id -> x/y/z packed position of the decoy (updated as it follows the player) */
    private static final Map<Integer, double[]> POSITION = new ConcurrentHashMap<>();
    /** entity id -> angle offset (degrees) from the player's look direction */
    private static final Map<Integer, Float> ANGLE_OFFSET = new ConcurrentHashMap<>();
    /** entity id -> the fake tab-list profile (for ADD/REMOVE PlayerInfo) */
    private static final Map<Integer, UserProfile> PROFILE = new ConcurrentHashMap<>();

    /** current decoy entity id per player, so we can recycle it */
    private static final Map<UUID, Integer> PLAYER_DECOY = new ConcurrentHashMap<>();

    public static void register(int entityId, UUID owner, long time,
                                double x, double y, double z, float angleOffset, UserProfile profile) {
        // recycle the previous decoy of this player, if any
        Integer old = PLAYER_DECOY.put(owner, entityId);
        if (old != null && old != entityId) {
            DECOYS.remove(old);
            SPAWN_TIME.remove(old);
            POSITION.remove(old);
            ANGLE_OFFSET.remove(old);
            PROFILE.remove(old);
        }
        DECOYS.put(entityId, owner);
        SPAWN_TIME.put(entityId, time);
        POSITION.put(entityId, new double[]{x, y, z});
        ANGLE_OFFSET.put(entityId, angleOffset);
        if (profile != null) PROFILE.put(entityId, profile);
    }

    /** update the live position without resetting spawn time or angle offset */
    public static void updatePosition(int entityId, double x, double y, double z) {
        POSITION.put(entityId, new double[]{x, y, z});
    }

    /** remove a decoy and return the profile that was removed (for PlayerInfo REMOVE) */
    public static UserProfile unregister(int entityId) {
        UUID owner = DECOYS.remove(entityId);
        SPAWN_TIME.remove(entityId);
        POSITION.remove(entityId);
        ANGLE_OFFSET.remove(entityId);
        UserProfile profile = PROFILE.remove(entityId);
        if (owner != null) PLAYER_DECOY.remove(owner, entityId);
        return profile;
    }

    public static UserProfile getProfile(int entityId) {
        return PROFILE.get(entityId);
    }

    public static boolean isDecoy(int entityId) {
        return DECOYS.containsKey(entityId);
    }

    public static UUID getOwner(int entityId) {
        return DECOYS.get(entityId);
    }

    public static long getSpawnTime(int entityId) {
        Long time = SPAWN_TIME.get(entityId);
        return time == null ? -1 : time;
    }

    public static double[] getPosition(int entityId) {
        return POSITION.get(entityId);
    }

    public static Float getAngleOffset(int entityId) {
        return ANGLE_OFFSET.get(entityId);
    }

    public static Integer getDecoyOf(UUID uuid) {
        return PLAYER_DECOY.get(uuid);
    }

    public static boolean ownedBy(int entityId, GrimPlayer player) {
        UUID owner = DECOYS.get(entityId);
        return owner != null && player.user.getUUID().equals(owner);
    }
}

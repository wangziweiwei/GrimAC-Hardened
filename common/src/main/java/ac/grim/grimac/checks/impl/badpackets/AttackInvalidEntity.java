package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.checks.type.PacketSendListener;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;

import java.util.HashMap;
import java.util.Map;

/**
 * Detects attacks aimed at an entity that does not exist.
 *
 * <p>Southside (1.8.9) uses this in its knockback module: alongside the scripted
 * 6x attack burst it calls {@code attackNull()}, which sends
 * {@code CPacketUseEntity(-123123)} — an ATTACK on a hardcoded negative entity id.
 * The vanilla server resolves the id through {@code world.getEntityByID()}, gets
 * null and drops the packet, so the client pays nothing while still pushing an
 * extra swing/attack through the transaction stream. Skyrim / MoonLight line
 * clients do the same with ids like {@code -1}.
 *
 * <p>Entity ids are allocated from a monotonically increasing counter that starts
 * at 0, in singleplayer and on every server implementation (Bukkit ids are the
 * network ids). A negative id is therefore impossible on the wire, which makes the
 * first tier of this check exact: one packet is enough.
 *
 * <p>The second tier covers positive ids the server never spawned. TCP order
 * guarantees the spawn packet is processed before any attack on that entity, so an
 * attack for an id that has never been in the tracked entity map cannot come from
 * a vanilla client. A short grace period after {@code DESTROY_ENTITIES} absorbs the
 * legitimate race where the client's click was already in flight when the entity
 * died, and several hits are required so a single stale id cannot flag on its own.
 */
@CheckData(name = "AttackInvalidEntity", stableKey = "grim.hardened.attack_invalid_entity", description = "Attack aimed at an entity that does not exist", setback = 8, decay = 0.15)
public class AttackInvalidEntity extends Check implements PacketReceiveListener, PacketSendListener{

    private int minUnknownHits;
    private long windowMs;
    private long destroyGraceMs;
    private long joinGraceMs;

    /** Entity id -> timestamp of the DESTROY_ENTITIES packet that removed it. */
    private final Map<Integer, Long> destroyedAt = new HashMap<>();

    private int unknownHits;
    private long windowStart;
    private int lastUnknownId;
    private long lastFlagMs;

    public AttackInvalidEntity(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.DESTROY_ENTITIES) {
            return;
        }

        long now = System.currentTimeMillis();
        for (int id : new WrapperPlayServerDestroyEntities(event).getEntityIds()) {
            destroyedAt.put(id, now);
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.INTERACT_ENTITY) {
            return;
        }

        if (player.gamemode == GameMode.SPECTATOR || player.inVehicle()) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - player.joinTime < joinGraceMs) {
            unknownHits = 0;
            return;
        }

        WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
        int entityId = interact.getEntityId();

        // Tier 1: negative ids cannot exist. Vanilla allocates from a counter that
        // starts at zero, so nothing on the wire may carry a negative id.
        if (entityId < 0) {
            if (now - lastFlagMs >= 1000L && flag("negative id=" + entityId + ", action=" + interact.getAction())) {
                lastFlagMs = now;
            }
            return;
        }

        if (player.compensatedEntities.getEntity(entityId) != null) {
            unknownHits = 0;
            return;
        }

        Long removed = destroyedAt.get(entityId);
        if (removed != null) {
            if (now - removed <= destroyGraceMs) {
                return;
            }
            destroyedAt.remove(entityId);
        }

        if (now - windowStart >= windowMs) {
            windowStart = now;
            unknownHits = 0;
        }
        unknownHits++;
        lastUnknownId = entityId;

        if (unknownHits >= minUnknownHits && now - lastFlagMs >= 1000L) {
            if (flag("unknown id=" + lastUnknownId + ", hits=" + unknownHits
                    + "/" + windowMs + "ms, action=" + interact.getAction())) {
                unknownHits = 0;
                windowStart = now;
                lastFlagMs = now;
            }
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        minUnknownHits = config.getIntElse(prefix + "min-unknown-hits", 3);
        windowMs = config.getIntElse(prefix + "window-ms", 10000);
        destroyGraceMs = config.getIntElse(prefix + "destroy-grace-ms", 2000);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
    }
}

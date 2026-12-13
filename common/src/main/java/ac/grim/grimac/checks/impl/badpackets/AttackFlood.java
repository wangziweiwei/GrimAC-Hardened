package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

/**
 * Detects several ATTACK packets for the same entity inside one client tick — the
 * "hit spam to cancel knockback" trick used by FluxRecode's AntiVelocity and
 * Southside's knockback modules.
 *
 * <p>Those clients wait for an {@code S12PacketEntityVelocity} (1.8) / velocity packet,
 * raycast the attacker, then queue a burst of attacks plus swing animations in a single
 * tick and scale their own motion down (Flux multiplies motionX/Z by {@code 0.07776}).
 * On the wire the server sees a burst that vanilla cannot produce: the 1.8 client calls
 * {@code clickMouse()} at most once per tick, and 1.9+ additionally gates attacks behind
 * the attack cooldown. Two attacks can land in one server tick when client and server
 * ticks are offset, so the threshold is three; anything above that is machine-generated.
 *
 * <p>Only ATTACK actions are counted. Block breaking, item use, animations and
 * interactions with different entities are ignored, and the counter resets on every
 * movement/tick packet, so normal combat, aura-style target switching and bursty
 * network delivery cannot accumulate a false positive.
 */
@CheckData(name = "AttackFlood", stableKey = "grim.hardened.attack_flood", description = "Multiple ATTACK packets in one tick (knockback-cancel hit spam)", setback = 8, decay = 0.15)
public class AttackFlood extends Check implements PacketReceiveListener {

    private int maxPerTick;
    private long flagCooldownMs;

    private int attacks;
    private int lastEntityId;
    private long lastFlagMs;

    public AttackFlood(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (isTickPacket(event.getPacketType())) {
            attacks = 0;
            return;
        }

        if (event.getPacketType() != PacketType.Play.Client.INTERACT_ENTITY) {
            return;
        }

        if (player.gamemode == GameMode.SPECTATOR) {
            return;
        }

        WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
        if (interact.getAction() != WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
            return;
        }

        lastEntityId = interact.getEntityId();
        attacks++;

        if (attacks <= maxPerTick) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastFlagMs < flagCooldownMs) {
            return;
        }

        if (flag("attacks=" + attacks + ", entity=" + lastEntityId)) {
            lastFlagMs = now;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxPerTick = config.getIntElse(getConfigName() + ".max-per-tick", 2);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 400);
    }
}

package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

/**
 * Detects SuperKnockback (WTap / SprintTap / Packet / SneakPacket / ExtraPacket)
 * from SuperbounceCRK and similar clients. On attack they fire a scripted burst
 * of sprint/sneak entity-action packets to re-trigger knockback, e.g.
 * STOP_SPRINTING -> START_SPRINTING -> STOP_SPRINTING -> START_SPRINTING, or add
 * sneak toggles in between.
 *
 * A real player can change sprint/sneak at most a couple of times per second and
 * cannot alternate the flags within a few milliseconds of an attack. Counting
 * the sprint/sneak transitions in a short window that also contains an ATTACK is
 * a deterministic low-false-positive signal. Simple duplicate states are already
 * handled by BadPacketsF/G; this targets the rapid valid-alternating burst.
 */
@CheckData(name = "SprintToggleSpam", stableKey = "grim.hardened.sprint_toggle_spam", description = "Burst of sprint/sneak toggles around an attack", setback = 6, decay = 0.15)
public class SprintToggleSpam extends Check implements PacketReceiveListener {

    private int maxToggles;
    private long windowMs;

    private long windowStart;
    private int toggles;
    private boolean attacked;

    public SprintToggleSpam(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();
        if (windowStart == 0L || now - windowStart >= windowMs) {
            windowStart = now;
            toggles = 0;
            attacked = false;
        }

        if (event.getPacketType() == PacketType.Play.Client.ENTITY_ACTION) {
            WrapperPlayClientEntityAction.Action action = new WrapperPlayClientEntityAction(event).getAction();
            if (action == WrapperPlayClientEntityAction.Action.START_SPRINTING
                    || action == WrapperPlayClientEntityAction.Action.STOP_SPRINTING
                    || action == WrapperPlayClientEntityAction.Action.START_SNEAKING
                    || action == WrapperPlayClientEntityAction.Action.STOP_SNEAKING) {
                toggles++;
            }
        } else if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
            if (interact.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
                attacked = true;
            }
        }

        if (attacked && toggles >= maxToggles) {
            if (flagWithSetback("toggles=" + toggles + "/" + windowMs + "ms")) {
                windowStart = 0L;
                toggles = 0;
                attacked = false;
            }
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxToggles = config.getIntElse(getConfigName() + ".max-toggles", 6);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 150);
    }
}

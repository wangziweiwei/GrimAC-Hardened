package ac.grim.grimac.utils;

import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientAttack;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

/**
 * Normalises "the player attacked an entity" across protocol versions.
 *
 * <p>1.8 - 1.21.x encode an attack as {@code INTERACT_ENTITY} with action ATTACK.
 * Starting with the 26.x protocol the client sends a dedicated
 * {@code ATTACK} packet ({@code ServerboundAttackPacket}) and no longer sends
 * {@code INTERACT_ENTITY} at all for attacks. Every listener that only looked
 * at {@code INTERACT_ENTITY} was therefore blind to attacks from 26.x clients.
 */
public final class AttackPacketUtil {

    private AttackPacketUtil() {
    }

    public static boolean isAttack(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.ATTACK) {
            return true;
        }
        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            return new WrapperPlayClientInteractEntity(event).getAction()
                    == WrapperPlayClientInteractEntity.InteractAction.ATTACK;
        }
        return false;
    }

    public static boolean isInteract(PacketReceiveEvent event) {
        return event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY
                || event.getPacketType() == PacketType.Play.Client.ATTACK;
    }

    /**
     * Entity id of an attack packet. Only valid when {@link #isAttack} is true.
     */
    public static int getEntityId(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.ATTACK) {
            return new WrapperPlayClientAttack(event).getEntityId();
        }
        return new WrapperPlayClientInteractEntity(event).getEntityId();
    }

    public static String actionName(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.ATTACK) {
            return "ATTACK";
        }
        return new WrapperPlayClientInteractEntity(event).getAction().name();
    }
}

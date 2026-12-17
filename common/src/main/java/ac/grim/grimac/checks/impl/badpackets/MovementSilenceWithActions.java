package ac.grim.grimac.checks.impl.badpackets;

import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.utils.AttackPacketUtil;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;

/**
 * Detects clients that mute movement packets while idle but keep sending actions.
 *
 * <p>LiquidBounce's "Ordinary" build ships {@code Disabler} mode {@code HuaYuTing}
 * with {@code HuaYuTing-Combat-Reach} enabled. While the player reports no movement
 * input it cancels <b>every</b> {@code CPacketPlayer} - including the plain on-ground
 * flying packet - so the server receives no position, look or tick packet at all,
 * while animations, attacks, digs, entity actions and container clicks still flow.
 * The purpose is to erase the client's idle packet cadence: with no flying packets
 * to compare against, a later burst of movement packets cannot be recognised as a
 * buffer flush, and the server keeps the last position it saw, which distorts reach.
 *
 * <p>A vanilla client sends one flying packet every tick, unconditionally: standing
 * still, riding, inside a container, in a menu, in creative flight - the packet is
 * emitted by the tick loop, not by input. Therefore "no flying packet for a long
 * time, yet several action packets arrived" is not a network property; TCP cannot
 * deliver the actions while withholding the flying packets that precede them in the
 * same stream. It is the client choosing not to write them.
 *
 * <p>Genuine lag cannot produce it either: a stalled connection delays the action
 * packets by exactly the same amount, so their arrival gap relative to the last
 * flying packet stays small.
 */
@CheckData(name = "MovementSilenceWithActions", stableKey = "grim.hardened.movement_silence_with_actions", description = "Actions sent while all movement packets are muted", setback = 8, decay = 0.15)
public class MovementSilenceWithActions extends Check implements PacketReceiveListener {

    private long silentMs;
    private int minActions;
    private long windowMs;

    private long lastFlying;
    private long silentSince;
    private int actions;

    public MovementSilenceWithActions(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();

        if (WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            lastFlying = now;
            silentSince = 0L;
            actions = 0;
            return;
        }

        if (!isAction(event.getPacketType())) {
            return;
        }

        // Do not judge the first seconds after login, while the client is still
        // receiving the world and legitimately has nothing to move.
        if (lastFlying == 0L || now - player.joinTime < 5000L) {
            lastFlying = now;
            return;
        }

        // A teleport resync freezes movement on purpose; restart the clock.
        if (player.packetStateData.lastPacketWasTeleport) {
            lastFlying = now;
            silentSince = 0L;
            actions = 0;
            return;
        }

        long gap = now - lastFlying;
        if (gap < silentMs) {
            silentSince = 0L;
            actions = 0;
            return;
        }

        if (silentSince == 0L || now - silentSince > windowMs) {
            silentSince = now;
            actions = 0;
        }

        if (++actions >= minActions) {
            if (flag("silent=" + gap + "ms, actions=" + actions + "/" + windowMs + "ms")) {
                silentSince = 0L;
                actions = 0;
            }
        }
    }

    private boolean isAction(PacketTypeCommon type) {
        return type == PacketType.Play.Client.ANIMATION
                || type == PacketType.Play.Client.INTERACT_ENTITY
                || type == PacketType.Play.Client.ATTACK
                || type == PacketType.Play.Client.PLAYER_DIGGING
                || type == PacketType.Play.Client.ENTITY_ACTION
                || type == PacketType.Play.Client.HELD_ITEM_CHANGE
                || type == PacketType.Play.Client.USE_ITEM
                || type == PacketType.Play.Client.CLICK_WINDOW;
    }

    @Override
    public void onReload(ConfigManager config) {
        silentMs = config.getIntElse(getConfigName() + ".silent-ms", 800);
        minActions = config.getIntElse(getConfigName() + ".min-actions", 4);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 2000);
    }
}

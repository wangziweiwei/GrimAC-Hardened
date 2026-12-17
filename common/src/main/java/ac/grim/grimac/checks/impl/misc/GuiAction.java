package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.checks.type.PacketSendListener;
import ac.grim.grimac.utils.AttackPacketUtil;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;

/**
 * Detects attacks and block placements performed while a server-opened container is still on
 * the client's screen.
 *
 * <p>Open report #945 ("Inventory Walk"): Grim has no GUI-move check at all, and a client can
 * keep moving, attacking and placing while its inventory or a chest is open. On 1.8 the vanilla
 * client routes mouse buttons into the open screen, so an attack or a placement while a window
 * is open never appears on the wire. Plugins that open menus (shop, kit, warp) rely on exactly
 * this: while the menu is up the player cannot fight.
 *
 * <p>The window state is taken from the packets the server itself sends, not from the client:
 * {@code OPEN_WINDOW} arms it, {@code CLOSE_WINDOW} disarms it. Arming is deferred through the
 * latency queue so the in-flight attacks sent before the client saw the window are not counted,
 * and a grace period after the window opens absorbs the round trip. A single container therefore
 * cannot flag on one stray packet: several actions are required inside one window.
 *
 * <p>Not covered here: the player's own inventory, which the client opens without telling the
 * server (1.8 sends no {@code OPEN_WINDOW} for it). This check only judges containers the server
 * opened, where the server knows for certain the screen was up.
 */
@CheckData(name = "GuiAction", stableKey = "grim.hardened.gui_action", description = "Attacked or placed a block while a server GUI was open", setback = 8, decay = 0.15)
public class GuiAction extends Check implements PacketReceiveListener, PacketSendListener{

    private long openGraceMs;
    private int minActions;
    private long windowMs;
    private long joinGraceMs;

    private boolean open;
    private long openedAt;
    private int actions;
    private long windowStart;
    private long lastFlagMs;

    public GuiAction(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.OPEN_WINDOW) {
            return;
        }

        // The client only sees the window one round trip later. Arm the state when the
        // transaction that carries the open packet is acknowledged, not when it is written.
        player.latencyUtils.addRealTimeTask(player.lastTransactionSent.get(), () -> {
            open = true;
            openedAt = System.currentTimeMillis();
            actions = 0;
            windowStart = 0L;
        });
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.CLOSE_WINDOW) {
            open = false;
            actions = 0;
            return;
        }

        if (!open) {
            return;
        }

        boolean action = event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY
                || event.getPacketType() == PacketType.Play.Client.ATTACK
                || event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT
                || event.getPacketType() == PacketType.Play.Client.USE_ITEM;

        if (!action) {
            return;
        }

        if (player.gamemode == GameMode.SPECTATOR || player.compensatedEntities.self.isDead) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - player.joinTime < joinGraceMs || now - openedAt < openGraceMs) {
            return;
        }

        if (now - windowStart >= windowMs) {
            windowStart = now;
            actions = 0;
        }
        actions++;

        if (actions >= minActions && now - lastFlagMs >= 1000L) {
            String verbose = "action=" + event.getPacketType().getName()
                    + ", open for " + (now - openedAt) + "ms, " + actions + " actions";
            if (flag(verbose)) {
                actions = 0;
                windowStart = now;
                lastFlagMs = now;
            }
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        openGraceMs = config.getIntElse(prefix + "open-grace-ms", 500);
        minActions = config.getIntElse(prefix + "min-actions", 3);
        windowMs = config.getIntElse(prefix + "window-ms", 10000);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
    }
}

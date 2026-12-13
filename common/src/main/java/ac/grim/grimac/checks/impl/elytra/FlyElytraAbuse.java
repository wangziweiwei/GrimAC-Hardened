package ac.grim.grimac.checks.impl.elytra;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;

/**
 * Detects the forced elytra deployment used by LiquidBounce's "FlyGrim2373" mode.
 *
 * That mode waits until the player has been airborne for a few ticks (or until a
 * SetEntityMotion packet is received), then re-sends START_FALL_FLYING once per
 * tick from PlayerNetworkMovementTickEvent POST. At the same time it uses Blink
 * to queue incoming PING transactions and flush position packets, so Grim's
 * transaction-gated predictions never complete and the stock Elytra checks
 * (all marked experimental and disabled by default) never set back the player.
 *
 * Two independent server-side signals are used, neither of which depends on
 * prediction completion:
 *
 *   1. Deploying an elytra while no usable elytra is equipped. A real client
 *      cannot glide without one; 1.8 servers never have elytras at all.
 *   2. Re-sending the deploy action every tick. Vanilla sends it exactly once
 *      per glide, so more than a handful per second is a hard signature.
 *
 * This check is intentionally NOT experimental so it is active with the default
 * configuration, unlike ElytraA-ElytraI.
 */
@CheckData(name = "FlyElytraAbuse", stableKey = "grim.hardened.fly_elytra_abuse", description = "Forced or repeated elytra deploy without equipment (Grim fly)", setback = 3, decay = 0.2)
public class FlyElytraAbuse extends Check implements PacketReceiveListener {

    private int maxGlidesPerWindow;
    private long windowMs;

    private long windowStart;
    private int glidesInWindow;

    public FlyElytraAbuse(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        // 1.8 clients have no elytra packet at all.
        if (player.getClientVersion().isOlderThanOrEquals(ClientVersion.V_1_8)) {
            return;
        }
        if (event.getPacketType() != PacketType.Play.Client.ENTITY_ACTION) {
            return;
        }
        if (new WrapperPlayClientEntityAction(event).getAction()
                != WrapperPlayClientEntityAction.Action.START_FLYING_WITH_ELYTRA) {
            return;
        }

        // Signal 1: forced glide without a usable elytra. Fail closed on
        // prediction so a queued PING cannot postpone the setback.
        if (!player.canGlide()) {
            if (flagWithSetback("no elytra")) {
                if (shouldModifyPackets()) {
                    event.setCancelled(true);
                    player.onPacketCancel();
                    player.resyncGlidingState();
                }
            }
            return;
        }

        // Signal 2: re-deploying every tick (FlyGrim2373 repeats in POST tick).
        long now = System.currentTimeMillis();
        if (windowStart == 0L || now - windowStart > windowMs) {
            windowStart = now;
            glidesInWindow = 0;
        }
        if (++glidesInWindow > maxGlidesPerWindow) {
            flagWithSetback("glides=" + glidesInWindow + "/" + windowMs + "ms");
            glidesInWindow = 0;
        } else {
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxGlidesPerWindow = config.getIntElse(getConfigName() + ".max-glides-per-window", 3);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 1000);
    }
}

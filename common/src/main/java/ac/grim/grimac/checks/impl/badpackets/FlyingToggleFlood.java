package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.utils.AttackPacketUtil;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects several bare {@code C03} packets arriving back to back, and in
 * particular a pair that differs only in its on-ground flag.
 *
 * <p>A 1.8 client sends at most one movement packet per tick, and a bare
 * {@code C03} (no position, no rotation) only when it has nothing to report,
 * at most once every 20 ticks. Two bare {@code C03} in a row therefore have no
 * vanilla cause. The exact "true then false" pair is the signature of Rise's
 * {@code SpeedBhop} bypass, which sends {@code C03(onGround=true)} followed by
 * {@code C03(onGround=false)} every other tick so that the movement simulation
 * sees a jump it never has to pay for. The same shape appears in old
 * {@code Grim2371}-era velocity modes when they try to re-ground themselves.
 *
 * <p>A single odd pair can still come from a desynced client, so the check
 * needs {@code required-pairs} of them; a long chain of bare packets without
 * any position packet also counts, because {@code BadPacketsE} only starts
 * flagging after twenty of them.
 */
@CheckData(name = "FlyingToggleFlood", stableKey = "grim.hardened.flying_toggle_flood", description = "Bare flying packets repeated back to back, toggling only the ground flag", setback = 6, decay = 0.15)
public class FlyingToggleFlood extends Check implements PacketReceiveListener {

    private int maxRun = 3;
    private int requiredPairs = 3;
    private long pairWindowMs = 120;

    private int run;
    private boolean lastGround;
    private long lastBareAt;
    private int pairs;

    public FlyingToggleFlood(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        PacketTypeCommon type = event.getPacketType();
        long now = System.currentTimeMillis();

        if (type == PacketType.Play.Client.PLAYER_FLYING) {
            if (player.packetStateData.lastPacketWasTeleport) {
                run = 0;
                return;
            }

            boolean ground = new WrapperPlayClientPlayerFlying(event).isOnGround();
            boolean adjacent = run > 0 && now - lastBareAt <= pairWindowMs;

            if (!adjacent) {
                run = 0;
            } else if (ground != lastGround) {
                // Only the ground flag moved: not something a 1.8 client can
                // produce on two consecutive ticks.
                run = 0;
                if (++pairs >= requiredPairs) {
                    if (flagWithSetback("toggle-pair pairs=" + requiredPairs + " gap=" + (now - lastBareAt) + "ms")) {
                        pairs = 0;
                    }
                }
                lastGround = ground;
                lastBareAt = now;
                return;
            }

            if (++run >= maxRun) {
                run = 0;
                if (++pairs >= requiredPairs) {
                    if (flagWithSetback("bare-run run=" + maxRun + " pairs=" + requiredPairs)) {
                        pairs = 0;
                    }
                }
            }

            lastGround = ground;
            lastBareAt = now;
            return;
        }

        // Any other movement packet, or any synchronised action, advances the
        // client tick and therefore ends a run.
        if (WrapperPlayClientPlayerFlying.isFlying(type)) {
            run = 0;
            return;
        }

        if (isAction(type)) {
            run = 0;
        }
    }

    private static boolean isAction(PacketTypeCommon type) {
        return type == PacketType.Play.Client.INTERACT_ENTITY
                || type == PacketType.Play.Client.ATTACK
                || type == PacketType.Play.Client.ANIMATION
                || type == PacketType.Play.Client.PLAYER_DIGGING
                || type == PacketType.Play.Client.ENTITY_ACTION
                || type == PacketType.Play.Client.HELD_ITEM_CHANGE
                || type == PacketType.Play.Client.USE_ITEM
                || type == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT
                || type == PacketType.Play.Client.CLICK_WINDOW;
    }

    @Override
    public void onReload(ConfigManager config) {
        maxRun = config.getIntElse(getConfigName() + ".max-bare-run", 3);
        requiredPairs = config.getIntElse(getConfigName() + ".required-pairs", 3);
        pairWindowMs = config.getIntElse(getConfigName() + ".pair-window-ms", 120);
    }
}

package ac.grim.grimac.checks.impl.combat;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.utils.AttackPacketUtil;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects a player who keeps attacking while every movement packet is
 * withheld from the server.
 *
 * <p>This is the "freeze" shape taken from GroundedGrim's {@code FreezeDetector}
 * (its {@code FreezeAttack} check ships a unit test suite). It is also the
 * mechanism behind LiquidBounce's {@code Velocity: Grim2371} mode, which
 * cancels the incoming velocity packet, parks all outgoing movement in a
 * queue, performs one block interaction to buy latency, and then flushes.
 * While the queue is parked the server still receives ATTACK packets, so the
 * attacker hits from a position the server no longer believes in: the hits
 * land, are refused by reach/hitbox geometry, and deal no damage. That is the
 * in-game symptom this check exists to stop.
 *
 * <p>Why the threshold cannot be tight: a 1.8 client only sends a bare
 * {@code C03} (no position, no rotation) once every 20 ticks while standing
 * still, i.e. roughly once per second. Anything above ~1 s is therefore
 * indistinguishable from an idle player by silence alone, so the check
 * additionally requires several attacks that are spaced like real clicks
 * (queued packets arrive in a burst and are rejected by
 * {@code min-attack-gap-ms}) and, by default, a transaction reply that proves
 * the connection is alive rather than stalled.
 *
 * <p>The attack is cancelled when the check flags. Cancelling an ATTACK is
 * safe: it is a one-way client packet with no server acknowledgement, so the
 * client's world does not desync.
 */
@CheckData(name = "FrozenAttack", stableKey = "grim.hardened.frozen_attack", description = "Attacked repeatedly while all movement packets were withheld", setback = 8, decay = 0.1)
public class FrozenAttack extends Check implements PacketReceiveListener {

    private long minSilenceMs = 1400;
    private int minAttacks = 3;
    private long minAttackGapMs = 150;
    private boolean requireTransactionFlow = true;
    private boolean cancelAttacks = true;
    private long joinGraceMs = 5000;

    private long lastFlying;
    private boolean frozen;
    private int attacks;
    private long lastAttackAt;
    private int transactionAtFreeze;

    public FrozenAttack(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        PacketTypeCommon type = event.getPacketType();
        long now = System.currentTimeMillis();

        if (WrapperPlayClientPlayerFlying.isFlying(type)) {
            // Any movement packet (including the teleport response) means the
            // client is not frozen any more.
            lastFlying = now;
            resetAttackWindow();
            return;
        }

        if (!isAttack(event)) return;

        if (player.gamemode == GameMode.SPECTATOR
                || player.gamemode == GameMode.CREATIVE
                || player.inVehicle()
                || player.compensatedEntities.self.isDead
                || player.packetStateData.lastPacketWasTeleport
                || now - player.joinTime < joinGraceMs) {
            resetAttackWindow();
            return;
        }

        if (lastFlying == 0L) {
            // First packet after login; start the clock and give the client a
            // full window before judging.
            lastFlying = now;
            return;
        }

        long silence = now - lastFlying;
        if (silence < minSilenceMs) {
            resetAttackWindow();
            return;
        }

        if (!frozen) {
            frozen = true;
            attacks = 0;
            lastAttackAt = 0L;
            transactionAtFreeze = player.lastTransactionReceived.get();
        }

        // Packets that were queued while the client was frozen arrive in one
        // burst. Real clicks are spaced; queued ones are not.
        if (lastAttackAt != 0L && now - lastAttackAt < minAttackGapMs) {
            return;
        }
        lastAttackAt = now;

        if (++attacks < minAttacks) return;

        // A real network stall freezes inbound traffic too. If the client is
        // still answering transactions, the freeze is deliberate.
        if (requireTransactionFlow && !hasTransactionFlow()) return;

        if (flag("silence=" + silence + "ms attacks=" + attacks)) {
            if (cancelAttacks && shouldModifyPackets()) {
                event.setCancelled(true);
                player.onPacketCancel();
            }
            resetAttackWindow();
        }
    }

    private boolean hasTransactionFlow() {
        return player.lastTransactionReceived.get() > transactionAtFreeze;
    }

    private void resetAttackWindow() {
        frozen = false;
        attacks = 0;
        lastAttackAt = 0L;
    }

    private static boolean isAttack(PacketReceiveEvent event) {
        return AttackPacketUtil.isAttack(event);
    }

    @Override
    public void onReload(ConfigManager config) {
        minSilenceMs = config.getIntElse(getConfigName() + ".min-silence-ms", 1400);
        minAttacks = config.getIntElse(getConfigName() + ".min-attacks", 3);
        minAttackGapMs = config.getIntElse(getConfigName() + ".min-attack-gap-ms", 150);
        requireTransactionFlow = config.getBooleanElse(getConfigName() + ".require-transaction-flow", true);
        cancelAttacks = config.getBooleanElse(getConfigName() + ".cancel-attacks", true);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

package ac.grim.grimac.checks.impl.velocity;

import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PostPredictionListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.PredictionComplete;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

/**
 * Detects knockback reduction via scripted attacks during the knockback window.
 *
 * Leader Lite's "Velocity" GrimReduce mode delays the incoming velocity packet, then
 * on the following ticks sends an ATTACK packet to a nearby target every tick while
 * re-applying hit slow-down, so the server-side knockback offset stays inside the
 * threshold. LiquidBounce's velocity modes do the same "attack on kb" trick.
 *
 * Vanilla cannot attack a living entity on consecutive ticks reliably: the attack
 * cooldown (1.9+) and the swing/attack cadence make a sustained per-tick attack stream
 * impossible. This check counts ATTACK packets inside the server's knockback window
 * (tracked by {@link KnockbackHandler}) and flags sustained attack spam that coincides
 * with a suspiciously low knockback offset.
 */
@CheckData(name = "VelocityAttackAbuse", stableKey = "grim.hardened.velocity_attack_abuse", description = "Attack spam to reduce knockback", setback = 10, decay = 0.15)
public class VelocityAttackAbuse extends Check implements PostPredictionListener, PacketReceiveListener{

    private int maxAttacksInWindow;
    private int windowTicks;
    private double minKbOffsetFloor;

    private int attacksThisTick;
    private int consecutiveAttackTicks;
    private int windowRemaining;
    private boolean knockbackActive;
    private double observedKbOffset;

    public VelocityAttackAbuse(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
            if (interact.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
                attacksThisTick++;
            }
        }
    }

    @Override
    public void onPredictionComplete(PredictionComplete predictionComplete) {
        if (!predictionComplete.isChecked() || predictionComplete.getData().isTeleport()) {
            clearTick();
            return;
        }

        // The server knows a knockback is pending/in-flight via the transaction bread.
        knockbackActive = player.firstBreadKB != null || player.likelyKB != null
                || player.checkManager.processors.getInstance(KnockbackHandler.class).wouldFlag();

        if (knockbackActive) {
            windowRemaining = windowTicks;
            observedKbOffset = Math.min(
                    player.likelyKB != null ? player.likelyKB.offset : Double.MAX_VALUE,
                    player.firstBreadKB != null ? player.firstBreadKB.offset : Double.MAX_VALUE);
        }

        boolean attackSpam = attacksThisTick > 0 && attacksThisTick <= maxAttacksInWindow;
        if (attackSpam && windowRemaining > 0) {
            consecutiveAttackTicks++;
        } else if (attacksThisTick > maxAttacksInWindow) {
            // Impossible number of attacks in a single tick is already covered by
            // MultiActions checks; reset our sequence here.
            consecutiveAttackTicks = 0;
        }

        if (windowRemaining > 0) {
            windowRemaining--;
        }

        // Flag only when attacking is sustained through the knockback window AND the
        // knockback offset is unnaturally small (i.e. the attacks are cancelling KB).
        if (knockbackActive && observedKbOffset < minKbOffsetFloor
                && consecutiveAttackTicks >= Math.min(3, windowTicks)) {
            if (flagWithSetback("attack-ticks=" + consecutiveAttackTicks
                    + ", kb-offset=" + formatOffset(observedKbOffset))) {
                consecutiveAttackTicks = 0;
            }
        } else if (!knockbackActive) {
            consecutiveAttackTicks = Math.max(0, consecutiveAttackTicks - 1);
        }

        clearTick();
    }

    private void clearTick() {
        attacksThisTick = 0;
    }

    @Override
    public void onReload(ConfigManager config) {
        maxAttacksInWindow = config.getIntElse(getConfigName() + ".max-attacks-per-tick", 2);
        windowTicks = config.getIntElse(getConfigName() + ".window-ticks", 5);
        minKbOffsetFloor = config.getDoubleElse(getConfigName() + ".max-kb-offset", 0.05);
    }
}

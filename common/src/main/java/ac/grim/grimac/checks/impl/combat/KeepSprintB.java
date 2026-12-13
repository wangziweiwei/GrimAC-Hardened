package ac.grim.grimac.checks.impl.combat;

import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PostPredictionListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.PredictionComplete;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

/**
 * Detects KeepSprint / attack-slow state manipulation.
 *
 * Vanilla behaviour (<= 1.8): when a sprinting player attacks a living entity, the
 * client calls setSprinting(false) -> a STOP_SPRINTING packet MUST be sent, and the
 * horizontal motion is multiplied by exactly 0.6 in that tick.
 *
 * Clients such as Leader Lite ("KeepSprint", Grim mode) and LiquidBounce ("KeepSprint",
 * configurable Motion) intercept this: they suppress the sprint stop and apply a motion
 * factor of 0.6 + tiny so the discrepancy stays under Grim's 0.001 prediction threshold.
 *
 * Two deterministic signals are used (neither relies on the sub-threshold epsilon):
 *   1. 1.8 sprint-state desync: attacked a living entity while sprinting, no
 *      STOP_SPRINTING packet, and still reporting sprint afterwards.
 *   2. Attack-slow not applied: the server knows a slow was mandatory (minAttackSlow > 0)
 *      yet the prediction had to fall back to a non-slowed vector.
 *
 * Violations are buffered across several attacks so single-tick latency/collision noise
 * cannot produce a false positive, and correct behaviour decays the buffer.
 */
@CheckData(name = "KeepSprintB", stableKey = "grim.hardened.keep_sprint_b", description = "Sprint state desync after attacking an entity", setback = 8, decay = 0.1)
public class KeepSprintB extends Check implements PostPredictionListener, PacketReceiveListener{

    private int minAttacks;
    private int buffer;

    // Set from packets during the tick, consumed on the next prediction completion.
    private boolean attackedLivingWhileSprinting;
    private boolean sprintStopSeen;
    private boolean sprintingAtAttack;
    private int mandatorySlowAtAttack;

    public KeepSprintB(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.ENTITY_ACTION) {
            WrapperPlayClientEntityAction.Action action = new WrapperPlayClientEntityAction(event).getAction();
            if (action == WrapperPlayClientEntityAction.Action.STOP_SPRINTING) {
                sprintStopSeen = true;
            }
        }

        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
            if (interact.getAction() != WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
                return;
            }

            int entityId = interact.getEntityId();
            boolean living = player.compensatedEntities.getEntity(entityId) != null
                    && player.compensatedEntities.getEntity(entityId).isLivingEntity;

            if (!living) {
                return;
            }

            // Mirrors PacketPlayerAttack: a sprinting legacy player (or any player hitting
            // with a knockback weapon) is required to be slowed by this attack.
            boolean sprinting = player.lastSprinting || player.isSprinting;
            if (sprinting) {
                attackedLivingWhileSprinting = true;
                sprintingAtAttack = player.isSprinting;
                sprintStopSeen = false;
                mandatorySlowAtAttack = player.minAttackSlow;
            }
        }
    }

    @Override
    public void onPredictionComplete(PredictionComplete predictionComplete) {
        if (!predictionComplete.isChecked() || predictionComplete.getData().isTeleport()) {
            resetTick();
            return;
        }

        if (attackedLivingWhileSprinting) {
            boolean suspicious = false;
            String reason = "";

            // Signal 1: <= 1.8 clients must stop sprinting on a living-entity attack.
            // 1.9+ has the attack-cooldown exception, so the rule is version gated.
            if (player.getClientVersion().isOlderThanOrEquals(ClientVersion.V_1_8)
                    && sprintingAtAttack && !sprintStopSeen && player.isSprinting) {
                suspicious = true;
                reason = "sprint-not-stopped";
            }

            // Signal 2: a slow was mandatory but prediction did not settle on the
            // AttackSlow possibility (the player kept full sprint motion).
            boolean mandatory = mandatorySlowAtAttack > 0 || player.minAttackSlow > 0;
            if (mandatory && !player.predictedVelocity.isAttackSlow() && predictionComplete.getOffset() > 0.01) {
                suspicious = true;
                reason = "attack-slow-skipped-o=" + formatOffset(predictionComplete.getOffset());
            }

            if (suspicious) {
                if (++buffer >= minAttacks) {
                    flagWithSetback("attacks=" + buffer + ", " + reason);
                    buffer = 0;
                }
            } else {
                reward();
                buffer = Math.max(0, buffer - 1);
            }
        }

        resetTick();
    }

    private void resetTick() {
        attackedLivingWhileSprinting = false;
        sprintStopSeen = false;
        sprintingAtAttack = false;
        mandatorySlowAtAttack = 0;
    }

    @Override
    public void onReload(ConfigManager config) {
        minAttacks = config.getIntElse(getConfigName() + ".min-attacks", 3);
    }
}

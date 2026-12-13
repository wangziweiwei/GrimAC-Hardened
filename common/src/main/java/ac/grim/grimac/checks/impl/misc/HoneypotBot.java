package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.manager.honeypot.HoneypotRegistry;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.api.config.ConfigManager;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

/**
 * Detects KillAura / AntiBot that attack the invisible honeypot decoy spawned
 * by HoneypotManager.
 *
 * The decoy is invisible and tracks a (re-randomised) position around the
 * player, so a legit player never sees it and essentially never targets it.
 * The only possible false positive is an ordinary air-swing that happens to
 * sweep across the decoy's bearing - that is a single, non-instant hit with a
 * normal look direction. To stay robust we only flag on strong bot signals:
 *
 *   1. INSTANT  - the decoy is attacked almost immediately after spawning
 *                 (a bot that scans the entity list reacts far faster than a
 *                 human could notice and aim at an invisible entity).
 *   2. MULTI    - several decoy hits inside a short window (bots keep attacking
 *                 every tick; a human air-swing never repeatedly targets a
 *                 single invisible point).
 *
 * A single, slow, isolated hit is rewarded (treated as a possible coincidence).
 */
@CheckData(name = "HoneypotBot", stableKey = "grim.hardened.honeypot_bot", description = "Attacked an invisible anti-bot honeypot entity",
        setback = 2, decay = 0.5)
public class HoneypotBot extends Check implements PacketReceiveListener {

    private boolean enabled = true;
    private long instantHitMs = 150;
    private int hitsToFlag = 3;
    private long windowMs = 2000;

    private final long[] hitTimes = new long[12];
    private int hitCount = 0;

    public HoneypotBot(final GrimPlayer player) {
        super(player);
    }

    @Override
    public void onReload(ConfigManager config) {
        enabled = config.getBooleanElse("HoneypotBot.enabled", true);
        instantHitMs = config.getIntElse("HoneypotBot.instant-hit-ms", 150);
        hitsToFlag = config.getIntElse("HoneypotBot.hits-to-flag", 3);
        windowMs = config.getIntElse("HoneypotBot.window-ms", 2000);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!enabled) return;
        if (event.getPacketType() != PacketType.Play.Client.INTERACT_ENTITY) return;

        WrapperPlayClientInteractEntity packet = new WrapperPlayClientInteractEntity(event);
        if (packet.getAction() != WrapperPlayClientInteractEntity.InteractAction.ATTACK) return;

        int entityId = packet.getEntityId();
        if (!HoneypotRegistry.isDecoy(entityId)) return;
        if (!HoneypotRegistry.ownedBy(entityId, player)) return;

        long now = System.currentTimeMillis();
        long spawned = HoneypotRegistry.getSpawnTime(entityId);

        // Signal 1: instant reaction to a freshly spawned invisible entity.
        boolean instant = spawned >= 0 && (now - spawned) <= instantHitMs;

        // Record the hit.
        hitTimes[hitCount % hitTimes.length] = now;
        hitCount = Math.min(hitCount + 1, hitTimes.length);

        int recent = 0;
        for (int i = 0; i < hitCount; i++) {
            if (now - hitTimes[i] <= windowMs) recent++;
        }

        // Signal 2: repeated hits on invisible decoys inside the window.
        boolean repeated = recent >= hitsToFlag;

        if (instant || repeated) {
            String reason = instant && repeated ? "instant+repeat" : (instant ? "instant" : "repeat");
            if (flagWithSetback("hit honeypot (" + reason + ")") && shouldModifyPackets()) {
                event.setCancelled(true);
                player.onPacketCancel();
            }
            hitCount = 0;
        } else {
            // Single slow isolated hit - likely an air-swing coincidence, reward.
            reward();
        }
    }
}

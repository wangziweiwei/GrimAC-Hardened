package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.AttackPacketUtil;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.protocol.world.BlockFace;

/**
 * Detects the automated "block hit" loop: release the active use item right
 * before every attack and re-use the item a few ticks after the hit.
 *
 * <p>PojavBounceNew 0.43.0 (sixth round) ports Vape's {@code BlockHit} as both
 * a standalone module ({@code gp.pro.ModuleBlockHit}) and a KillAura AutoBlock
 * mode ({@code BlockMode.BLOCKHIT}). On 1.9+ there is no vanilla reason to
 * drop a shield the instant before a hit and raise it again immediately after:
 * a raised shield does not prevent attacking. The repeating
 * release -> attack -> re-use cycle is scripted, and unlike
 * {@code ItemUseAbortCycle} it is measured from the release rather than from
 * the use start, so a player who held the shield for a long time before the
 * fight is still covered.
 *
 * <p>1.8 clients are excluded on purpose: sword block hitting is a vanilla
 * 1.8 combat technique where releasing and re-blocking around each swing is
 * normal player behaviour.
 */
@CheckData(name = "BlockHitAttackCycle", stableKey = "grim.hardened.block_hit_attack_cycle", description = "Released the use item right before each attack and re-used it right after (scripted block hit)", setback = 6, decay = 0.15)
public class BlockHitAttackCycle extends Check implements PacketReceiveListener {

    private long releaseBeforeMs = 120;
    private long reuseAfterMs = 500;
    private int minCycles = 4;
    private long resetMs = 10000;
    private long flagCooldownMs = 2000;
    private long joinGraceMs = 5000;

    private boolean using;
    private long lastUseMs;
    private long releasedAt;
    private long armedAt;
    private int cycles;
    private long cycleStart;
    private long lastFlagMs;

    public BlockHitAttackCycle(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();

        if (cycles > 0 && now - cycleStart > resetMs) {
            cycles = 0;
            cycleStart = 0L;
        }
        if (releasedAt != 0L && now - releasedAt > releaseBeforeMs) {
            releasedAt = 0L;
        }
        if (armedAt != 0L && now - armedAt > reuseAfterMs) {
            armedAt = 0L;
        }

        boolean useItem = event.getPacketType() == PacketType.Play.Client.USE_ITEM;
        if (!useItem && event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            useItem = new WrapperPlayClientPlayerBlockPlacement(event).getFace() == BlockFace.OTHER;
        }

        if (useItem) {
            if (armedAt != 0L && now - armedAt <= reuseAfterMs) {
                if (cycleStart == 0L || now - cycleStart > resetMs) {
                    cycleStart = now;
                    cycles = 0;
                }
                cycles++;
                armedAt = 0L;
                if (cycles >= minCycles && now - lastFlagMs >= flagCooldownMs) {
                    cycles = 0;
                    cycleStart = now;
                    lastFlagMs = now;
                    flagWithSetback("release->attack->use x" + minCycles + " in " + resetMs + "ms");
                }
            }
            using = true;
            lastUseMs = now;
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_DIGGING) {
            DiggingAction action = new WrapperPlayClientPlayerDigging(event).getAction();
            if (action == DiggingAction.RELEASE_USE_ITEM) {
                if (using && now - lastUseMs >= 0) {
                    releasedAt = now;
                }
                using = false;
                lastUseMs = 0L;
            }
            return;
        }

        if (!AttackPacketUtil.isAttack(event)) {
            return;
        }

        if (player.gamemode == GameMode.SPECTATOR || player.gamemode == GameMode.CREATIVE) {
            return;
        }
        if (player.getClientVersion().isOlderThan(ClientVersion.V_1_9)) {
            return;
        }
        if (now - player.joinTime < joinGraceMs) {
            return;
        }

        if (releasedAt != 0L && now - releasedAt <= releaseBeforeMs) {
            armedAt = now;
            releasedAt = 0L;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        releaseBeforeMs = config.getIntElse(getConfigName() + ".release-before-ms", 120);
        reuseAfterMs = config.getIntElse(getConfigName() + ".reuse-after-ms", 500);
        minCycles = config.getIntElse(getConfigName() + ".min-cycles", 4);
        resetMs = config.getIntElse(getConfigName() + ".reset-ms", 10000);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 2000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

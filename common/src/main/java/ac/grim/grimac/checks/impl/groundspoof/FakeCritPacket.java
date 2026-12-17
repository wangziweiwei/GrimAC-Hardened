package ac.grim.grimac.checks.impl.groundspoof;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.AttackPacketUtil;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.github.retrooper.packetevents.protocol.world.Location;

/**
 * Detects packet-level fake critical hits: the client sends a position off the
 * tick baseline, attacks in between, and restores the baseline in the same
 * tick.
 *
 * <p>Example (PojavBounceNew {@code gp.pro.ModuleArmorBreak}, MultiHit): it
 * sends {@code Pos(x, y - 0.1, z, onGround=false)}, fires ATTACK, then sends
 * {@code PosRot(x, y, z, onGround=true)} - all inside one tick, so the server
 * sees a falling tick for the critical multiplier and the player never
 * actually moves. LiquidBounce's {@code Criticals: NCP / Falling} modes use
 * the same yoyo with 0.11 / 0.0625. Vanilla sends at most one position packet
 * per tick and never returns to the old position inside the same tick.
 *
 * <p>Existing {@code GroundRiseCriticals} only covers 1.8 upward micro-steps
 * (onGround=true) and {@code MicroYOffset} only covers steps <= 1e-5 across
 * consecutive ticks, so a 0.1 fall-and-restore burst slipped through both.
 */
@CheckData(name = "FakeCritPacket", stableKey = "grim.hardened.fake_crit_packet", description = "Position yoyo around an attack inside one tick (packet criticals)", setback = 8, decay = 0.15)
public class FakeCritPacket extends Check implements PacketReceiveListener {

    private double minOffset = 0.02;
    private double maxOffset = 0.6;
    private double restoreTolerance = 0.02;
    private double horizontalTolerance = 0.02;
    private long maxWindowMs = 35;
    private long maxBaselineAgeMs = 250;
    private int minHits = 2;
    private long resetMs = 5000;
    private long flagCooldownMs = 1500;
    private long joinGraceMs = 5000;

    private boolean hasLast;
    private double lastX, lastY, lastZ;
    private long lastTime;

    private boolean hasPrev;
    private double prevX, prevY, prevZ;
    private long prevTime;

    private long lastAttackMs;
    private int hits;
    private long hitsStart;
    private long lastFlagMs;

    public FakeCritPacket(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();

        if (AttackPacketUtil.isAttack(event)) {
            lastAttackMs = now;
            return;
        }

        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }

        if (now - player.joinTime < joinGraceMs
                || player.gamemode == GameMode.SPECTATOR
                || player.gamemode == GameMode.CREATIVE
                || player.packetStateData.lastPacketWasTeleport) {
            hasLast = false;
            hasPrev = false;
            hits = 0;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) {
            return;
        }

        Location loc = flying.getLocation();
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();

        if (hasLast && hasPrev && now - prevTime <= maxBaselineAgeMs
                && now - lastTime <= maxWindowMs
                && lastAttackMs >= lastTime && lastAttackMs <= now) {
            double excursion = lastY - prevY;
            boolean horizontalStill = Math.abs(x - prevX) <= horizontalTolerance
                    && Math.abs(z - prevZ) <= horizontalTolerance
                    && Math.abs(lastX - prevX) <= horizontalTolerance
                    && Math.abs(lastZ - prevZ) <= horizontalTolerance;
            boolean restored = Math.abs(y - prevY) <= restoreTolerance;
            boolean excursionInRange = Math.abs(excursion) >= minOffset && Math.abs(excursion) <= maxOffset;

            if (horizontalStill && restored && excursionInRange) {
                if (hitsStart == 0L || now - hitsStart > resetMs) {
                    hitsStart = now;
                    hits = 0;
                }
                hits++;

                if (hits >= minHits && now - lastFlagMs >= flagCooldownMs) {
                    hits = 0;
                    hitsStart = now;
                    lastFlagMs = now;
                    flagWithSetback(String.format("dy=%.3f attack->restore %dms", excursion, now - lastTime));
                }
            }
        }

        prevX = lastX;
        prevY = lastY;
        prevZ = lastZ;
        prevTime = lastTime;
        hasPrev = hasLast;

        lastX = x;
        lastY = y;
        lastZ = z;
        lastTime = now;
        hasLast = true;
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        minOffset = config.getDoubleElse(prefix + "min-offset", 0.02);
        maxOffset = config.getDoubleElse(prefix + "max-offset", 0.6);
        restoreTolerance = config.getDoubleElse(prefix + "restore-tolerance", 0.02);
        horizontalTolerance = config.getDoubleElse(prefix + "horizontal-tolerance", 0.02);
        maxWindowMs = config.getIntElse(prefix + "max-window-ms", 35);
        maxBaselineAgeMs = config.getIntElse(prefix + "max-baseline-age-ms", 250);
        minHits = config.getIntElse(prefix + "min-hits", 2);
        resetMs = config.getIntElse(prefix + "reset-ms", 5000);
        flagCooldownMs = config.getIntElse(prefix + "flag-cooldown-ms", 1500);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
    }
}

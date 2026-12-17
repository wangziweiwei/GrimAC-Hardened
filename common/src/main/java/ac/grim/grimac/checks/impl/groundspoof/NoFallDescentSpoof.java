package ac.grim.grimac.checks.impl.groundspoof;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.potion.PotionTypes;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the "GrimAC1.9+" NoFall mode of Lyasim and its derivatives.
 *
 * <p>While falling towards a solid block that mode zeroes the client's Y velocity every
 * tick and rewrites the outgoing position to {@code y - 0.098}. Because vanilla physics
 * still applies gravity for the single tick before the packet is written, the server sees
 * a player flagged {@code onGround = false} whose Y decreases by exactly
 * {@code 0.0784 + 0.098 = 0.1764} blocks every tick, with no acceleration at all. The client
 * holds the jump key so the server believes a jump is in progress, and clears the spoof on
 * the first setback.</p>
 *
 * <p>Vanilla gravity can never produce that: a falling player's per-tick delta starts at
 * 0.0784 and grows by roughly 0.078 every tick until it approaches terminal velocity
 * (3.92 blocks/tick). A constant small descent over half a dozen consecutive ticks can only
 * come from resetting the velocity each tick. The check tracks the delta between
 * consecutive position packets while both the previous and current packet claim airborne,
 * and flags when {@code min-ticks} deltas stay within {@code dy-tolerance} of each other at
 * a speed between {@code min-speed} and {@code max-speed}, with a minimum total drop.</p>
 *
 * <p>Legitimate constant-rate descent is excluded: slow-falling and levitation potions,
 * gliding, creative flight, riptide, water/lava, climbing, vehicles, cobwebs (below
 * {@code min-speed}) and honey-block sliding (which requires horizontal collision) are all
 * ignored. Teleports and 1.17 duplicate packets reset the run.</p>
 */
@CheckData(name = "NoFallDescentSpoof", stableKey = "grim.hardened.no_fall_descent_spoof", description = "Constant-rate airborne descent from per-tick velocity reset (GrimAC NoFall)", setback = 8, decay = 0.15)
public class NoFallDescentSpoof extends Check implements PacketReceiveListener {

    private double minSpeed = 0.05;
    private double maxSpeed = 0.75;
    private double dyTolerance = 0.01;
    private int minTicks = 5;
    private double minDrop = 0.4;
    private long maxMoveAgeMs = 250;
    private long flagCooldownMs = 3000;
    private long joinGraceMs = 5000;

    private boolean hasPrev;
    private double prevY;
    private boolean prevOnGround;
    private long prevTime;

    private int runTicks;
    private double runDy;
    private double runStartY;
    private long lastFlagMs;

    public NoFallDescentSpoof(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        boolean onGround = flying.isOnGround();

        if (!flying.hasPositionChanged()) {
            if (onGround) resetRun();
            prevOnGround = onGround;
            return;
        }

        Location pos = flying.getLocation();
        double y = pos.getY();
        long now = System.currentTimeMillis();

        boolean exempt = player.packetStateData.lastPacketWasTeleport
                || player.packetStateData.lastPacketWasOnePointSeventeenDuplicate
                || player.inVehicle()
                || player.isGliding || player.wasGliding
                || player.isFlying || player.wasFlying
                || player.isClimbing
                || player.wasTouchingWater || player.wasTouchingLava
                || player.isRiptidePose
                || player.compensatedEntities.self.hasPotionEffect(PotionTypes.SLOW_FALLING)
                || player.compensatedEntities.self.hasPotionEffect(PotionTypes.LEVITATION)
                || player.getSetbackTeleportUtil().insideUnloadedChunk()
                || now - player.joinTime < joinGraceMs;

        if (!hasPrev) {
            hasPrev = true;
            prevY = y;
            prevOnGround = onGround;
            prevTime = now;
            return;
        }

        double dy = y - prevY;
        boolean bothAir = !onGround && !prevOnGround;
        boolean aged = now - prevTime > maxMoveAgeMs;
        boolean horizontalCollision = flying.isHorizontalCollision();

        if (exempt || !bothAir || aged || horizontalCollision || !Double.isFinite(dy)) {
            resetRun();
        } else if (dy <= -minSpeed && dy >= -maxSpeed) {
            if (runTicks == 0) {
                startRun(dy, prevY);
            } else if (Math.abs(dy - runDy) <= dyTolerance) {
                runTicks++;
                if (runTicks >= minTicks) {
                    double drop = runStartY - y;
                    if (drop >= minDrop && now - lastFlagMs >= flagCooldownMs) {
                        lastFlagMs = now;
                        flagWithSetback(String.format("dy=%.4f ticks=%d drop=%.3f", dy, runTicks, drop));
                    }
                    resetRun();
                }
            } else {
                startRun(dy, prevY);
            }
        } else {
            resetRun();
        }

        prevY = y;
        prevOnGround = onGround;
        prevTime = now;
    }

    private void startRun(double dy, double startY) {
        runTicks = 1;
        runDy = dy;
        runStartY = startY;
    }

    private void resetRun() {
        runTicks = 0;
        runDy = 0.0;
        runStartY = 0.0;
    }

    @Override
    public void onReload(ConfigManager config) {
        minSpeed = config.getDoubleElse(getConfigName() + ".min-speed", 0.05);
        maxSpeed = config.getDoubleElse(getConfigName() + ".max-speed", 0.75);
        dyTolerance = config.getDoubleElse(getConfigName() + ".dy-tolerance", 0.01);
        minTicks = config.getIntElse(getConfigName() + ".min-ticks", 5);
        minDrop = config.getDoubleElse(getConfigName() + ".min-drop", 0.4);
        maxMoveAgeMs = config.getIntElse(getConfigName() + ".max-move-age-ms", 250);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 3000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

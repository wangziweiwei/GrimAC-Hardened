package ac.grim.grimac.checks.impl.groundspoof;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the elytra-based NoFall bypass used by OpenNilore's {@code NoFall}
 * module (and the "Elytra NoFall" trick in other clients).
 *
 * <p>The vanilla server removes fall damage when the player is gliding. The exploit
 * never touches the ground flag in a way {@code NoFall} catches: while falling
 * (fall distance >= 3) the client, at the exact moment it lands locally, sends
 * {@code START_FALL_FLYING} and lifts itself by 0.001 blocks. It then suppresses
 * every {@code onGround = true} movement packet for 3 ticks, and briefly presses
 * jump so {@code ElytraB} (gliding without jump input) stays quiet. On the server
 * the player looks like someone who opened an elytra at ground level and stood
 * still: Y never drops appreciably, and the player is back at the very same
 * height within a short window.</p>
 *
 * <p>A real elytra activation while falling cannot produce that signature: gliding
 * physics either carries the player away (the window expires) or keeps sinking, so
 * the Y coordinate at the next ground packet is clearly below the activation
 * height. Requiring a repeat (two separate falls within the hit window) keeps a
 * one-off low-altitude elytra open from ever flagging.</p>
 *
 * <p>This complements {@code ElytraF} (started gliding while already flagged on
 * ground) and {@code NoFall} (on-ground flag packets with no position): neither
 * looks at a legitimate-looking airborne activation followed by an immediate
 * landing at the same height.</p>
 */
@CheckData(name = "ElytraNoFall", stableKey = "grim.hardened.elytra_no_fall", description = "Opened an elytra while falling and landed at the same height", setback = 8, decay = 0.15)
public class ElytraNoFall extends Check implements PacketReceiveListener {

    private double minFallSpeed = 0.35;
    private double maxNetY = 0.06;
    private double maxDrop = 0.10;
    private long maxWindowMs = 1200;
    private long maxMoveAgeMs = 250;
    private int minHits = 2;
    private long hitWindowMs = 12000;
    private long flagCooldownMs = 3000;
    private long joinGraceMs = 5000;

    private boolean hasPos;
    private double lastY;
    private long lastMoveMs;
    private double lastDy;
    private long lastDyMs;
    private boolean lastOnGround;

    private boolean pending;
    private long glideAt;
    private boolean hasBaseline;
    private double baselineY;
    private double minY;

    private int hits;
    private long hitsStart;
    private long lastFlagMs;

    public ElytraNoFall(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            handleMove(event);
            return;
        }

        if (event.getPacketType() != PacketType.Play.Client.ENTITY_ACTION) {
            return;
        }
        if (player.getClientVersion().isOlderThan(ClientVersion.V_1_9)) {
            return;
        }

        WrapperPlayClientEntityAction action = new WrapperPlayClientEntityAction(event);
        if (action.getAction() != WrapperPlayClientEntityAction.Action.START_FLYING_WITH_ELYTRA) {
            return;
        }

        long now = System.currentTimeMillis();
        if (!canCheck(now)) {
            pending = false;
            return;
        }
        if (pending) {
            return;
        }
        if (!hasPos || now - lastMoveMs > maxMoveAgeMs || lastOnGround) {
            return;
        }
        if (lastDy > -minFallSpeed || now - lastDyMs > maxMoveAgeMs) {
            return;
        }

        // The client just claimed to be falling quickly and opened an elytra.
        // baselineY is taken from the first position packet sent after the
        // activation (the 0.001 lift applied at landing); until then lastY is
        // only a fallback.
        pending = true;
        glideAt = now;
        hasBaseline = false;
        baselineY = lastY;
        minY = lastY;
    }

    private void handleMove(PacketReceiveEvent event) {
        if (player.packetStateData.lastPacketWasTeleport) {
            pending = false;
            hasPos = false;
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        long now = System.currentTimeMillis();
        boolean onGround = flying.isOnGround();

        if (flying.hasPositionChanged()) {
            Location loc = flying.getLocation();
            double y = loc.getY();
            if (hasPos) {
                long dt = now - lastMoveMs;
                if (dt > 0 && dt <= maxMoveAgeMs) {
                    lastDy = y - lastY;
                    lastDyMs = now;
                } else {
                    lastDy = 0.0;
                    lastDyMs = 0L;
                }
            }
            lastY = y;
            hasPos = true;
            lastMoveMs = now;
        }

        if (pending) {
            if (now - glideAt > maxWindowMs || !canCheck(now)) {
                pending = false;
                return;
            }
            if (flying.hasPositionChanged()) {
                if (!hasBaseline) {
                    hasBaseline = true;
                    baselineY = lastY;
                    minY = lastY;
                } else {
                    minY = Math.min(minY, lastY);
                }
            }
            if (onGround) {
                pending = false;
                long duration = now - glideAt;
                double landingY = lastY;
                boolean sameHeight = Math.abs(landingY - baselineY) <= maxNetY;
                boolean neverFell = minY >= baselineY - maxDrop;
                if (sameHeight && neverFell) {
                    recordHit(now, duration, landingY, baselineY);
                } else {
                    reward();
                }
            }
        }

        lastOnGround = onGround;
    }

    private void recordHit(long now, long duration, double landingY, double openY) {
        if (hitsStart == 0L || now - hitsStart > hitWindowMs) {
            hitsStart = now;
            hits = 0;
        }
        if (++hits < minHits) {
            return;
        }
        if (now - lastFlagMs < flagCooldownMs) {
            return;
        }
        hits = 0;
        hitsStart = now;
        lastFlagMs = now;
        flagWithSetback(String.format("open=%.3f land=%.3f dur=%dms", openY, landingY, duration));
    }

    private boolean canCheck(long now) {
        return now - player.joinTime >= joinGraceMs
                && player.gamemode != GameMode.SPECTATOR
                && player.gamemode != GameMode.CREATIVE
                && !player.inVehicle()
                && !player.compensatedEntities.self.isDead;
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        minFallSpeed = config.getDoubleElse(prefix + "min-fall-speed", 0.35);
        maxNetY = config.getDoubleElse(prefix + "max-net-y", 0.06);
        maxDrop = config.getDoubleElse(prefix + "max-drop", 0.10);
        maxWindowMs = config.getIntElse(prefix + "max-window-ms", 1200);
        maxMoveAgeMs = config.getIntElse(prefix + "max-move-age-ms", 250);
        minHits = config.getIntElse(prefix + "min-hits", 2);
        hitWindowMs = config.getIntElse(prefix + "hit-window-ms", 12000);
        flagCooldownMs = config.getIntElse(prefix + "flag-cooldown-ms", 3000);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
    }
}

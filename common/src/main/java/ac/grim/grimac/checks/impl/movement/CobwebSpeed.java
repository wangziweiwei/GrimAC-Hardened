package ac.grim.grimac.checks.impl.movement;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects horizontal movement inside cobwebs above the 1.8 drag limit.
 *
 * <p>Open report #3039: a client breaks the cobweb it is standing in with block-dig packets
 * paced under Grim's fast-break limits, so the server removes the web before the movement is
 * predicted, and the player crosses a web patch at walking or sprinting speed with no flags.
 * The break-packet pacing can be made to look legal; the resulting horizontal speed cannot.
 *
 * <p>1.8 cobweb physics multiply each horizontal axis by 0.25 every tick, and the web's
 * movement multiplier is applied while any part of the player's bounding box intersects the
 * block. A sprinting player therefore moves at most {@code 0.2875 * 0.25 = 0.072} blocks per
 * tick inside a web. Sampling both the feet block and the torso block means we only judge a
 * player whose body is genuinely inside the web; the middle of the bounding box is the most
 * conservative sample. The threshold is twice the physical maximum, and a run of several ticks
 * is required, so a single stale block state or a knockback tick cannot flag.
 *
 * <p>Guards: flight, gliding, climbing, vehicles, creative/spectator and the damage window
 * (knockback still moves 0.1/tick inside a web, and an explosion more) are skipped, as are the
 * first seconds after join while the chunk is still arriving.
 */
@CheckData(name = "CobwebSpeed", stableKey = "grim.hardened.cobweb_speed", description = "Horizontal speed inside cobwebs above the 1.8 drag limit", setback = 10, decay = 0.1)
public class CobwebSpeed extends Check implements PacketReceiveListener {

    private double maxSpeed;
    private int requiredTicks;
    private long joinGraceMs;
    private long damageGraceMs;

    private boolean hasLast;
    private double lastX, lastY, lastZ;

    private int fastTicks;
    private long lastFlagMs;

    public CobwebSpeed(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);

        if (!flying.hasPositionChanged() || player.packetStateData.lastPacketWasTeleport) {
            hasLast = false;
            fastTicks = 0;
            return;
        }

        double x = flying.getLocation().getX();
        double y = flying.getLocation().getY();
        double z = flying.getLocation().getZ();

        if (!hasLast) {
            hasLast = true;
            lastX = x;
            lastY = y;
            lastZ = z;
            return;
        }

        double dx = x - lastX;
        double dz = z - lastZ;
        lastX = x;
        lastY = y;
        lastZ = z;

        if (player.gamemode == GameMode.SPECTATOR || player.gamemode == GameMode.CREATIVE
                || player.inVehicle() || player.isGliding || player.isClimbing || player.isFlying) {
            fastTicks = 0;
            return;
        }

        long now = System.currentTimeMillis();
        if (now - player.joinTime < joinGraceMs || now - player.lastDamageTakenMs <= damageGraceMs) {
            fastTicks = 0;
            return;
        }

        // Feet block and torso block: the bounding box is 0.6 wide and 1.8 tall, so these two
        // samples are inside it for every pose.
        boolean inWeb = isCobweb(x, y + 0.5, z) || isCobweb(x, y + 1.2, z);
        if (!inWeb) {
            fastTicks = 0;
            return;
        }

        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > maxSpeed) {
            fastTicks++;
        } else {
            fastTicks = 0;
            return;
        }

        if (fastTicks >= requiredTicks && now - lastFlagMs >= 1000L) {
            String verbose = String.format("%.3f blocks/tick in web at %.2f,%.2f,%.2f (%.1f b/s)",
                    horizontal, x, y, z, horizontal * 20.0);
            if (flag(verbose)) {
                fastTicks = 0;
                lastFlagMs = now;
            }
        }
    }

    private boolean isCobweb(double x, double y, double z) {
        return player.compensatedWorld.getBlockType(x, y, z) == StateTypes.COBWEB;
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        maxSpeed = config.getDoubleElse(prefix + "max-speed", 0.15);
        requiredTicks = config.getIntElse(prefix + "required-ticks", 4);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
        damageGraceMs = config.getIntElse(prefix + "damage-grace-ms", 1500);
    }
}

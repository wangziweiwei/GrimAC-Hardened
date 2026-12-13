package ac.grim.grimac.checks.impl.groundspoof;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the packet-critical hit sequence used by NightX (Augustus fork) "Criticals"
 * mode Packet/MiniJump, Vapa PVP {@code Criticals Mode=Packet} and the LiquidBounce
 * Criticals "Packet" mode.
 *
 * <p>Minecraft only awards a critical hit when {@code fallDistance > 0} on the server.
 * Those clients therefore rewrite a short run of position packets with sub-jump
 * vertical steps while keeping the horizontal coordinates frozen:
 *
 * <pre>
 *   y + 0.0625 (onGround = true)
 *   y + 0.0015 (onGround = false)
 *   y + 0.0140 (onGround = false)
 *   y + 0.0015 (onGround = false)
 * </pre>
 *
 * <p>A vanilla client cannot produce that. Standing on a block means {@code onGround}
 * stays true and the Y coordinate does not move at all; a real jump starts at
 * {@code 0.42} and always carries horizontal movement unless the player is jumping
 * straight up, which never reports {@code onGround = true} while rising. Server-side
 * teleports, pistons and setbacks are excluded through {@code lastPacketWasTeleport}.
 *
 * <p>This complements {@link ac.grim.grimac.checks.impl.misc.MicroYOffset}, which only
 * looks at sub-micrometre steps while airborne, and {@code NoFall}, which only looks at
 * ground-flagged packets that carry no position at all.
 */
@CheckData(name = "GroundRiseCriticals", stableKey = "grim.hardened.ground_rise_criticals", description = "Sub-jump upward steps while flagged on ground (packet criticals)", setback = 8, decay = 0.15)
public class GroundRiseCriticals extends Check implements PacketReceiveListener {

    private double minRise;
    private double maxRise;
    private double maxHorizontal;
    private int requiredMicro;
    private long windowMs;
    private long flagCooldownMs;
    private long joinGraceMs;

    private double prevX, prevY, prevZ;
    private boolean hasPrev;
    private int micro;
    private int rises;
    private long windowStart;
    private long lastFlagMs;

    public GroundRiseCriticals(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }

        if (System.currentTimeMillis() - player.joinTime < joinGraceMs) {
            reset();
            return;
        }

        // Server teleports legitimately move the player; the packet after one is not ours.
        if (player.packetStateData.lastPacketWasTeleport) {
            reset();
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) {
            return;
        }

        Location pos = flying.getLocation();
        double x = pos.getX();
        double y = pos.getY();
        double z = pos.getZ();

        if (!hasPrev) {
            setPrev(x, y, z);
            return;
        }

        double dx = x - prevX;
        double dy = y - prevY;
        double dz = z - prevZ;
        double horizontal = Math.hypot(dx, dz);

        // Anything that actually moves the player resets the burst: real movement has
        // horizontal displacement, real jumps and falls exceed maxRise, teleports are
        // filtered above. What remains is a stationary stack of tiny vertical steps.
        if (horizontal > maxHorizontal || Math.abs(dy) > maxRise) {
            reset();
            setPrev(x, y, z);
            return;
        }

        if (dy != 0.0) {
            long now = System.currentTimeMillis();
            if (windowStart == 0L || now - windowStart > windowMs) {
                windowStart = now;
                micro = 0;
                rises = 0;
            }

            micro++;
            // Rising while the client claims to stand on a block is physically impossible.
            if (flying.isOnGround() && dy > minRise) {
                rises++;
            }

            if (micro >= requiredMicro && rises >= 1 && now - lastFlagMs > flagCooldownMs) {
                if (flag("micro=" + micro + ", groundRises=" + rises
                        + ", dy=" + String.format("%.4f", dy))) {
                    lastFlagMs = now;
                    reset();
                }
            }
        }

        setPrev(x, y, z);
    }

    private void setPrev(double x, double y, double z) {
        prevX = x;
        prevY = y;
        prevZ = z;
        hasPrev = true;
    }

    private void reset() {
        hasPrev = false;
        micro = 0;
        rises = 0;
        windowStart = 0L;
    }

    @Override
    public void onReload(ConfigManager config) {
        minRise = config.getDoubleElse(getConfigName() + ".min-rise", 0.003);
        maxRise = config.getDoubleElse(getConfigName() + ".max-rise", 0.12);
        maxHorizontal = config.getDoubleElse(getConfigName() + ".max-horizontal", 0.003);
        requiredMicro = config.getIntElse(getConfigName() + ".required-micro", 3);
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 400);
        flagCooldownMs = config.getIntElse(getConfigName() + ".flag-cooldown-ms", 2000);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

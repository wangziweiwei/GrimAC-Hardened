package ac.grim.grimac.checks.impl.movement;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects clients that send a real use-item packet only to fake the slowdown
 * state, then move at full speed while the server still thinks the use is
 * active.
 *
 * <p>This is the {@code GrimSpeed} module of acault: it opens a prediction with
 * a genuine {@code ServerboundUseItemPacket} (bow, crossbow, shield or any food)
 * so the server enters the "using item" branch, keeps the use alive for
 * {@code BowInterval} ticks, releases it, and repeats. The point is not the
 * item itself - it is that the server's {@code isSlowedByUsingItem()} flag is
 * set for a player who never actually slows down.
 *
 * <p>{@code NoSlow} already catches this through the prediction offset, but
 * only when the prediction for that tick is intact. A client that combines the
 * fake use with a position freeze (see {@code NoC03}) starves the prediction of
 * movement data, and the offset never appears. The direct flag - the server
 * believes a use is active, the player is marked as sprinting, and the observed
 * horizontal velocity is above what a slowed player can reach - survives that,
 * because it needs no prediction at all.
 *
 * <p>Vanilla numbers for 1.8: walking speed is 0.2158 and sprinting 0.2873
 * blocks/tick; the use-item multiplier is 0.2, so a genuinely slowed player
 * stays around 0.043-0.057. The default threshold of 0.15 sits comfortably
 * between the two, and the damage grace keeps knockback from tripping it.
 */
@CheckData(name = "SprintWhileUsing", stableKey = "grim.hardened.sprint_while_using", description = "Full-speed sprint while the server believes an item use is active", setback = 5, decay = 0.1)
public class SprintWhileUsing extends Check implements PacketReceiveListener {

    private double minSpeed = 0.15;
    private int minTicks = 3;
    private long damageGraceMs = 1200;
    private long joinGraceMs = 5000;

    private int ticks;

    public SprintWhileUsing(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) return;

        long now = System.currentTimeMillis();

        if (now - player.joinTime < joinGraceMs
                || !player.packetStateData.isSlowedByUsingItem()
                || !player.isSprinting
                || player.isGliding
                || player.gamemode == GameMode.CREATIVE
                || player.gamemode == GameMode.SPECTATOR
                || now - player.lastDamageTakenMs <= damageGraceMs) {
            ticks = 0;
            return;
        }

        double speed = Math.hypot(player.clientVelocity.getX(), player.clientVelocity.getZ());

        if (speed <= minSpeed) {
            ticks = 0;
            reward();
            return;
        }

        if (++ticks >= minTicks) {
            ticks = 0;
            flagWithSetback(String.format("speed=%.3f while using item", speed));
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        minSpeed = config.getDoubleElse(getConfigName() + ".min-speed", 0.15);
        minTicks = config.getIntElse(getConfigName() + ".min-ticks", 3);
        damageGraceMs = config.getIntElse(getConfigName() + ".damage-grace-ms", 1200);
        joinGraceMs = config.getIntElse(getConfigName() + ".join-grace-ms", 5000);
    }
}

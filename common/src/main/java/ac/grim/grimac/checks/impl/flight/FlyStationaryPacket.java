package ac.grim.grimac.checks.impl.flight;

import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PostPredictionListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.PredictionComplete;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the "swallow knockback + fly" trick used by SuperbounceCRK's GrimFly and
 * several 1.8 movement scripts.
 *
 * The client sends an extra standing-still C03 packet (ground only, no position,
 * no rotation) every tick from a POST-motion hook, while its real movement packet
 * carries the script-applied velocity. Vanilla emits at most one flying packet per
 * tick and never pairs a stationary packet with a moving packet in the same tick.
 *
 * Server-side signature: within one tick we observe BOTH a position-changing
 * flying packet and a stationary (no position, no rotation) flying packet. When
 * that pattern repeats across ticks while the player is airborne, it is a flight
 * script, not a legitimate client.
 */
@CheckData(name = "FlyStationaryPacket", stableKey = "grim.hardened.fly_stationary_packet", description = "Stationary packet paired with movement while flying", setback = 6, decay = 0.15)
public class FlyStationaryPacket extends Check implements PostPredictionListener, PacketReceiveListener{

    private int minPairs;
    private int minAirTicks;

    private boolean stationaryThisTick;
    private boolean movingThisTick;
    private int pairTicks;
    private int airTicks;

    public FlyStationaryPacket(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_FLYING
                && event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION
                && event.getPacketType() != PacketType.Play.Client.PLAYER_ROTATION
                && event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        boolean stationary = !flying.hasPositionChanged() && !flying.hasRotationChanged();
        if (stationary) {
            stationaryThisTick = true;
        } else if (flying.hasPositionChanged()) {
            movingThisTick = true;
        }
    }

    @Override
    public void onPredictionComplete(PredictionComplete predictionComplete) {
        if (!predictionComplete.isChecked() || predictionComplete.getData().isTeleport()) {
            clearTick();
            return;
        }

        boolean airborne = !player.onGround;

        if (stationaryThisTick && movingThisTick) {
            pairTicks++;
            if (airborne) airTicks++;
        } else {
            pairTicks = Math.max(0, pairTicks - 1);
            if (!airborne) airTicks = Math.max(0, airTicks - 1);
        }

        if (pairTicks >= minPairs && airTicks >= minAirTicks) {
            if (flagWithSetback("pair-ticks=" + pairTicks + ", air=" + airTicks)) {
                pairTicks = 0;
                airTicks = 0;
            }
        } else {
            reward();
        }

        clearTick();
    }

    private void clearTick() {
        stationaryThisTick = false;
        movingThisTick = false;
    }

    @Override
    public void onReload(ConfigManager config) {
        minPairs = config.getIntElse(getConfigName() + ".min-pairs", 3);
        minAirTicks = config.getIntElse(getConfigName() + ".min-air-ticks", 2);
    }
}

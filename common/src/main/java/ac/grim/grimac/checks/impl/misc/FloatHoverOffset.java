package ac.grim.grimac.checks.impl.misc;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

/**
 * Detects the "+0.001 hover" NoSlow used by Leader Lite ({@code NoSlow:
 * Food/Bow - Float}) and the float manager shared by its forks.
 *
 * When the player is about to land while eating or drawing a bow, the module
 * rewrites the outgoing Y to {@code posY + 0.001} every tick. That single
 * millimetre keeps the client a hair above the ground, so the landing
 * (and the ground slowdown that comes with item use) never happens, while the
 * server keeps receiving perfectly plausible movement.
 *
 * No Minecraft physics path produces an exact +0.001 step: jumps add 0.42,
 * gravity removes 0.0784 per tick, and collision snapping yields zero. The
 * value is also deliberately not a multiple of the 1/4096 quantisation used by
 * pre-1.9 protocol conversion, so it cannot appear as a rounding artefact. Two
 * consecutive occurrences on a moving player are therefore a rewrite, not
 * physics. The check ignores teleports and stationary players to avoid
 * interacting with server corrections and standing-still resyncs.
 */
@CheckData(name = "FloatHoverOffset", stableKey = "grim.hardened.float_hover_offset", description = "Exact +0.001 Y step used to hover above the ground (float NoSlow)", setback = 6, decay = 0.15)
public class FloatHoverOffset extends Check implements PacketReceiveListener {

    private double targetOffset = 0.001;
    private double tolerance = 3.0E-5;
    private int requiredHits = 2;
    private double minHorizontal = 0.02;

    private double lastY = Double.NaN;
    private double lastX = Double.NaN;
    private double lastZ = Double.NaN;
    private int hits;

    public FloatHoverOffset(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION
                && event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            return;
        }

        if (player.packetStateData.lastPacketWasTeleport) {
            reset();
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) return;

        double x = flying.getLocation().getX();
        double y = flying.getLocation().getY();
        double z = flying.getLocation().getZ();

        if (!Double.isNaN(lastY)) {
            double dy = y - lastY;
            double horizontal = Math.hypot(x - lastX, z - lastZ);

            if (dy > 0 && Math.abs(dy - targetOffset) <= tolerance && horizontal >= minHorizontal) {
                if (++hits >= requiredHits) {
                    flagWithSetback("dy=" + String.format("%.5f", dy) + ", h=" + String.format("%.3f", horizontal));
                    hits = 0;
                }
            } else {
                hits = 0;
            }
        }

        lastX = x;
        lastY = y;
        lastZ = z;
    }

    private void reset() {
        lastX = Double.NaN;
        lastY = Double.NaN;
        lastZ = Double.NaN;
        hits = 0;
    }

    @Override
    public void onReload(ConfigManager config) {
        targetOffset = config.getDoubleElse(getConfigName() + ".target-offset", 0.001);
        tolerance = config.getDoubleElse(getConfigName() + ".tolerance", 3.0E-5);
        requiredHits = config.getIntElse(getConfigName() + ".required-hits", 2);
        minHorizontal = config.getDoubleElse(getConfigName() + ".min-horizontal", 0.02);
    }
}

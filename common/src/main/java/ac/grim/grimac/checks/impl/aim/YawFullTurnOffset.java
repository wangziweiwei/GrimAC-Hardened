package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.RotationListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.RotationUpdate;

/**
 * Detects the {@code AimModulo360} disabler shipped in Sigma-Modern's Disabler
 * ({@code GrimDisablerState.move}).
 *
 * That module rewrites the outgoing yaw of every movement packet as
 * {@code yaw + moduloCount * 360} while {@code moduloCount} walks 0, 5, 10 ... 95
 * and wraps. The direction on the wire is unchanged - 1800 degrees is the same
 * heading as 0 - but the raw float that Grim compares is not, which defeats any
 * check written as "the reported look did not change" (Grim's own
 * {@code AimDuplicateLook} compares the two floats for equality).
 *
 * No mouse can do this. A full turn needs roughly four thousand counts; a tick
 * covers at most a few hundred, and the largest credible flick is well under
 * 300 degrees. Requiring the jump to be an integer number of turns (within a
 * tolerance that absorbs float rounding) means a genuine fast spin - which lands
 * on an arbitrary angle - cannot match, while the injected offset lands exactly
 * on 1800, 3600 and so on. Two such jumps inside three seconds is the signature;
 * vanilla produces none in a lifetime.
 *
 * The stock {@code AimModulo360} check only looks at single turns and only while
 * the reported yaw itself is inside +-360, so an offset of five turns lands far
 * outside its window and never trips it. This check deliberately starts at two
 * turns so the two divide the space instead of duplicating each other.
 */
@CheckData(name = "YawFullTurnOffset", stableKey = "grim.hardened.yaw_full_turn_offset", description = "Reported yaw jumps by a whole number of turns in one packet", setback = 4, decay = 0.15)
public class YawFullTurnOffset extends Check implements RotationListener {

    private double minJump = 600.0;
    private double tolerance = 15.0;
    private double maxPitchDelta = 15.0;
    private int required = 2;
    private long resetMs = 3000;

    private int hits;
    private long lastHit;

    public YawFullTurnOffset(GrimPlayer player) {
        super(player);
    }

    @Override
    public void process(RotationUpdate rotationUpdate) {
        if (player.packetStateData.lastPacketWasTeleport
                || player.compensatedEntities.self.getRiding() != null) {
            hits = 0;
            return;
        }

        double delta = Math.abs((double) rotationUpdate.deltaYaw());
        double pitchDelta = Math.abs((double) rotationUpdate.deltaPitch());

        if (delta < minJump || pitchDelta > maxPitchDelta) {
            hits = 0;
            return;
        }

        double turns = Math.rint(delta / 360.0);
        if (turns < 1.0 || Math.abs(delta - turns * 360.0) > tolerance) {
            hits = 0;
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastHit > resetMs) {
            hits = 0;
        }
        lastHit = now;

        if (++hits < required) {
            return;
        }

        hits = 0;
        flag("dyaw=" + delta + " turns=" + (int) turns);
    }

    @Override
    public void onReload(ConfigManager config) {
        minJump = config.getIntElse(getConfigName() + ".min-jump", 600);
        tolerance = config.getIntElse(getConfigName() + ".tolerance", 15);
        maxPitchDelta = config.getIntElse(getConfigName() + ".max-pitch-delta", 15);
        required = config.getIntElse(getConfigName() + ".required", 2);
        resetMs = config.getIntElse(getConfigName() + ".reset-ms", 3000);
    }
}

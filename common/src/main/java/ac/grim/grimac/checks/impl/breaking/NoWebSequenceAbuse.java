package ac.grim.grimac.checks.impl.breaking;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.BlockBreakListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockBreak;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.util.Vector3i;

/**
 * Detects the fake digging sequence used by LiquidBounce / PojavBounce
 * "NoWebGrim2365". To walk through cobwebs without the slow effect, the client
 * sends START_DESTROY_BLOCK, ABORT_DESTROY_BLOCK and STOP_DESTROY_BLOCK for the
 * same position back-to-back in a single tick, purely to trick BadPacketsX. A
 * genuine dig never emits START -> CANCELLED -> FINISHED for one block within a
 * few milliseconds; the client would have to break and re-target the block.
 *
 * Server-side signature: all three digging actions for the identical position
 * arriving inside a very short window, with no damage progress in between.
 */
@CheckData(name = "NoWebSequenceAbuse", stableKey = "grim.hardened.no_web_sequence_abuse", description = "Instant start-abort-finish digging sequence (NoWeb)", setback = 5, decay = 0.15)
public class NoWebSequenceAbuse extends Check implements BlockBreakListener {

    private long maxSequenceMs;
    private int minBuffer;

    private Vector3i lastStartPos;
    private long lastStartMs;
    private boolean cancelledAfterStart;
    private int buffer;

    public NoWebSequenceAbuse(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onBlockBreak(BlockBreak blockBreak) {
        long now = System.currentTimeMillis();
        Vector3i pos = blockBreak.position;

        if (blockBreak.action == DiggingAction.START_DIGGING) {
            lastStartPos = pos;
            lastStartMs = now;
            cancelledAfterStart = false;
            return;
        }

        if (lastStartPos == null || !lastStartPos.equals(pos)) return;
        if (now - lastStartMs > maxSequenceMs) {
            lastStartPos = null;
            cancelledAfterStart = false;
            return;
        }

        if (blockBreak.action == DiggingAction.CANCELLED_DIGGING) {
            cancelledAfterStart = true;
        } else if (blockBreak.action == DiggingAction.FINISHED_DIGGING && cancelledAfterStart) {
            if (++buffer >= minBuffer) {
                flagWithSetback("start-cancel-finish in " + (now - lastStartMs) + "ms");
                buffer = 0;
                if (shouldModifyPackets()) blockBreak.cancel();
            }
            lastStartPos = null;
            cancelledAfterStart = false;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxSequenceMs = config.getIntElse(getConfigName() + ".max-sequence-ms", 80);
        minBuffer = config.getIntElse(getConfigName() + ".min-buffer", 2);
    }
}

package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;

/**
 * Detects the "start a use, abort it a moment later, start it again" loop that
 * every Grim-specific NoSlow disabler in the wild is built on.
 *
 * <p>The three shapes seen in LiquidBounce forks ({@code GrimNoSlow: Drop /
 * Half / NoC0F} in acault, the same set in BMWClient) all do the same thing:
 * they keep the server in a state where it believes an item use just ended, so
 * that {@code isSlowedByUsingItem()} is false for the tick the player actually
 * sprints through. They differ only in how the use is terminated:
 *
 * <ul>
 *   <li>{@code Drop} - {@code stopUsingItem()} once the stack count is above
 *       one, which the client serialises as RELEASE_USE_ITEM;</li>
 *   <li>{@code NoC0F} - cancel the release packet, swap hands instead, then
 *       release through the swap;</li>
 *   <li>{@code Half} - keep the use alive but re-enter it every third tick.</li>
 * </ul>
 *
 * <p>Vanilla ends a use in one of two ways and never immediately restarts it:
 * the player releases the button, or the stack runs out. Eating a golden apple,
 * letting go, and eating another one straight away is possible but leaves the
 * normal 32-tick gap between the two uses. What has no vanilla cause is a
 * chain of uses each terminated within a couple of ticks by a release or a
 * hand swap, repeated. One hand swap during a use is also completely normal
 * (players swap to an offhand totem), so a single hit is never enough: the
 * check requires {@code min-cycles} of them inside {@code reset-ms}.
 */
@CheckData(name = "ItemUseAbortCycle", stableKey = "grim.hardened.item_use_abort_cycle", description = "Use-item aborted by release/hand swap and restarted in a loop (Grim NoSlow disabler)", setback = 6, decay = 0.15)
public class ItemUseAbortCycle extends Check implements PacketReceiveListener {

    private long abortWindowMs = 250;
    private long restartWindowMs = 900;
    private int minCycles = 4;
    private long resetMs = 10000;
    private boolean swapCountsImmediately = true;

    private long lastUse;
    private long lastAbort;
    private int cycles;
    private long cycleStart;

    public ItemUseAbortCycle(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        long now = System.currentTimeMillis();

        // Any packet clears a stale cycle so a long idle period cannot carry
        // counts into the next burst.
        if (cycleStart != 0L && now - cycleStart > resetMs) {
            cycles = 0;
            cycleStart = 0L;
        }

        boolean useItem = event.getPacketType() == PacketType.Play.Client.USE_ITEM;
        if (!useItem && event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            // 1.8 and older encode "use held item" as a placement with face OTHER.
            useItem = new WrapperPlayClientPlayerBlockPlacement(event).getFace() == BlockFace.OTHER;
        }

        if (useItem) {
            // A use that follows a fresh abort closes one loop iteration. The
            // window is generous because the client needs a tick to re-enter.
            if (lastAbort != 0L && now - lastAbort <= restartWindowMs) {
                if (cycleStart == 0L || now - cycleStart > resetMs) {
                    cycleStart = now;
                    cycles = 0;
                }
                cycles++;
                if (cycles >= minCycles) {
                    cycles = 0;
                    cycleStart = now;
                    flagWithSetback("cycles=" + minCycles + "/" + resetMs + "ms");
                }
            }
            lastUse = now;
            return;
        }

        if (event.getPacketType() != PacketType.Play.Client.PLAYER_DIGGING) return;

        DiggingAction action = new WrapperPlayClientPlayerDigging(event).getAction();
        boolean release = action == DiggingAction.RELEASE_USE_ITEM;
        boolean swap = action == DiggingAction.SWAP_ITEM_WITH_OFFHAND;

        if (!release && !swap) return;
        if (lastUse == 0L) return;

        long sinceUse = now - lastUse;
        lastUse = 0L;
        if (sinceUse > abortWindowMs) return;

        // A hand swap mid-use is the NoC0F signature: vanilla never swaps hands
        // to terminate an eat, and the swap is what hides the missing release.
        if (swap && swapCountsImmediately && player.isSprinting) {
            if (cycleStart == 0L || now - cycleStart > resetMs) {
                cycleStart = now;
                cycles = 0;
            }
            cycles++;
            if (cycles >= minCycles) {
                cycles = 0;
                cycleStart = now;
                flagWithSetback("swap-abort " + sinceUse + "ms after use while sprinting");
                return;
            }
        }

        lastAbort = now;
    }

    @Override
    public void onReload(ConfigManager config) {
        abortWindowMs = config.getIntElse(getConfigName() + ".abort-window-ms", 250);
        restartWindowMs = config.getIntElse(getConfigName() + ".restart-window-ms", 900);
        minCycles = config.getIntElse(getConfigName() + ".min-cycles", 4);
        resetMs = config.getIntElse(getConfigName() + ".reset-ms", 10000);
        swapCountsImmediately = config.getBooleanElse(getConfigName() + ".swap-counts-immediately", true);
    }
}

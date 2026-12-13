package ac.grim.grimac.checks.impl.badpackets;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientHeldItemChange;

/**
 * Detects the "swap away and swap back" held-slot burst used to reset the
 * server-side item-use / blocking state (Leader Lite {@code NoSlow: Prediction},
 * {@code NoSlow: BlinkSemi}, {@code Disabler: C09}, Nattalie's high-C09 fix,
 * and the Astolfo C09 modes they were ported from).
 *
 * The trick is always the same shape: while the player is blocking or eating,
 * the client fires a short burst of hotbar switches - to a second sword, to a
 * filler slot, then back to the original slot - inside one or two ticks. The
 * server sees the use state torn down and rebuilt, the slowdown is never
 * applied, and because the final slot equals the first one the player "never
 * switched" from the outside.
 *
 * Vanilla sends exactly one HELD_ITEM_CHANGE per switch, and a player scrolling
 * the wheel cannot produce three switches inside 200 ms that end on the slot
 * they started from. Requiring the return-to-origin plus a full burst keeps
 * ordinary hotbar fumbling out of the check; two consecutive bursts are needed
 * before flagging, which is still reached within a second by every module above.
 */
@CheckData(name = "HeldSlotBurstCycle", stableKey = "grim.hardened.held_slot_burst_cycle", description = "Burst of hotbar switches that returns to the origin slot (use-state reset)", setback = 6, decay = 0.15)
public class HeldSlotBurstCycle extends Check implements PacketReceiveListener {

    private long windowMs = 200;
    private int minChanges = 3;
    private int minBursts = 2;

    private long lastChange;
    private int count;
    private int firstSlot;
    private int bursts;

    public HeldSlotBurstCycle(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.HELD_ITEM_CHANGE) return;

        int slot = new WrapperPlayClientHeldItemChange(event).getSlot();
        long now = System.currentTimeMillis();

        if (lastChange != 0L && now - lastChange <= windowMs) {
            count++;
        } else {
            count = 1;
            firstSlot = slot;
        }
        lastChange = now;

        if (count < minChanges) return;

        // Three or more switches that end where they started: the use state was
        // torn down and rebuilt, not changed by a player.
        if (slot != firstSlot) {
            if (count > 16) count = 0;
            return;
        }

        count = 0;
        if (++bursts >= minBursts) {
            bursts = 0;
            flagWithSetback("switches=" + minChanges + " in " + windowMs + "ms, slot=" + slot);
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 200);
        minChanges = config.getIntElse(getConfigName() + ".min-changes", 3);
        minBursts = config.getIntElse(getConfigName() + ".min-bursts", 2);
    }
}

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
 * Detects the two-packet "swap away and immediately back" used by BetterMyau's
 * NoSlow {@code GRIM} / {@code SWITCH_ITEM} / {@code UPDATED_NCP} /
 * {@code BLOCKS_MC} / {@code OLD_INTAVE} modes and their xw/AirClient ancestors.
 *
 * Those modes fire {@code C09(slot + 1)} and {@code C09(slot)} in the same
 * tick to tear down the server's item-use state without ever leaving the slot.
 * {@link HeldSlotBurstCycle} only covers the three-or-more variant (Leader's
 * {@code Prediction}, BetterMyau's {@code GRIM_NEW}); a plain round trip stays
 * below its {@code min-changes} and is invisible to it.
 *
 * Vanilla sends exactly one HELD_ITEM_CHANGE per slot change, and a human hand
 * cannot produce two of them inside {@code max-gap-ms} - even a mouse wheel
 * click is separated by tens of milliseconds. The pair must also return to the
 * slot it started from, which rules out a real scroll or number-key switch.
 */
@CheckData(name = "HeldSlotRoundTripCycle", stableKey = "grim.hardened.held_slot_round_trip_cycle", description = "Two hotbar switches inside one tick returning to the origin slot (use-state reset)", setback = 6, decay = 0.15)
public class HeldSlotRoundTripCycle extends Check implements PacketReceiveListener {

    private long maxGapMs = 15;
    private int minCycles = 3;
    private long resetMs = 3000;

    private long lastChange;
    private int lastSlot = -1;
    private int originSlot = -1;
    private int cycles;
    private long lastCycle;

    public HeldSlotRoundTripCycle(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.HELD_ITEM_CHANGE) return;

        int slot = new WrapperPlayClientHeldItemChange(event).getSlot();
        long now = System.currentTimeMillis();

        if (lastSlot >= 0 && now - lastChange <= maxGapMs) {
            if (slot == originSlot) {
                // A -> B -> A inside a few milliseconds: the slot never actually changed.
                lastSlot = -1;
                originSlot = -1;

                if (now - lastCycle > resetMs) cycles = 0;
                cycles++;
                lastCycle = now;

                if (cycles >= minCycles) {
                    cycles = 0;
                    flagWithSetback("round-trip to slot " + slot + " x" + minCycles);
                }
                return;
            }
            // A -> B -> C: a longer burst, handled by HeldSlotBurstCycle.
            originSlot = lastSlot;
        } else {
            originSlot = lastSlot;
        }

        lastSlot = slot;
        lastChange = now;
    }

    @Override
    public void onReload(ConfigManager config) {
        maxGapMs = config.getIntElse(getConfigName() + ".max-gap-ms", 15);
        minCycles = config.getIntElse(getConfigName() + ".min-cycles", 3);
        resetMs = config.getIntElse(getConfigName() + ".reset-ms", 3000);
    }
}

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
 * Detects the intermediate-slot walk emitted by Lyasim's Disabler "ACA Fast Switch".
 *
 * <p>When the player switches from slot A to slot B with {@code |A - B| > 1}, the client
 * does not send the single {@code HELD_ITEM_CHANGE(B)} a vanilla client sends. Instead it
 * walks one slot at a time - {@code A+1, A+2, ... B} - to feed the anticheat's slot
 * history a chain of adjacent changes.</p>
 *
 * <p>A vanilla client sends exactly one {@code HELD_ITEM_CHANGE} per switch and cannot
 * produce three adjacent switches inside a few milliseconds: the client tick is 50 ms and
 * even a mouse wheel click carries one packet per tick. Requiring a run of at least three
 * consecutive changes that each differ by exactly one slot inside {@code window-ms} keeps
 * ordinary scrolling out. Two separate chains (inside {@code reset-ms}) are required before
 * flagging, so a single rebound packet or a click on a keyboard slot never triggers it.</p>
 *
 * <p>Unlike {@link HeldSlotBurstCycle} (which needs the chain to return to the origin slot)
 * and {@link HeldSlotRoundTripCycle} (which needs A -> B -> A), this check covers chains
 * that end on a different slot, which is exactly the Fast Switch shape.</p>
 */
@CheckData(name = "HeldSlotIntermediateChain", stableKey = "grim.hardened.held_slot_intermediate_chain", description = "Hotbar switches walking every intermediate slot inside one tick (ACA Fast Switch)", setback = 6, decay = 0.15)
public class HeldSlotIntermediateChain extends Check implements PacketReceiveListener {

    private long windowMs = 20;
    private int minChanges = 3;
    private int minChains = 2;
    private long resetMs = 5000;

    private long lastChange;
    private int lastSlot = -1;
    private int chainLength;
    private boolean chainCounted;
    private int chains;
    private long lastChain;

    public HeldSlotIntermediateChain(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.HELD_ITEM_CHANGE) return;

        int slot = new WrapperPlayClientHeldItemChange(event).getSlot();
        if (slot < 0 || slot > 8) return;

        long now = System.currentTimeMillis();

        if (lastSlot >= 0 && now - lastChange <= windowMs && Math.abs(slot - lastSlot) == 1) {
            if (!chainCounted) {
                chainLength++;
                if (chainLength >= minChanges) {
                    chainCounted = true;
                    if (now - lastChain > resetMs) chains = 0;
                    chains++;
                    lastChain = now;
                    if (chains >= minChains) {
                        chains = 0;
                        flagWithSetback("chain=" + chainLength + " slots, gap=" + (now - lastChange) + "ms");
                    }
                }
            }
        } else {
            // First packet of a new run (or a jump of more than one slot).
            chainLength = 1;
            chainCounted = false;
        }

        lastSlot = slot;
        lastChange = now;
    }

    @Override
    public void onReload(ConfigManager config) {
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 20);
        minChanges = config.getIntElse(getConfigName() + ".min-changes", 3);
        minChains = config.getIntElse(getConfigName() + ".min-chains", 2);
        resetMs = config.getIntElse(getConfigName() + ".reset-ms", 5000);
    }
}

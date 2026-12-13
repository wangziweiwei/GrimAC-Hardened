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
 * Detects the "drop the item to cancel the slowdown" NoSlow family used by
 * Nattalie ({@code NoSlow: Grim / DropC07}, {@code HighGrim / ItemDrop}) and
 * by the Astolfo forks that copied its C07 handling.
 *
 * Vanilla ends an item use in exactly one way: it sends RELEASE_USE_ITEM when
 * the player lets go, or it simply stops using once the stack is consumed. A
 * DROP_ITEM action during a use is a different packet entirely - the client
 * asks the server to throw the held stack away - and Grim's compensation code
 * treats that as "use ended abnormally", which is precisely the hole these
 * modules exploit: they use the golden apple / food / potion, then fire a
 * DROP_ITEM within a couple of ticks while cancelling the real release packet,
 * so the server never applies the slowdown but also never sees a clean end.
 *
 * A player who genuinely eats and presses Q at the same instant does exist, so
 * one occurrence proves nothing. The signature is repetition: several separate
 * use sessions in a row, each aborted by a drop within {@code window-ms}. That
 * pattern has no legitimate cause, because the drop always destroys the item
 * the player was actively consuming.
 */
@CheckData(name = "ItemUseDropCycle", stableKey = "grim.hardened.item_use_drop_cycle", description = "Item drop used to abort an active item use (NoSlow drop disabler)", setback = 6, decay = 0.15)
public class ItemUseDropCycle extends Check implements PacketReceiveListener {

    private long windowMs = 200;
    private int minCycles = 3;
    private long resetMs = 10000;

    private long lastUse;
    private int cycles;
    private long lastCycle;

    public ItemUseDropCycle(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        boolean useItem = event.getPacketType() == PacketType.Play.Client.USE_ITEM;

        if (!useItem && event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            // 1.8 and older encode "use held item" as a placement with face OTHER.
            useItem = new WrapperPlayClientPlayerBlockPlacement(event).getFace() == BlockFace.OTHER;
        }

        if (useItem) {
            lastUse = System.currentTimeMillis();
            return;
        }

        if (event.getPacketType() != PacketType.Play.Client.PLAYER_DIGGING) return;

        DiggingAction action = new WrapperPlayClientPlayerDigging(event).getAction();

        if (action == DiggingAction.RELEASE_USE_ITEM) {
            // The vanilla way to end a use; nothing to see here.
            lastUse = 0;
            return;
        }

        if (action != DiggingAction.DROP_ITEM && action != DiggingAction.DROP_ITEM_STACK) return;

        long now = System.currentTimeMillis();
        long sinceUse = lastUse == 0L ? Long.MAX_VALUE : now - lastUse;
        lastUse = 0;

        if (sinceUse > windowMs) return;

        if (now - lastCycle > resetMs) cycles = 0;
        cycles++;
        lastCycle = now;

        if (cycles >= minCycles) {
            cycles = 0;
            flagWithSetback("drop " + sinceUse + "ms after use");
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        windowMs = config.getIntElse(getConfigName() + ".window-ms", 200);
        minCycles = config.getIntElse(getConfigName() + ".min-cycles", 3);
        resetMs = config.getIntElse(getConfigName() + ".reset-ms", 10000);
    }
}

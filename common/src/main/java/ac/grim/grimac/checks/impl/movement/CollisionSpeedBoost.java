package ac.grim.grimac.checks.impl.movement;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

import java.util.Set;

/**
 * Detects LiquidBounce's {@code Speed: GrimCollide} mode that pushes the player forward by
 * {@code 0.08} blocks/tick per nearby entity while moving.
 *
 * <p>Grim adds a horizontal uncertainty of {@code 0.08 * collidingEntities} to every
 * prediction, so a client that adds exactly that much velocity along its yaw every tick
 * stays inside the prediction bounds. Real entity collision never grants sustained speed:
 * a player walking into another entity is slowed by the collision and gets an impulse at
 * most at the moment of contact, not an extra 0.08 every tick for as long as an entity is
 * within half a block.</p>
 *
 * <p>Server-side signature: sustained on-ground horizontal speed above the vanilla sprint
 * cap (0.2873 b/t) while Grim itself reports at least one colliding entity within the
 * uncertainty window, with no speed potion, ice/slime/soul-surface, liquid, vehicle,
 * glider, climbing or recent damage. A handful of consecutive ticks above the threshold
 * are required, so a single collision tick or knockback cannot flag.</p>
 */
@CheckData(name = "CollisionSpeedBoost", stableKey = "grim.hardened.collision_speed_boost", description = "Sustained ground speed above vanilla cap while colliding with entities (GrimCollide speed)", setback = 8, decay = 0.15)
public class CollisionSpeedBoost extends Check implements PacketReceiveListener {

    // Vanilla ground sprint: 0.2873 blocks/tick. Collision-boost adds ~0.07-0.08 per entity.
    private double minSpeed = 0.31;
    private int requiredTicks = 8;
    private int minCollidingEntities = 1;
    private long minPacketGapMs = 20;
    private long maxPacketGapMs = 120;
    private double maxAttributeSpeed = 0.135;
    private long joinGraceMs = 5000;
    private long damageGraceMs = 1500;
    private long flagCooldownMs = 2000;

    private static final Set<StateType> SLIPPERY = Set.of(
            StateTypes.ICE, StateTypes.PACKED_ICE, StateTypes.BLUE_ICE, StateTypes.FROSTED_ICE,
            StateTypes.SLIME_BLOCK, StateTypes.HONEY_BLOCK, StateTypes.SOUL_SAND, StateTypes.SOUL_SOIL
    );

    private boolean hasLast;
    private double lastX;
    private double lastZ;
    private long lastTime;

    private int fastTicks;
    private long lastFlagMs;

    public CollisionSpeedBoost(GrimPlayer player) {
        super(player);
    }

    private int maxCollidingEntities() {
        int max = 0;
        for (Integer value : player.uncertaintyHandler.collidingEntities) {
            if (value != null && value > max) {
                max = value;
            }
        }
        return max;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            return;
        }

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) {
            return;
        }

        long now = System.currentTimeMillis();
        Location pos = flying.getLocation();
        double x = pos.getX();
        double z = pos.getZ();

        if (!hasLast || player.packetStateData.lastPacketWasTeleport) {
            hasLast = true;
            lastX = x;
            lastZ = z;
            lastTime = now;
            fastTicks = 0;
            return;
        }

        long gap = now - lastTime;
        double dx = x - lastX;
        double dz = z - lastZ;
        lastX = x;
        lastZ = z;
        lastTime = now;

        if (gap < minPacketGapMs || gap > maxPacketGapMs) {
            fastTicks = 0;
            return;
        }

        if (player.gamemode == GameMode.SPECTATOR || player.gamemode == GameMode.CREATIVE
                || player.inVehicle() || player.isGliding || player.isFlying || player.isClimbing
                || player.isInWaterOrRain() || !flying.isOnGround()
                || player.speed > maxAttributeSpeed) {
            fastTicks = 0;
            return;
        }

        if (now - player.joinTime < joinGraceMs || now - player.lastDamageTakenMs <= damageGraceMs) {
            fastTicks = 0;
            return;
        }

        if (maxCollidingEntities() < minCollidingEntities) {
            fastTicks = 0;
            return;
        }

        double belowX = Math.floor(x);
        double belowZ = Math.floor(z);
        double belowY = Math.floor(pos.getY() - 0.2) - 1;
        StateType below = player.compensatedWorld.getBlockType(belowX, belowY, belowZ);
        if (SLIPPERY.contains(below)) {
            fastTicks = 0;
            return;
        }

        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > minSpeed) {
            fastTicks++;
        } else {
            fastTicks = 0;
            return;
        }

        if (fastTicks >= requiredTicks && now - lastFlagMs >= flagCooldownMs) {
            lastFlagMs = now;
            flagWithSetback(String.format("speed=%.3f b/t ticks=%d colliding=%d",
                    horizontal, fastTicks, maxCollidingEntities()));
            fastTicks = 0;
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        String prefix = getConfigName() + ".";
        minSpeed = config.getDoubleElse(prefix + "min-speed", 0.31);
        requiredTicks = config.getIntElse(prefix + "required-ticks", 8);
        minCollidingEntities = config.getIntElse(prefix + "min-colliding-entities", 1);
        minPacketGapMs = config.getIntElse(prefix + "min-packet-gap-ms", 20);
        maxPacketGapMs = config.getIntElse(prefix + "max-packet-gap-ms", 120);
        maxAttributeSpeed = config.getDoubleElse(prefix + "max-attribute-speed", 0.135);
        joinGraceMs = config.getIntElse(prefix + "join-grace-ms", 5000);
        damageGraceMs = config.getIntElse(prefix + "damage-grace-ms", 1500);
        flagCooldownMs = config.getIntElse(prefix + "flag-cooldown-ms", 2000);
    }
}

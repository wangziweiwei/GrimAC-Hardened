package ac.grim.grimac.manager;

import ac.grim.grimac.api.AbstractCheck;
import ac.grim.grimac.checks.impl.aim.AimDuplicateLook;
import ac.grim.grimac.checks.impl.aim.AimModulo360;
import ac.grim.grimac.checks.impl.aim.AimGeometricConvergence;
import ac.grim.grimac.checks.impl.aim.AimSnapTracking;
import ac.grim.grimac.checks.impl.aim.AimSubMouseStep;
import ac.grim.grimac.checks.impl.aim.RotationGridNoise;
import ac.grim.grimac.checks.impl.aim.SubPixelRotationNoise;
import ac.grim.grimac.checks.impl.aim.RotationJitterPattern;
import ac.grim.grimac.checks.impl.aim.RotationOvershoot;
import ac.grim.grimac.checks.impl.aim.RotationSnapBack;
import ac.grim.grimac.checks.impl.aim.YawFullTurnOffset;
import ac.grim.grimac.checks.impl.aim.SilentRotationSpoof;
import ac.grim.grimac.checks.impl.aim.processor.AimProcessor;
import ac.grim.grimac.checks.impl.badpackets.*;
import ac.grim.grimac.checks.impl.breaking.*;
import ac.grim.grimac.checks.impl.combat.AttackDirection;
import ac.grim.grimac.checks.impl.combat.AttackThroughWall;
import ac.grim.grimac.checks.impl.combat.AttackHitVec;
import ac.grim.grimac.checks.impl.combat.Hitboxes;
import ac.grim.grimac.checks.impl.combat.KeepSprintB;
import ac.grim.grimac.checks.impl.combat.MultiInteractA;
import ac.grim.grimac.checks.impl.combat.MultiInteractB;
import ac.grim.grimac.checks.impl.combat.Reach;
import ac.grim.grimac.checks.impl.crash.*;
import ac.grim.grimac.checks.impl.elytra.*;
import ac.grim.grimac.checks.impl.exploit.ExploitA;
import ac.grim.grimac.checks.impl.exploit.ExploitB;
import ac.grim.grimac.checks.impl.exploit.ExploitC;
import ac.grim.grimac.checks.impl.flight.FlyUnloadedChunk;
import ac.grim.grimac.checks.impl.flight.FlyStationaryPacket;
import ac.grim.grimac.checks.impl.flight.FlyYSig;
import ac.grim.grimac.checks.impl.flight.HoverMotionY;
import ac.grim.grimac.checks.impl.groundspoof.CriticalsAttackSync;
import ac.grim.grimac.checks.impl.groundspoof.GroundRiseCriticals;
import ac.grim.grimac.checks.impl.groundspoof.NoFall;
import ac.grim.grimac.checks.impl.misc.ClientBrand;
import ac.grim.grimac.checks.impl.misc.GuiAction;
import ac.grim.grimac.checks.impl.misc.ModListAudit;
import ac.grim.grimac.checks.impl.misc.GhostBlockMitigation;
import ac.grim.grimac.checks.impl.misc.HoneypotBot;
import ac.grim.grimac.checks.impl.misc.InventoryPacketDesync;
import ac.grim.grimac.checks.impl.misc.FloatHoverOffset;
import ac.grim.grimac.checks.impl.misc.MicroYOffset;
import ac.grim.grimac.checks.impl.misc.MovementBlinkPulse;
import ac.grim.grimac.checks.impl.misc.PhaseTeleportPair;
import ac.grim.grimac.checks.impl.misc.PingClockMismatch;
import ac.grim.grimac.checks.impl.misc.TeleportAuraPath;
import ac.grim.grimac.checks.impl.misc.TransactionBacklogBurst;
import ac.grim.grimac.checks.impl.misc.TransactionBypass;
import ac.grim.grimac.checks.impl.misc.TransactionStarve;
import ac.grim.grimac.checks.impl.misc.WindowConfirmationSpoof;
import ac.grim.grimac.checks.impl.misc.TransactionOrder;
import ac.grim.grimac.checks.impl.movement.*;
import ac.grim.grimac.checks.impl.multiactions.*;
import ac.grim.grimac.checks.impl.post.Post;
import ac.grim.grimac.checks.impl.prediction.DebugHandler;
import ac.grim.grimac.checks.impl.prediction.GroundSpoof;
import ac.grim.grimac.checks.impl.prediction.OffsetHandler;
import ac.grim.grimac.checks.impl.prediction.Phase;
import ac.grim.grimac.checks.impl.scaffolding.*;
import ac.grim.grimac.checks.impl.sprint.*;
import ac.grim.grimac.checks.impl.timer.NegativeTimer;
import ac.grim.grimac.checks.impl.timer.TickTimer;
import ac.grim.grimac.checks.impl.timer.Timer;
import ac.grim.grimac.checks.impl.timer.VehicleTimer;
import ac.grim.grimac.checks.impl.vehicle.VehicleA;
import ac.grim.grimac.checks.impl.vehicle.VehicleB;
import ac.grim.grimac.checks.impl.vehicle.VehicleC;
import ac.grim.grimac.checks.impl.vehicle.VehicleD;
import ac.grim.grimac.checks.impl.velocity.ExplosionHandler;
import ac.grim.grimac.checks.impl.velocity.KnockbackHandler;
import ac.grim.grimac.checks.impl.velocity.KnockbackSyncSpoof;
import ac.grim.grimac.checks.impl.velocity.VelocityAttackAbuse;
import ac.grim.grimac.checks.type.*;
import ac.grim.grimac.events.packets.PacketChangeGameState;
import ac.grim.grimac.events.packets.PacketEntityReplication;
import ac.grim.grimac.events.packets.PacketPlayerAbilities;
import ac.grim.grimac.events.packets.PacketWorldBorder;
import ac.grim.grimac.manager.init.start.SuperDebug;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.predictionengine.GhostBlockDetector;
import ac.grim.grimac.predictionengine.SneakingEstimator;
import ac.grim.grimac.utils.anticheat.update.*;
import ac.grim.grimac.utils.latency.CompensatedCooldown;
import ac.grim.grimac.utils.latency.CompensatedFireworks;
import ac.grim.grimac.utils.latency.CompensatedInventory;
import ac.grim.grimac.utils.team.TeamHandler;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.google.common.collect.ClassToInstanceMap;
import com.google.common.collect.ImmutableClassToInstanceMap;
import org.bukkit.Bukkit;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

import java.util.concurrent.atomic.AtomicBoolean;

public class CheckManager {
    private static boolean inited;
    private static final AtomicBoolean initedAtomic = new AtomicBoolean(false);

    ClassToInstanceMap<PacketCheck> packetChecks;
    ClassToInstanceMap<PositionCheck> positionCheck;
    ClassToInstanceMap<RotationCheck> rotationCheck;
    ClassToInstanceMap<VehicleCheck> vehicleCheck;
    ClassToInstanceMap<PacketCheck> prePredictionChecks;
    ClassToInstanceMap<BlockBreakCheck> blockBreakChecks;
    ClassToInstanceMap<BlockPlaceCheck> blockPlaceCheck;
    ClassToInstanceMap<PostPredictionCheck> postPredictionCheck;

    public ClassToInstanceMap<AbstractCheck> allChecks;

    public CheckManager(GrimPlayer player) {
        // Include post checks in the packet check too
        packetChecks = new ImmutableClassToInstanceMap.Builder<PacketCheck>()
                .put(Hitboxes.class, new Hitboxes(player))
                .put(AttackHitVec.class, new AttackHitVec(player))
                .put(CobwebSpeed.class, new CobwebSpeed(player))
                .put(GuiAction.class, new GuiAction(player))
                .put(AttackDirection.class, new AttackDirection(player))
                .put(AttackThroughWall.class, new AttackThroughWall(player))
                .put(Reach.class, new Reach(player))
                .put(PacketEntityReplication.class, new PacketEntityReplication(player))
                .put(PacketChangeGameState.class, new PacketChangeGameState(player))
                .put(CompensatedInventory.class, new CompensatedInventory(player))
                .put(PacketPlayerAbilities.class, new PacketPlayerAbilities(player))
                .put(PacketWorldBorder.class, new PacketWorldBorder(player))
                .put(ActionManager.class, player.actionManager)
                .put(TeamHandler.class, new TeamHandler(player))
                .put(ClientBrand.class, new ClientBrand(player))
                .put(ModListAudit.class, new ModListAudit(player))
                .put(HoneypotBot.class, new HoneypotBot(player))
                .put(NoFall.class, new NoFall(player))
                .put(BadPacketsO.class, new BadPacketsO(player))
                .put(BadPacketsA.class, new BadPacketsA(player))
                .put(BadPacketsC.class, new BadPacketsC(player))
                .put(BadPacketsD.class, new BadPacketsD(player))
                .put(BadPacketsE.class, new BadPacketsE(player))
                .put(BadPacketsF.class, new BadPacketsF(player))
                .put(BadPacketsG.class, new BadPacketsG(player))
                .put(BadPacketsH.class, new BadPacketsH(player))
                .put(BadPacketsI.class, new BadPacketsI(player))
                .put(BadPacketsK.class, new BadPacketsK(player))
                .put(BadPacketsL.class, new BadPacketsL(player))
                .put(BadPacketsM.class, new BadPacketsM(player))
                .put(BadPacketsN.class, new BadPacketsN(player))
                .put(BadPacketsP.class, new BadPacketsP(player))
                .put(BadPacketsQ.class, new BadPacketsQ(player))
                .put(BadPacketsR.class, new BadPacketsR(player))
                .put(BadPacketsS.class, new BadPacketsS(player))
                .put(BadPacketsT.class, new BadPacketsT(player))
                .put(BadPacketsU.class, new BadPacketsU(player))
                .put(BadPacketsV.class, new BadPacketsV(player))
                .put(BadPacketsW.class, new BadPacketsW(player))
                .put(BadPacketsY.class, new BadPacketsY(player))
                .put(PacketBufferFlush.class, new PacketBufferFlush(player))
                .put(FlyUnloadedChunk.class, new FlyUnloadedChunk(player))
                .put(FlyElytraAbuse.class, new FlyElytraAbuse(player))
                .put(FlyStationaryPacket.class, new FlyStationaryPacket(player))
                .put(FlyingPacketBurst.class, new FlyingPacketBurst(player))
                .put(AimSnapTracking.class, new AimSnapTracking(player))
                .put(FastBowPackets.class, new FastBowPackets(player))
                .put(SprintToggleSpam.class, new SprintToggleSpam(player))
                .put(UseItemHandSwap.class, new UseItemHandSwap(player))
                .put(UseItemFlood.class, new UseItemFlood(player))
                .put(ItemUseDropCycle.class, new ItemUseDropCycle(player))
                .put(ItemUseInventoryClick.class, new ItemUseInventoryClick(player))
                .put(HeldSlotBurstCycle.class, new HeldSlotBurstCycle(player))
                .put(HeldSlotRoundTripCycle.class, new HeldSlotRoundTripCycle(player))
                .put(ReleaseUseFlood.class, new ReleaseUseFlood(player))
                .put(DropItemFlood.class, new DropItemFlood(player))
                .put(InvalidPlaceFace.class, new InvalidPlaceFace(player))
                .put(ZeroDistancePositionSync.class, new ZeroDistancePositionSync(player))
                .put(GhostBlockYoyo.class, new GhostBlockYoyo(player))
                .put(TeleportConfirmStarve.class, new TeleportConfirmStarve(player))
                .put(AttackIntervalLock.class, new AttackIntervalLock(player))
                .put(AttackFlood.class, new AttackFlood(player))
                .put(PlaceItemMismatch.class, new PlaceItemMismatch(player))
                .put(DamageFootUse.class, new DamageFootUse(player))
                .put(AttackInvalidEntity.class, new AttackInvalidEntity(player))
                .put(GroundRiseCriticals.class, new GroundRiseCriticals(player))
                .put(CriticalsAttackSync.class, new CriticalsAttackSync(player))
                .put(MultiActionsA.class, new MultiActionsA(player))
                .put(MultiActionsB.class, new MultiActionsB(player))
                .put(MultiActionsC.class, new MultiActionsC(player))
                .put(MultiActionsD.class, new MultiActionsD(player))
                .put(MultiActionsE.class, new MultiActionsE(player))
                .put(TransactionOrder.class, new TransactionOrder(player))
                .put(TransactionBypass.class, new TransactionBypass(player))
                .put(TransactionBacklogBurst.class, new TransactionBacklogBurst(player))
                .put(TransactionStarve.class, new TransactionStarve(player))
                .put(WindowConfirmationSpoof.class, new WindowConfirmationSpoof(player))
                .put(MovementSilenceWithActions.class, new MovementSilenceWithActions(player))
                .put(PingClockMismatch.class, new PingClockMismatch(player))
                .put(MovementBlinkPulse.class, new MovementBlinkPulse(player))
                .put(FloatHoverOffset.class, new FloatHoverOffset(player))
                .put(SprintA.class, new SprintA(player))
                .put(VehicleA.class, new VehicleA(player))
                .put(VehicleB.class, new VehicleB(player))
                .put(VehicleC.class, new VehicleC(player))
                .put(VehicleD.class, new VehicleD(player))
                .put(FlyYSig.class, new FlyYSig(player))
                .put(MicroYOffset.class, new MicroYOffset(player))
                .put(PhaseTeleportPair.class, new PhaseTeleportPair(player))
                .put(PositionSpike.class, new PositionSpike(player))
                .put(KnockbackSyncSpoof.class, new KnockbackSyncSpoof(player))
                .put(ElytraYSpike.class, new ElytraYSpike(player))
                .put(GlidePitchLock.class, new GlidePitchLock(player))
                .put(TeleportAuraPath.class, new TeleportAuraPath(player))
                .put(RotationSnapBack.class, new RotationSnapBack(player))
                .put(RotationOvershoot.class, new RotationOvershoot(player))
                .put(RotationJitterPattern.class, new RotationJitterPattern(player))
                .put(SubPixelRotationNoise.class, new SubPixelRotationNoise(player))
                .put(AimGeometricConvergence.class, new AimGeometricConvergence(player))
                .put(AimSubMouseStep.class, new AimSubMouseStep(player))
                .put(SetbackBlocker.class, new SetbackBlocker(player)) // Must be last class otherwise we can't check while blocking packets
                .build();
        positionCheck = new ImmutableClassToInstanceMap.Builder<PositionCheck>()
                .put(PredictionRunner.class, new PredictionRunner(player))
                .put(CompensatedCooldown.class, new CompensatedCooldown(player))
                .build();
        rotationCheck = new ImmutableClassToInstanceMap.Builder<RotationCheck>()
                .put(AimProcessor.class, new AimProcessor(player))
                .put(AimModulo360.class, new AimModulo360(player))
                .put(AimDuplicateLook.class, new AimDuplicateLook(player))
                .put(SilentRotationSpoof.class, new SilentRotationSpoof(player))
                .put(RotationGridNoise.class, new RotationGridNoise(player))
                .put(YawFullTurnOffset.class, new YawFullTurnOffset(player))
//                .put(Baritone.class, new Baritone(player))
                .build();
        vehicleCheck = new ImmutableClassToInstanceMap.Builder<VehicleCheck>()
                .put(VehiclePredictionRunner.class, new VehiclePredictionRunner(player))
                .build();

        postPredictionCheck = new ImmutableClassToInstanceMap.Builder<PostPredictionCheck>()
                .put(NegativeTimer.class, new NegativeTimer(player))
                .put(ExplosionHandler.class, new ExplosionHandler(player))
                .put(KnockbackHandler.class, new KnockbackHandler(player))
                .put(VelocityAttackAbuse.class, new VelocityAttackAbuse(player))
                .put(HoverMotionY.class, new HoverMotionY(player))
                .put(GhostBlockDetector.class, new GhostBlockDetector(player))
                .put(Phase.class, new Phase(player))
                .put(Post.class, new Post(player))
                .put(GroundSpoof.class, new GroundSpoof(player))
                .put(OffsetHandler.class, new OffsetHandler(player))
                .put(SuperDebug.class, new SuperDebug(player))
                .put(DebugHandler.class, new DebugHandler(player))
                .put(BadPacketsX.class, new BadPacketsX(player))
                .put(NoSlow.class, new NoSlow(player))
                .put(KeepSprintB.class, new KeepSprintB(player))
                .put(InventoryPacketDesync.class, new InventoryPacketDesync(player))
                .put(SprintB.class, new SprintB(player))
                .put(SprintC.class, new SprintC(player))
                .put(SprintD.class, new SprintD(player))
                .put(SprintE.class, new SprintE(player))
                .put(SprintF.class, new SprintF(player))
                .put(MultiInteractA.class, new MultiInteractA(player))
                .put(MultiInteractB.class, new MultiInteractB(player))
                .put(ElytraA.class, new ElytraA(player))
                .put(ElytraB.class, new ElytraB(player))
                .put(ElytraC.class, new ElytraC(player))
                .put(ElytraD.class, new ElytraD(player))
                .put(ElytraE.class, new ElytraE(player))
                .put(ElytraF.class, new ElytraF(player))
                .put(ElytraG.class, new ElytraG(player))
                .put(ElytraH.class, new ElytraH(player))
                .put(ElytraI.class, new ElytraI(player))
                .put(SetbackTeleportUtil.class, new SetbackTeleportUtil(player)) // Avoid teleporting to new position, update safe pos last
                .put(CompensatedFireworks.class, player.fireworks)
                .put(SneakingEstimator.class, new SneakingEstimator(player))
                .put(LastInstanceManager.class, player.lastInstanceManager)
                .build();

        blockPlaceCheck = new ImmutableClassToInstanceMap.Builder<BlockPlaceCheck>()
                .put(InvalidPlaceA.class, new InvalidPlaceA(player))
                .put(InvalidPlaceB.class, new InvalidPlaceB(player))
                .put(AirLiquidPlace.class, new AirLiquidPlace(player))
                .put(MultiPlace.class, new MultiPlace(player))
                .put(FastPlace.class, new FastPlace(player))
                .put(MultiActionsF.class, new MultiActionsF(player))
                .put(FarPlace.class, new FarPlace(player))
                .put(FabricatedPlace.class, new FabricatedPlace(player))
                .put(PositionPlace.class, new PositionPlace(player))
                .put(RotationPlace.class, new RotationPlace(player))
                .put(DuplicateRotPlace.class, new DuplicateRotPlace(player))
                .put(BridgeCadence.class, new BridgeCadence(player))
                .put(ScaffoldPathLock.class, new ScaffoldPathLock(player))
                .put(TellyRotationPhase.class, new TellyRotationPhase(player))
                .put(GhostBlockMitigation.class, new GhostBlockMitigation(player))
                .build();

        prePredictionChecks = new ImmutableClassToInstanceMap.Builder<PacketCheck>()
                .put(Timer.class, new Timer(player))
                .put(TickTimer.class, new TickTimer(player))
                .put(CrashA.class, new CrashA(player))
                .put(CrashB.class, new CrashB(player))
                .put(CrashC.class, new CrashC(player))
                .put(CrashD.class, new CrashD(player))
                .put(CrashE.class, new CrashE(player))
                .put(CrashF.class, new CrashF(player))
                .put(CrashG.class, new CrashG(player))
                .put(CrashH.class, new CrashH(player))
                .put(ExploitA.class, new ExploitA(player))
                .put(ExploitB.class, new ExploitB(player))
                .put(ExploitC.class, new ExploitC(player))
                .put(VehicleTimer.class, new VehicleTimer(player))
                .build();

        blockBreakChecks = new ImmutableClassToInstanceMap.Builder<BlockBreakCheck>()
                .put(AirLiquidBreak.class, new AirLiquidBreak(player))
                .put(WrongBreak.class, new WrongBreak(player))
                .put(RotationBreak.class, new RotationBreak(player))
                .put(FastBreak.class, new FastBreak(player))
                .put(MultiBreak.class, new MultiBreak(player))
                .put(NoSwingBreak.class, new NoSwingBreak(player))
                .put(FarBreak.class, new FarBreak(player))
                .put(InvalidBreak.class, new InvalidBreak(player))
                .put(NoWebSequenceAbuse.class, new NoWebSequenceAbuse(player))
                .put(PositionBreakA.class, new PositionBreakA(player))
                .put(PositionBreakB.class, new PositionBreakB(player))
                .build();

        allChecks = new ImmutableClassToInstanceMap.Builder<AbstractCheck>()
                .putAll(packetChecks)
                .putAll(positionCheck)
                .putAll(rotationCheck)
                .putAll(vehicleCheck)
                .putAll(postPredictionCheck)
                .putAll(blockPlaceCheck)
                .putAll(prePredictionChecks)
                .putAll(blockBreakChecks)
                .build();

        init();
    }

    @SuppressWarnings("unchecked")
    public <T extends PositionCheck> T getPositionCheck(Class<T> check) {
        return (T) positionCheck.get(check);
    }

    @SuppressWarnings("unchecked")
    public <T extends RotationCheck> T getRotationCheck(Class<T> check) {
        return (T) rotationCheck.get(check);
    }

    @SuppressWarnings("unchecked")
    public <T extends VehicleCheck> T getVehicleCheck(Class<T> check) {
        return (T) vehicleCheck.get(check);
    }

    public void onPrePredictionReceivePacket(final PacketReceiveEvent packet) {
        for (PacketCheck check : prePredictionChecks.values()) {
            check.onPacketReceive(packet);
        }
    }

    public void onPacketReceive(final PacketReceiveEvent packet) {
        for (PacketCheck check : packetChecks.values()) {
            check.onPacketReceive(packet);
        }
        for (PostPredictionCheck check : postPredictionCheck.values()) {
            check.onPacketReceive(packet);
        }
        for (BlockPlaceCheck check : blockPlaceCheck.values()) {
            check.onPacketReceive(packet);
        }
        for (BlockBreakCheck check : blockBreakChecks.values()) {
            check.onPacketReceive(packet);
        }
    }

    public void onPacketSend(final PacketSendEvent packet) {
        for (PacketCheck check : prePredictionChecks.values()) {
            check.onPacketSend(packet);
        }
        for (PacketCheck check : packetChecks.values()) {
            check.onPacketSend(packet);
        }
        for (PostPredictionCheck check : postPredictionCheck.values()) {
            check.onPacketSend(packet);
        }
        for (BlockPlaceCheck check : blockPlaceCheck.values()) {
            check.onPacketSend(packet);
        }
        for (BlockBreakCheck check : blockBreakChecks.values()) {
            check.onPacketSend(packet);
        }
    }

    public void onPositionUpdate(final PositionUpdate position) {
        for (PositionCheck check : positionCheck.values()) {
            check.onPositionUpdate(position);
        }
    }

    public void onRotationUpdate(final RotationUpdate rotation) {
        for (RotationCheck check : rotationCheck.values()) {
            check.process(rotation);
        }
        for (BlockPlaceCheck check : blockPlaceCheck.values()) {
            check.process(rotation);
        }
    }

    public void onVehiclePositionUpdate(final VehiclePositionUpdate update) {
        for (VehicleCheck check : vehicleCheck.values()) {
            check.process(update);
        }
    }

    public void onPredictionFinish(final PredictionComplete complete) {
        for (PostPredictionCheck check : postPredictionCheck.values()) {
            check.onPredictionComplete(complete);
        }
        for (BlockPlaceCheck check : blockPlaceCheck.values()) {
            check.onPredictionComplete(complete);
        }
        for (BlockBreakCheck check : blockBreakChecks.values()) {
            check.onPredictionComplete(complete);
        }
    }

    public void onBlockPlace(final BlockPlace place) {
        for (BlockPlaceCheck check : blockPlaceCheck.values()) {
            check.onBlockPlace(place);
        }
    }

    public void onPostFlyingBlockPlace(final BlockPlace place) {
        for (BlockPlaceCheck check : blockPlaceCheck.values()) {
            check.onPostFlyingBlockPlace(place);
        }
    }

    public void onBlockBreak(final BlockBreak blockBreak) {
        for (BlockBreakCheck check : blockBreakChecks.values()) {
            check.onBlockBreak(blockBreak);
        }
    }

    public void onPostFlyingBlockBreak(final BlockBreak blockBreak) {
        for (BlockBreakCheck check : blockBreakChecks.values()) {
            check.onPostFlyingBlockBreak(blockBreak);
        }
    }

    public ExplosionHandler getExplosionHandler() {
        return getPostPredictionCheck(ExplosionHandler.class);
    }

    @SuppressWarnings("unchecked")
    public <T extends PacketCheck> T getPacketCheck(Class<T> check) {
        return (T) packetChecks.get(check);
    }

    @SuppressWarnings("unchecked")
    public <T extends PacketCheck> T getPrePredictionCheck(Class<T> check) {
        return (T) prePredictionChecks.get(check);
    }

    private PacketEntityReplication packetEntityReplication = null;

    public PacketEntityReplication getEntityReplication() {
        if (packetEntityReplication == null) packetEntityReplication = getPacketCheck(PacketEntityReplication.class);
        return packetEntityReplication;
    }

    public NoFall getNoFall() {
        return getPacketCheck(NoFall.class);
    }

    private CompensatedInventory inventory = null;

    public CompensatedInventory getInventory() {
        if (inventory == null) inventory = getPacketCheck(CompensatedInventory.class);
        return inventory;
    }

    public KnockbackHandler getKnockbackHandler() {
        return getPostPredictionCheck(KnockbackHandler.class);
    }

    public CompensatedCooldown getCompensatedCooldown() {
        return getPositionCheck(CompensatedCooldown.class);
    }

    public NoSlow getNoSlow() {
        return getPostPredictionCheck(NoSlow.class);
    }

    public SetbackTeleportUtil getSetbackUtil() {
        return getPostPredictionCheck(SetbackTeleportUtil.class);
    }

    public DebugHandler getDebugHandler() {
        return getPostPredictionCheck(DebugHandler.class);
    }

    public OffsetHandler getOffsetHandler() {
        return getPostPredictionCheck(OffsetHandler.class);
    }

    @SuppressWarnings("unchecked")
    public <T extends PostPredictionCheck> T getPostPredictionCheck(Class<T> check) {
        return (T) postPredictionCheck.get(check);
    }

    private void init() {
        if (inited || initedAtomic.getAndSet(true)) return;
        inited = true;

        final String[] permissions = {
                "grim.exempt.",
                "grim.nosetback.",
                "grim.nomodifypacket.",
        };

        for (final AbstractCheck check : allChecks.values()) {
            if (check.getCheckName() == null) continue;
            final String id = check.getCheckName().toLowerCase();
            for (String permissionName : permissions) {
                permissionName += id;
                final Permission permission = Bukkit.getPluginManager().getPermission(permissionName);
                if (permission == null) {
                    Bukkit.getPluginManager().addPermission(new Permission(permissionName, PermissionDefault.FALSE));
                } else {
                    permission.setDefault(PermissionDefault.FALSE);
                }
            }
        }
    }
}

package com.genesislab.christmas.spatial

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import com.genesislab.christmas.audio.ChristmasAudioEngine
import com.genesislab.christmas.audio.ChristmasCue
import com.genesislab.christmas.core.ChristmasRuntime
import com.genesislab.christmas.core.model.AccessoryHostType
import com.genesislab.christmas.core.model.AtmosphereState
import com.genesislab.christmas.core.model.AttachedAccessory
import com.genesislab.christmas.core.model.BASIC_IDS
import com.genesislab.christmas.core.model.GameCommand
import com.genesislab.christmas.core.model.GameEvent
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.ORB_LIMIT
import com.genesislab.christmas.core.model.PlacedRoomProp
import com.genesislab.christmas.core.model.RoomCreatureState
import com.genesislab.christmas.core.model.RoomSurface
import com.genesislab.christmas.core.model.SpatialRole
import com.genesislab.christmas.core.model.SurfaceCategory
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.model.isAccessoryElement
import com.genesislab.christmas.core.room.ceilingHeight
import com.genesislab.christmas.core.room.floorHeight
import com.genesislab.christmas.core.room.tablePoint
import com.genesislab.christmas.core.xr.*
import com.genesislab.christmas.room.RoomSpatialManager
import com.genesislab.christmas.room.requestSpatialPermissionsIfNeeded
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

private fun Vector3.vec() = Vec3(x, y, z)
private fun distanceSquared(a: Vector3, b: Vector3): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    val dz = a.z - b.z
    return dx * dx + dy * dy + dz * dz
}

/** Reused for both nearest-hand queries and angular gaze selection. */
internal class TargetProbe {
    private var origin = Vector3.ZERO
    private var gazeMode = false
    private var gazeValid = false
    private var dirX = 0f
    private var dirY = 0f
    private var dirZ = -1f
    val gaze get() = gazeMode
    var entity: Entity? = null
        private set
    var x = 0f
    var y = 0f
    var z = 0f
    var radius = 0f
    var distance2 = 0f
    private var best = 0f
    private var bestPerp2 = Float.MAX_VALUE

    fun reset(at: Vector3, ray: Vector3?) {
        origin = at
        entity = null
        best = Float.MAX_VALUE
        bestPerp2 = Float.MAX_VALUE
        if (ray == null) {
            gazeMode = false
            gazeValid = false
            return
        }
        gazeMode = true
        val len2 = ray.x * ray.x + ray.y * ray.y + ray.z * ray.z
        if (!len2.isFinite() || len2 < 1e-8f) {
            gazeValid = false
            return
        }
        val inv = 1f / sqrt(len2)
        dirX = ray.x * inv
        dirY = ray.y * inv
        dirZ = ray.z * inv
        gazeValid = true
    }

    fun consider(hit: Entity, px: Float, py: Float, pz: Float, reach: Float, visualRadius: Float = .075f) {
        val dx = px - origin.x
        val dy = py - origin.y
        val dz = pz - origin.z
        val d2 = dx * dx + dy * dy + dz * dz
        if (!gazeMode) {
            if (d2 > reach * reach || d2 >= best) return
            best = d2
        } else {
            if (!gazeValid) return
            val proj = GazeRaySelectMath.rayHitDepth(
                origin.x, origin.y, origin.z,
                dirX, dirY, dirZ,
                px, py, pz, visualRadius,
            )
            if (!proj.isFinite()) return
            val perp2 = (d2 - proj * proj).coerceAtLeast(0f)
            if (!GazeRaySelectMath.isBetterHit(proj, perp2, best, bestPerp2)) return
            best = proj
            bestPerp2 = perp2
        }
        entity = hit
        distance2 = d2
        radius = visualRadius
        x = px
        y = py
        z = pz
    }
}

@MainThread
class ChristmasSceneController(private val context: Context) {
    init {
        ChristmasRuntime.initialize(context.applicationContext)
    }

    val rootEntity: Entity = Entity().apply { setName("christmas_stage_root") }
    private val orbTargets = linkedSetOf<Entity>()
    private val roomTargets = linkedSetOf<Entity>()
    val orbTargetEntities: Set<Entity> = Collections.unmodifiableSet(orbTargets)
    val roomInteractiveEntities: Set<Entity> = Collections.unmodifiableSet(roomTargets)

    private val audioEngine = ChristmasAudioEngine(context.applicationContext)
    private val roomSpatialManager = RoomSpatialManager()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var snapshot = ChristmasRuntime.store.snapshot
    private var visualMode: AtmosphereState? = null
    private var dock: Entity? = null
    private var caption: Entity? = null
    private var attached = false
    private var disposed = false
    private var paused = false
    private var muted = false
    private var bgm = true
    private enum class DragKind { ORB, PROP, CREATURE, WORKBENCH_HANDLE, DOCK_HANDLE }
    private class ActiveDrag(
        val id: Long, val target: Entity, val type: DragKind, val kind: InteractionKind, val hand: Long?,
        val downUptimeMs: Long,
    ) {
        var engaged = false
        var downPinchPos: Vector3? = null
        var lastPinch: Vector3? = null
        var pullAccum = 0f
        var reelActive = false
        var reelElapsed = 0f
        var capturedInHand = false
        var reelTarget = Vector3.ZERO
        var initialObjectCenter = Vector3.ZERO
        var visualSpan = .10f
        var bottomPivotOffset = 0f
        var minFloorClearance = 0f
        var trashHoverSec = 0f
        var pending = Vector3.ZERO
    }
    private class Pinch(val id: Long) {
        val gate = PinchAssistGate()
        var last = Vector3.ZERO
    }
    private val left = Pinch(HAND_LEFT_POINTER_ID)
    private val right = Pinch(HAND_RIGHT_POINTER_ID)
    private fun pinchGateFor(handId: Long?): PinchAssistGate? = when (handId) {
        left.id -> left.gate
        right.id -> right.gate
        else -> null
    }
    private fun disarmExternalDrag(pointerId: Long, drag: ActiveDrag, nowMs: Long) {
        if (pointerId == left.id || pointerId == right.id) return
        val mapped = pinchGateFor(drag.hand)
        if (mapped != null) {
            mapped.notifyExternalDragEnded(nowMs)
        } else {
            left.gate.notifyExternalDragEnded(nowMs)
            right.gate.notifyExternalDragEnded(nowMs)
        }
    }
    private val activeDrags = LinkedHashMap<Long, ActiveDrag>()
    // Snapshot only when ownership changes. Fusion can synchronously remove two entries mid-frame.
    private var frameDrags = emptyArray<ActiveDrag>()
    private val trackingBridge = SpatialTrackingBridge()
    private val fallbackEye = Vector3(0f, 1.22f, 0f)
    private val eyePos: Vector3
        get() = when {
            trackingBridge.hasHeadPose -> trackingBridge.headPos
            trackingBridge.hasEyeGaze -> trackingBridge.eyeOrigin
            else -> workbench?.anchorPosition?.let { Vector3(it.x, it.y + .28f, it.z + .56f) } ?: fallbackEye
        }
    private val headForward: Vector3
        get() = when {
            trackingBridge.hasHeadPose -> trackingBridge.headFwd
            trackingBridge.hasEyeGaze -> trackingBridge.eyeDir
            else -> Vector3(0f, 0f, -1f)
        }

    private fun effectiveFloorHeight(): Float {
        val roomFloor = snapshot.room.floorHeight()
        if (snapshot.room.surfaces.any { it.isLive && it.category == SurfaceCategory.FLOOR }) return roomFloor
        val eye = eyePos
        return if ((trackingBridge.hasHeadPose || trackingBridge.hasEyeGaze) && eye.y < .45f) {
            minOf(roomFloor, eye.y - 1.15f)
        } else roomFloor
    }
    private var permissionTimer = 0f
    private val handleTargets = linkedSetOf<Entity>()
    val handleTargetEntities: Set<Entity> = Collections.unmodifiableSet(handleTargets)
    private var dockHandle: Entity? = null
    private var dockHandlePos = Vector3.ZERO
    private var dockHandleOffsetY = -0.170f
    private var dockPos = Vector3.ZERO
    private var dockYaw = 0f
    private var dockPitch = -4f
    private var userMovedWorkspace = false
    private var workspaceAutoCalibrated = false
    private val probe = TargetProbe()
    private var gazeRing: Entity? = null
    private var gazeLockedEntity: Entity? = null
    private var ringPosition = Vector3.ZERO
    private var ringYaw = Float.NaN
    private var lastEventId = 0L
    private var carouselCycleTimer = 0f
    private var carouselCycleSeed = 1L
    private var pendingRefillTimer = -1f
    private val protectedOrbUntilMs = HashMap<Long, Long>()
    private var customLaunchOrigin: Vector3? = null
    private var unsubscribe: (() -> Unit)? = null
    private var sceneScope: CoroutineScope? = null
    private var resourceRegistry: SceneResourceRegistry? = null
    private var workbench: WorkbenchRingView? = null
    private var world: RoomWorldRenderer? = null
    private var creatures: FloorCreatureSystem? = null
    private var lightingRig: ChristmasLightingRig? = null
    private var atmosphere: RoomChristmasAtmosphere? = null

    fun attachToView(
        content: SpatialViewContent,
        dockEntity: Entity?,
        finaleCaptionEntity: Entity?,
        dockHalfHeightMeters: Float = 0.148f,
    ) {
        if (disposed) return
        dockHandleOffsetY = -(dockHalfHeightMeters.coerceIn(0.10f, 0.24f) + 0.022f)
        if (!attached) {
            content.addEntity(rootEntity)
            attached = true
        }
        // Mount panels as siblings. A recursive destroy of our root must never reach the view's panels.
        if (dockEntity != null && dock !== dockEntity && dockEntity !in content.entities) {
            content.addEntity(dockEntity)
        }
        if (finaleCaptionEntity != null && caption !== finaleCaptionEntity && finaleCaptionEntity !in content.entities) {
            content.addEntity(finaleCaptionEntity)
        }
        dock = dockEntity
        caption = finaleCaptionEntity
        applyWorkspace(defaultSeatedWorkspacePose())
        finaleCaptionEntity?.enabled = snapshot.atmosphere.showFinaleCaption
    }

    private fun applyWorkspace(pose: WorkspacePose) {
        workbench?.setAnchorPose(pose.workbenchPos.spatial(), pose.workbenchYawDeg)
        dockPos = pose.dockPos.spatial()
        dockYaw = pose.dockYawDeg
        dockPitch = pose.dockPitchDeg
        syncDock()
        caption?.transform()?.apply {
            setPosition(pose.finalePos.spatial())
            setEulerAngles(EulerAngles(0f, pose.finaleYawDeg, 0f))
        }
    }

    private fun syncDock() {
        val rotation = EulerAngles(dockPitch, dockYaw, 0f).toQuat()
        dock?.transform()?.apply {
            setPosition(dockPos)
            setQuaternion(rotation)
        }
        dockHandlePos = dockPos + rotation.rotateVector(Vector3(0f, dockHandleOffsetY, 0f))
        dockHandle?.transform()?.apply {
            setPosition(dockHandlePos)
            setQuaternion(rotation)
        }
    }

    private fun autoCalibrateWorkspace() {
        applyWorkspace(computeWorkspacePoseFromHead(eyePos.vec(), headForward.vec(), effectiveFloorHeight()))
        workspaceAutoCalibrated = true
    }

    fun recenterWorkspace() {
        if (disposed) return
        cancelAllDrags()
        userMovedWorkspace = false
        workspaceAutoCalibrated = false
        if (trackingBridge.hasHeadPose || trackingBridge.hasEyeGaze) autoCalibrateWorkspace()
        else applyWorkspace(defaultSeatedWorkspacePose())
    }

    fun isDragEngaged(pointerId: Long): Boolean = activeDrags[pointerId]?.engaged == true

    fun start(scope: CoroutineScope) {
        if (disposed || sceneScope != null || !scope.isActive) return
        val child = CoroutineScope(SupervisorJob(scope.coroutineContext[Job]) + Dispatchers.Main.immediate)
        sceneScope = child
        try {
            val registry = SceneResourceRegistry(child, context.applicationContext.assets)
            resourceRegistry = registry
            val catalog = ChristmasRuntime.catalog
            // Mounting the ring and the initial snapshot starts coalesced GLB loads immediately.
            workbench = WorkbenchRingView(rootEntity, registry, catalog, orbTargets).also { it.sync(snapshot) }
            handleTargets.addAll(checkNotNull(workbench).handleEntities)
            if (dock != null) {
                dockHandle = registry.moveHandle(rootEntity, "dock_move_handle", "拖动调整菜单位置",
                    Vector3(.26f, .052f, .052f)).also { handleTargets.add(it) }
                syncDock()
            }
            gazeRing = rootEntity.child("gaze_lock_ring").apply {
                enabled = false
                part("gold_outline", registry.torus(.60f, .009f), registry.unlitOpaque(GOLD))
                    .transform().setEulerAngles(EulerAngles(90f, 0f, 0f))
            }
            trackingBridge.start(context)
            world = RoomWorldRenderer(rootEntity, registry, catalog, roomTargets, roomSpatialManager::sampleSupportHeight)
            creatures = FloorCreatureSystem(rootEntity, registry, catalog, roomTargets) { id, pos, tossed, freeDrop ->
                if (!disposed) ChristmasRuntime.dispatch(GameCommand.RelocateCreature(id, pos, tossed, freeDrop))
            }
            atmosphere = RoomChristmasAtmosphere(rootEntity, registry)
            lightingRig = ChristmasLightingRig(rootEntity)
            ChristmasEcsSystem.attach(this)
            roomSpatialManager.start(rootEntity, context) { room ->
                if (!disposed) ChristmasRuntime.dispatch(GameCommand.UpdateRoomSnapshot(room))
            }
            // observe delivers synchronously before returning the unsubscribe handle.
            var initialFailure: Throwable? = null
            val cancel = ChristmasRuntime.observe {
                if (unsubscribe != null) applySnapshot(it)
                else runCatching { applySnapshot(it) }.onFailure { error -> initialFailure = error }
            }
            if (disposed) cancel() else unsubscribe = cancel
            initialFailure?.let { throw it }
            if (!disposed && !snapshot.isDemoMode && snapshot.orbs.size < ORB_LIMIT) {
                ChristmasRuntime.dispatch(
                    GameCommand.CycleWorkbenchOrbs(fillOnly = true, seed = SystemClock.uptimeMillis() xor (++carouselCycleSeed))
                )
            }
            if (!disposed) {
                child.launch {
                    delay(PREWARM_STARTUP_DELAY_MS)
                    if (!disposed) registry.startPrewarm(PREWARM_MODELS)
                }
            }
        } catch (failure: Throwable) {
            dispose()
            throw failure
        }
    }

    fun requestRoomPermissionIfNeeded(activity: Activity?) {
        if (!disposed && requestSpatialPermissionsIfNeeded(activity)) roomSpatialManager.refreshScan()
    }

    fun refreshRoomScan() {
        if (!disposed) roomSpatialManager.refreshScan()
    }

    private fun ownerOf(entity: Entity): Entity? {
        var current: Entity? = entity
        while (current != null && current !== rootEntity && current.valid) {
            if (current in orbTargets || current in roomTargets || current in handleTargets) return current
            current = current.getParent()
        }
        return null
    }

    private val inputEnabled get() = !disposed && !paused && !snapshot.isDemoMode && sceneScope != null

    fun onEntityTapped(entity: Entity, pickupPlayed: Boolean = false) {
        if (!inputEnabled) return
        val owner = ownerOf(entity) ?: return
        workbench?.idOf(owner)?.let {
            if (!pickupPlayed && snapshot.selectedOrbId == null) audioEngine.play(ChristmasCue.PICKUP)
            ChristmasRuntime.dispatch(GameCommand.SelectOrb(it))
            return
        }
        world?.idOf(owner)?.let {
            ChristmasRuntime.dispatch(GameCommand.InteractProp(it))
            return
        }
        creatures?.idOf(owner)?.let { ChristmasRuntime.dispatch(GameCommand.CheerCreature(it)) }
    }

    fun tossPlayfulCreature(): Boolean {
        if (disposed || paused || sceneScope?.isActive != true) return false
        val tossed = creatures?.tossPlayfulCreature() == true
        if (tossed) audioEngine.play(ChristmasCue.CREATURE_CHEER)
        return tossed
    }

    private fun pinchPosition(id: Long?): Vector3? = when (id) {
        left.id -> if (trackingBridge.hasLeftPinch) trackingBridge.leftPinchPos else null
        right.id -> if (trackingBridge.hasRightPinch) trackingBridge.rightPinchPos else null
        else -> null
    }

    private fun closestHand(device: Vector3): Long {
        // SpatialPointerInfo has no handedness. Use nearest tracked pinch, falling back to
        // the device's side of the head while the tracking provider is still starting.
        var leftBusy = false
        var rightBusy = false
        for (other in frameDrags) {
            if (other.id == left.id || other.id == right.id) continue
            if (other.hand == left.id) leftBusy = true
            if (other.hand == right.id) rightBusy = true
        }
        if (leftBusy && !rightBusy) return right.id
        if (rightBusy && !leftBusy) return left.id
        val lPinched = PinchAssistGate.isPhysicallyPinched(
            trackingBridge.hasLeftPinch, trackingBridge.leftPinchValue, trackingBridge.leftTipDist,
        )
        val rPinched = PinchAssistGate.isPhysicallyPinched(
            trackingBridge.hasRightPinch, trackingBridge.rightPinchValue, trackingBridge.rightTipDist,
        )
        if (lPinched && !rPinched) return left.id
        if (rPinched && !lPinched) return right.id
        if (trackingBridge.hasLeftPinch && trackingBridge.hasRightPinch) {
            val valDiff = trackingBridge.leftPinchValue - trackingBridge.rightPinchValue
            if (valDiff >= 0.10f) return left.id
            if (valDiff <= -0.10f) return right.id
            val lTip = trackingBridge.leftTipDist
            val rTip = trackingBridge.rightTipDist
            if (lTip.isFinite() && rTip.isFinite()) {
                val tipDiff = rTip - lTip
                if (tipDiff >= 0.015f) return left.id
                if (tipDiff <= -0.015f) return right.id
            }
        }
        val l = pinchPosition(left.id)
        val r = pinchPosition(right.id)
        if (l == null && r == null) {
            val f = trackingBridge.headFwd
            val side = -(device.x - eyePos.x) * f.z + (device.z - eyePos.z) * f.x
            return if (side < 0f) left.id else right.id
        }
        if (l == null) return right.id
        if (r == null) return left.id
        return if (distanceSquared(device, l) < distanceSquared(device, r)) left.id else right.id
    }

    fun onPointerDown(id: Long, entity: Entity, kind: InteractionKind, device: Vector3): Boolean {
        if (!isGrabAllowedInteraction(kind == InteractionKind.Poke)) return false
        if (!inputEnabled || id in activeDrags) return false
        val target = ownerOf(entity) ?: return false
        val type = when {
            target in orbTargets -> DragKind.ORB
            target === dockHandle -> DragKind.DOCK_HANDLE
            target in handleTargets -> DragKind.WORKBENCH_HANDLE
            world?.idOf(target) != null -> DragKind.PROP
            creatures?.idOf(target) != null -> DragKind.CREATURE
            else -> return false
        }
        val assist = id == left.id || id == right.id
        val isRemoteKind = kind != InteractionKind.DirectPinch
        val hasTrackedHandPinch = trackingBridge.hasLeftPinch || trackingBridge.hasRightPinch
        val hand = when {
            assist -> id
            kind == InteractionKind.Pointer && !hasTrackedHandPinch -> null
            else -> closestHand(device)
        }
        for (other in frameDrags) {
            val synthetic = other.id == left.id || other.id == right.id
            val sameHand = hand != null && other.hand == hand
            if (assist && sameHand) return false
            if (!assist && synthetic && (sameHand || other.target === target)) {
                onPointerUp(other.id, cancelled = true)
            } else if (other.target === target) {
                return false
            } else if (!assist && isRemoteKind && other.kind != InteractionKind.DirectPinch) {
                return false
            }
        }
        val nowMs = SystemClock.uptimeMillis()
        if (!assist) pinchGateFor(hand)?.notifyExternalDragActive(nowMs)
        val drag = ActiveDrag(id, target, type, kind, hand, nowMs)
        val initialPinch = pinchPosition(hand)
        drag.downPinchPos = initialPinch
        drag.lastPinch = initialPinch
        activeDrags[id] = drag
        frameDrags = activeDrags.values.toTypedArray()
        // Direct near-hand pinch engages immediately; remote/gaze waits briefly (~150ms hold or 1cm move) so quick taps still tap.
        return if ((assist && kind == InteractionKind.DirectPinch) ||
            (type == DragKind.ORB && kind == InteractionKind.DirectPinch)
        ) engage(drag) else true
    }

    private fun populateVisualMetrics(drag: ActiveDrag, currentPos: Vector3) {
        when (drag.type) {
            DragKind.ORB -> {
                drag.visualSpan = .09f
                drag.bottomPivotOffset = 0f
                drag.minFloorClearance = .14f
                drag.initialObjectCenter = currentPos
            }
            DragKind.PROP -> {
                val propId = world?.idOf(drag.target)
                val metrics = propId?.let { world?.visualMetrics(it) }
                if (metrics != null) {
                    val (heldSpan, heldHeight, bottomPivot) = metrics
                    drag.visualSpan = heldSpan.coerceIn(.14f, .60f)
                    drag.bottomPivotOffset = if (bottomPivot) (heldHeight * .36f).coerceIn(.05f, .20f) else 0f
                    drag.minFloorClearance = .24f
                    drag.initialObjectCenter = Vector3(
                        currentPos.x,
                        currentPos.y + (if (bottomPivot) heldHeight * .5f else 0f),
                        currentPos.z,
                    )
                } else {
                    drag.visualSpan = .24f
                    drag.bottomPivotOffset = .08f
                    drag.minFloorClearance = .24f
                    drag.initialObjectCenter = currentPos
                }
            }
            DragKind.CREATURE -> {
                val creatureId = creatures?.idOf(drag.target)
                val heldHeight = creatureId?.let { creatures?.visualHeightOf(it) } ?: .46f
                drag.visualSpan = heldHeight.coerceIn(.34f, .54f)
                drag.bottomPivotOffset = (heldHeight * .35f).coerceIn(.10f, .18f)
                drag.minFloorClearance = .26f
                drag.initialObjectCenter = Vector3(currentPos.x, currentPos.y + heldHeight * .5f, currentPos.z)
            }
            else -> {
                drag.visualSpan = .10f
                drag.bottomPivotOffset = 0f
                drag.minFloorClearance = 0f
                drag.initialObjectCenter = currentPos
            }
        }
    }

    private fun resolveSafePullTarget(drag: ActiveDrag, fallbackCurrentPos: Vector3): Vector3 {
        val floor = effectiveFloorHeight()
        val sightRef = if (drag.initialObjectCenter !== Vector3.ZERO) drag.initialObjectCenter else fallbackCurrentPos
        return GazeForcePullMath.computeSafePullTarget(
            eyePos = eyePos.vec(),
            objectPos = sightRef.vec(),
            trackedPinchPos = pinchPosition(drag.hand)?.vec(),
            floorY = floor,
            bottomPivotOffset = drag.bottomPivotOffset,
            visualSpan = drag.visualSpan,
            headForward = headForward.vec(),
            minFloorClearance = drag.minFloorClearance,
        ).spatial()
    }

    private fun engage(drag: ActiveDrag): Boolean {
        if (drag.engaged) return true
        val p = drag.id
        val owner = drag.target
        drag.engaged = when (drag.type) {
            DragKind.ORB -> workbench?.idOf(owner)?.let { workbench?.begin(p, it) } == true
            DragKind.PROP -> world?.idOf(owner)?.let { world?.beginDrag(p, it, snapshot.room) } == true
            DragKind.CREATURE -> creatures?.idOf(owner)?.let { creatures?.beginGrab(p, it) } == true
            else -> true
        }
        if (!drag.engaged) {
            forget(p)
            return false
        }
        if (drag.type == DragKind.ORB) {
            workbench?.autoFusePartner(p)?.let {
                combine(p, it)
                return false
            }
        }
        val currentPos = if (drag.type == DragKind.ORB || drag.type == DragKind.PROP || drag.type == DragKind.CREATURE) {
            position(drag)
        } else null
        if (currentPos != null) {
            populateVisualMetrics(drag, currentPos)
            val pullTarget = resolveSafePullTarget(drag, currentPos)
            val isRemote = drag.kind != InteractionKind.DirectPinch ||
                distanceSquared(currentPos, pullTarget) > 0.28f * 0.28f
            if (isRemote && distanceSquared(currentPos, pullTarget) > 0.05f * 0.05f) {
                drag.reelActive = true
                drag.reelElapsed = 0f
                drag.capturedInHand = false
                drag.reelTarget = pullTarget
            } else {
                drag.reelActive = false
                drag.capturedInHand = isRemote
                drag.lastPinch = pinchPosition(drag.hand)
            }
        }
        val tip = when (drag.hand) {
            left.id -> trackingBridge.leftTipDist
            right.id -> trackingBridge.rightTipDist
            else -> Float.NaN
        }
        Log.i(INPUT_LOG_TAG, "grab_start ptr=$p type=${drag.type} kind=${drag.kind} hand=${drag.hand} reel=${drag.reelActive} tip=$tip")
        audioEngine.play(if (drag.type == DragKind.CREATURE) ChristmasCue.CREATURE_CHEER else ChristmasCue.PICKUP)
        return drag.engaged
    }

    private fun position(drag: ActiveDrag): Vector3? = when (drag.type) {
        DragKind.ORB -> workbench?.draggedWorldPosition(drag.id)
        DragKind.PROP -> world?.draggedPosition(drag.id)
        DragKind.CREATURE -> creatures?.draggedPosition(drag.id)
        else -> null
    }

    private fun clampStep(step: Vector3, maxStep: Float): Vector3 {
        val d2 = distanceSquared(step, Vector3.ZERO)
        if (!d2.isFinite() || d2 <= 0f) return Vector3.ZERO
        if (d2 <= maxStep * maxStep) return step
        val s = maxStep / sqrt(d2)
        return Vector3(step.x * s, step.y * s, step.z * s)
    }

    fun onPointerMove(pointerId: Long, delta: Vector3, deviceDelta: Vector3) {
        val drag = activeDrags[pointerId] ?: return
        if (!inputEnabled || !delta.isFinite() || !deviceDelta.isFinite() || !engage(drag)) return
        if (pointerId != left.id && pointerId != right.id) {
            pinchGateFor(drag.hand)?.notifyExternalDragActive(SystemClock.uptimeMillis())
        }
        if (drag.type == DragKind.WORKBENCH_HANDLE || drag.type == DragKind.DOCK_HANDLE) {
            userMovedWorkspace = true
            drag.pending = drag.pending + delta
            return
        }
        if (drag.reelActive) return
        if (drag.capturedInHand || drag.kind == InteractionKind.GazePinch || drag.kind == InteractionKind.RayBasedPinch) {
            // When HandTrackingProvider is tracking the pinching hand, tickInteraction drives 1:1 hand deltas
            // at frame rate so eye saccades on GazePinch never yank the held item.
            if (pointerId != left.id && pointerId != right.id && pinchPosition(drag.hand) != null) return
            val step = clampStep(delta, 0.22f)
            if (distanceSquared(step, Vector3.ZERO) > 1e-10f) moveObject(drag, step)
            return
        }
        moveObject(drag, clampStep(delta, 0.35f))
    }

    private fun isOverTrashMouth(drag: ActiveDrag): Boolean {
        val bench = workbench ?: return false
        // NEVER absorb workbench orbs! Only already-placed room props and creatures can be discarded in the trash bin.
        if (drag.type != DragKind.PROP && drag.type != DragKind.CREATURE) return false
        // Never arm trash capture while an item is still reeling toward the user's hand.
        if (drag.reelActive) return false
        val bin = bench.trashBinMouthWorld().vec()
        val rawPos = position(drag) ?: return false
        val rawVec = rawPos.vec()
        val centerVec = Vec3(rawPos.x, rawPos.y + drag.bottomPivotOffset * .5f, rawPos.z)
        return TrashBinCaptureMath.isOverBinMouth(rawVec, bin) ||
            TrashBinCaptureMath.isOverBinMouth(centerVec, bin)
    }

    private fun isTrashArmed(drag: ActiveDrag): Boolean =
        isOverTrashMouth(drag) && drag.trashHoverSec >= TrashBinCaptureMath.ARM_DWELL_SECONDS

    private fun updateTrashAndOrbDropPreview() {
        val bench = workbench ?: return
        var anyTrashArmed = false
        var previewOrbDrag: ActiveDrag? = null
        for (d in frameDrags) {
            if (!d.engaged) continue
            if (isTrashArmed(d)) {
                anyTrashArmed = true
            } else if (d.type == DragKind.ORB && bench.outsideRing(d.id) && bench.partnerId(d.id) == null) {
                previewOrbDrag = d
            }
        }
        bench.setTrashHighlight(anyTrashArmed)
        if (anyTrashArmed) {
            world?.setSnapHighlight(null)
            world?.hideExternalDropPreview()
            return
        }
        if (previewOrbDrag != null) {
            val elemId = bench.draggedElementId(previewOrbDrag.id)
            val orbPos = bench.draggedWorldPosition(previewOrbDrag.id)
            if (elemId != null && orbPos != null) {
                val def = ChristmasRuntime.catalog[elemId]
                val attachPreview = accessoryTarget(previewOrbDrag, preview = true)
                if (attachPreview == null && !isAccessoryElement(elemId) &&
                    def.spatialRole != SpatialRole.INGREDIENT && def.spatialRole != SpatialRole.ROOM_ATMOSPHERE
                ) {
                    world?.previewExternalDrop(orbPos, def.spatialRole, snapshot.room, def.modelName)
                } else if (isAccessoryElement(elemId)) {
                    // If an accessory orb (e.g. santa_hat, stockings) isn't snapping to a host, show surface drop reticle if placeable!
                    if (def.spatialRole != SpatialRole.INGREDIENT) {
                        world?.previewExternalDrop(orbPos, def.spatialRole, snapshot.room, def.modelName)
                    } else {
                        world?.hideExternalDropPreview()
                    }
                } else {
                    world?.hideExternalDropPreview()
                }
            }
        } else {
            world?.hideExternalDropPreview()
        }
    }

    private fun moveObject(drag: ActiveDrag, delta: Vector3) {
        val effFloor = effectiveFloorHeight()
        when (drag.type) {
            DragKind.ORB -> workbench?.drag(drag.id, delta, drag.reelActive)?.let { other ->
                workbench?.setTrashHighlight(false)
                world?.hideExternalDropPreview()
                combine(drag.id, other)
                return
            }
            DragKind.PROP -> world?.drag(drag.id, delta, snapshot.room, drag.reelActive, effFloor)
            DragKind.CREATURE -> {
                creatures?.dragCreature(drag.id, delta, drag.reelActive, effFloor)
                updateTrashAndOrbDropPreview()
                return
            }
            else -> return
        }
        if (drag.type == DragKind.PROP) accessoryTarget(drag, preview = true)
        updateTrashAndOrbDropPreview()
    }

    private fun moveHandle(drag: ActiveDrag, factor: Float) {
        val pending = drag.pending
        if (pending === Vector3.ZERO) return
        val finish = factor == 1f || distanceSquared(pending, Vector3.ZERO) < 1e-8f
        val delta = if (finish) pending else Vector3(pending.x * factor, pending.y * factor, pending.z * factor)
        drag.pending = if (finish) Vector3.ZERO else pending - delta
        val floor = snapshot.room.floorHeight()
        val ceiling = snapshot.room.ceilingHeight(floor)
        if (drag.type == DragKind.WORKBENCH_HANDLE) {
            workbench?.moveAnchorBy(delta, floor, ceiling)
        } else {
            val p = dockPos + delta
            dockPos = Vector3(p.x.coerceIn(-8f, 8f), p.y.coerceIn(floor, ceiling), p.z.coerceIn(-8f, 8f))
            val eye = eyePos
            val facing = atan2(eye.x - dockPos.x, eye.z - dockPos.z) * 360f / TAU
            dockYaw += angleDelta(dockYaw, facing) * factor
            syncDock()
        }
    }

    // Preview and release use the same distance test. Recheck on release since hosts can roam.
    private fun accessoryTarget(drag: ActiveDrag, preview: Boolean): GameCommand.AttachAccessory? {
        val renderer = world ?: return null
        val orb = drag.type == DragKind.ORB
        val pointer = drag.id
        val id = if (orb) workbench?.draggedElementId(pointer) else renderer.draggedElementId(pointer)
        if (id == null || !isAccessoryElement(id) ||
            (orb && (workbench?.outsideRing(pointer) != true || workbench?.partnerId(pointer) != null))) {
            if (preview) renderer.setSnapHighlight(null)
            return null
        }
        val p = position(drag) ?: return null
        val source = if (orb) null else renderer.draggedPropId(pointer)
        val creature = creatures?.findNearestAccessoryHost(p)
        val prop = renderer.findNearestAccessoryHost(p, source)
        val creatureDistance = creature?.distance ?: Float.MAX_VALUE
        val propDistance = prop?.distance ?: Float.MAX_VALUE
        if (orb && ChristmasRuntime.catalog[id].spatialRole == SpatialRole.INGREDIENT) {
            val position = Vec3(p.x, p.y, p.z)
            var best = minOf(.45f, creatureDistance, propDistance)
            var tableId: String? = null
            var point = Vec3.ZERO
            var yaw = 0f
            for (table in snapshot.room.surfaces) {
                if (table.category != SurfaceCategory.TABLE) continue
                val q = table.tablePoint(position)
                val distance = q.distanceTo(position)
                if (distance <= best) {
                    best = distance
                    tableId = table.id
                    point = q
                    yaw = table.yawDeg
                }
            }
            if (tableId != null) {
                if (preview) {
                    renderer.setSnapHighlight(Vector3(point.x, point.y + .014f, point.z), .18f)
                    return null
                }
                return GameCommand.AttachAccessory(id, AccessoryHostType.FURNITURE, tableId,
                    position = point, yawDeg = yaw)
            }
        }
        if (creature != null && creatureDistance <= propDistance) {
            if (preview) {
                renderer.setSnapHighlight(creature.highlightPosition, creature.radius)
                return null
            }
            return GameCommand.AttachAccessory(id, AccessoryHostType.CREATURE, creature.creatureId.toString(),
                consumePropId = source)
        }
        if (prop != null) {
            if (preview) {
                renderer.setSnapHighlight(prop.highlightPosition, prop.radius)
                return null
            }
            return GameCommand.AttachAccessory(id, AccessoryHostType.PROP, prop.propId.toString(), consumePropId = source)
        }
        if (preview) renderer.setSnapHighlight(null)
        return null
    }

    private fun forget(id: Long) {
        if (activeDrags.remove(id) != null) frameDrags = activeDrags.values.toTypedArray()
    }

    private fun combine(pointer: Long, other: Long) {
        val bench = workbench ?: return
        val id = bench.draggedId(pointer) ?: return
        val partner = bench.pointerFor(other)
        val nowMs = SystemClock.uptimeMillis()
        activeDrags[pointer]?.let { disarmExternalDrag(pointer, it, nowMs) }
        bench.release(pointer)
        forget(pointer)
        if (partner != null) {
            activeDrags[partner]?.let { disarmExternalDrag(partner, it, nowMs) }
            bench.release(partner)
            forget(partner)
        }
        Log.i(INPUT_LOG_TAG, "grab_combine ptr=$pointer other=$other")
        workbench?.setTrashHighlight(false)
        world?.setSnapHighlight(null)
        world?.hideExternalDropPreview()
        ChristmasRuntime.dispatch(GameCommand.CombineOrbs(id, other, nextOpId()))
    }

    fun onPointerTap(pointerId: Long, entity: Entity) {
        // A two-hand fusion may already have consumed this pointer.
        if (pointerId !in activeDrags) return
        val partner = workbench?.partnerId(pointerId)
        if (partner != null && workbench?.pointerFor(partner) != null) {
            combine(pointerId, partner)
            return
        }
        onPointerUp(pointerId, cancelled = true)
        onEntityTapped(entity, pickupPlayed = entity in orbTargets)
    }

    fun onPointerUp(pointerId: Long, cancelled: Boolean = false) {
        val drag = activeDrags[pointerId] ?: return
        disarmExternalDrag(pointerId, drag, SystemClock.uptimeMillis())
        forget(pointerId)
        if (!drag.engaged) return
        val cancel = cancelled || !inputEnabled
        Log.i(INPUT_LOG_TAG, "grab_end ptr=$pointerId type=${drag.type} kind=${drag.kind} hand=${drag.hand} cancel=$cancel")
        world?.setSnapHighlight(null)
        when (drag.type) {
            DragKind.ORB -> {
                val bench = workbench ?: return
                val id = bench.draggedId(pointerId) ?: return
                if (cancel) {
                    bench.release(pointerId)
                    updateTrashAndOrbDropPreview()
                    return
                }
                val floor = snapshot.room.floorHeight()
                val ceiling = snapshot.room.ceilingHeight(floor)
                val releaseWorld = bench.draggedWorldPosition(pointerId)
                val predicted = bench.predictedOrbDropWorld(pointerId, floor, ceiling)
                bench.partnerId(pointerId)?.let {
                    updateTrashAndOrbDropPreview()
                    return combine(pointerId, it)
                }
                val element = bench.draggedElementId(pointerId)
                val isOutside = predicted?.second == true
                val targetWorld = predicted?.first ?: releaseWorld
                val command = if (!isOutside || element == null) null else {
                    accessoryTarget(drag, false) ?: run {
                        val def = ChristmasRuntime.catalog[element]
                        when (def.spatialRole) {
                            SpatialRole.INGREDIENT -> null
                            SpatialRole.ROOM_ATMOSPHERE -> GameCommand.DeployOrbToRoom(id, freeSurfaceId = "sky")
                            else -> if (targetWorld != null) {
                                val drop = resolveDropSurface(
                                    targetWorld, def.spatialRole, snapshot.room, roomSpatialManager::sampleSupportHeight,
                                )
                                customLaunchOrigin = releaseWorld
                                GameCommand.DeployOrbToRoom(
                                    instanceId = id,
                                    customTarget = drop.position,
                                    freeSurfaceId = drop.surfaceId,
                                    freeYawDeg = drop.yawDeg,
                                )
                            } else GameCommand.DeployOrbToRoom(id)
                        }
                    }
                }
                bench.release(pointerId)
                updateTrashAndOrbDropPreview()
                if (command != null) {
                    try {
                        ChristmasRuntime.dispatch(command)
                    } finally {
                        customLaunchOrigin = null
                    }
                }
            }
            DragKind.PROP -> {
                val renderer = world ?: return
                if (cancel) {
                    renderer.cancelDrag(pointerId)
                    updateTrashAndOrbDropPreview()
                    return
                }
                val propId = renderer.draggedPropId(pointerId)
                val speed = renderer.releaseSpeedMps(pointerId)
                if (propId != null && TrashBinCaptureMath.shouldDisposeOnRelease(
                        drag.trashHoverSec, isOverTrashMouth(drag), speed,
                    )
                ) {
                    renderer.cancelDrag(pointerId)
                    updateTrashAndOrbDropPreview()
                    ChristmasRuntime.dispatch(GameCommand.RemoveProp(propId))
                    return
                }
                val attach = accessoryTarget(drag, false)
                val (id, drop) = renderer.endDrag(pointerId, snapshot.room) ?: return
                updateTrashAndOrbDropPreview()
                val before = snapshot.props
                ChristmasRuntime.dispatch(attach ?: GameCommand.RelocateProp(id, drop.position, drop.surfaceId,
                    drop.yawDeg, freePlacement = true))
                if (snapshot.props == before) renderer.snapBack(id)
            }
            DragKind.CREATURE -> {
                val sys = creatures ?: return
                val speed = sys.releaseSpeedMps(pointerId)
                if (!cancel && TrashBinCaptureMath.shouldDisposeOnRelease(
                        drag.trashHoverSec, isOverTrashMouth(drag), speed,
                    )
                ) {
                    val creatureId = sys.cancelGrabForDisposal(pointerId)
                    updateTrashAndOrbDropPreview()
                    if (creatureId != null) ChristmasRuntime.dispatch(GameCommand.RemoveCreature(creatureId))
                    return
                }
                sys.releaseCreature(pointerId, cancel)
                updateTrashAndOrbDropPreview()
            }
            else -> if (!cancel) moveHandle(drag, 1f)
        }
    }

    fun cancelAllDrags() {
        for (drag in frameDrags) onPointerUp(drag.id, cancelled = true)
        workbench?.setTrashHighlight(false)
        world?.hideExternalDropPreview()
        left.gate.reset()
        right.gate.reset()
    }

    private fun activeLockedOrbIds(nowMs: Long = SystemClock.uptimeMillis()): Set<Long> {
        val benchLocked = workbench?.lockedOrbIds().orEmpty()
        if (protectedOrbUntilMs.isEmpty()) return benchLocked
        val out = HashSet<Long>(benchLocked.size + protectedOrbUntilMs.size)
        out.addAll(benchLocked)
        val iter = protectedOrbUntilMs.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val orbId = entry.key
            if (entry.value <= nowMs || snapshot.orbs.none { it.instanceId == orbId }) {
                iter.remove()
            } else {
                out.add(orbId)
            }
        }
        return out
    }

    private fun applySnapshot(next: GameSnapshot) {
        if (disposed) return
        val previous = snapshot
        val changedSession = previous.isDemoMode != next.isDemoMode ||
            previous.orbs.firstOrNull()?.instanceId != next.orbs.firstOrNull()?.instanceId
        if (changedSession) {
            cancelAllDrags()
            protectedOrbUntilMs.clear()
            workbench?.resetEffects()
            world?.resetEffects()
            creatures?.resetEffects()
        }
        snapshot = next
        val initial = visualMode == null
        val surfacesChanged = initial || previous.room.surfaces != next.room.surfaces
        val propsLayoutChanged = initial || !samePropLayout(previous.props, next.props)
        val creaturesLayoutChanged = initial || !sameCreatureLayout(previous.creatures, next.creatures)
        val worldAttachmentsChanged = initial ||
            !sameFilteredAttachments(previous.attachments, next.attachments, creaturesOnly = false)
        val creatureAttachmentsChanged = initial ||
            !sameFilteredAttachments(previous.attachments, next.attachments, creaturesOnly = true)
        val prevSnowCap = visualMode?.let { it.snowfallActive || it.wonderlandFrostActive }
        val nextSnowCap = next.atmosphere.snowfallActive || next.atmosphere.wonderlandFrostActive
        val snowCapChanged = initial || prevSnowCap != nextSnowCap

        if (initial || previous.orbs != next.orbs || previous.selectedOrbId != next.selectedOrbId) {
            workbench?.sync(next)
        }
        if (propsLayoutChanged || worldAttachmentsChanged || snowCapChanged) {
            world?.sync(next.props, nextSnowCap, next.attachments)
        }
        if (initial || lightingInputsChanged(previous, next)) {
            lightingRig?.sync(next)
        }
        if (initial ||
            !sameObstacleSurfaces(previous.room.surfaces, next.room.surfaces) ||
            !sameLandmarkProps(previous.props, next.props) ||
            creaturesLayoutChanged ||
            creatureAttachmentsChanged
        ) {
            creatures?.sync(next)
        }
        for (drag in frameDrags) {
            if (drag.target !in orbTargets && drag.target !in roomTargets && drag.target !in handleTargets)
                forget(drag.id)
        }
        if (initial ||
            surfacesChanged ||
            previous.room.source != next.room.source ||
            atmosphereVisualsChanged(visualMode, next.atmosphere) ||
            hasAtmospherePropsChanged(previous.props, next.props)
        ) {
            atmosphere?.sync(next)
        }
        if (visualMode != next.atmosphere) {
            val oldMode = visualMode
            val mode = next.atmosphere
            visualMode = mode
            if (oldMode == null || oldMode.showFinaleCaption != mode.showFinaleCaption) {
                caption?.enabled = mode.showFinaleCaption
            }
            if (oldMode == null ||
                oldMode.showMeshScanOverlay != mode.showMeshScanOverlay ||
                oldMode.wonderlandFrostActive != mode.wonderlandFrostActive
            ) {
                roomSpatialManager.setVisualMode(mode.showMeshScanOverlay, mode.wonderlandFrostActive)
            }
        }
        var maxId = lastEventId
        var lastMode = previous.atmosphere
        for (event in next.events) {
            if (event.eventId <= lastEventId) continue
            handleEvent(event, lastMode)
            if (event is GameEvent.AtmosphereChanged) lastMode = event.atmosphere
            maxId = maxOf(maxId, event.eventId)
        }
        if (next.events.isNotEmpty() && (maxId > lastEventId || previous.isDemoMode != next.isDemoMode)) {
            lastEventId = maxId
            mainHandler.post {
                if (!disposed) ChristmasRuntime.dispatch(GameCommand.ConsumeEvents(maxId))
            }
        }
        if (!next.isDemoMode && next.orbs.size < ORB_LIMIT) {
            when {
                changedSession -> pendingRefillTimer = .12f
                next.orbs.size < previous.orbs.size && next.orbs.size > BASIC_IDS.size -> pendingRefillTimer = .45f
            }
        } else if (next.isDemoMode || next.orbs.size >= ORB_LIMIT) {
            pendingRefillTimer = -1f
        }
    }

    private fun handleEvent(event: GameEvent, previous: AtmosphereState) {
        when (event) {
            is GameEvent.OrbSpawned -> {
                // Protect newly synthesized / summoned orbs for 28s so background carousel rotation never wipes them immediately!
                protectedOrbUntilMs[event.instanceId] = SystemClock.uptimeMillis() + FRESH_ORB_PROTECTION_MS
                carouselCycleTimer = minOf(carouselCycleTimer, CAROUSEL_CYCLE_INTERVAL_SEC - 4.0f).coerceAtLeast(0f)
            }
            is GameEvent.CombineSuccess -> {
                audioEngine.play(if (event.isFirstDiscovery) ChristmasCue.DISCOVER else ChristmasCue.COMBINE)
                workbench?.discover(event.midpoint, event.isFirstDiscovery)
            }
            is GameEvent.CombineRejected -> {
                audioEngine.play(ChristmasCue.REJECT)
                workbench?.reject(event.firstId, event.secondId)
            }
            is GameEvent.PropPlaced -> {
                val prop = event.prop
                audioEngine.play(when {
                    prop.elementId == "fireplace" -> ChristmasCue.FIREPLACE
                    prop.role == SpatialRole.FLOOR_LANDMARK -> ChristmasCue.PLACE_TREE
                    else -> ChristmasCue.PLACE_TABLE
                })
                if (event.fromWorkbench) {
                    val origin = customLaunchOrigin ?: workbench?.workbenchCenterWorld()
                    if (origin != null) world?.launch(prop.propId, origin)
                }
            }
            is GameEvent.PropInteracted -> {
                audioEngine.play(when (event.elementId) {
                    "gift_box", "candy_cane" -> ChristmasCue.GIFT_OPEN
                    "fireplace", "candle" -> ChristmasCue.FIREPLACE
                    "music_box", "xmas_tree", "glowing_tree" -> ChristmasCue.DISCOVER
                    else -> ChristmasCue.PLACE_TABLE
                })
                if (event.elementId == "fireplace") lightingRig?.pulseFireplace()
                world?.triggerPropInteraction(event.propId, event.elementId)
            }
            is GameEvent.CreatureSpawned -> {
                audioEngine.play(ChristmasCue.CREATURE_CHEER)
                val origin = customLaunchOrigin ?: workbench?.workbenchCenterWorld()
                if (origin != null) creatures?.launch(event.creature.creatureId, origin)
            }
            is GameEvent.PropRemoved -> {
                audioEngine.play(ChristmasCue.GIFT_OPEN)
                workbench?.celebrateTrashDiscard()
                world?.emitSparkBurst(event.position.spatial())
            }
            is GameEvent.CreatureRemoved -> {
                audioEngine.play(ChristmasCue.GIFT_OPEN)
                workbench?.celebrateTrashDiscard()
                world?.emitSparkBurst(event.position.spatial())
            }
            is GameEvent.CreatureCheered -> {
                audioEngine.play(ChristmasCue.CREATURE_CHEER)
                creatures?.cheer(event.creatureId)
            }
            is GameEvent.AtmosphereChanged -> {
                // Toggle-off, dismiss-caption and mesh-only changes also emit AtmosphereChanged.
                val mode = event.atmosphere
                val cue = when (event.elementId) {
                    "santa_miracle" -> if (mode.santaSleighFlying &&
                        (mode.showFinaleCaption || !previous.santaSleighFlying)) ChristmasCue.MIRACLE_FINALE else null
                    "aurora" -> if (mode.auroraActive) ChristmasCue.AURORA else null
                    "snowfall" -> if (mode.snowfallActive) ChristmasCue.SNOWFALL else null
                    "winter_wonderland" -> if (mode.wonderlandFrostActive &&
                        mode.showMeshScanOverlay == previous.showMeshScanOverlay) ChristmasCue.SNOWFALL else null
                    "fairy_lights" -> if (mode.warmLightsActive) ChristmasCue.DISCOVER else null
                    else -> null
                }
                if (cue != null) audioEngine.play(cue)
            }
            is GameEvent.RoomMigratedToLive -> {
                if (!userMovedWorkspace) workspaceAutoCalibrated = false
                world?.shimmer()
                atmosphere?.shimmer()
            }
            is GameEvent.WonderlandLevelUp -> if (event.newLevel < 5) audioEngine.play(ChristmasCue.DISCOVER)
            is GameEvent.PropRelocated -> {
                audioEngine.play(ChristmasCue.PLACE_TABLE)
                world?.celebratePlacement(event.prop.propId)
            }
            is GameEvent.CreatureRelocated -> {
                audioEngine.play(ChristmasCue.CREATURE_CHEER)
                if (event.tossed) creatures?.celebrateTossLanding(event.creature.creatureId)
            }
            is GameEvent.AccessoryAttached -> {
                audioEngine.play(ChristmasCue.DISCOVER)
                val a = event.attachment
                when (a.hostType) {
                    AccessoryHostType.CREATURE -> a.hostId.toLongOrNull()?.let { creatures?.cheer(it) }
                    AccessoryHostType.PROP -> a.hostId.toLongOrNull()?.let { world?.celebrateAccessoryAttach(it) }
                    AccessoryHostType.FURNITURE -> world?.emitSparkBurst(a.position.spatial())
                }
            }
        }
    }

    private fun findTarget(at: Vector3, dir: Vector3?): Entity? {
        probe.reset(at, dir)
        workbench?.probe(probe)
        world?.probe(probe)
        creatures?.probe(probe)
        dockHandle?.let {
            probe.consider(it, dockHandlePos.x, dockHandlePos.y, dockHandlePos.z, .16f, .11f)
        }
        return probe.entity
    }

    private fun updateGaze() {
        val ring = gazeRing ?: return
        if (activeDrags.isNotEmpty()) {
            ring.enabled = false
            gazeLockedEntity = null
            return
        }
        val hit = if (inputEnabled && trackingBridge.hasEyeGaze)
            findTarget(trackingBridge.eyeOrigin, trackingBridge.eyeDir) else null
        val locked = if (hit != null && hit !in handleTargets && probe.distance2 > 1.05f * 1.05f) hit else null
        if (gazeLockedEntity !== locked) {
            ring.enabled = locked != null
            if (locked != null) {
                val radius = probe.radius.coerceIn(.075f, 1.25f)
                ring.transform().setScaleVector(Poses.size(radius / .60f))
            }
            gazeLockedEntity = locked
        }
        if (locked == null) return
        val yaw = atan2(trackingBridge.eyeOrigin.x - probe.x, trackingBridge.eyeOrigin.z - probe.z) * 360f / TAU
        if (ringYaw.isNaN() || kotlin.math.abs(angleDelta(ringYaw, yaw)) >= 1f) {
            ringYaw = yaw
            ring.transform().setQuaternion(Poses.yaw(yaw))
        }
        if (ringPosition.x != probe.x || ringPosition.y != probe.y || ringPosition.z != probe.z) {
            ringPosition = Vector3(probe.x, probe.y, probe.z)
            ring.transform().setPosition(ringPosition)
        }
    }

    private fun samplePinch(
        hand: Pinch,
        valid: Boolean,
        value: Float,
        tipDist: Float,
        pos: Vector3,
        dt: Float,
        nowMs: Long,
    ) {
        var externalDragActive = false
        for (drag in frameDrags) {
            if (drag.id != hand.id && drag.hand == hand.id) {
                externalDragActive = true
                break
            }
        }
        when (hand.gate.update(valid, value, tipDist, dt, nowMs, externalDragActive)) {
            PinchAssistGate.PinchAction.RELEASE -> {
                if (hand.id in activeDrags) onPointerUp(hand.id, cancelled = !valid)
            }
            PinchAssistGate.PinchAction.START -> {
                hand.last = pos
                val direct = findTarget(pos, null)
                if (direct != null) {
                    onPointerDown(hand.id, direct, InteractionKind.DirectPinch, pos)
                } else if (activeDrags.isEmpty() && trackingBridge.hasEyeGaze) {
                    val gazeHit = gazeLockedEntity ?: findTarget(trackingBridge.eyeOrigin, trackingBridge.eyeDir)
                    if (gazeHit != null && gazeHit !in handleTargets) {
                        onPointerDown(hand.id, gazeHit, InteractionKind.GazePinch, pos)
                    }
                }
            }
            PinchAssistGate.PinchAction.NONE -> {
                val syntheticDrag = activeDrags[hand.id]
                if (syntheticDrag != null) {
                    val delta = pos - hand.last
                    hand.last = pos
                    val d2 = distanceSquared(delta, Vector3.ZERO)
                    if (d2 > 0f && d2 <= 1.44f) {
                        val gain = if (syntheticDrag.capturedInHand) {
                            if (syntheticDrag.type == DragKind.ORB) 1.15f else 1.32f
                        } else 1f
                        val scaled = if (gain == 1f) delta else Vector3(delta.x * gain, delta.y * 1.12f, delta.z * gain)
                        onPointerMove(hand.id, scaled, scaled)
                    }
                }
            }
        }
    }

    private fun tickInteraction(dt: Float) {
        permissionTimer -= dt
        if (permissionTimer <= 0f) {
            permissionTimer = 2f
            trackingBridge.refreshPermissions(context)
            roomSpatialManager.refreshPermission()
        }
        trackingBridge.sample(rootEntity)
        if (!workspaceAutoCalibrated && !userMovedWorkspace &&
            (trackingBridge.hasHeadPose || trackingBridge.hasEyeGaze)
        ) autoCalibrateWorkspace()
        updateGaze()
        if (!inputEnabled) return
        val nowMs = SystemClock.uptimeMillis()
        samplePinch(
            left, trackingBridge.hasLeftPinch, trackingBridge.leftPinchValue,
            trackingBridge.leftTipDist, trackingBridge.leftPinchPos, dt, nowMs,
        )
        samplePinch(
            right, trackingBridge.hasRightPinch, trackingBridge.rightPinchValue,
            trackingBridge.rightTipDist, trackingBridge.rightPinchPos, dt, nowMs,
        )
        for (drag in frameDrags) {
            if (!drag.engaged) {
                val pinchNow = pinchPosition(drag.hand)
                val handMoved = pinchNow != null && drag.downPinchPos != null &&
                    distanceSquared(pinchNow, checkNotNull(drag.downPinchPos)) >= .010f * .010f
                val heldLongEnough = nowMs - drag.downUptimeMs >= GAZE_HOLD_ENGAGE_MS
                if (handMoved || heldLongEnough) {
                    if (!engage(drag)) continue
                } else {
                    continue
                }
            }
            if (drag.pending !== Vector3.ZERO) moveHandle(drag, 1f - exp(-24f * dt))
            if (drag.reelActive) {
                val p = position(drag) ?: continue
                drag.reelElapsed += dt
                val to = resolveSafePullTarget(drag, p)
                drag.reelTarget = to
                if (distanceSquared(p, to) <= 0.055f * 0.055f || drag.reelElapsed >= 1.10f) {
                    drag.reelActive = false
                    drag.capturedInHand = true
                    drag.lastPinch = pinchPosition(drag.hand)
                    continue
                }
                val f = 1f - exp(-15f * dt)
                val step = clampStep(Vector3((to.x - p.x) * f, (to.y - p.y) * f, (to.z - p.z) * f), 0.38f)
                moveObject(drag, step)
                // A floor/ceiling clamp must never leave a pointer stuck in reel mode.
                val next = position(drag) ?: continue
                if (distanceSquared(next, to) <= 0.055f * 0.055f ||
                    (drag.reelElapsed >= 0.20f && distanceSquared(next, p) < 1e-10f)
                ) {
                    drag.reelActive = false
                    drag.capturedInHand = true
                    drag.lastPinch = pinchPosition(drag.hand)
                }
            } else if (drag.capturedInHand && drag.id != left.id && drag.id != right.id) {
                val previous = drag.lastPinch
                val pinch = pinchPosition(drag.hand)
                drag.lastPinch = pinch
                if (previous != null && pinch != null) {
                    val d2 = distanceSquared(pinch, previous)
                    if (d2 in 1e-9f..0.05f) {
                        val gain = if (drag.type == DragKind.ORB) 1.15f else 1.32f
                        val raw = Vector3(
                            (pinch.x - previous.x) * gain,
                            (pinch.y - previous.y) * 1.12f,
                            (pinch.z - previous.z) * gain,
                        )
                        moveObject(drag, clampStep(raw, 0.20f))
                    }
                }
            }
            if (drag.type == DragKind.PROP || drag.type == DragKind.CREATURE) {
                val wasArmed = drag.trashHoverSec >= TrashBinCaptureMath.ARM_DWELL_SECONDS
                if (isOverTrashMouth(drag)) {
                    drag.trashHoverSec += dt
                } else {
                    drag.trashHoverSec = 0f
                }
                val nowArmed = drag.trashHoverSec >= TrashBinCaptureMath.ARM_DWELL_SECONDS
                if (wasArmed != nowArmed) updateTrashAndOrbDropPreview()
            }
        }
        if (inputEnabled) {
            if (pendingRefillTimer >= 0f) {
                pendingRefillTimer -= dt
                if (pendingRefillTimer <= 0f) {
                    pendingRefillTimer = -1f
                    if (snapshot.orbs.size < ORB_LIMIT) {
                        ChristmasRuntime.dispatch(
                            GameCommand.CycleWorkbenchOrbs(
                                lockedInstanceIds = activeLockedOrbIds(nowMs),
                                fillOnly = true,
                                seed = nowMs xor (++carouselCycleSeed),
                            )
                        )
                    }
                }
            }
            carouselCycleTimer += dt
            if (carouselCycleTimer >= CAROUSEL_CYCLE_INTERVAL_SEC) {
                carouselCycleTimer = 0f
                ChristmasRuntime.dispatch(
                    GameCommand.CycleWorkbenchOrbs(
                        lockedInstanceIds = activeLockedOrbIds(nowMs),
                        replaceCount = 2,
                        seed = nowMs xor (++carouselCycleSeed),
                    )
                )
            }
        }
    }

    internal fun onFrame(dt: Float) {
        if (disposed || paused) return
        tickInteraction(dt)
        workbench?.update(dt)
        world?.update(dt)
        creatures?.update(dt)
        atmosphere?.update(dt)
        lightingRig?.update(dt)
    }

    fun setMuted(muted: Boolean) {
        if (disposed) return
        this.muted = muted
        audioEngine.setMuted(muted)
    }

    fun setBgmEnabled(enabled: Boolean) {
        if (disposed) return
        bgm = enabled
        audioEngine.setBgmEnabled(enabled)
    }

    fun isMuted(): Boolean = muted
    fun isBgmEnabled(): Boolean = bgm

    fun onPause() {
        if (disposed || paused) return
        cancelAllDrags()
        trackingBridge.stop()
        left.gate.reset()
        right.gate.reset()
        paused = true
        audioEngine.onPause()
        ChristmasRuntime.flushSaves(blocking = false)
    }

    fun onResume() {
        if (disposed) return
        trackingBridge.start(context)
        paused = false
        audioEngine.onResume()
        refreshRoomScan()
    }

    fun dispose() {
        if (disposed) return
        cancelAllDrags()
        disposed = true
        trackingBridge.stop()
        handleTargets.clear()
        protectedOrbUntilMs.clear()
        dockHandle = null
        gazeLockedEntity = null
        gazeRing = null
        probe.reset(Vector3.ZERO, null)
        mainHandler.removeCallbacksAndMessages(null)
        cleanup { unsubscribe?.invoke() }
        unsubscribe = null
        sceneScope?.cancel()
        sceneScope = null
        cleanup { ChristmasEcsSystem.detach(this) }
        cleanup { roomSpatialManager.stop() }
        dock = null
        caption = null
        cleanup { workbench?.clear() }
        cleanup { world?.clear() }
        cleanup { creatures?.clear() }
        cleanup { atmosphere?.clear() }
        cleanup { lightingRig?.dispose() }
        lightingRig = null
        workbench = null
        world = null
        creatures = null
        atmosphere = null
        orbTargets.clear()
        roomTargets.clear()
        cleanup { rootEntity.destroy() }
        cleanup { resourceRegistry?.closeAll() }
        resourceRegistry = null
        cleanup { audioEngine.release() }
        cleanup { ChristmasRuntime.flushSaves(blocking = true) }
    }

    private inline fun cleanup(action: () -> Unit) {
        runCatching(action).onFailure { Log.w("ChristmasScene", "Scene cleanup failed", it) }
    }

    private fun samePropLayout(a: List<PlacedRoomProp>, b: List<PlacedRoomProp>): Boolean {
        if (a === b) return true
        if (a.size != b.size) return false
        for (i in a.indices) {
            val x = a[i]
            val y = b[i]
            if (x.propId != y.propId || x.elementId != y.elementId || x.role != y.role ||
                x.surfaceId != y.surfaceId || x.position != y.position ||
                x.yawDeg != y.yawDeg || x.scale != y.scale
            ) return false
        }
        return true
    }

    private fun sameCreatureLayout(a: List<RoomCreatureState>, b: List<RoomCreatureState>): Boolean {
        if (a === b) return true
        if (a.size != b.size) return false
        for (i in a.indices) {
            val x = a[i]
            val y = b[i]
            if (x.creatureId != y.creatureId || x.elementId != y.elementId ||
                x.surfaceId != y.surfaceId || x.homePosition != y.homePosition ||
                x.floorY != y.floorY || x.patrolMinX != y.patrolMinX ||
                x.patrolMaxX != y.patrolMaxX || x.patrolMinZ != y.patrolMinZ ||
                x.patrolMaxZ != y.patrolMaxZ
            ) return false
        }
        return true
    }

    private fun sameFilteredAttachments(
        a: List<AttachedAccessory>,
        b: List<AttachedAccessory>,
        creaturesOnly: Boolean,
    ): Boolean {
        if (a === b) return true
        var i = 0
        var j = 0
        while (true) {
            while (i < a.size && (a[i].hostType == AccessoryHostType.CREATURE) != creaturesOnly) i++
            while (j < b.size && (b[j].hostType == AccessoryHostType.CREATURE) != creaturesOnly) j++
            if (i >= a.size || j >= b.size) return i >= a.size && j >= b.size
            if (a[i] != b[j]) return false
            i++
            j++
        }
    }

    private fun sameObstacleSurfaces(a: List<RoomSurface>, b: List<RoomSurface>): Boolean {
        if (a === b) return true
        var i = 0
        var j = 0
        while (true) {
            while (i < a.size && a[i].category != SurfaceCategory.OBSTACLE) i++
            while (j < b.size && b[j].category != SurfaceCategory.OBSTACLE) j++
            if (i >= a.size || j >= b.size) return i >= a.size && j >= b.size
            if (a[i] != b[j]) return false
            i++
            j++
        }
    }

    private fun sameLandmarkProps(a: List<PlacedRoomProp>, b: List<PlacedRoomProp>): Boolean {
        if (a === b) return true
        var i = 0
        var j = 0
        while (true) {
            while (i < a.size && a[i].role != SpatialRole.FLOOR_LANDMARK) i++
            while (j < b.size && b[j].role != SpatialRole.FLOOR_LANDMARK) j++
            if (i >= a.size || j >= b.size) return i >= a.size && j >= b.size
            val x = a[i]
            val y = b[j]
            if (x.propId != y.propId || x.elementId != y.elementId ||
                x.position != y.position || x.scale != y.scale
            ) return false
            i++
            j++
        }
    }

    private fun lightingInputsChanged(prev: GameSnapshot, next: GameSnapshot): Boolean {
        if (prev.atmosphere.warmLightsActive != next.atmosphere.warmLightsActive ||
            prev.atmosphere.auroraActive != next.atmosphere.auroraActive
        ) return true
        val prevFire = prev.props.firstOrNull { it.elementId == "fireplace" }
        val nextFire = next.props.firstOrNull { it.elementId == "fireplace" }
        if (!sameLightHost(prevFire, nextFire)) return true
        val prevTree = prev.props.firstOrNull { it.elementId == "glowing_tree" }
            ?: prev.props.firstOrNull { it.elementId == "xmas_tree" }
        val nextTree = next.props.firstOrNull { it.elementId == "glowing_tree" }
            ?: next.props.firstOrNull { it.elementId == "xmas_tree" }
        return !sameLightHost(prevTree, nextTree)
    }

    private fun sameLightHost(a: PlacedRoomProp?, b: PlacedRoomProp?): Boolean {
        if (a === b) return true
        if (a == null || b == null) return false
        return a.propId == b.propId && a.elementId == b.elementId &&
            a.position == b.position && a.yawDeg == b.yawDeg
    }

    private fun atmosphereVisualsChanged(prev: AtmosphereState?, next: AtmosphereState): Boolean {
        if (prev == null) return true
        return prev.snowfallActive != next.snowfallActive ||
            prev.wonderlandFrostActive != next.wonderlandFrostActive ||
            prev.warmLightsActive != next.warmLightsActive ||
            prev.auroraActive != next.auroraActive ||
            prev.santaSleighFlying != next.santaSleighFlying ||
            prev.snowIntensity != next.snowIntensity
    }

    private fun hasAtmospherePropsChanged(a: List<PlacedRoomProp>, b: List<PlacedRoomProp>): Boolean {
        val prevFire = a.any { it.elementId == "fireplace" }
        val nextFire = b.any { it.elementId == "fireplace" }
        if (prevFire != nextFire) return true
        val prevTree = a.any { it.elementId == "glowing_tree" || it.elementId == "xmas_tree" }
        val nextTree = b.any { it.elementId == "glowing_tree" || it.elementId == "xmas_tree" }
        return prevTree != nextTree
    }

    private companion object {
        const val HAND_LEFT_POINTER_ID = -101L
        const val HAND_RIGHT_POINTER_ID = -102L
        private const val INPUT_LOG_TAG = "ChristmasInput"
        private const val PREWARM_STARTUP_DELAY_MS = 400L
        private const val CAROUSEL_CYCLE_INTERVAL_SEC = 10.5f
        private const val FRESH_ORB_PROTECTION_MS = 28_000L
        private const val GAZE_HOLD_ENGAGE_MS = 150L

        // Prioritize only starter orbs + early core props; rare/late props load cleanly on demand.
        val PREWARM_MODELS = listOf(
            "elem_snow", "elem_pine", "elem_flame", "elem_starlight",
            "prop_gift_box", "prop_cocoa", "prop_candle", "prop_snowman", "prop_penguin", "prop_xmas_tree",
        )

        // Store operation IDs survive Stage re-entry. Guided demo IDs are negative.
        var operationId = 0L
        fun nextOpId() = ++operationId
    }
}

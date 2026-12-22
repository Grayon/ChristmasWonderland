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
import com.genesislab.christmas.core.model.GameCommand
import com.genesislab.christmas.core.model.GameEvent
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.PlacedRoomProp
import com.genesislab.christmas.core.model.RoomCreatureState
import com.genesislab.christmas.core.model.RoomSurface
import com.genesislab.christmas.core.model.SpatialRole
import com.genesislab.christmas.core.model.SurfaceCategory
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.model.isAccessoryElement
import com.genesislab.christmas.room.RoomSpatialManager
import com.genesislab.christmas.room.requestSpatialDataPermissionIfNeeded
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    private enum class DragKind { NONE, ORB, PROP, CREATURE }
    private var dragKind = DragKind.NONE
    private var ignoreTapsUntil = 0L
    private var lastEventId = 0L
    private var unsubscribe: (() -> Unit)? = null
    private var sceneScope: CoroutineScope? = null
    private var resourceRegistry: SceneResourceRegistry? = null
    private var workbench: WorkbenchRingView? = null
    private var world: RoomWorldRenderer? = null
    private var creatures: FloorCreatureSystem? = null
    private var lightingRig: ChristmasLightingRig? = null
    private var atmosphere: RoomChristmasAtmosphere? = null

    fun attachToView(content: SpatialViewContent, dockEntity: Entity?, finaleCaptionEntity: Entity?) {
        if (disposed) return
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
        dockEntity?.transform()?.apply {
            setPosition(Vector3(-0.60f, 1.78f, -1.28f))
            setEulerAngles(EulerAngles(-6f, 22f, 0f))
        }
        finaleCaptionEntity?.transform()?.setPosition(Vector3(0f, 1.72f, -1.70f))
        finaleCaptionEntity?.enabled = snapshot.atmosphere.showFinaleCaption
    }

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
            world = RoomWorldRenderer(rootEntity, registry, catalog, roomTargets)
            creatures = FloorCreatureSystem(rootEntity, registry, catalog, roomTargets) { creatureId, pos, tossed ->
                mainHandler.post {
                    if (!disposed) ChristmasRuntime.dispatch(GameCommand.RelocateCreature(creatureId, pos, tossed))
                }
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
        if (!disposed && requestSpatialDataPermissionIfNeeded(activity)) roomSpatialManager.refreshScan()
    }

    fun refreshRoomScan() {
        if (!disposed) roomSpatialManager.refreshScan()
    }

    private fun ownerOf(entity: Entity, orbsOnly: Boolean): Entity? {
        var current: Entity? = entity
        while (current != null && current !== rootEntity && current.valid) {
            if (current in orbTargets || (!orbsOnly && current in roomTargets)) return current
            current = current.getParent()
        }
        return null
    }

    private val inputEnabled get() = !disposed && !paused && !snapshot.isDemoMode && sceneScope != null

    // SDK gesture values can lose their target as the scene changes. Keep null handling
    // module-local so the public input contract always receives a concrete Entity.
    internal fun onEntityTapped(entity: Entity?) {
        if (entity != null) onEntityTapped(entity)
    }

    internal fun onOrbDragStart(entity: Entity?) {
        if (entity != null) onOrbDragStart(entity)
    }

    fun onEntityTapped(entity: Entity) {
        if (!inputEnabled || SystemClock.uptimeMillis() < ignoreTapsUntil || dragKind != DragKind.NONE) return
        val owner = ownerOf(entity, false) ?: return
        workbench?.idOf(owner)?.let {
            if (snapshot.selectedOrbId == null) audioEngine.play(ChristmasCue.PICKUP)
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

    fun onOrbDragStart(entity: Entity) {
        if (!inputEnabled || dragKind != DragKind.NONE) return
        val owner = ownerOf(entity, false) ?: return
        dragKind = when {
            workbench?.idOf(owner)?.let { workbench?.begin(it) } == true -> DragKind.ORB
            world?.idOf(owner)?.let { world?.beginDrag(it, snapshot.room) } == true -> DragKind.PROP
            creatures?.idOf(owner)?.let { creatures?.beginGrab(it) } == true -> DragKind.CREATURE
            else -> return
        }
        audioEngine.play(if (dragKind == DragKind.CREATURE) ChristmasCue.CREATURE_CHEER else ChristmasCue.PICKUP)
    }

    fun onOrbDragDelta(deltaMeters: Vector3) {
        if (!inputEnabled || !deltaMeters.isFinite()) return
        when (dragKind) {
            DragKind.ORB -> workbench?.drag(deltaMeters)
            DragKind.PROP -> world?.drag(deltaMeters, snapshot.room)
            DragKind.CREATURE -> {
                creatures?.dragCreature(deltaMeters)
                return
            }
            DragKind.NONE -> return
        }
        accessoryTarget(preview = true)
    }

    // Preview and release use the same distance test. Recheck on release since hosts can roam.
    private fun accessoryTarget(preview: Boolean): GameCommand.AttachAccessory? {
        val renderer = world ?: return null
        val orb = dragKind == DragKind.ORB
        val id = if (orb) workbench?.draggedElementId else renderer.draggedElementId
        val p = if (orb) workbench?.draggedPosition else renderer.draggedPosition
        if (id == null || p == null || !isAccessoryElement(id) ||
            (orb && (workbench?.outsideRing() != true || workbench?.hasPartner == true))) {
            if (preview) renderer.setSnapHighlight(null)
            return null
        }
        val source = if (orb) null else renderer.draggedPropId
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
                val q = table.tablePoint(p)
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

    fun onOrbDragEnd() {
        if (!inputEnabled) return onOrbDragCancel()
        when (dragKind) {
            DragKind.NONE -> return
            DragKind.ORB -> {
                val bench = workbench ?: return onOrbDragCancel()
                val id = bench.draggedId ?: return onOrbDragCancel()
                val other = bench.partnerId()
                val elementId = bench.draggedElementId ?: return onOrbDragCancel()
                val command = when {
                    other != null -> GameCommand.CombineOrbs(id, other, nextOpId())
                    !bench.outsideRing() -> null
                    else -> accessoryTarget(preview = false) ?: if (
                        ChristmasRuntime.catalog[elementId].spatialRole != SpatialRole.INGREDIENT
                    ) GameCommand.DeployOrbToRoom(id) else null
                }
                // Dispatch is synchronous and may remove either input or replace a visual.
                bench.release()
                finishDrag()
                if (command != null) ChristmasRuntime.dispatch(command)
            }
            DragKind.PROP -> {
                val attach = accessoryTarget(preview = false)
                val drop = world?.endDrag()
                finishDrag()
                if (drop == null) return
                val (propId, position) = drop
                val before = snapshot
                ChristmasRuntime.dispatch(attach ?: GameCommand.RelocateProp(propId, position))
                // A valid drop may also resolve to the original slot and leave props equal.
                if (snapshot.revision == before.revision || snapshot.props == before.props) world?.snapBack(propId)
            }
            DragKind.CREATURE -> {
                creatures?.releaseCreature(cancelled = false)
                finishDrag()
            }
        }
    }

    private fun finishDrag() {
        world?.setSnapHighlight(null)
        dragKind = DragKind.NONE
        ignoreTapsUntil = SystemClock.uptimeMillis() + 90L
    }

    fun onOrbDragCancel() {
        if (disposed) return
        when (dragKind) {
            DragKind.NONE -> return
            DragKind.ORB -> workbench?.release()
            DragKind.PROP -> world?.cancelDrag()
            DragKind.CREATURE -> creatures?.releaseCreature(cancelled = true)
        }
        finishDrag()
    }

    private fun applySnapshot(next: GameSnapshot) {
        if (disposed) return
        val previous = snapshot
        val changedSession = previous.isDemoMode != next.isDemoMode ||
            previous.orbs.firstOrNull()?.instanceId != next.orbs.firstOrNull()?.instanceId
        if (changedSession) {
            onOrbDragCancel()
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
        when (dragKind) {
            DragKind.ORB -> if (workbench?.dragging != true) finishDrag()
            DragKind.PROP -> if (world?.dragging != true) finishDrag()
            DragKind.CREATURE -> if (creatures?.dragging != true) finishDrag()
            DragKind.NONE -> Unit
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
    }

    private fun handleEvent(event: GameEvent, previous: AtmosphereState) {
        when (event) {
            is GameEvent.OrbSpawned -> Unit // Mounted from the committed snapshot, including slot eviction.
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
                if (event.fromWorkbench) world?.launch(prop.propId)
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
                creatures?.launch(event.creature.creatureId)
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

    internal fun onFrame(dt: Float) {
        if (disposed || paused) return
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
        onOrbDragCancel()
        paused = true
        audioEngine.onPause()
        ChristmasRuntime.flushSaves(blocking = false)
    }

    fun onResume() {
        if (disposed) return
        paused = false
        audioEngine.onResume()
        refreshRoomScan()
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        dragKind = DragKind.NONE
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
        private const val PREWARM_STARTUP_DELAY_MS = 400L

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

package com.genesislab.christmas.core.alchemy

import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.core.model.GameCommand.*
import com.genesislab.christmas.core.model.GameEvent.*
import com.genesislab.christmas.core.model.SpatialRole.*
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import com.genesislab.christmas.core.persistence.DebouncedSaveDispatcher
import com.genesislab.christmas.core.room.PlacementResult
import com.genesislab.christmas.core.room.RoomPlacementDirector
import com.genesislab.christmas.core.room.RoomSurfaceModel
import com.genesislab.christmas.core.room.floorHeight
import com.genesislab.christmas.core.room.reprojectFrom
import com.genesislab.christmas.core.room.resolveFreeDrop
import java.util.Collections
import java.util.concurrent.Executor
import kotlin.math.cos
import kotlin.math.sin

/** A command commits one complete snapshot, including placement and its one-shot events. */
class ChristmasGameStore(
    val catalog: ChristmasCatalog,
    private val saveRepo: ChristmasSaveRepo? = null,
    private val saveExecutor: Executor = Executor { it.run() },
) {
    private val lock = Any()
    private val listeners = linkedSetOf<(GameSnapshot) -> Unit>()
    private val notifications = ArrayDeque<GameSnapshot>()
    private val hintEngine = ChristmasHintEngine(catalog)
    private var notifying = false
    private var eventId = 0L
    private var operations = mutableSetOf<Long>()
    private var craftSequence = 0L
    private val craftedOrbSeq = HashMap<Long, Long>()
    private var suspended: GameSnapshot? = null
    private var suspendedOperations: MutableSet<Long>? = null

    @Volatile
    var snapshot = restore().immutable()
        private set

    @Volatile
    var lastSaveError: Exception? = null
        private set

    private var instanceId = maxOf(
        snapshot.orbs.maxOf { it.instanceId },
        snapshot.props.maxOfOrNull { it.propId } ?: 0L,
        snapshot.creatures.maxOfOrNull { it.creatureId } ?: 0L,
        snapshot.attachments.maxOfOrNull { it.attachmentId } ?: 0L,
    )

    private fun restore(): GameSnapshot {
        val saved = saveRepo?.load(catalog) ?: return GameSnapshot(RoomSurfaceModel.defaultLivingRoomSnapshot())
        val moved = RoomPlacementDirector.reprojectPlacements(saved.room, saved.props, saved.creatures)
        return saved.copy(props = moved.props, creatures = moved.creatures)
    }

    private fun GameSnapshot.immutable() = copy(
        discoveredIds = Collections.unmodifiableSet(discoveredIds),
        orbs = Collections.unmodifiableList(orbs), props = Collections.unmodifiableList(props),
        creatures = Collections.unmodifiableList(creatures), history = Collections.unmodifiableList(history),
        events = Collections.unmodifiableList(events),
        attachments = Collections.unmodifiableList(attachments),
        room = room.copy(surfaces = Collections.unmodifiableList(room.surfaces)),
    )

    fun addListener(listener: (GameSnapshot) -> Unit) {
        synchronized(lock) { listeners.add(listener) }
    }

    fun removeListener(listener: (GameSnapshot) -> Unit) {
        synchronized(lock) { listeners.remove(listener) }
    }

    fun dispatch(command: GameCommand): GameSnapshot {
        val committed: GameSnapshot
        synchronized(lock) {
            val before = snapshot
            if (command is ConsumeEvents) {
                // Event drains must not bump revision or trigger a second observer/UI recomposition pass.
                if (before.events.none { it.eventId <= command.upToId }) return before
                val remaining = before.events.filter { it.eventId > command.upToId }
                val drained = before.copy(events = Collections.unmodifiableList(remaining))
                snapshot = drained
                return drained
            }
            val after = reduce(before, command)
            if (after === before) return before
            committed = if (command == StopGuidedDemo) after else after.copy(revision = before.revision + 1).immutable()
            snapshot = committed
            if (!before.isDemoMode && !committed.isDemoMode && saveRepo != null) {
                if (command == ResetProgress) {
                    val generation = saveRepo.advanceResetGeneration()
                    val deleteTask = { handleSave { saveRepo.deleteFiles(generation) } }
                    if (saveExecutor is DebouncedSaveDispatcher) {
                        saveExecutor.scheduleReset(deleteTask)
                    } else {
                        saveExecutor.execute(deleteTask)
                    }
                } else if (command !is UpdateRoomSnapshot &&
                    command !is InteractProp && command !is CheerCreature &&
                    command !is CycleWorkbenchOrbs &&
                    (before.orbs != committed.orbs || before.history != committed.history ||
                        before.props != committed.props || before.creatures != committed.creatures ||
                        before.attachments != committed.attachments ||
                        before.atmosphere != committed.atmosphere || before.discoveredIds != committed.discoveredIds)
                ) {
                    val generation = saveRepo.resetGeneration
                    val saveTask = { handleSave { saveRepo.save(committed, generation) } }
                    if (saveExecutor is DebouncedSaveDispatcher) {
                        saveExecutor.scheduleSave(saveTask)
                    } else {
                        saveExecutor.execute(saveTask)
                    }
                }
            }
            notifications.addLast(committed)
            if (notifying) return committed
            notifying = true
        }
        // Reentrant event acknowledgements queue behind the snapshot being delivered to all observers.
        while (true) {
            val (state, observers) = synchronized(lock) {
                if (notifications.isEmpty()) {
                    notifying = false
                    return committed
                }
                notifications.removeFirst() to listeners.toList()
            }
            try {
                observers.forEach { it(state) }
            } catch (e: Throwable) {
                synchronized(lock) { notifying = false }
                throw e
            }
        }
    }

    private inline fun handleSave(block: () -> Unit) {
        try {
            block()
            lastSaveError = null
        } catch (e: Exception) {
            lastSaveError = e
        }
    }

    private fun fresh(room: RoomSnapshot, demo: Boolean) = GameSnapshot(
        room = room, isDemoMode = demo,
        orbs = BASIC_IDS.mapIndexed { slot, id -> OrbInstance(++instanceId, id, slot) },
    )

    private fun reduce(s: GameSnapshot, command: GameCommand): GameSnapshot = when (command) {
        StartGuidedDemo -> if (s.isDemoMode) s else {
            suspended = s
            suspendedOperations = operations
            operations = mutableSetOf()
            fresh(s.room, true)
        }
        StopGuidedDemo -> if (!s.isDemoMode) s else {
            operations = checkNotNull(suspendedOperations)
            suspendedOperations = null
            checkNotNull(suspended).also { suspended = null }
        }
        ResetProgress -> if (s.isDemoMode) s else {
            operations.clear()
            craftSequence = 0L
            craftedOrbSeq.clear()
            fresh(s.room, false)
        }
        is ConsumeEvents -> if (s.events.none { it.eventId <= command.upToId }) s
            else s.copy(events = s.events.filter { it.eventId > command.upToId })
        is UpdateRoomSnapshot -> migrate(s, command.room)
        ClearWorkbench -> s.copy(orbs = s.orbs.filter { it.slotIndex < BASIC_IDS.size }, selectedOrbId = null)
        ClearRoomDecor -> s.copy(props = emptyList(), creatures = emptyList(), attachments = emptyList())
            .changeAtmosphere("winter_wonderland", AtmosphereState())
        is SpawnOrb -> spawn(s, command.elementId)
        ClearOrbSelection -> if (s.selectedOrbId == null) s else s.copy(selectedOrbId = null)
        is SelectOrb -> when {
            s.orbs.none { it.instanceId == command.instanceId } -> s
            s.selectedOrbId == null -> s.copy(selectedOrbId = command.instanceId)
            else -> combine(s, s.selectedOrbId, command.instanceId)
        }
        is CombineOrbs -> if (operations.add(command.operationId)) {
            combine(s, command.firstInstanceId, command.secondInstanceId)
        } else s
        is CombineElements -> combineElements(s, command)
        is DeployOrbToRoom -> deployOrbFromWorkbench(s, command)
        is DeployElementFromCodex -> when {
            command.elementId !in s.discoveredIds -> s
            catalog[command.elementId].spatialRole == INGREDIENT -> spawn(s, command.elementId)
            else -> deploy(s, command.elementId, false)
        }
        is RemoveProp -> removeProp(s, command.propId)
        is RemoveCreature -> removeCreature(s, command.creatureId)
        is DiscardOrb -> discardOrb(s, command.instanceId)
        is CycleWorkbenchOrbs -> cycleWorkbenchOrbs(s, command)
        is InteractProp -> s.props.find { it.propId == command.propId }?.let { p ->
            s.copy(props = s.props.map { if (it == p) p.copy(interactionCount = p.interactionCount + 1) else it })
                .emit(PropInteracted(p.propId, p.elementId, p.position, ++eventId))
        } ?: s
        is CheerCreature -> s.creatures.find { it.creatureId == command.creatureId }?.let { c ->
            s.copy(creatures = s.creatures.map { if (it == c) c.copy(cheerCount = c.cheerCount + 1) else it })
                .emit(CreatureCheered(c.creatureId, c.elementId, ++eventId))
        } ?: s
        is RelocateProp -> relocate(s, command)
        is RotateProp -> rotate(s, command)
        is RelocateCreature -> relocateCreature(s, command)
        is AttachAccessory -> attach(s, command)
        is DetachAccessory -> if (s.attachments.none { it.attachmentId == command.attachmentId }) s
            else s.copy(attachments = s.attachments.filterNot { it.attachmentId == command.attachmentId })
        is ToggleAtmosphere -> with(s.atmosphere) {
            val next = copy(
                snowfallActive = command.snowfall ?: snowfallActive,
                wonderlandFrostActive = command.frost ?: wonderlandFrostActive,
                warmLightsActive = command.warmLights ?: warmLightsActive,
                auroraActive = command.aurora ?: auroraActive,
                santaSleighFlying = command.sleighFlying ?: santaSleighFlying,
                showMeshScanOverlay = command.meshOverlay ?: showMeshScanOverlay,
            )
            val id = when {
                next.santaSleighFlying != santaSleighFlying -> "santa_miracle"
                next.auroraActive != auroraActive -> "aurora"
                next.warmLightsActive != warmLightsActive -> "fairy_lights"
                next.snowfallActive != snowfallActive -> "snowfall"
                else -> "winter_wonderland"
            }
            s.changeAtmosphere(id, next)
        }
        DismissFinaleCaption -> s.changeAtmosphere("santa_miracle", s.atmosphere.copy(showFinaleCaption = false))
        ReplayFinale -> if ("santa_miracle" in s.discoveredIds) activate(s, "santa_miracle") else s
    }

    private fun GameSnapshot.emit(event: GameEvent) = copy(events = (events + event).takeLast(128))

    private fun GameSnapshot.advance(level: Int) = if (level <= wonderlandLevel) this else
        copy(wonderlandLevel = level).emit(WonderlandLevelUp(level, ++eventId))

    private fun pruneCraftedOrbs(orbs: List<OrbInstance>) {
        if (craftedOrbSeq.isEmpty()) return
        val iter = craftedOrbSeq.keys.iterator()
        while (iter.hasNext()) {
            val id = iter.next()
            if (orbs.none { it.instanceId == id }) iter.remove()
        }
    }

    private fun spawn(s: GameSnapshot, id: String): GameSnapshot {
        if (id !in s.discoveredIds) return s
        pruneCraftedOrbs(s.orbs)
        // The four starter slots stay usable; when full, evict passive carousel filler orbs before player-crafted orbs!
        val evicted = if (s.orbs.size < ORB_LIMIT) null else s.orbs
            .filter { it.slotIndex >= BASIC_IDS.size && it.instanceId != s.selectedOrbId }
            .minWith(
                compareBy<OrbInstance> { if (it.instanceId in craftedOrbSeq) 1 else 0 }
                    .thenBy { craftedOrbSeq[it.instanceId] ?: 0L }
                    .thenBy { it.instanceId }
            )
        val slot = evicted?.slotIndex ?: (0 until ORB_LIMIT).first { i -> s.orbs.none { it.slotIndex == i } }
        val orb = OrbInstance(++instanceId, id, slot)
        evicted?.let { craftedOrbSeq.remove(it.instanceId) }
        if (!s.isDemoMode) craftedOrbSeq[orb.instanceId] = ++craftSequence
        return s.copy(orbs = s.orbs.filterNot { it == evicted } + orb)
            .emit(OrbSpawned(orb.instanceId, id, ++eventId))
    }

    private fun combine(s: GameSnapshot, first: Long, second: Long): GameSnapshot {
        val a = s.orbs.find { it.instanceId == first }
        val b = s.orbs.find { it.instanceId == second }
        val recipe = if (a == null || b == null) null else catalog.lookup(a.elementId, b.elementId)
        if (a == null || b == null || recipe == null) {
            return s.copy(selectedOrbId = null).emit(CombineRejected(first, second, ++eventId))
        }
        val remaining = s.orbs.filter { it.slotIndex < BASIC_IDS.size || (it != a && it != b) }
        return completeRecipe(
            s.copy(orbs = remaining), a.elementId, b.elementId, recipe.result,
            (orbPosition(a.slotIndex) + orbPosition(b.slotIndex)) * .5f, alwaysSpawn = true,
        )
    }

    private fun combineElements(s: GameSnapshot, cmd: CombineElements): GameSnapshot {
        if (s.isDemoMode) return s
        val first = cmd.firstElementId
        val second = cmd.secondElementId
        if (first !in s.discoveredIds || second !in s.discoveredIds) return s
        if (!operations.add(cmd.operationId)) return s
        val recipe = catalog.lookup(first, second)
            ?: return s.copy(selectedOrbId = null).emit(CombineRejected(-1L, -1L, ++eventId))
        val aOrb = s.orbs.find { it.elementId == first }
        val bOrb = s.orbs.find { it.elementId == second }
        val midpoint = if (aOrb != null && bOrb != null) {
            (orbPosition(aOrb.slotIndex) + orbPosition(bOrb.slotIndex)) * .5f
        } else RING_CENTER
        return completeRecipe(s, first, second, recipe.result, midpoint, alwaysSpawn = false)
    }

    private fun completeRecipe(
        s: GameSnapshot, first: String, second: String, result: String, midpoint: Vec3, alwaysSpawn: Boolean,
    ): GameSnapshot {
        val firstDiscovery = result !in s.discoveredIds
        val record = SynthesisRecord(first, second, result, firstDiscovery)
        val next = s.copy(
            selectedOrbId = null, discoveredIds = s.discoveredIds + result,
            history = (listOf(record) + s.history).take(if (s.isDemoMode) 32 else HISTORY_LIMIT),
        )
        val workbench = if (alwaysSpawn || firstDiscovery || next.orbs.none { it.elementId == result }) {
            spawn(next, result)
        } else next
        val beforeDeployEventId = eventId
        val deployed = deploy(workbench, result, true)
        val placed = deployed.events.lastOrNull { it.eventId > beforeDeployEventId && it is PropPlaced }
        val spawned = deployed.events.lastOrNull { it.eventId > beforeDeployEventId && it is CreatureSpawned }
        return deployed.emit(CombineSuccess(
            result, firstDiscovery, (placed as? PropPlaced)?.prop?.propId,
            (spawned as? CreatureSpawned)?.creature?.creatureId, catalog[result].spatialRole,
            midpoint, ++eventId,
        ))
    }

    private fun accepts(role: SpatialRole, id: String, category: SurfaceCategory?) = category == null || when (role) {
        TABLE_PROP -> category == SurfaceCategory.TABLE
        FLOOR_CREATURE, FLOOR_LANDMARK -> category == SurfaceCategory.FLOOR
        WALL_DECOR -> category == SurfaceCategory.WALL || (id == "ice_window" && category == SurfaceCategory.WINDOW)
        else -> false
    }

    private fun deployOrbFromWorkbench(s: GameSnapshot, cmd: DeployOrbToRoom): GameSnapshot {
        val orb = s.orbs.find { it.instanceId == cmd.instanceId } ?: return s
        val id = orb.elementId
        val role = catalog[id].spatialRole
        if (role == INGREDIENT || !accepts(role, id, cmd.targetCategory)) return s
        val consumeExtraSlot = cmd.freeSurfaceId != null && orb.slotIndex >= BASIC_IDS.size
        fun GameSnapshot.consumeDraggedOrb(): GameSnapshot {
            if (!consumeExtraSlot) return this
            return copy(
                orbs = orbs.filterNot { it.instanceId == orb.instanceId },
                selectedOrbId = selectedOrbId?.takeUnless { it == orb.instanceId },
            )
        }
        if (role == ROOM_ATMOSPHERE) {
            return activate(s.consumeDraggedOrb(), id)
        }
        if (cmd.freeSurfaceId != null && cmd.customTarget != null && cmd.customTarget.isFinite()) {
            val base = s.consumeDraggedOrb()
            return deployFreeFromWorkbench(base, id, cmd.customTarget, cmd.freeSurfaceId, cmd.freeYawDeg)
        }
        return deploy(s, id, true, cmd.customTarget, cmd.targetCategory)
    }

    private fun defaultLandmarkYaw(id: String): Float = when (id) {
        "xmas_tree", "glowing_tree" -> -26f
        "fireplace" -> 34f
        "santa_sleigh" -> -32f
        else -> 0f
    }

    private fun deployFreeFromWorkbench(
        s: GameSnapshot, id: String, target: Vec3, surfaceId: String, freeYawDeg: Float,
    ): GameSnapshot {
        val p = Vec3(target.x.coerceIn(-7.5f, 7.5f), target.y.coerceIn(-3.5f, 4.5f), target.z.coerceIn(-7.5f, 7.5f))
        val def = catalog[id]
        val role = def.spatialRole
        if (role == FLOOR_CREATURE) {
            val existing = s.creatures.firstOrNull { sameSingletonGroup(it.elementId, id, role) }
            if (existing != null) {
                return relocateCreature(s, RelocateCreature(existing.creatureId, p, tossed = true, freeDrop = true))
            }
            if (s.creatures.size >= CREATURE_LIMIT) return s
            val floorY = s.room.floorHeight()
            val creature = RoomCreatureState(
                creatureId = ++instanceId,
                elementId = id,
                surfaceId = "floor_free",
                homePosition = Vec3(p.x, floorY, p.z),
                floorY = floorY,
                patrolMinX = (p.x - 1.35f).coerceIn(-7.5f, 7.5f),
                patrolMaxX = (p.x + 1.35f).coerceIn(-7.5f, 7.5f),
                patrolMinZ = (p.z - 1.15f).coerceIn(-7.5f, 7.5f),
                patrolMaxZ = (p.z + 1.15f).coerceIn(-7.5f, 7.5f),
            )
            return s.copy(creatures = s.creatures + creature).emit(CreatureSpawned(creature, ++eventId)).advance(2)
        }
        val existingSingleton = if (isSingletonRoomElement(id, role)) {
            s.props.firstOrNull { sameSingletonGroup(it.elementId, id, role) }
        } else null
        if (existingSingleton != null) {
            val upgraded = if (id == "glowing_tree" && existingSingleton.elementId == "xmas_tree") {
                existingSingleton.copy(elementId = id, scale = def.targetScale)
            } else existingSingleton
            val withUpgrade = if (upgraded == existingSingleton) s else {
                s.copy(props = s.props.map { if (it.propId == existingSingleton.propId) upgraded else it })
            }
            val yaw = if (freeYawDeg.isFinite()) freeYawDeg else upgraded.yawDeg
            val moved = relocate(
                withUpgrade,
                RelocateProp(upgraded.propId, p, surfaceId.ifBlank { "floor_free" }, yaw, freePlacement = true),
            )
            return if (id == "glowing_tree") {
                moved.changeAtmosphere(id, moved.atmosphere.copy(warmLightsActive = true))
            } else moved
        }
        if (s.props.size >= PROP_LIMIT) return s
        val resolvedSurface = surfaceId.ifBlank { if (role == WALL_DECOR) "wall_front" else "floor_free" }
        val yaw = when {
            freeYawDeg.isFinite() -> freeYawDeg
            role == FLOOR_LANDMARK -> defaultLandmarkYaw(id)
            else -> 0f
        }
        val prop = PlacedRoomProp(
            propId = ++instanceId,
            elementId = id,
            role = role,
            surfaceId = resolvedSurface,
            position = p,
            yawDeg = yaw,
            scale = def.targetScale,
            createdRevision = s.revision + 1,
        )
        val placed = s.copy(props = s.props + prop)
            .emit(PropPlaced(prop, true, ++eventId))
            .advance(if (role == TABLE_PROP) 1 else 3)
        return if (id == "glowing_tree" || id == "fairy_lights") {
            placed.changeAtmosphere(id, placed.atmosphere.copy(warmLightsActive = true))
        } else placed
    }

    private fun fallbackEmergencySlot(s: GameSnapshot, role: SpatialRole, id: String, target: Vec3?): PlacementResult {
        val floor = s.room.floorHeight()
        val spreadIndex = s.props.size + s.creatures.size
        val defaultSpot = when (role) {
            FLOOR_LANDMARK -> when (id) {
                "fireplace" -> Vec3(-1.55f, floor, -2.35f)
                "santa_sleigh" -> Vec3(0.45f, floor, -2.15f)
                else -> Vec3(1.55f, floor, -2.35f)
            }
            FLOOR_CREATURE -> {
                val angle = (spreadIndex % 6) * (Math.PI / 3.0)
                Vec3((1.15f * sin(angle)).toFloat(), floor, -2.15f - (0.45f * cos(angle)).toFloat())
            }
            WALL_DECOR -> Vec3(((spreadIndex % 5) - 2) * 0.55f, floor + 1.52f, -2.85f)
            else -> {
                val col = (spreadIndex % 5) - 2
                Vec3(col * 0.28f, floor + 0.48f, -2.05f)
            }
        }
        val drop = s.room.resolveFreeDrop(target ?: defaultSpot, role, null)
        val yaw = when {
            drop.yawDeg.isFinite() -> drop.yawDeg
            role == FLOOR_LANDMARK -> defaultLandmarkYaw(id)
            else -> 0f
        }
        val pos = drop.position
        return PlacementResult(
            surfaceId = drop.surfaceId.ifBlank { "floor_free" },
            position = pos,
            yawDeg = yaw,
            boundsMinX = (pos.x - 1.35f).coerceIn(-7.5f, 7.5f),
            boundsMaxX = (pos.x + 1.35f).coerceIn(-7.5f, 7.5f),
            boundsMinZ = (pos.z - 1.15f).coerceIn(-7.5f, 7.5f),
            boundsMaxZ = (pos.z + 1.15f).coerceIn(-7.5f, 7.5f),
            floorY = floor,
        )
    }

    private fun deploy(
        s: GameSnapshot, id: String, fromWorkbench: Boolean, target: Vec3? = null, category: SurfaceCategory? = null,
    ): GameSnapshot {
        val def = catalog[id]
        val role = def.spatialRole
        if (role == INGREDIENT) return s
        if (role == ROOM_ATMOSPHERE) return activate(s, id)
        if (role == FLOOR_CREATURE) {
            val existingCreature = s.creatures.firstOrNull { sameSingletonGroup(it.elementId, id, role) }
            if (existingCreature != null) {
                return if (target != null && target.isFinite()) {
                    relocateCreature(s, RelocateCreature(existingCreature.creatureId, target, tossed = false, freeDrop = true))
                } else {
                    s.copy(creatures = s.creatures.map {
                        if (it.creatureId == existingCreature.creatureId) it.copy(cheerCount = it.cheerCount + 1) else it
                    }).emit(CreatureCheered(existingCreature.creatureId, existingCreature.elementId, ++eventId))
                }
            }
        } else if (isSingletonRoomElement(id, role)) {
            val existingLandmark = s.props.firstOrNull { sameSingletonGroup(it.elementId, id, role) }
            if (existingLandmark != null && !(id == "glowing_tree" && existingLandmark.elementId == "xmas_tree")) {
                return if (target != null && target.isFinite()) {
                    relocate(s, RelocateProp(existingLandmark.propId, target, freePlacement = true))
                } else {
                    val cheered = s.copy(props = s.props.map {
                        if (it.propId == existingLandmark.propId) {
                            it.copy(interactionCount = it.interactionCount + 1)
                        } else it
                    }).emit(PropInteracted(existingLandmark.propId, existingLandmark.elementId, existingLandmark.position, ++eventId))
                    if (id == "glowing_tree") {
                        cheered.changeAtmosphere(id, cheered.atmosphere.copy(warmLightsActive = true))
                    } else cheered
                }
            }
        }
        val room = if (category == null) s.room else s.room.copy(
            surfaces = s.room.surfaces.filter { it.category == category || it.category == SurfaceCategory.OBSTACLE }
        )
        val initial = RoomPlacementDirector.selectPlacement(role, id, room, s.props, s.creatures, target)
        val retry = if (!initial.available && role == FLOOR_LANDMARK && target == null && s.creatures.isNotEmpty()) {
            RoomPlacementDirector.makeRoomForLandmark(id, room, s.props, s.creatures)
        } else null
        val candidate = retry?.first ?: initial
        val slot = if (!candidate.available && category == null && (target == null || target.isFinite())) {
            fallbackEmergencySlot(s, role, id, target)
        } else candidate
        if (!slot.available || category != null && room.surfaces.none { it.id == slot.surfaceId }) return s
        if (role == FLOOR_CREATURE) {
            if (s.creatures.size >= CREATURE_LIMIT) return s
            val creature = slot.creature(++instanceId, id)
            return s.copy(creatures = s.creatures + creature).emit(CreatureSpawned(creature, ++eventId)).advance(2)
        }
        val old = s.props.find { it.propId == slot.upgradePropId }
        if (old == null && s.props.size >= PROP_LIMIT) return s
        val prop = old?.copy(elementId = id, scale = def.targetScale) ?: PlacedRoomProp(
            ++instanceId, id, role, slot.surfaceId, slot.position, slot.yawDeg, def.targetScale,
            createdRevision = s.revision + 1,
        )
        val props = if (old == null) s.props + prop else s.props.map { if (it == old) prop else it }
        val placed = s.copy(props = props, creatures = retry?.second ?: s.creatures)
            .emit(PropPlaced(prop, fromWorkbench, ++eventId))
            .advance(if (role == TABLE_PROP) 1 else 3)
        return if (id == "glowing_tree" || id == "fairy_lights") {
            placed.changeAtmosphere(id, placed.atmosphere.copy(warmLightsActive = true))
        } else placed
    }

    private fun removeProp(s: GameSnapshot, propId: Long): GameSnapshot {
        val prop = s.props.find { it.propId == propId } ?: return s
        val hostKey = propId.toString()
        return s.copy(
            props = s.props.filterNot { it.propId == propId },
            attachments = s.attachments.filterNot { it.hostType == AccessoryHostType.PROP && it.hostId == hostKey },
        ).emit(PropRemoved(prop.propId, prop.elementId, prop.position, ++eventId))
    }

    private fun removeCreature(s: GameSnapshot, creatureId: Long): GameSnapshot {
        val creature = s.creatures.find { it.creatureId == creatureId } ?: return s
        val hostKey = creatureId.toString()
        return s.copy(
            creatures = s.creatures.filterNot { it.creatureId == creatureId },
            attachments = s.attachments.filterNot { it.hostType == AccessoryHostType.CREATURE && it.hostId == hostKey },
        ).emit(CreatureRemoved(creature.creatureId, creature.elementId, creature.homePosition, ++eventId))
    }

    private fun discardOrb(s: GameSnapshot, orbInstanceId: Long): GameSnapshot {
        val orb = s.orbs.find { it.instanceId == orbInstanceId } ?: return s
        if (orb.slotIndex < BASIC_IDS.size) {
            return if (s.selectedOrbId == orbInstanceId) s.copy(selectedOrbId = null) else s
        }
        return s.copy(
            orbs = s.orbs.filterNot { it.instanceId == orbInstanceId },
            selectedOrbId = s.selectedOrbId?.takeUnless { it == orbInstanceId },
        )
    }

    private fun cycleWorkbenchOrbs(s: GameSnapshot, cmd: CycleWorkbenchOrbs): GameSnapshot {
        if (s.isDemoMode) return s
        val discovered = s.discoveredIds.toList().sorted()
        if (discovered.isEmpty()) return s
        pruneCraftedOrbs(s.orbs)

        // 1. Classify recipes relative to what the player has unlocked and what they can synthesize NEXT.
        val readyRecipes = catalog.recipes.filter {
            it.result !in s.discoveredIds && it.a in s.discoveredIds && it.b in s.discoveredIds
        }
        val uncraftedSelfPairs = readyRecipes.asSequence().filter { it.a == it.b }.map { it.a }.toSet()
        val readyInputs = buildSet {
            for (r in readyRecipes) {
                add(r.a)
                add(r.b)
            }
        }
        val futureInputs = buildSet {
            for (r in catalog.recipes) {
                if (r.result !in s.discoveredIds) {
                    if (r.a in s.discoveredIds) add(r.a)
                    if (r.b in s.discoveredIds) add(r.b)
                }
            }
        }
        val hint = hintEngine.nextHint(s)

        var stateSeed = cmd.seed xor (s.revision * 0x9E3779B97F4A7C15UL.toLong()) xor 0x5BD1E995L
        if (stateSeed == 0L) stateSeed = 0x5BD1E995L
        fun nextIndex(bound: Int): Int {
            stateSeed = stateSeed xor (stateSeed shl 13)
            stateSeed = stateSeed xor (stateSeed ushr 7)
            stateSeed = stateSeed xor (stateSeed shl 17)
            if (stateSeed == 0L) stateSeed = 0x5BD1E995L
            return ((stateSeed ushr 1) % bound.toLong()).toInt()
        }

        val currentBySlot = s.orbs.associateBy { it.slotIndex }.toMutableMap()

        fun ringCounts(): HashMap<String, Int> {
            val counts = HashMap<String, Int>(ORB_LIMIT)
            for (orb in currentBySlot.values) counts[orb.elementId] = (counts[orb.elementId] ?: 0) + 1
            return counts
        }

        fun pickNextElement(excludeId: String? = null): String {
            val counts = ringCounts()
            // Missing ingredients for the player's #1 upcoming milestone / oracle synthesis:
            val missingHintInputs = HashSet<String>(2)
            if (hint != null) {
                val needSame = hint.firstElementId == hint.secondElementId
                if (hint.firstElementId in s.discoveredIds &&
                    (counts[hint.firstElementId] ?: 0) < (if (needSame) 2 else 1)
                ) missingHintInputs.add(hint.firstElementId)
                if (hint.secondElementId in s.discoveredIds &&
                    (counts[hint.secondElementId] ?: 0) < (if (needSame) 2 else 1)
                ) missingHintInputs.add(hint.secondElementId)
            }
            // Immediate missing partners that combine RIGHT NOW with an orb already sitting on the turntable
            // (e.g., the partner for a newly synthesized orb currently protected on the ring!).
            val immediatePartners = HashSet<String>()
            for (r in readyRecipes) {
                if (r.a == r.b) {
                    if ((counts[r.a] ?: 0) == 1) immediatePartners.add(r.a)
                } else {
                    if ((counts[r.a] ?: 0) >= 1 && (counts[r.b] ?: 0) == 0) immediatePartners.add(r.b)
                    if ((counts[r.b] ?: 0) >= 1 && (counts[r.a] ?: 0) == 0) immediatePartners.add(r.a)
                }
            }

            // Early game / uncrafted self-pairs: keep at least 2 self-pair pairs available so hands-only A+A is effortless.
            val activeSelfPairs = uncraftedSelfPairs.count { (counts[it] ?: 0) >= 2 }
            val neededSelfPairs = uncraftedSelfPairs.filter { (counts[it] ?: 0) < 2 && it != excludeId }
            if (neededSelfPairs.isNotEmpty() && activeSelfPairs < 2 && nextIndex(100) < 68) {
                return neededSelfPairs[nextIndex(neededSelfPairs.size)]
            }

            var totalWeight = 0
            val candidates = ArrayList<String>(discovered.size)
            val weights = IntArray(discovered.size)
            for (id in discovered) {
                if (id == excludeId && discovered.size > 1) continue
                val existingCount = counts[id] ?: 0
                val maxCopies = when {
                    id in uncraftedSelfPairs -> 2
                    id in BASIC_IDS && discovered.size <= 6 -> 2
                    id in missingHintInputs && hint?.firstElementId == hint?.secondElementId -> 2
                    id in readyInputs && discovered.size <= 10 -> 2
                    else -> 1
                }
                if (existingCount >= maxCopies) continue
                var w = when {
                    id in missingHintInputs -> 22
                    id in immediatePartners -> 15
                    id in readyInputs -> 7
                    id in futureInputs -> 3
                    else -> 1 // Completed/decorative items still appear occasionally without flooding crafting slots.
                }
                if (id in missingHintInputs && id in immediatePartners) w += 8
                val idx = candidates.size
                candidates.add(id)
                weights[idx] = w
                totalWeight += w
            }

            if (candidates.isEmpty() || totalWeight <= 0) {
                val fallback = discovered.filter { it != excludeId }.ifEmpty { discovered }
                return fallback[nextIndex(fallback.size)]
            }
            var roll = nextIndex(totalWeight)
            for (i in candidates.indices) {
                roll -= weights[i]
                if (roll < 0) return candidates[i]
            }
            return candidates.last()
        }

        var mutated = false
        for (slot in BASIC_IDS.size until ORB_LIMIT) {
            if (slot !in currentBySlot) {
                val picked = pickNextElement()
                currentBySlot[slot] = OrbInstance(++instanceId, picked, slot)
                mutated = true
            }
        }

        if (!cmd.fillOnly && cmd.replaceCount > 0) {
            // Protect explicitly locked orbs (held, magnetic partner, 28s real-time fresh-craft window, selected)
            // PLUS the latest store-level crafted orbs when protectRecentCrafts > 0.
            val recentProtected = if (cmd.protectRecentCrafts <= 0 || craftedOrbSeq.isEmpty()) emptySet() else {
                craftedOrbSeq.entries
                    .filter { craftSequence - it.value < cmd.protectRecentCrafts.toLong() + 2L }
                    .sortedByDescending { it.value }
                    .take(cmd.protectRecentCrafts)
                    .mapTo(HashSet()) { it.key }
            }
            val locked = cmd.lockedInstanceIds + recentProtected + listOfNotNull(s.selectedOrbId)
            val eligibleSlots = (BASIC_IDS.size until ORB_LIMIT).filter { slot ->
                val orb = currentBySlot[slot]
                orb != null && orb.instanceId !in locked
            }.toMutableList()

            val toReplace = minOf(cmd.replaceCount, eligibleSlots.size)
            repeat(toReplace) {
                if (eligibleSlots.isEmpty()) return@repeat
                val counts = ringCounts()
                // Prefer rotating out finished/dead-end decorations or excess duplicates before active recipe ingredients!
                var totalEvictWeight = 0
                val evictWeights = IntArray(eligibleSlots.size)
                for (i in eligibleSlots.indices) {
                    val orb = currentBySlot[eligibleSlots[i]]!!
                    val id = orb.elementId
                    val isDuplicate = (counts[id] ?: 0) > (if (id in uncraftedSelfPairs) 2 else 1)
                    val isHintPart = hint != null && (id == hint.firstElementId || id == hint.secondElementId)
                    val hasReadyPartnerOnRing = readyRecipes.any { r ->
                        if (r.a == r.b) r.a == id && (counts[id] ?: 0) >= 2
                        else (r.a == id && (counts[r.b] ?: 0) >= 1) || (r.b == id && (counts[r.a] ?: 0) >= 1)
                    }
                    val ew = when {
                        isDuplicate -> 10
                        id !in futureInputs -> 8
                        id !in readyInputs -> 5
                        isHintPart || hasReadyPartnerOnRing -> 1
                        else -> 3
                    }
                    evictWeights[i] = ew
                    totalEvictWeight += ew
                }
                var roll = nextIndex(totalEvictWeight.coerceAtLeast(1))
                var chosenIdx = eligibleSlots.lastIndex
                for (i in eligibleSlots.indices) {
                    roll -= evictWeights[i]
                    if (roll < 0) {
                        chosenIdx = i
                        break
                    }
                }
                val slot = eligibleSlots.removeAt(chosenIdx)
                val old = currentBySlot[slot] ?: return@repeat
                val nextElem = pickNextElement(excludeId = old.elementId)
                if (nextElem != old.elementId || discovered.size == 1) {
                    craftedOrbSeq.remove(old.instanceId)
                    currentBySlot[slot] = OrbInstance(++instanceId, nextElem, slot)
                    mutated = true
                }
            }
        }

        if (!mutated) return s
        val ordered = (0 until ORB_LIMIT).mapNotNull { currentBySlot[it] }
        return s.copy(orbs = ordered)
    }

    private fun relocate(s: GameSnapshot, cmd: RelocateProp): GameSnapshot {
        val prop = s.props.find { it.propId == cmd.propId } ?: return s
        if (!cmd.newPosition.isFinite() || cmd.yawDeg.isInfinite()) return s
        val others = s.props.filterNot { it.propId == prop.propId }
        if (cmd.freePlacement) {
            val p = cmd.newPosition
            if (p.x !in -8f..8f || p.z !in -8f..8f || p.y !in -3.5f..4.5f) return s
            val surface = cmd.surfaceId.ifBlank { if (prop.role == WALL_DECOR) "wall_free" else "floor_free" }
            val radius = when (prop.role) {
                TABLE_PROP -> .09f
                FLOOR_LANDMARK -> .32f
                else -> 0f
            }
            var x = p.x
            var z = p.z
            if (radius > 0f) for (other in others) {
                val q = other.position
                if (kotlin.math.abs(q.y - p.y) > .12f || other.role == WALL_DECOR) continue
                val dx = x - q.x
                val dz = z - q.z
                val dist = kotlin.math.sqrt(dx * dx + dz * dz)
                if (dist >= radius) continue
                x = (q.x + if (dist > 0f) radius * dx / dist else if (x > 0f) -radius else radius).coerceIn(-8f, 8f)
                z = (q.z + if (dist > 0f) radius * dz / dist else 0f).coerceIn(-8f, 8f)
            }
            return s.moveProp(prop.copy(surfaceId = surface, position = Vec3(x, p.y, z),
                yawDeg = if (cmd.yawDeg.isFinite()) cmd.yawDeg else prop.yawDeg))
        }
        val room = if (cmd.surfaceId.isBlank()) s.room else {
            val surface = s.room.surfaces.find { it.id == cmd.surfaceId } ?: return s
            val floorGift = prop.role == TABLE_PROP && surface.category == SurfaceCategory.FLOOR
            if (!floorGift && !accepts(prop.role, prop.elementId, surface.category)) return s
            s.room.copy(surfaces = s.room.surfaces.filter { it == surface || it.category == SurfaceCategory.OBSTACLE })
        }
        val slot = RoomPlacementDirector.findSlot(prop.role, prop.elementId, room, others, s.creatures, cmd.newPosition)
        if (!slot.available || (cmd.surfaceId.isNotBlank() && slot.surfaceId != cmd.surfaceId)) return s
        val yaw = when {
            prop.role == WALL_DECOR -> slot.yawDeg
            cmd.yawDeg.isFinite() -> cmd.yawDeg
            else -> prop.yawDeg
        }
        return s.moveProp(prop.copy(surfaceId = slot.surfaceId, position = slot.position, yawDeg = yaw))
    }

    private fun rotate(s: GameSnapshot, cmd: RotateProp): GameSnapshot {
        val prop = s.props.find { it.propId == cmd.propId } ?: return s
        if (!cmd.deltaYawDeg.isFinite()) return s
        val rawYaw = ((prop.yawDeg + cmd.deltaYawDeg) % 360f + 360f) % 360f
        if (!rawYaw.isFinite()) return s
        val nextYaw = if (rawYaw == -0f) 0f else rawYaw
        return s.moveProp(prop.copy(yawDeg = nextYaw))
    }

    private fun GameSnapshot.moveProp(moved: PlacedRoomProp) =
        copy(props = props.map { if (it.propId == moved.propId) moved else it })
            .emit(PropRelocated(moved, ++eventId))

    private fun relocateCreature(s: GameSnapshot, cmd: RelocateCreature): GameSnapshot {
        val creature = s.creatures.find { it.creatureId == cmd.creatureId } ?: return s
        if (!cmd.targetPosition.isFinite()) return s
        val updated = if (cmd.freeDrop) {
            val x = cmd.targetPosition.x.coerceIn(-7.5f, 7.5f)
            val z = cmd.targetPosition.z.coerceIn(-7.5f, 7.5f)
            creature.copy(
                surfaceId = "floor_free", homePosition = Vec3(x, creature.floorY, z),
                patrolMinX = minOf(creature.patrolMinX, x - .8f).coerceIn(-7.5f, 7.5f),
                patrolMaxX = maxOf(creature.patrolMaxX, x + .8f).coerceIn(-7.5f, 7.5f),
                patrolMinZ = minOf(creature.patrolMinZ, z - .8f).coerceIn(-7.5f, 7.5f),
                patrolMaxZ = maxOf(creature.patrolMaxZ, z + .8f).coerceIn(-7.5f, 7.5f),
            )
        } else creature.copy(homePosition = Vec3(
            cmd.targetPosition.x.coerceIn(creature.patrolMinX, creature.patrolMaxX),
            creature.floorY,
            cmd.targetPosition.z.coerceIn(creature.patrolMinZ, creature.patrolMaxZ),
        ))
        return s.copy(creatures = s.creatures.map { if (it == creature) updated else it })
            .emit(CreatureRelocated(updated, cmd.tossed, ++eventId))
    }

    private fun attach(s: GameSnapshot, cmd: AttachAccessory): GameSnapshot {
        if (!isAccessoryElement(cmd.accessoryElementId) || cmd.accessoryElementId !in catalog.byId) return s
        if (!cmd.yawDeg.isFinite()) return s
        val hostId: String
        val slot: Int
        val anchor = if (cmd.hostType == AccessoryHostType.FURNITURE) {
            cmd.position?.takeIf { it.isFinite() } ?: return s
        } else Vec3.ZERO
        when (cmd.hostType) {
            AccessoryHostType.CREATURE -> {
                val id = cmd.hostId.toLongOrNull() ?: return s
                if (s.creatures.none { it.creatureId == id }) return s
                hostId = id.toString()
                slot = when {
                    cmd.slotIndex >= 0 -> cmd.slotIndex
                    cmd.accessoryElementId == "santa_hat" -> 0
                    else -> 1
                }
            }
            AccessoryHostType.PROP -> {
                val id = cmd.hostId.toLongOrNull() ?: return s
                val host = s.props.find { it.propId == id } ?: return s
                if (cmd.consumePropId == id) return s
                hostId = id.toString()
                slot = if (cmd.slotIndex >= 0) cmd.slotIndex else nextPropSlot(host.elementId, hostId, s.attachments)
            }
            AccessoryHostType.FURNITURE -> {
                if (cmd.hostId.isBlank()) return s
                hostId = cmd.hostId
                slot = cmd.slotIndex.coerceAtLeast(0)
            }
        }
        val consumedHost = cmd.consumePropId?.toString()
        val remaining = s.attachments.filterNot {
            when {
                it.hostType == AccessoryHostType.PROP && it.hostId == consumedHost -> true
                it.hostType != cmd.hostType || it.hostId != hostId -> false
                it.hostType == AccessoryHostType.FURNITURE -> it.position.distanceTo(anchor) < .08f
                else -> it.slotIndex == slot
            }
        }
        if (remaining.size >= ATTACHMENT_LIMIT) return s
        val attachment = AttachedAccessory(
            ++instanceId, cmd.accessoryElementId, cmd.hostType, hostId, slot, anchor, cmd.yawDeg,
        )
        val props = if (cmd.consumePropId == null) s.props else s.props.filterNot { it.propId == cmd.consumePropId }
        return s.copy(props = props, attachments = remaining + attachment)
            .emit(AccessoryAttached(attachment, ++eventId))
    }

    private fun nextPropSlot(elementId: String, hostId: String, attachments: List<AttachedAccessory>): Int {
        val count = when (elementId) {
            "xmas_tree", "glowing_tree" -> 8
            "fireplace" -> 4
            "santa_sleigh" -> 3
            else -> 1
        }
        val occupied = attachments.filter {
            it.hostType == AccessoryHostType.PROP && it.hostId == hostId && it.slotIndex in 0 until count
        }
        return (0 until count).firstOrNull { slot -> occupied.none { it.slotIndex == slot } }
            ?: occupied.minBy { it.attachmentId }.slotIndex
    }

    private fun activate(s: GameSnapshot, id: String): GameSnapshot {
        val next = with(s.atmosphere) {
            when (id) {
                "snowfall" -> copy(snowfallActive = true)
                "winter_wonderland" -> copy(snowfallActive = true, wonderlandFrostActive = true)
                "aurora" -> copy(auroraActive = true)
                "santa_miracle" -> copy(
                    snowfallActive = true, wonderlandFrostActive = true, warmLightsActive = true,
                    auroraActive = true, santaSleighFlying = true, showFinaleCaption = true,
                )
                else -> return s
            }
        }
        return s.changeAtmosphere(id, next, replay = true)
    }

    private fun GameSnapshot.changeAtmosphere(id: String, next: AtmosphereState, replay: Boolean = false): GameSnapshot {
        if (!replay && next == atmosphere) return this
        val level = when {
            next.auroraActive -> 5
            next.snowfallActive || next.wonderlandFrostActive -> 4
            else -> wonderlandLevel
        }
        return copy(atmosphere = next).emit(AtmosphereChanged(id, next, ++eventId)).advance(level)
    }

    private fun migrate(s: GameSnapshot, incoming: RoomSnapshot): GameSnapshot {
        val room = RoomSurfaceModel.withFallbacks(incoming)
        if (room == s.room) return s
        val next = if (room.surfaces == s.room.surfaces) s.copy(room = room) else {
            val moved = RoomPlacementDirector.reprojectPlacements(room, s.props, s.creatures, s.room)
            val attachments = s.attachments.map { attachment ->
                if (attachment.hostType != AccessoryHostType.FURNITURE) return@map attachment
                val old = s.room.surfaces.find { it.id == attachment.hostId } ?: return@map attachment
                val refined = room.surfaces.find { it.id == attachment.hostId } ?: return@map attachment
                if (old.isLive != refined.isLive || old.category != refined.category ||
                    (old.center == refined.center && old.yawDeg == refined.yawDeg)
                ) return@map attachment
                attachment.copy(
                    position = refined.reprojectFrom(old, attachment.position),
                    yawDeg = attachment.yawDeg + (refined.yawDeg - old.yawDeg),
                )
            }
            s.copy(room = room, props = moved.props, creatures = moved.creatures, attachments = attachments)
        }
        return if (room.surfaces.any { it.isLive } && s.room.surfaces.none { it.isLive }) {
            next.emit(RoomMigratedToLive(room.livePlaneCount, room.liveMeshCount, ++eventId))
        } else next
    }

    companion object {
        private val RING_CENTER = Vec3(0f, 1.20f, -.98f)

        /** Stage-space rest positions on the 38 cm ring, shared with the workbench store contract. */
        fun orbPosition(slotIndex: Int): Vec3 {
            val angle = 2.0 * Math.PI * ((slotIndex % ORB_LIMIT + ORB_LIMIT) % ORB_LIMIT) / ORB_LIMIT
            return Vec3(.19f * sin(angle).toFloat(), 1.20f, -.98f - .19f * cos(angle).toFloat())
        }
    }
}

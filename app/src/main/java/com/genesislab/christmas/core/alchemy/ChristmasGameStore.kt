package com.genesislab.christmas.core.alchemy

import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.core.model.GameCommand.*
import com.genesislab.christmas.core.model.GameEvent.*
import com.genesislab.christmas.core.model.SpatialRole.*
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import com.genesislab.christmas.core.persistence.DebouncedSaveDispatcher
import com.genesislab.christmas.core.room.RoomPlacementDirector
import com.genesislab.christmas.core.room.RoomSurfaceModel
import com.genesislab.christmas.core.room.reprojectFrom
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
    private var notifying = false
    private var eventId = 0L
    private var operations = mutableSetOf<Long>()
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
        is DeployOrbToRoom -> s.orbs.find { it.instanceId == command.instanceId }?.let { orb ->
            val role = catalog[orb.elementId].spatialRole
            if (role == INGREDIENT || !accepts(role, orb.elementId, command.targetCategory)) s
            else deploy(s, orb.elementId, true, command.customTarget, command.targetCategory)
        } ?: s
        is DeployElementFromCodex -> when {
            command.elementId !in s.discoveredIds -> s
            catalog[command.elementId].spatialRole == INGREDIENT -> spawn(s, command.elementId)
            else -> deploy(s, command.elementId, false)
        }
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

    private fun spawn(s: GameSnapshot, id: String): GameSnapshot {
        if (id !in s.discoveredIds) return s
        // The four starter slots stay usable even after a self-pair or a full workbench.
        val evicted = if (s.orbs.size < ORB_LIMIT) null else s.orbs
            .filter { it.slotIndex >= BASIC_IDS.size && it.instanceId != s.selectedOrbId }
            .minBy { it.instanceId }
        val slot = evicted?.slotIndex ?: (0 until ORB_LIMIT).first { i -> s.orbs.none { it.slotIndex == i } }
        val orb = OrbInstance(++instanceId, id, slot)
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

    private fun deploy(
        s: GameSnapshot, id: String, fromWorkbench: Boolean, target: Vec3? = null, category: SurfaceCategory? = null,
    ): GameSnapshot {
        val def = catalog[id]
        val role = def.spatialRole
        if (role == INGREDIENT) return s
        if (role == ROOM_ATMOSPHERE) return activate(s, id)
        val room = if (category == null) s.room else s.room.copy(
            surfaces = s.room.surfaces.filter { it.category == category || it.category == SurfaceCategory.OBSTACLE }
        )
        val initial = RoomPlacementDirector.selectPlacement(role, id, room, s.props, s.creatures, target)
        val retry = if (!initial.available && role == FLOOR_LANDMARK && target == null && s.creatures.isNotEmpty()) {
            RoomPlacementDirector.makeRoomForLandmark(id, room, s.props, s.creatures)
        } else null
        val slot = retry?.first ?: initial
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

    private fun relocate(s: GameSnapshot, cmd: RelocateProp): GameSnapshot {
        val prop = s.props.find { it.propId == cmd.propId } ?: return s
        if (!cmd.newPosition.isFinite() || cmd.yawDeg.isInfinite()) return s
        val others = s.props.filterNot { it.propId == prop.propId }
        if (cmd.freePlacement) {
            val p = cmd.newPosition
            if (p.x !in -8f..8f || p.z !in -8f..8f || p.y !in -1f..4f) return s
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

        /** Stage-space rest positions on the 38 cm ring, shared with the workbench renderer. */
        fun orbPosition(slotIndex: Int): Vec3 {
            val angle = (slotIndex % 4 * 2 + slotIndex / 4) * Math.PI / 4
            return Vec3(.19f * sin(angle).toFloat(), 1.20f, -.98f - .19f * cos(angle).toFloat())
        }
    }
}

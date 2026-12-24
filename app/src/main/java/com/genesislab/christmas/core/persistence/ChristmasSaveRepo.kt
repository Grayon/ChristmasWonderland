package com.genesislab.christmas.core.persistence

import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.json.*
import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.core.room.RoomSurfaceModel
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** One writer per save path. Live scans, event queues and demo sessions never enter the file. */
class ChristmasSaveRepo(saveFile: File) {
    private val main = saveFile.absoluteFile
    private val backup = File("${main.path}.bak")
    private val ioLock = Any()
    private val generation = AtomicLong(0L)
    private var lastGood: GameSnapshot? = null
    private var loaded = false

    val resetGeneration: Long
        get() = generation.get()

    /** Lock-free fence that invalidates all in-flight or queued saves immediately. */
    fun advanceResetGeneration(): Long = generation.incrementAndGet()

    fun load(catalog: ChristmasCatalog? = null): GameSnapshot? = synchronized(ioLock) {
        fun read(file: File): GameSnapshot? {
            if (!file.isFile || file.length() > 1_048_576L) return null
            return try {
                decode(file.readText()).also { validate(it, catalog) }
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
        val primary = read(main)
        val state = primary ?: read(backup)
        if (primary == null && state != null) {
            try {
                replace(main, encode(state))
            } catch (_: IOException) {
                // Recovery is still useful on a read-only volume. Keep the known-good backup.
            }
        }
        lastGood = state
        loaded = true
        state
    }

    /** Capture expectedGeneration before dispatching asynchronous I/O. */
    fun save(state: GameSnapshot, expectedGeneration: Long = resetGeneration): Boolean {
        if (state.isDemoMode || expectedGeneration != generation.get()) return false
        return synchronized(ioLock) {
            if (state.isDemoMode || expectedGeneration != generation.get()) return@synchronized false
            if (!loaded) load()
            val previous = lastGood
            if (previous != null && previous.revision > state.revision) return@synchronized false
            validate(state, null)
            Files.createDirectories(main.parentFile!!.toPath())
            val data = encode(state)
            val temp = File("${main.path}.tmp")
            try {
                FileOutputStream(temp).use {
                    it.write(data)
                    it.fd.sync()
                }
                if (expectedGeneration != generation.get()) return@synchronized false
                if (previous != null && main.isFile) {
                    // Existing main is already fsync'd; promote it to backup via zero-copy atomic rename.
                    Files.move(main.toPath(), backup.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                }
                Files.move(temp.toPath(), main.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                if (previous == null || !backup.isFile) {
                    writeBackupNoSync(data)
                }
                lastGood = state
                true
            } finally {
                temp.delete()
            }
        }
    }

    /** Deletes persisted files on the I/O worker after advanceResetGeneration() fenced older writes. */
    fun deleteFiles(expectedGeneration: Long = generation.get()) {
        synchronized(ioLock) {
            if (expectedGeneration != generation.get()) return
            Files.deleteIfExists(backup.toPath())
            Files.deleteIfExists(main.toPath())
            lastGood = null
            loaded = true
        }
    }

    fun reset() {
        val gen = advanceResetGeneration()
        deleteFiles(gen)
    }

    private fun writeBackupNoSync(data: ByteArray) {
        val temp = File("${backup.path}.tmp")
        try {
            FileOutputStream(temp).use { it.write(data) }
            Files.move(temp.toPath(), backup.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun replace(destination: File, data: ByteArray) {
        val temp = File("${destination.path}.tmp")
        try {
            FileOutputStream(temp).use {
                it.write(data)
                it.fd.sync()
            }
            Files.move(temp.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun validate(state: GameSnapshot, catalog: ChristmasCatalog?) {
        require(state.revision in 0 until Long.MAX_VALUE && state.wonderlandLevel in 0..5)
        require(state.discoveredIds.containsAll(BASIC_IDS) && state.discoveredIds.size <= 37)
        if (catalog != null) require(catalog.byId.keys.containsAll(state.discoveredIds))
        require(state.orbs.size in BASIC_IDS.size..ORB_LIMIT)
        require(state.orbs.map { it.slotIndex }.toSet().size == state.orbs.size)
        require(BASIC_IDS.withIndex().all { (slot, id) ->
            state.orbs.any { it.slotIndex == slot && it.elementId == id }
        })
        require(state.orbs.all { it.slotIndex in 0 until ORB_LIMIT && it.elementId in state.discoveredIds })
        require(state.props.size <= PROP_LIMIT && state.creatures.size <= CREATURE_LIMIT)
        require(state.attachments.size <= ATTACHMENT_LIMIT)
        val ids = state.orbs.map { it.instanceId } + state.props.map { it.propId } +
            state.creatures.map { it.creatureId } + state.attachments.map { it.attachmentId }
        require(ids.all { it in 1 until Long.MAX_VALUE } && ids.distinct().size == ids.size)
        require(state.props.all {
            it.elementId in state.discoveredIds && it.surfaceId.isNotBlank() &&
                it.role in setOf(SpatialRole.TABLE_PROP, SpatialRole.FLOOR_LANDMARK, SpatialRole.WALL_DECOR) &&
                (catalog == null || catalog[it.elementId].spatialRole == it.role) &&
                it.position.isFinite() && it.scale.isFinite() && it.scale > 0f && it.yawDeg.isFinite() &&
                it.interactionCount >= 0 && it.createdRevision in 0..state.revision
        })
        require(state.creatures.all {
            it.elementId in state.discoveredIds && it.surfaceId.isNotBlank() && it.cheerCount >= 0 &&
                (catalog == null || catalog[it.elementId].spatialRole == SpatialRole.FLOOR_CREATURE) &&
                it.homePosition.isFinite() && it.homePosition.y == it.floorY &&
                it.patrolMinX.isFinite() && it.patrolMaxX.isFinite() &&
                it.patrolMinZ.isFinite() && it.patrolMaxZ.isFinite() &&
                it.homePosition.x in it.patrolMinX..it.patrolMaxX && it.homePosition.z in it.patrolMinZ..it.patrolMaxZ
        })
        for (attachment in state.attachments) {
            require(isAccessoryElement(attachment.accessoryElementId))
            require(catalog == null || attachment.accessoryElementId in catalog.byId)
            require(attachment.hostId.isNotBlank() && attachment.slotIndex >= 0)
            require(attachment.position.isFinite() && attachment.yawDeg.isFinite())
            when (attachment.hostType) {
                AccessoryHostType.CREATURE -> require(state.creatures.any { it.creatureId.toString() == attachment.hostId })
                AccessoryHostType.PROP -> require(state.props.any { it.propId.toString() == attachment.hostId })
                AccessoryHostType.FURNITURE -> Unit
            }
        }
        require(state.history.size <= HISTORY_LIMIT && state.history.all {
            it.firstElementId in state.discoveredIds && it.secondElementId in state.discoveredIds &&
                it.resultElementId in state.discoveredIds &&
                (catalog == null || catalog.lookup(it.firstElementId, it.secondElementId)?.result == it.resultElementId)
        })
        require(state.atmosphere.snowIntensity.isFinite() && state.atmosphere.snowIntensity >= 0f)
    }

    private fun Vec3.json() = mapOf("x" to x, "y" to y, "z" to z)
    private fun JsonObject.vector() = Vec3(float("x"), float("y"), float("z"))

    private fun encode(state: GameSnapshot): ByteArray = MiniJson.stringify(mapOf(
        "version" to 1, "revision" to state.revision, "discovered" to state.discoveredIds,
        "level" to state.wonderlandLevel,
        "orbs" to state.orbs.map { mapOf("id" to it.instanceId, "element" to it.elementId, "slot" to it.slotIndex) },
        "props" to state.props.map { mapOf(
            "id" to it.propId, "element" to it.elementId, "role" to it.role.name, "surface" to it.surfaceId,
            "position" to it.position.json(), "yaw" to it.yawDeg, "scale" to it.scale,
            "interactions" to it.interactionCount, "created" to it.createdRevision,
        ) },
        "creatures" to state.creatures.map { mapOf(
            "id" to it.creatureId, "element" to it.elementId, "surface" to it.surfaceId,
            "home" to it.homePosition.json(), "minX" to it.patrolMinX, "maxX" to it.patrolMaxX,
            "minZ" to it.patrolMinZ, "maxZ" to it.patrolMaxZ, "cheers" to it.cheerCount,
        ) },
        "attachments" to state.attachments.map { mapOf(
            "id" to it.attachmentId, "accessory" to it.accessoryElementId, "hostType" to it.hostType.name,
            "hostId" to it.hostId, "slot" to it.slotIndex, "position" to it.position.json(), "yaw" to it.yawDeg,
        ) },
        "atmosphere" to with(state.atmosphere) { mapOf(
            "snow" to snowfallActive, "frost" to wonderlandFrostActive, "lights" to warmLightsActive,
            "aurora" to auroraActive, "sleigh" to santaSleighFlying, "intensity" to snowIntensity,
        ) },
        "history" to state.history.map { mapOf(
            "a" to it.firstElementId, "b" to it.secondElementId, "result" to it.resultElementId,
            "first" to it.isFirstDiscovery,
        ) },
    )).toByteArray()

    private fun decode(text: String): GameSnapshot = with(MiniJson.parse(text).obj()) {
        require(int("version") == 1)
        GameSnapshot(
            room = RoomSurfaceModel.defaultLivingRoomSnapshot(),
            revision = long("revision"),
            discoveredIds = array("discovered").map { it as String }.toSet(),
            wonderlandLevel = int("level"),
            orbs = array("orbs").map { with(it.obj()) { OrbInstance(long("id"), string("element"), int("slot")) } },
            props = array("props").map { with(it.obj()) {
                PlacedRoomProp(
                    long("id"), string("element"), SpatialRole.valueOf(string("role")), string("surface"),
                    this["position"].obj().vector(), float("yaw"), float("scale"), int("interactions"), long("created"),
                )
            } },
            creatures = array("creatures").map { with(it.obj()) {
                val home = this["home"].obj().vector()
                RoomCreatureState(
                    long("id"), string("element"), string("surface"), home, home.y,
                    float("minX"), float("maxX"), float("minZ"), float("maxZ"), int("cheers"),
                )
            } },
            attachments = this["attachments"]?.let { entries ->
                (entries as List<*>).map { with(it.obj()) {
                    AttachedAccessory(
                        long("id"), string("accessory"), AccessoryHostType.valueOf(string("hostType")),
                        string("hostId"), int("slot"), this["position"].obj().vector(), float("yaw"),
                    )
                } }
            } ?: emptyList(),
            atmosphere = with(this["atmosphere"].obj()) {
                AtmosphereState(
                    bool("snow"), bool("frost"), bool("lights"), bool("aurora"), bool("sleigh"),
                    snowIntensity = float("intensity"),
                )
            },
            history = array("history").map { with(it.obj()) {
                SynthesisRecord(string("a"), string("b"), string("result"), bool("first"))
            } },
        )
    }
}

/** Coalesces rapid save writes with a trailing debounce while executing resets immediately in FIFO order. */
class DebouncedSaveDispatcher(
    private val delayMs: Long = 750L,
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "christmas-save-io").apply { isDaemon = true }
    },
) : Executor {
    private val lock = Any()
    private var pendingSave: (() -> Unit)? = null
    private var pendingFuture: ScheduledFuture<*>? = null
    private var closed = false

    override fun execute(command: Runnable) {
        scheduleSave { command.run() }
    }

    fun scheduleSave(task: () -> Unit) {
        synchronized(lock) {
            if (closed) return
            pendingSave = task
            pendingFuture?.cancel(false)
            pendingFuture = scheduler.schedule(
                ::drainPendingSave,
                delayMs.coerceAtLeast(0L),
                TimeUnit.MILLISECONDS,
            )
        }
    }

    fun scheduleReset(task: () -> Unit) {
        synchronized(lock) {
            if (closed) return
            pendingSave = null
            pendingFuture?.cancel(false)
            pendingFuture = null
            scheduler.execute(task)
        }
    }

    /** Cancels any pending debounce timer and runs the latest queued save immediately. */
    fun flush(blocking: Boolean = true, timeoutMs: Long = 1_500L) {
        val future = synchronized(lock) {
            if (closed) return
            val task = pendingSave
            pendingSave = null
            pendingFuture?.cancel(false)
            pendingFuture = null
            when {
                task != null -> scheduler.submit { task.invoke() }
                blocking -> scheduler.submit {}
                else -> null
            }
        }
        if (blocking && future != null) {
            try {
                future.get(timeoutMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
                // Best-effort flush on teardown; never block indefinitely or crash the caller.
            }
        }
    }

    private fun drainPendingSave() {
        val task = synchronized(lock) {
            val next = pendingSave
            pendingSave = null
            pendingFuture = null
            next
        }
        task?.invoke()
    }

    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            pendingSave = null
            pendingFuture?.cancel(false)
            pendingFuture = null
        }
        scheduler.shutdown()
    }
}

package com.genesislab.christmas.room

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import com.genesislab.christmas.core.model.RoomSnapshot
import com.genesislab.christmas.core.model.RoomSource
import com.genesislab.christmas.core.model.RoomSurface
import com.genesislab.christmas.core.model.SurfaceCategory
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.room.RoomSurfaceModel
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.platform.SpatialBuild
import com.pico.spatial.sense.base.Anchor
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.AnchorUpdateSubscriber
import com.pico.spatial.sense.base.SemanticLabelType as Label
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "ChristmasRoom"
private const val PUBLISH_COOLDOWN_MS = 1500L
private const val PLANE_JITTER_METERS = 0.12f
private const val PLANE_JITTER_YAW_DEG = 8f
private const val PLANE_NORMAL_COS_THRESHOLD = 0.996f
const val PERMISSION_SPATIAL_DATA = "com.picovr.permission.SPATIAL_DATA"

val isSpatialEmulator: Boolean
    get() = runCatching {
        SpatialBuild.isSpatialPlatform() &&
            (Build.FINGERPRINT.contains("emulator", true) || Build.PRODUCT.contains("emulator", true))
    }.getOrDefault(false)

fun hasSpatialDataPermission(context: Context): Boolean = runCatching {
    context.checkSelfPermission(PERMISSION_SPATIAL_DATA) == PackageManager.PERMISSION_GRANTED
}.getOrDefault(false)

internal const val HAND_PERMISSION = "com.picovr.permission.HAND_TRACKING"
internal const val EYE_PERMISSION = "com.picovr.permission.EYE_TRACKING"
private val requested = WeakHashMap<Activity, Unit>()

/** At most one prompt per Activity, including across Stage re-entry or recomposition. */
@MainThread
fun requestSpatialDataPermissionIfNeeded(activity: Activity?, requestCode: Int = 6301): Boolean {
    return requestMissing(activity, requestCode, arrayOf(PERMISSION_SPATIAL_DATA))
}

@MainThread
fun requestSpatialPermissionsIfNeeded(activity: Activity?, requestCode: Int = 6301): Boolean =
    requestMissing(activity, requestCode, arrayOf(PERMISSION_SPATIAL_DATA, HAND_PERMISSION, EYE_PERMISSION))

@MainThread
private fun requestMissing(activity: Activity?, requestCode: Int, permissions: Array<String>): Boolean {
    if (activity == null) return false
    runCatching {
        val missing = permissions.filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) return true
        if (!activity.isFinishing && !activity.isDestroyed && requested.put(activity, Unit) == null) {
            activity.requestPermissions(missing.toTypedArray(), requestCode)
        }
    }.onFailure { Log.w(TAG, "Spatial permission unavailable, using fallback", it) }
    return false
}

/** One per Stage. All snapshot callbacks and scene mutations happen on Main. */
class RoomSpatialManager {
    fun sampleSupportHeight(x: Float, maxY: Float, z: Float): Float? =
        session?.renderer?.supportIndex?.sampleSupportHeight(x, maxY, z)

    private var session: Session? = null
    private var revision = 0L
    private var showScan = false
    private var frostActive = false

    @MainThread
    fun start(stageRoot: Entity, context: Context, onSnapshot: (RoomSnapshot) -> Unit) {
        stop()
        val current = Session(stageRoot, context, onSnapshot)
        session = current
        current.publish()
        if (session !== current) return
        current.renderer.setVisualMode(showScan, frostActive)
        if (current.granted) {
            current.scan()
        } else {
            current.awaitPermission()
        }
    }

    /** Called at low frequency by the Stage ECS, including hosts that do not resume after a prompt. */
    @MainThread
    fun refreshPermission() {
        val current = session ?: return
        if (current.granted != hasSpatialDataPermission(current.context)) refreshScan()
    }

    /** May also be called from the host's permission result or resume callback. */
    @MainThread
    fun refreshScan() {
        val current = session ?: return
        if (hasSpatialDataPermission(current.context)) {
            current.scan()
        } else if (current.granted) {
            // Revocation invalidates previously sensed geometry and its colliders.
            start(current.root, current.context, current.onSnapshot)
        } else {
            current.publish()
        }
    }

    @MainThread
    fun setVisualMode(showScanWireframe: Boolean, frostWonderlandActive: Boolean) {
        showScan = showScanWireframe
        frostActive = frostWonderlandActive
        session?.renderer?.setVisualMode(showScan, frostActive)
    }

    @MainThread
    fun stop() {
        val old = session ?: return
        session = null
        old.dispose()
    }

    private inner class Session(
        val root: Entity,
        val context: Context,
        val onSnapshot: (RoomSnapshot) -> Unit,
    ) {
        private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
        private val fallback = RoomSurfaceModel.defaultLivingRoomSnapshot().copy(
            source = if (isSpatialEmulator) RoomSource.SIMULATED_LIVINGROOM else RoomSource.INSTANT_FALLBACK,
        )
        private val planes = LinkedHashMap<UUID, RoomSurface>()
        private var publishJob: Job? = null
        private var lastPublishMs = 0L
        private var lastPublished: RoomSnapshot? = null
        private var hasPublishedLive = false
        var granted = hasSpatialDataPermission(context)
            private set
        val renderer = SpatialMeshFrostRenderer(root).also { it.onMeshCountChanged = { queuePublish() } }

        private val planeFeed = AnchorFeed<PlaneAnchor>(
            name = "planes",
            scope = scope,
            subscribe = { PlaneTrackingManager.subscribeAnchorUpdate(it) },
            start = { PlaneTrackingManager.start() },
            running = { PlaneTrackingManager.state == TrackingState.RUNNING },
            load = { PlaneTrackingManager.loadAllAnchors() },
            stop = { PlaneTrackingManager.stop() },
            uuid = { it.anchorUUID },
            upsert = { anchor ->
                val surface = anchor.toSurface(root)
                val old = planes[anchor.anchorUUID]
                // Ignore < 12cm pose/size micro-jitter without overwriting the published baseline.
                if (old != null && !isSignificantSurfaceChange(old, surface)) return@AnchorFeed
                planes[anchor.anchorUUID] = surface
                if (old?.category != surface.category) {
                    Log.i(TAG, "Plane ${anchor.anchorUUID} ${anchor.semantics}/${anchor.planeOrientation} -> $surface")
                }
                queuePublish(urgent = old == null && !hasPublishedLive)
            },
            remove = {
                if (planes.remove(it) != null) {
                    queuePublish(urgent = planes.isEmpty() && hasPublishedLive)
                }
            },
        )

        private val meshFeed = AnchorFeed<MeshAnchor>(
            name = "meshes",
            scope = scope,
            subscribe = { MeshTrackingManager.subscribeAnchorUpdate(it) },
            start = { MeshTrackingManager.start() },
            running = { MeshTrackingManager.state == TrackingState.RUNNING },
            load = { MeshTrackingManager.loadAllAnchors() },
            stop = { MeshTrackingManager.stop() },
            uuid = { it.anchorUUID },
            upsert = renderer::updateAnchor,
            remove = renderer::removeAnchor,
        )

        fun awaitPermission() {
            val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>().firstOrNull()
            requestSpatialPermissionsIfNeeded(activity)
        }

        fun scan() {
            if (!granted) {
                granted = true
                queuePublish()
            }
            planeFeed.refresh()
            meshFeed.refresh()
        }

        // Collapse bursts and throttle refinements once an initial live room snapshot is established.
        private fun queuePublish(urgent: Boolean = false) {
            val now = SystemClock.uptimeMillis()
            val delayMs = if (!hasPublishedLive || urgent) 0L
                else (PUBLISH_COOLDOWN_MS - (now - lastPublishMs)).coerceAtLeast(0L)
            val existing = publishJob
            if (existing?.isActive == true) {
                if (delayMs > 0L) return
                existing.cancel()
            }
            publishJob = scope.launch(Dispatchers.Main) {
                if (delayMs > 0L) delay(delayMs)
                publishJob = null
                publish()
            }
        }

        fun publish() {
            val candidate = fallback.withTracking(planes.values, renderer.liveMeshCount, granted, revision + 1L)
            val previous = lastPublished
            if (previous != null && candidate.copy(revision = previous.revision) == previous) return
            revision++
            lastPublished = candidate
            lastPublishMs = SystemClock.uptimeMillis()
            if (planes.isNotEmpty()) hasPublishedLive = true
            onSnapshot(candidate)
        }

        fun dispose() {
            publishJob?.cancel()
            publishJob = null
            scope.cancel()
            planeFeed.close()
            meshFeed.close()
            runCatching { renderer.clearAndDispose() }.onFailure { Log.w(TAG, "Mesh teardown failed", it) }
            planes.clear()
        }
    }
}

/** The source describes the placement planes. A mesh-only scan still uses fallback placement. */
internal fun RoomSnapshot.withTracking(
    live: Collection<RoomSurface>,
    meshCount: Int,
    granted: Boolean,
    revision: Long,
): RoomSnapshot {
    val categories = live.mapTo(HashSet()) { it.category }
    return copy(
        source = when {
            live.isEmpty() -> source
            meshCount > 0 -> RoomSource.LIVE_PICO_PLANES_AND_MESH
            else -> RoomSource.LIVE_PICO_PLANES
        },
        surfaces = if (live.isEmpty()) surfaces else live + surfaces.filterNot { it.category in categories },
        livePlaneCount = live.size,
        liveMeshCount = meshCount,
        permissionGranted = granted,
        revision = revision,
    )
}

/** Keep each provider independent. A mesh startup failure must never stop plane tracking. */
private class AnchorFeed<A : Anchor>(
    private val name: String,
    private val scope: CoroutineScope,
    private val subscribe: (AnchorUpdateSubscriber<A>) -> Cancellable,
    private val start: () -> Unit,
    private val running: () -> Boolean,
    private val load: suspend () -> Array<A>,
    private val stop: () -> Unit,
    private val uuid: (A) -> UUID,
    private val upsert: (A) -> Unit,
    private val remove: (UUID) -> Unit,
) {
    private var subscription: Cancellable? = null
    private var loadJob: Job? = null
    private val known = HashSet<UUID>()
    private var changedDuringLoad: MutableSet<UUID>? = null
    private val pendingLock = Any()
    private val pendingUpserts = LinkedHashMap<UUID, A>()
    private val pendingRemovals = LinkedHashSet<UUID>()
    private var drainScheduled = false

    @MainThread
    fun refresh() {
        runCatching {
            if (subscription == null) {
                subscription = subscribe(AnchorUpdateSubscriber { update ->
                    val shouldSchedule: Boolean
                    when (update.event) {
                        AnchorUpdate.Event.ADDED, AnchorUpdate.Event.UPDATED -> {
                            val anchor = update.anchor
                            val id = uuid(anchor)
                            synchronized(pendingLock) {
                                pendingRemovals.remove(id)
                                pendingUpserts[id] = anchor
                                shouldSchedule = !drainScheduled
                                if (shouldSchedule) drainScheduled = true
                            }
                        }
                        AnchorUpdate.Event.REMOVED -> {
                            val id = uuid(update.anchor)
                            synchronized(pendingLock) {
                                pendingUpserts.remove(id)
                                pendingRemovals.add(id)
                                shouldSchedule = !drainScheduled
                                if (shouldSchedule) drainScheduled = true
                            }
                        }
                        AnchorUpdate.Event.LOADED, AnchorUpdate.Event.UNKNOWN -> return@AnchorUpdateSubscriber
                    }
                    if (shouldSchedule) {
                        scope.launch(Dispatchers.Main) { drainPending() }
                    }
                })
                start()
            } else if (!running()) {
                start()
            }
            if (running()) loadSnapshot() else Log.i(TAG, "Awaiting $name tracking")
        }.onFailure { Log.w(TAG, "Cannot start $name tracking", it) }
    }

    @MainThread
    private fun drainPending() {
        val removals: List<UUID>
        val upserts: List<A>
        synchronized(pendingLock) {
            drainScheduled = false
            if (pendingRemovals.isEmpty() && pendingUpserts.isEmpty()) return
            removals = if (pendingRemovals.isEmpty()) emptyList() else ArrayList(pendingRemovals)
            upserts = if (pendingUpserts.isEmpty()) emptyList() else ArrayList(pendingUpserts.values)
            pendingRemovals.clear()
            pendingUpserts.clear()
        }
        for (id in removals) forget(id)
        for (anchor in upserts) apply(anchor)
    }

    private fun apply(anchor: A) {
        val id = uuid(anchor)
        changedDuringLoad?.add(id)
        runCatching {
            upsert(anchor)
            known.add(id)
        }.onFailure { Log.w(TAG, "Ignoring invalid $name anchor $id", it) }
    }

    private fun forget(id: UUID) {
        changedDuringLoad?.add(id)
        known.remove(id)
        runCatching { remove(id) }.onFailure { Log.w(TAG, "Cannot remove $name anchor $id", it) }
    }

    private fun loadSnapshot() {
        loadJob?.cancel()
        val changed = HashSet<UUID>()
        changedDuringLoad = changed
        loadJob = scope.launch {
            try {
                val anchors = withContext(Dispatchers.IO) { load() }
                // Deltas arriving during the native load take precedence, including
                // removals. Reconcile missing IDs on refresh without losing a new anchor.
                changedDuringLoad = null
                val missing = known - changed - anchors.map(uuid).toSet()
                missing.forEach(::forget)
                for (anchor in anchors) if (uuid(anchor) !in changed) apply(anchor)
                Log.i(TAG, "Loaded ${anchors.size} cached $name")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Cannot load cached $name", error)
            } finally {
                if (changedDuringLoad === changed) changedDuringLoad = null
            }
        }
    }

    fun close() {
        loadJob?.cancel()
        synchronized(pendingLock) {
            pendingUpserts.clear()
            pendingRemovals.clear()
            drainScheduled = false
        }
        val active = subscription ?: return
        subscription = null
        runCatching { active.cancel() }.onFailure { Log.w(TAG, "Cannot unsubscribe $name", it) }
        runCatching { stop() }.onFailure { Log.w(TAG, "Cannot stop $name", it) }
        known.clear()
    }
}

internal fun isSignificantSurfaceChange(old: RoomSurface, next: RoomSurface): Boolean {
    if (old.category != next.category || old.isLive != next.isLive) return true
    if (old.center.distanceTo(next.center) >= PLANE_JITTER_METERS) return true
    if (abs(old.width - next.width) >= PLANE_JITTER_METERS ||
        abs(old.depth - next.depth) >= PLANE_JITTER_METERS
    ) return true
    val yawDiff = ((next.yawDeg - old.yawDeg) % 360f + 540f) % 360f - 180f
    if (abs(yawDiff) >= PLANE_JITTER_YAW_DEG) return true
    if (old.normal.dot(next.normal) < PLANE_NORMAL_COS_THRESHOLD) return true
    return false
}

private fun category(semantics: Label, planeOrientation: PlaneOrientation, y: Float): SurfaceCategory = when (semantics) {
    Label.FLOOR -> SurfaceCategory.FLOOR
    Label.CEILING -> SurfaceCategory.CEILING
    Label.WINDOW -> SurfaceCategory.WINDOW
    Label.WALL, Label.DOOR, Label.CURTAIN, Label.WALL_ART, Label.VIRTUAL_WALL -> SurfaceCategory.WALL
    Label.TABLE, Label.CABINET, Label.BED ->
        if (planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD) SurfaceCategory.TABLE
        else SurfaceCategory.OBSTACLE
    Label.UNKNOWN -> when (planeOrientation) {
        PlaneOrientation.HORIZONTAL_UPWARD -> when {
            y < .25f -> SurfaceCategory.FLOOR
            y in .35f..1.25f -> SurfaceCategory.TABLE
            else -> SurfaceCategory.OBSTACLE
        }
        PlaneOrientation.HORIZONTAL_DOWNWARD ->
            if (y > 1.8f) SurfaceCategory.CEILING else SurfaceCategory.OBSTACLE
        PlaneOrientation.VERTICAL -> SurfaceCategory.WALL
        else -> SurfaceCategory.OBSTACLE
    }
    else -> SurfaceCategory.OBSTACLE
}

@MainThread
private fun PlaneAnchor.toSurface(root: Entity): RoomSurface = planeSurface(
    id = "plane_${anchorUUID.toString().replace('-', '_')}",
    semantics = semantics,
    planeOrientation = planeOrientation,
    center = root.convertPositionFrom(transform.position, null),
    rotation = root.convertRotationFrom(transform.rotation.toQuat(), null).normalize(),
    size = boundingBoxSize,
    localNormal = triangleNormal(),
    roomOrigin = root.convertPositionFrom(Vector3.ZERO, null),
)

/** All coordinates except the triangle normal are in the Stage root's local space. */
internal fun planeSurface(
    id: String,
    semantics: Label,
    planeOrientation: PlaneOrientation,
    center: Vector3,
    rotation: Quat,
    size: Vector2,
    localNormal: Vector3?,
    roomOrigin: Vector3,
): RoomSurface {
    require(center.isFinite() && rotation.isFinite() && size.isFinite() && size.x > 0f && size.y > 0f)
    val category = category(semantics, planeOrientation, center.y)
    val vertical = category == SurfaceCategory.WALL || category == SurfaceCategory.WINDOW ||
        planeOrientation == PlaneOrientation.VERTICAL
    // Anchor vertices are local. Derive the plane axis from an actual triangle
    // instead of assuming every provider encodes planes in the same local basis.
    var normal = if (localNormal != null) {
        rotation.rotateVector(localNormal)
    } else {
        val y = rotation.rotateVector(Vector3.UP)
        val z = rotation.rotateVector(Vector3(0f, 0f, 1f))
        val yIsMoreUpright = abs(y.y) > abs(z.y)
        if (vertical) {
            if (yIsMoreUpright) z else y
        } else {
            if (yIsMoreUpright) y else z
        }
    }
    // Expose the usable side: upward support, downward ceiling, wall toward the room.
    val flip = when {
        vertical -> Vector3.dot(normal, roomOrigin - center) < 0f
        category == SurfaceCategory.CEILING || planeOrientation == PlaneOrientation.HORIZONTAL_DOWNWARD ->
            normal.y > 0f
        else -> normal.y < 0f
    }
    if (flip) normal = -normal
    val right = rotation.rotateVector(Vector3.RIGHT)
    val yaw = if (vertical) atan2(normal.x, normal.z) else atan2(-right.z, right.x)
    return RoomSurface(
        id = id,
        category = category,
        center = Vec3(center.x, center.y, center.z),
        normal = Vec3(normal.x, normal.y, normal.z),
        width = size.x,
        depth = size.y,
        yawDeg = Math.toDegrees(yaw.toDouble()).toFloat(),
        isLive = true,
    )
}

private fun PlaneAnchor.triangleNormal(): Vector3? {
    val points = vertices
    val triangles = indices
    for (i in 0 until triangles.size - 2 step 3) {
        val a = points.getOrNull(triangles[i]) ?: continue
        val b = points.getOrNull(triangles[i + 1]) ?: continue
        val c = points.getOrNull(triangles[i + 2]) ?: continue
        val normal = Vector3.cross(b - a, c - a)
        if (normal.isFinite() && normal.length() > 1e-7f) return normal.normalize()
    }
    return null
}

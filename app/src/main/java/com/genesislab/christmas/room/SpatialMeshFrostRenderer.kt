package com.genesislab.christmas.room

import android.util.Log
import androidx.annotation.MainThread
import com.genesislab.christmas.core.model.SurfaceCategory
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.room.RoomMeshSurfaceIndex
import com.genesislab.christmas.core.room.RoomSurfaceModel
import com.genesislab.christmas.core.room.buildUpwardTriangles
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PolygonFillMode
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.mesh.MeshAnchor
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** Owns only the room mesh children and the optional fallback outline, never the Stage root. */
class SpatialMeshFrostRenderer(val root: Entity) {
    internal val supportIndex = RoomMeshSurfaceIndex()

    @MainThread
    private fun updateSupport(anchor: MeshAnchor, pose: Transform) {
        val id = anchor.anchorUUID.toString()
        runCatching {
            val rotation = pose.rotation.toQuat()
            val scale = pose.scale
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            val vertices = anchor.vertices.map { v ->
                val scaled = Vector3(v.x * scale.x, v.y * scale.y, v.z * scale.z)
                val p = root.convertPositionFrom(pose.position + rotation.rotateVector(scaled), null)
                if (p.isFinite()) {
                    minX = minOf(minX, p.x)
                    minY = minOf(minY, p.y)
                    minZ = minOf(minZ, p.z)
                    maxX = maxOf(maxX, p.x)
                    maxY = maxOf(maxY, p.y)
                    maxZ = maxOf(maxZ, p.z)
                }
                Vec3(p.x, p.y, p.z)
            }
            supportIndex.upsertMesh(id, buildUpwardTriangles(vertices, anchor.indices),
                minX, maxX, minZ, maxZ, minY, maxY)
        }.onFailure {
            supportIndex.removeMesh(id)
            Log.w("ChristmasRoom", "Cannot index mesh $id", it)
        }
    }

    private data class GeometrySignature(
        val vertexCount: Int,
        val indexCount: Int,
        val boundsHash: Int,
    )

    private class AnchorRecord(
        val id: UUID,
        var transform: Transform,
        var areaEstimate: Float,
        var boxArea: Float,
        var vertexCount: Int,
        var indexCount: Int,
        var triangleCount: Int,
        var signature: GeometrySignature,
    )

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val knownAnchors = LinkedHashMap<UUID, AnchorRecord>()
    private val installedSignatures = HashMap<UUID, GeometrySignature>()
    private val staleMeshes = HashSet<UUID>()
    private val failedMeshes = HashSet<UUID>()
    private var streamJob: Job? = null
    private var loading: UUID? = null
    private val meshEntities = HashMap<UUID, Entity>()
    private val meshResources = HashMap<UUID, SceneResourceRegistry>()
    private val shared = SceneResourceRegistry()
    private var rim: Entity? = null
    private var opacity = 0f
    private var disposed = false

    // Persist shared handles even across a transition through zero live anchors.
    private val wireframe by lazy {
        shared.own(UnlitMaterial.create(BlendingMode.TRANSPARENT)).apply {
            setPolygonFillMode(PolygonFillMode.LINE)
            setBaseColor(Color4(168f / 255f, 230f / 255f, 1f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setOpacity(opacity)
        }
    }

    val liveMeshCount: Int get() = knownAnchors.size
    internal var onMeshCountChanged: (() -> Unit)? = null

    @MainThread
    fun updateAnchor(anchor: MeshAnchor) {
        if (disposed) return
        val id = anchor.anchorUUID
        val record = describeAnchor(anchor)
        updateSupport(anchor, record.transform)
        val previous = knownAnchors.put(id, record)
        if (previous == null) countChanged()

        val installedSig = installedSignatures[id]
        val geometryChanged = installedSig != null && installedSig != record.signature
        if (installedSig != null && !geometryChanged) {
            // Geometry is unchanged: update entity pose in-place without recreating GPU buffers.
            if (previous?.transform != record.transform) {
                meshEntities[id]?.let { applyPose(it, record.transform) }
            }
            if (opacity > 0f && meshEntities.size < MAX_RENDERED_MESHES) ensureStreaming()
            return
        }
        if (opacity <= 0f) {
            if (geometryChanged) staleMeshes.add(id)
            return
        }
        failedMeshes.remove(id)
        if ((geometryChanged || installedSig == null) && (isStructural(record) || id in meshEntities)) {
            staleMeshes.add(id)
            ensureStreaming()
        }
    }

    private fun describeAnchor(anchor: MeshAnchor): AnchorRecord {
        val vertexCount = runCatching { anchor.vertices.size }.getOrDefault(0)
        val indexCount = runCatching { anchor.indices.size }.getOrDefault(0)
        val triangleCount = indexCount / 3
        val box = runCatching { anchor.boundingBoxSize }.getOrNull()
        val bx = if (box != null && box.x.isFinite()) abs(box.x) else 0f
        val by = if (box != null && box.y.isFinite()) abs(box.y) else 0f
        val bz = if (box != null && box.z.isFinite()) abs(box.z) else 0f
        val boxArea = bx * by + by * bz + bx * bz
        val areaEstimate = if (boxArea > 0f) boxArea else triangleCount * .01f
        // Quantize bounds to 2 cm so sub-centimeter sensor jitter does not force geometry rebuilds.
        val boundsHash = ((bx * 50f).roundToInt() * 31 + (by * 50f).roundToInt()) * 31 + (bz * 50f).roundToInt()
        return AnchorRecord(
            id = anchor.anchorUUID,
            transform = anchor.transform,
            areaEstimate = areaEstimate,
            boxArea = boxArea,
            vertexCount = vertexCount,
            indexCount = indexCount,
            triangleCount = triangleCount,
            signature = GeometrySignature(vertexCount, indexCount, boundsHash),
        )
    }

    private fun isStructural(record: AnchorRecord): Boolean {
        if (record.indexCount > 0 || record.vertexCount > 0) {
            return record.triangleCount >= MIN_TRIANGLES && record.areaEstimate >= MIN_AREA_M2
        }
        // Fallback if runtime leaves JVM vertex/index lists empty until loadFromMeshAnchor.
        return record.boxArea >= MIN_AREA_M2
    }

    private fun selectTopStructuralIds(): List<UUID> {
        val candidates = ArrayList<AnchorRecord>(knownAnchors.size)
        for (record in knownAnchors.values) {
            if (isStructural(record)) candidates.add(record)
        }
        candidates.sortWith(ANCHOR_ORDER)
        val limit = minOf(MAX_RENDERED_MESHES, candidates.size)
        val result = ArrayList<UUID>(limit)
        for (i in 0 until limit) result.add(candidates[i].id)
        return result
    }

    @MainThread
    private fun evictOutside(desired: Set<UUID>) {
        val toRemove = ArrayList<UUID>()
        for (id in meshEntities.keys) {
            if (id !in desired) toRemove.add(id)
        }
        for (id in toRemove) {
            destroyInstalled(id)
        }
    }

    @MainThread
    private fun destroyInstalled(id: UUID) {
        installedSignatures.remove(id)
        staleMeshes.remove(id)
        val entity = meshEntities.remove(id)
        runCatching { entity?.destroy() }
        meshResources.remove(id)?.close()
    }

    @MainThread
    private fun ensureStreaming() {
        if (disposed || opacity <= 0f || streamJob?.isActive == true) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            while (!disposed && opacity > 0f) {
                val topIds = selectTopStructuralIds()
                val desiredSet = HashSet<UUID>(topIds.size)
                for (id in topIds) desiredSet.add(id)
                evictOutside(desiredSet)

                // Prioritize unloaded structural anchors, then geometry-changed ones. Pace strictly to 1 / 60ms.
                var nextId: UUID? = null
                for (id in topIds) {
                    if (id !in meshEntities && id !in failedMeshes) {
                        nextId = id
                        break
                    }
                }
                if (nextId == null) {
                    for (id in topIds) {
                        if (id in meshEntities && id in staleMeshes && id !in failedMeshes) {
                            nextId = id
                            break
                        }
                    }
                }
                val id = nextId ?: break
                val expectedRecord = knownAnchors[id]
                if (expectedRecord == null) {
                    staleMeshes.remove(id)
                    continue
                }
                if (installedSignatures[id] == expectedRecord.signature && id in meshEntities) {
                    staleMeshes.remove(id)
                    continue
                }
                staleMeshes.remove(id)
                loading = id
                var loaded: MeshResource? = null
                try {
                    // Capture inside IO so cancellation on the way back cannot lose the handle.
                    withContext(Dispatchers.IO) { loaded = MeshResource.loadFromMeshAnchor(id) }
                    if (disposed || opacity <= 0f || streamJob !== coroutineContext[Job]) return@launch
                    val currentRecord = knownAnchors[id] ?: continue
                    val mesh = checkNotNull(loaded)
                    loaded = null // install takes ownership, including its failure path.
                    install(id, currentRecord.transform, currentRecord.signature, mesh)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // Retry on the next anchor event or toggle, never spin on a bad mesh.
                    if (id in knownAnchors && streamJob === coroutineContext[Job]) {
                        if (staleMeshes.add(id)) failedMeshes.add(id)
                        Log.w("ChristmasRoom", "Cannot load mesh $id", error)
                    }
                } finally {
                    runCatching { loaded?.close() }
                    if (streamJob === coroutineContext[Job]) loading = null
                }
                delay(MESH_PACE_MS)
            }
        }
        streamJob = job
        job.start()
    }

    @MainThread
    private fun applyPose(entity: Entity, pose: Transform) {
        runCatching {
            checkNotNull(entity.components[TransformComponent::class.java]).apply {
                setPosition(root.convertPositionFrom(pose.position, null))
                setQuaternion(root.convertRotationFrom(pose.rotation.toQuat(), null))
            }
        }.onFailure { Log.w("ChristmasRoom", "Cannot update mesh pose", it) }
    }

    @MainThread
    private fun install(id: UUID, pose: Transform, signature: GeometrySignature, mesh: MeshResource) {
        val resources = SceneResourceRegistry()
        var candidate: Entity? = null
        val entity = try {
            resources.own(mesh)
            val model = ModelEntity(mesh, wireframe)
            candidate = model
            model.setName("room_mesh_${id.toString().replace('-', '_')}")
            checkNotNull(model.components[ModelComponent::class.java]).isVisible = opacity > 0f
            checkNotNull(model.components[TransformComponent::class.java]).apply {
                setPosition(root.convertPositionFrom(pose.position, null))
                setQuaternion(root.convertRotationFrom(pose.rotation.toQuat(), null))
            }
            check(root.addChild(model)) { "Room root rejected mesh $id" }
            model
        } catch (error: Throwable) {
            runCatching { candidate?.destroy() }
            resources.close()
            throw error
        }
        val old = meshEntities.put(id, entity)
        runCatching { old?.destroy() }
        meshResources.put(id, resources)?.close()
        installedSignatures[id] = signature
    }

    @MainThread
    fun removeAnchor(id: UUID) {
        supportIndex.removeMesh(id.toString())
        val removed = knownAnchors.remove(id) != null
        failedMeshes.remove(id)
        destroyInstalled(id)
        if (removed) countChanged()
        if (removed && opacity > 0f) ensureStreaming()
    }

    private fun countChanged() {
        if (liveMeshCount <= 1) updateRim()
        onMeshCountChanged?.invoke()
    }

    @MainThread
    fun setVisualMode(showScanWireframe: Boolean, @Suppress("UNUSED_PARAMETER") frostWonderlandActive: Boolean) {
        if (disposed) return
        val target = if (showScanWireframe) .22f else 0f
        if (target == opacity) return
        opacity = target
        if (target == 0f) {
            // A cancelled refresh must remain stale on the next toggle.
            loading?.let { if (it in knownAnchors) staleMeshes.add(it) }
            streamJob?.cancel()
            streamJob = null
            loading = null
        }
        failedMeshes.clear()
        runCatching { wireframe.setOpacity(target) }
            .onFailure { Log.w("ChristmasRoom", "Cannot change wireframe opacity", it) }
        for ((id, entity) in meshEntities) {
            runCatching {
                entity.components[ModelComponent::class.java]?.isVisible = target > 0f && id !in staleMeshes
            }.onFailure { Log.w("ChristmasRoom", "Cannot change visibility for mesh $id", it) }
        }
        updateRim()
        if (target > 0f) ensureStreaming()
    }

    @MainThread
    private fun updateRim() {
        val visible = opacity > 0f && liveMeshCount == 0 && !disposed
        runCatching {
            if (visible && rim == null) rim = createRim()
            rim?.enabled = visible
        }.onFailure { Log.w("ChristmasRoom", "Cannot update frost rim", it) }
    }

    // A unit-length strip of triangular ice facets. Scale along X only, leaving
    // a thin irregular crystal edge (6–18 mm) on both the console and floor.
    private val strip by lazy {
        val vertices = ArrayList<Vector3>()
        val indices = ArrayList<Int>()
        for (i in 0..32) {
            val x = i / 32f - .5f
            vertices.add(Vector3(x, 0f, 0f))
            vertices.add(Vector3(x, if (i % 4 == 1) .009f else .003f, .006f + (i * 7 % 13) * .001f))
            if (i == 0) continue
            val j = i * 2
            indices.addAll(listOf(j - 2, j - 1, j, j, j - 1, j + 1))
        }
        shared.own(
            MeshResource.createWithMeshModel(
                model = MeshModel(positions = vertices, triangleIndices = indices),
                name = "frost_crystal_strip",
            ),
        )
    }

    @MainThread
    private fun createRim(): Entity {
        val group = Entity()
        try {
            group.setName("fallback_frost_rim")
            for (surface in RoomSurfaceModel.defaultLivingRoomSnapshot().surfaces) {
                if (surface.category != SurfaceCategory.FLOOR && surface.id != "table_console") continue
                val center = surface.center
                val yaw = Math.toRadians(surface.yawDeg.toDouble()).toFloat()
                val origin = Vector3(center.x, center.y + .006f, center.z)
                for (side in 0..3) {
                    val across = side % 2 == 0
                    val length = if (across) surface.width else surface.depth
                    val offset = (if (across) surface.depth else surface.width) / 2f
                    val rotation = Quat(Vector3.UP, yaw + side * (Math.PI / 2).toFloat())
                    val edge = ModelEntity(strip, wireframe)
                    if (!group.addChild(edge)) {
                        edge.destroy()
                        error("Could not attach frost rim edge")
                    }
                    edge.setName("frost_${surface.id}_$side")
                    checkNotNull(edge.components[TransformComponent::class.java]).apply {
                        setPosition(origin + rotation.rotateVector(Vector3(0f, 0f, -offset)))
                        setQuaternion(rotation)
                        setScaleVector(Vector3(length, 1f, 1f))
                    }
                }
            }
            check(root.addChild(group))
            return group
        } catch (error: Throwable) {
            runCatching { group.destroy() }
            throw error
        }
    }

    @MainThread
    fun clearAndDispose() {
        if (disposed) return
        disposed = true
        onMeshCountChanged = null
        scope.cancel()
        streamJob = null
        loading = null
        supportIndex.clear()
        knownAnchors.clear()
        installedSignatures.clear()
        staleMeshes.clear()
        failedMeshes.clear()
        meshEntities.values.forEach { runCatching { it.destroy() } }
        meshEntities.clear()
        runCatching { rim?.destroy() }
        rim = null
        meshResources.values.forEach { it.close() }
        meshResources.clear()
        shared.close()
    }

    /** Separate ownership for the renderer lifetime and each replaceable mesh. */
    private class SceneResourceRegistry {
        private val owned = ArrayList<Resource>()

        fun <T : Resource> own(resource: T): T {
            owned.add(resource)
            resource.toGlobal()
            return resource
        }

        fun close() {
            for (i in owned.indices.reversed()) runCatching { owned[i].close() }
            owned.clear()
        }
    }

    private companion object {
        const val MAX_RENDERED_MESHES = 10
        const val MIN_TRIANGLES = 12
        const val MIN_AREA_M2 = .25f
        const val MESH_PACE_MS = 60L
        val ANCHOR_ORDER = Comparator<AnchorRecord> { a, b ->
            val areaCmp = b.areaEstimate.compareTo(a.areaEstimate)
            if (areaCmp != 0) areaCmp else b.triangleCount.compareTo(a.triangleCount)
        }
    }
}

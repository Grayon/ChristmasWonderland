package com.genesislab.christmas.core.room

import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.core.model.SpatialRole.*
import com.genesislab.christmas.core.model.SurfaceCategory.*
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private fun RoomSurface.right(): Vec3 {
    val angle = Math.toRadians(yawDeg.toDouble())
    return Vec3(cos(angle).toFloat(), 0f, -sin(angle).toFloat())
}

internal fun RoomSurface.reprojectFrom(old: RoomSurface, position: Vec3): Vec3 {
    val angle = Math.toRadians((yawDeg - old.yawDeg).toDouble())
    val c = cos(angle).toFloat()
    val t = sin(angle).toFloat()
    val delta = position - old.center
    return center + Vec3(c * delta.x + t * delta.z, delta.y, c * delta.z - t * delta.x)
}

private fun RoomSurface.horizontalDistanceTo(target: Vec3): Float {
    val axis = right()
    val delta = target - center
    val dx = (abs(delta.dot(axis)) - width / 2).coerceAtLeast(0f)
    val dz = (abs(-delta.x * axis.z + delta.z * axis.x) - depth / 2).coerceAtLeast(0f)
    return kotlin.math.hypot(dx, dz)
}

private class WallBasis(val normal: Vec3) {
    val right = Vec3(normal.z, 0f, -normal.x).normalized()
    val up = Vec3(right.z * normal.y, normal.z * right.x - normal.x * right.z, -right.x * normal.y)
}

private fun RoomSurface.wallDistanceTo(target: Vec3): Float {
    val delta = target - center
    val basis = WallBasis(normal.normalized())
    val dx = (abs(delta.dot(basis.right)) - width / 2).coerceAtLeast(0f)
    val dy = (abs(delta.dot(basis.up)) - depth / 2).coerceAtLeast(0f)
    return Vec3(dx, dy, delta.dot(basis.normal)).length()
}

// Project onto the oriented tabletop, including edges and corners on partially tracked tables.
internal fun RoomSurface.tablePoint(p: Vec3): Vec3 {
    val rad = Math.toRadians(yawDeg.toDouble()).toFloat()
    val c = cos(rad)
    val s = sin(rad)
    val dx = p.x - center.x
    val dz = p.z - center.z
    val u = (dx * c - dz * s).coerceIn(-width * .5f, width * .5f)
    val v = (dx * s + dz * c).coerceIn(-depth * .5f, depth * .5f)
    return Vec3(center.x + u * c + v * s, center.y, center.z - u * s + v * c)
}

internal fun RoomSnapshot.floorHeight(): Float {
    var height = 0f
    var largest = 0f
    for (i in surfaces.indices) {
        val surface = surfaces[i]
        if (surface.category != FLOOR) continue
        val area = surface.width * surface.depth
        if (area > largest) {
            largest = area
            height = surface.center.y
        }
    }
    return height
}

internal fun RoomSnapshot.ceilingHeight(floor: Float): Float {
    for (i in surfaces.indices) {
        val surface = surfaces[i]
        if (surface.category == CEILING && surface.center.y > floor + .2f) return surface.center.y
    }
    return floor + 2.65f
}

internal data class ResolvedDrop(val surfaceId: String, val position: Vec3, val yawDeg: Float)

internal fun RoomSnapshot.resolveFreeDrop(
    p: Vec3, role: SpatialRole, meshSampler: ((Float, Float, Float) -> Float?)?,
): ResolvedDrop {
    val floor = floorHeight()
    var best: ResolvedDrop? = null
    if (role == SpatialRole.WALL_DECOR) {
        val candidates = if (surfaces.any { it.category == WALL || it.category == WINDOW }) surfaces
            else RoomSurfaceModel.withFallbacks(this).surfaces
        var nearest = Float.MAX_VALUE
        for (i in candidates.indices) {
            val wall = candidates[i]
            if (wall.category != WALL && wall.category != WINDOW) continue
            if (!wall.normal.isFinite() || wall.normal.length() < 1e-4f) continue
            val n = wall.normal.normalized()
            val distance = wall.wallDistanceTo(p)
            if (!distance.isFinite() || distance >= nearest) continue
            nearest = distance
            val basis = WallBasis(n)
            val d = p - wall.center
            val halfW = (wall.width * .5f - .16f).coerceAtLeast(0f)
            val halfH = (wall.depth * .5f - .16f).coerceAtLeast(0f)
            val u = d.dot(basis.right).coerceIn(-halfW, halfW)
            val v = d.dot(basis.up).coerceIn(-halfH, halfH)
            val q = wall.center + basis.right * u + basis.up * v
            val yaw = Math.toDegrees(kotlin.math.atan2(basis.normal.x, basis.normal.z).toDouble()).toFloat()
            best = ResolvedDrop(wall.id, q + basis.normal * .035f, yaw)
        }
        return best ?: ResolvedDrop("floor_free", p.copy(y = floor + .04f), Float.NaN)
    }
    val tableProp = role == TABLE_PROP
    if (tableProp) {
        var nearest = Float.MAX_VALUE
        for (i in surfaces.indices) {
            val table = surfaces[i]
            if (table.category != TABLE || p.y < table.center.y - .10f || table.horizontalDistanceTo(p) > .06f) continue
            val q = table.tablePoint(p)
            val distance = p.distanceTo(q)
            if (distance < nearest) {
                nearest = distance
                best = ResolvedDrop(table.id, q, Float.NaN)
            }
        }
        if (best != null) return best
    }
    // NaN is the RelocateProp sentinel for retaining the user's current rotation.
    val y = meshSampler?.invoke(p.x, if (tableProp) p.y + .10f else floor + .25f, p.z)
    return if (y != null && y.isFinite() && (!tableProp || y >= floor - .08f))
        ResolvedDrop("room_mesh_free", p.copy(y = y), Float.NaN)
    else ResolvedDrop("floor_free", p.copy(y = floor), Float.NaN)
}

private const val LIVING_MIN_X = -2.55f
private const val LIVING_MAX_X = 2.75f
private const val LIVING_FAR_Z = -3.65f
private const val LIVING_NEAR_Z = -1.65f

private data class FloorBounds(
    val minX: Float, val maxX: Float, val minZ: Float, val maxZ: Float, val grand: Boolean = false,
) {
    fun overlapsLivingRoom() = maxX > LIVING_MIN_X && minX < LIVING_MAX_X &&
        maxZ > LIVING_FAR_Z && minZ < LIVING_NEAR_Z
}

// Shrink in plane-local coordinates before inscribing the stage-aligned patrol box.
private fun RoomSurface.floorBounds(margin: Float = 0f): FloorBounds {
    val w = width / 2 - margin
    val d = depth / 2 - margin
    val right = right()
    val c = abs(right.x)
    val t = abs(right.z)
    val spanX = c * w + t * d
    val spanZ = t * w + c * d
    val fit = minOf(w / (c * spanX + t * spanZ), d / (t * spanX + c * spanZ))
    return FloorBounds(
        center.x - spanX * fit, center.x + spanX * fit,
        center.z - spanZ * fit, center.z + spanZ * fit,
    )
}

private fun RoomSnapshot.isLiveRoom() =
    source == RoomSource.LIVE_PICO_PLANES || source == RoomSource.LIVE_PICO_PLANES_AND_MESH

private fun isForwardTable(s: RoomSurface) =
    abs(s.center.x) <= 3f && s.center.z in -4.8f..-.4f && s.width >= .35f && s.depth >= .20f

private fun floorPriority(target: Vec3? = null) = compareBy<RoomSurface> { target?.distanceTo(it.center) ?: 0f }
    .thenByDescending { it.isLive }
    .thenByDescending {
        val b = it.floorBounds()
        val width = (minOf(b.maxX, 2.75f) - maxOf(b.minX, -2.75f)).coerceAtLeast(0f)
        val depth = (minOf(b.maxZ, -1.20f) - maxOf(b.minZ, -4.25f)).coerceAtLeast(0f)
        width * depth
    }.thenByDescending { it.width * it.depth }

object RoomSurfaceModel {
    private val up = Vec3(0f, 1f, 0f)
    private val livingRoom = listOf(
        RoomSurface("floor_main", FLOOR, Vec3(0f, 0f, -1.95f), up, 5.4f, 3.1f),
        RoomSurface("table_console", TABLE, Vec3(0f, .48f, -2.75f), up, 2.40f, .42f),
        RoomSurface("table_side_left", TABLE, Vec3(-1.25f, .56f, -1.55f), up, .68f, .54f),
        RoomSurface("wall_front", WALL, Vec3(0f, 1.48f, -3.10f), Vec3(0f, 0f, 1f), 3.6f, 2.6f),
        RoomSurface("window_left", WINDOW, Vec3(-2.25f, 1.45f, -2.55f), Vec3(.707f, 0f, .707f), 1.1f, 1.8f, 45f),
        RoomSurface("ceiling_main", CEILING, Vec3(0f, 2.72f, -1.95f), up * -1f, 5.4f, 3.6f),
    )

    fun defaultLivingRoomSnapshot() = RoomSnapshot(RoomSource.SIMULATED_LIVINGROOM, livingRoom)

    /** Plane updates may arrive one semantic category at a time. */
    fun withFallbacks(room: RoomSnapshot): RoomSnapshot {
        val live = room.isLiveRoom()
        // Tracking can carry over simulated furniture while table detection is pending.
        val valid = room.surfaces.filter {
            (!live || it.category != TABLE || it.isLive) &&
                it.id.isNotBlank() && it.center.isFinite() && it.normal.isFinite() && it.normal.length() > 0f &&
                it.yawDeg.isFinite() && it.width.isFinite() && it.width > 0f && it.depth.isFinite() && it.depth > 0f
        }.distinctBy { it.id }
        val liveFloors = valid.filter { it.isLive && it.category == FLOOR }
        val missing = livingRoom.filter { fallback ->
            fallback.category != WINDOW && (fallback.category != TABLE || (!live && liveFloors.isEmpty())) &&
                valid.none { it.category == fallback.category || it.id == fallback.id }
        }
        val surfaces = valid + missing
        if (live || surfaces.any { it.category == TABLE && isForwardTable(it) }) return room.copy(surfaces = surfaces)

        val id = if (surfaces.none { it.id == "table_console" }) "table_console" else "table_console_virtual"
        if (surfaces.any { it.id == id }) return room.copy(surfaces = surfaces)
        val console = livingRoom.first { it.id == "table_console" }.copy(id = id)
        val liveFloor = liveFloors.minWithOrNull(floorPriority())
        val virtual = if (liveFloor == null) console else {
            val b = liveFloor.floorBounds()
            val width = minOf(2.40f, (b.maxX - b.minX - .40f).coerceAtLeast(1f))
            val half = minOf(width / 2, (b.maxX - b.minX) / 2)
            val x = 0f.coerceIn(b.minX + half, maxOf(b.minX + half, b.maxX - half))
            val z = when {
                -2.75f in b.minZ..b.maxZ -> -2.75f
                b.maxZ - b.minZ <= .8f -> liveFloor.center.z
                else -> (-2.75f).coerceIn(b.minZ + .40f, b.maxZ - .40f)
            }
            console.copy(center = Vec3(x, liveFloor.center.y + .48f, z), width = width)
        }
        return room.copy(surfaces = surfaces + virtual)
    }
}

data class PlacementResult(
    val surfaceId: String,
    val position: Vec3,
    val yawDeg: Float,
    val boundsMinX: Float = position.x,
    val boundsMaxX: Float = position.x,
    val boundsMinZ: Float = position.z,
    val boundsMaxZ: Float = position.z,
    val floorY: Float = position.y,
    val upgradePropId: Long? = null,
    val available: Boolean = true,
) {
    fun creature(id: Long, elementId: String) = RoomCreatureState(
        id, elementId, surfaceId, position, floorY, boundsMinX, boundsMaxX, boundsMinZ, boundsMaxZ,
    )
}

data class ReprojectedPlacements(val props: List<PlacedRoomProp>, val creatures: List<RoomCreatureState>)

object RoomPlacementDirector {
    private const val PRIMARY_TABLE_HERO_LIMIT = 4
    private const val TABLE_SPACING = .24f
    private const val MANUAL_TABLE_SPACING = .14f
    private const val MANUAL_WALL_SPACING = .18f
    private const val FLOOR_PROP_SPACING = .28f
    private const val FLOOR_MARGIN = .35f
    private const val LANDMARK_MARGIN = .12f
    private val unavailable = PlacementResult("", Vec3.ZERO, 0f, available = false)

    fun selectPlacement(
        role: SpatialRole,
        elementId: String,
        room: RoomSnapshot,
        existingProps: List<PlacedRoomProp>,
        existingCreatures: List<RoomCreatureState>,
        customTarget: Vec3? = null,
    ): PlacementResult {
        if (customTarget != null && !customTarget.isFinite()) return unavailable
        if (elementId == "glowing_tree" && role == FLOOR_LANDMARK) {
            existingProps.firstOrNull { it.elementId == "xmas_tree" }?.let {
                return PlacementResult(it.surfaceId, it.position, it.yawDeg, upgradePropId = it.propId)
            }
        }
        return findSlot(role, elementId, room, existingProps, existingCreatures, customTarget)
    }

    /** Moving an existing lit tree never upgrades or consumes a second tree. */
    internal fun findSlot(
        role: SpatialRole, elementId: String, room: RoomSnapshot, existingProps: List<PlacedRoomProp>,
        existingCreatures: List<RoomCreatureState>, customTarget: Vec3?,
    ): PlacementResult {
        if (customTarget != null && !customTarget.isFinite()) return unavailable
        // An explicit drag may supply just its chosen surface and obstacles.
        val surfaces = if (customTarget == null || role == FLOOR_CREATURE) {
            RoomSurfaceModel.withFallbacks(room).surfaces
        } else room.surfaces
        val priority = compareBy<RoomSurface> { customTarget?.distanceTo(it.center) ?: 0f }
        val liveFirst = priority.thenByDescending { it.isLive }
        val wallOrder = if (customTarget == null) liveFirst else
            compareBy<RoomSurface> { it.wallDistanceTo(customTarget) }.then(liveFirst)
        fun floors() = surfaces.filter { it.category == FLOOR }.sortedWith(floorPriority(customTarget))
        return when (role) {
            TABLE_PROP -> {
                val ordered = surfaces.filter {
                    it.category == TABLE && (customTarget != null ||
                        (isForwardTable(it) && (!room.isLiveRoom() || it.isLive)))
                }.sortedWith(priority.thenBy { tableTier(it) }
                    .thenBy { abs(it.center.x) }.thenBy { it.center.length() })
                if (customTarget != null) {
                    val hasFloors = surfaces.any { it.category == FLOOR }
                    val nearTables = ordered.filter {
                        it.horizontalDistanceTo(customTarget) <= .22f &&
                            (!hasFloors || customTarget.y >= it.center.y - .25f)
                    }
                    if (!hasFloors || nearTables.isNotEmpty()) {
                        // A full targeted table must not silently drop the gift on the floor.
                        val candidates = if (hasFloors) nearTables else ordered
                        return candidates.sortedBy { it.horizontalDistanceTo(customTarget) }
                            .firstNotNullOfOrNull { table(it, existingProps, customTarget) } ?: unavailable
                    }
                    return floors().sortedBy { it.horizontalDistanceTo(customTarget) }.firstNotNullOfOrNull {
                        floor(it, role, elementId, existingProps, existingCreatures, surfaces, customTarget,
                            manualDrag = true)
                    } ?: unavailable
                }
                val tables = if (ordered.size > 1) {
                    val primary = ordered.first()
                    fun count(s: RoomSurface) = existingProps.count { it.role == TABLE_PROP && it.surfaceId == s.id }
                    val heroLimit = when {
                        primary.width >= 1.20f -> PRIMARY_TABLE_HERO_LIMIT
                        primary.width >= .80f -> 2
                        else -> 1
                    }
                    val rest = ordered.drop(1)
                    val secondary = rest.filter {
                        (!primary.isLive || it.isLive) &&
                            (abs(it.center.x - primary.center.x) > .35f ||
                                abs(it.center.z - primary.center.z) > .35f ||
                                abs(it.center.y - primary.center.y) > .15f)
                    }
                    if (count(primary) >= heroLimit && secondary.isNotEmpty()) {
                        val group = if (primary.width >= 1.20f) secondary + primary else listOf(primary) + secondary
                        group.sortedBy(::count) + rest.filterNot { it in secondary }
                    } else ordered
                } else ordered
                tables.firstNotNullOfOrNull { table(it, existingProps, null) }
                    ?: floors().firstNotNullOfOrNull {
                        floor(it, role, elementId, existingProps, existingCreatures, surfaces, null)
                    }
            }
            WALL_DECOR -> surfaces.filter { it.category == WALL || (elementId == "ice_window" && it.category == WINDOW) }
                .sortedWith(wallOrder.thenByDescending { isForwardDecorWall(it) }
                    .thenByDescending { it.center.z < -.8f && it.normal.normalized().z > .35f }
                    .thenByDescending { it.category == WINDOW }
                    .thenByDescending { it.width >= 2f }
                    .thenBy { abs(it.center.x) }
                    .thenBy { abs(it.center.z + 3.2f) }
                    .thenByDescending { it.width })
                .firstNotNullOfOrNull { wall(it, elementId, existingProps, customTarget) }
            FLOOR_CREATURE, FLOOR_LANDMARK -> {
                val candidates = floors()
                candidates.firstNotNullOfOrNull {
                    floor(it, role, elementId, existingProps, existingCreatures, surfaces, customTarget,
                        manualDrag = customTarget != null)
                } ?: if (role == FLOOR_CREATURE && customTarget != null) candidates.firstNotNullOfOrNull {
                    floor(it, role, elementId, existingProps, existingCreatures, surfaces, customTarget, checkBench = false)
                } else null
            }
            INGREDIENT, ROOM_ATMOSPHERE -> null
        } ?: unavailable
    }

    private fun tableTier(s: RoomSurface) = when {
        s.isLive && isForwardTable(s) && s.center.z in -4.45f..-1.25f -> 0
        s.isLive && isForwardTable(s) -> 1
        !s.isLive && (s.id == "table_console" || s.id == "table_console_virtual") -> 2
        !s.isLive && abs(s.center.x) <= 3f -> 3
        s.isLive -> 4
        else -> 5
    }

    private fun isForwardDecorWall(s: RoomSurface) =
        s.center.z in -6.5f..-1.2f && abs(s.center.x) <= 3.5f && s.normal.normalized().z > .35f && s.width >= .8f

    private fun isFrontLivingWall(s: RoomSurface) =
        s.center.z < -.8f && abs(s.center.x) <= 2.8f && s.normal.normalized().z > .35f && s.width >= .8f

    // Center first, then alternating left and right. Limit searches on very large tracked planes.
    private fun offsets(extent: Float, step: Float) = buildList {
        add(0f)
        for (i in 1..minOf(PROP_LIMIT, (extent / step).toInt())) {
            add(-i * step)
            add(i * step)
        }
    }

    private fun tableColumns(halfX: Float): List<Float> {
        val heroStep = minOf(.38f, halfX / 1.5f)
        if (heroStep < .32f) return offsets(halfX, .25f)
        return buildList {
            for (scale in listOf(.5f, 1.5f)) {
                add(-heroStep * scale)
                add(heroStep * scale)
            }
            for (k in 1..PROP_LIMIT) {
                val x = heroStep * 1.5f + k * .25f
                if (x > halfX) break
                add(-x)
                add(x)
            }
            addAll(offsets(halfX, .25f))
        }
    }

    private fun table(s: RoomSurface, props: List<PlacedRoomProp>, target: Vec3?): PlacementResult? {
        val compact = s.isLive && s.width < .85f
        val edgeX = if (compact) .065f else .11f
        val halfX = s.width / 2 - edgeX
        if (halfX < 0f || s.depth < .14f) return null
        val narrow = s.depth < .34f
        val edgeZ = if (narrow) .06f else if (compact && s.depth < .55f) .065f else .10f
        val halfZ = (s.depth / 2 - edgeZ).coerceAtLeast(0f)
        val right = s.right()
        val forward = Vec3(-right.z, 0f, right.x)
        val spacing = if (target != null) MANUAL_TABLE_SPACING else TABLE_SPACING
        fun slot(x: Float, z: Float): PlacementResult? {
            val p = s.center + right * x + forward * z
            if (props.any { it.role == TABLE_PROP && it.position.distanceTo(p) < spacing }) return null
            return PlacementResult(s.id, p, s.yawDeg)
        }
        if (target != null) {
            val local = target - s.center
            return nearestSlot(local.dot(right), local.dot(forward), -halfX, halfX, -halfZ, halfZ, spacing, ::slot)
        }
        if (compact && halfX >= .125f && halfX < .25f) {
            // Start off-center so the first gift doesn't consume the whole nightstand.
            val row = when {
                halfZ >= .125f -> -.125f
                halfZ >= .115f -> -.095f
                else -> 0f
            }
            slot(-.125f, row)?.let { return it }
            slot(.125f, row)?.let { return it }
            if (halfZ >= .125f) {
                slot(-.125f, .125f)?.let { return it }
                slot(.125f, .125f)?.let { return it }
            } else if (halfZ >= .115f) slot(0f, .115f)?.let { return it }
        }
        val columns = tableColumns(halfX)
        val rows = if (narrow) {
            val towardUser = if (forward.x * -s.center.x + forward.z * -s.center.z >= 0f) 1f else -1f
            listOf((.02f * towardUser).coerceIn(-halfZ, halfZ))
        } else offsets(halfZ, .26f)
        for (z in rows) for (x in columns) slot(x, z)?.let { return it }
        // A 70 cm deep display plinth just misses the regular 26 cm row pitch.
        if (s.isLive && halfZ >= TABLE_SPACING && halfZ < .26f) {
            for (z in listOf(-halfZ, halfZ)) for (x in columns) slot(x, z)?.let { return it }
        }
        return null
    }

    private fun wall(s: RoomSurface, id: String, props: List<PlacedRoomProp>, target: Vec3?): PlacementResult? {
        val basis = WallBasis(s.normal.normalized())
        val normal = basis.normal
        val right = basis.right
        val up = basis.up
        val isWindow = s.category == WINDOW
        val avoidCenterTv = !isWindow && s.width >= 2f && s.center.z in -4.5f..-2.2f && normal.z > .35f
        val (preferredX, preferredY) = when (id) {
            "ice_window" -> if (isWindow) 0f to s.center.y else
                (if (s.width >= 3.2f) -1.42f else -1.05f) to (s.center.y + .05f).coerceIn(1.45f, 1.85f)
            "stockings" -> -1.05f to .92f
            "fairy_lights" -> 0f to (s.center.y + .58f).coerceIn(2.05f, 2.38f)
            else -> (if (avoidCenterTv) 1.28f else 0f) to (s.center.y + .10f).coerceIn(1.55f, 1.92f)
        }
        val halfX = (s.width / 2 - (if (id == "wreath") .10f else .20f)).coerceAtLeast(0f)
        val halfY = (s.depth / 2 - (if (id == "fairy_lights") .14f else .22f)).coerceAtLeast(0f)
        val tvHalfW = minOf(.86f, (halfX - .04f).coerceAtLeast(0f))
        val tvHeight = (if (s.isLive) 1.15f else .85f)..1.98f
        val bias = if (target == null && isForwardDecorWall(s) && s.width >= 4f && abs(s.center.x) > 1f)
            (-s.center.dot(right)).coerceIn(-halfX, halfX) else 0f
        val desiredX = target?.let { (it - s.center).dot(right) } ?: (preferredX + bias)
        // A centered wreath fits just below a centered frieze on an open gallery wall.
        val frieze = props.firstOrNull { it.surfaceId == s.id && it.elementId == "fairy_lights" }
        val height = if (id == "wreath" && !avoidCenterTv && frieze != null)
            minOf(preferredY, frieze.position.y - .53f) else preferredY
        val desiredY = target?.let { (it - s.center).dot(up) } ?: (height - s.center.y)
        val enforceTvAvoidance = target == null && avoidCenterTv
        val spacing = if (target != null) MANUAL_WALL_SPACING else .52f
        fun slot(x: Float, y: Float): PlacementResult? {
            val p = s.center + right * x + up * y + normal * (if (id == "fairy_lights") .05f else .04f)
            if (enforceTvAvoidance && abs(x) <= tvHalfW && p.y in tvHeight) return null
            if (props.any { it.role == WALL_DECOR && it.position.distanceTo(p) < spacing }) return null
            return PlacementResult(s.id, p, s.yawDeg)
        }
        if (target != null) {
            return nearestSlot(desiredX, desiredY, -halfX, halfX, -halfY, halfY, spacing, ::slot)
        }
        val xs = listOf(desiredX, -desiredX, 1.28f, -1.28f, 1.35f, -1.35f, 1.05f, -1.05f) + offsets(halfX, .58f)
        val ys = listOf(desiredY, halfY, -halfY) + offsets(halfY, .55f)
        for (y in ys) for (x in xs) {
            slot(x.coerceIn(-halfX, halfX), y.coerceIn(-halfY, halfY))?.let { return it }
        }
        return null
    }

    private fun radius(id: String) = when (id) {
        "xmas_tree", "glowing_tree" -> .68f
        "fireplace" -> .53f
        "santa_sleigh" -> .55f
        else -> .21f
    }

    // A partial live floor may stop short of the TV. Use the nearest deeper front wall
    // (or console without a wall), never a simulated surface, to infer the remaining floor.
    private fun RoomSurface.effectiveFloorBounds(raw: FloorBounds, surfaces: List<RoomSurface>): FloorBounds {
        if (!isLive || !raw.overlapsLivingRoom()) return raw
        // Stage-axis extensions would invalidate the inscribed box on a diagonally rotated floor.
        val axis = right()
        if (minOf(abs(axis.x), abs(axis.z)) > .09f) return raw
        val deeper = surfaces.asSequence().filter { it.isLive && it.center.z < raw.minZ }
        val frontWallZ = deeper.filter { it.category == WALL && isFrontLivingWall(it) }.maxOfOrNull { it.center.z }
        val limit = if (frontWallZ != null) {
            frontWallZ + .55f
        } else {
            val frontTableZ = deeper.filter { it.category == TABLE && abs(it.center.x) <= 2.75f }
                .maxOfOrNull { it.center.z }
            if (frontTableZ != null) frontTableZ + .40f else raw.minZ
        }
        val interiorWall = surfaces.asSequence().filter {
            it.isLive && it.category == WALL && isFrontLivingWall(it) && it.width >= 1.5f &&
                abs(it.center.x) <= 1.5f && it.center.z > raw.minZ && it.center.z <= -1.6f &&
                it.center.z + .15f <= raw.maxZ - .8f
        }.maxOfOrNull { it.center.z }
        val extendedZ = minOf(raw.minZ, maxOf(LIVING_FAR_Z, limit))
        val farZ = if (interiorWall == null) extendedZ else maxOf(extendedZ, interiorWall + .15f)
        val hasDeepFrontWall = surfaces.any {
            it.isLive && it.category == WALL && isFrontLivingWall(it) && it.center.z <= -3.2f
        }
        val sides = surfaces.asSequence().filter {
            it.isLive && (it.category == WALL || it.category == WINDOW) &&
                it.center.z in -4.5f..-1.4f && it.width >= 1.2f
        }
        val leftWallX = sides.filter { it.center.x < raw.minX && it.normal.normalized().x > .35f }
            .maxOfOrNull { it.center.x }
        val rightWallX = sides.filter { it.center.x > raw.maxX && it.normal.normalized().x < -.35f }
            .minOfOrNull { it.center.x }
        val wideSpan = raw.maxX - raw.minX >= 4f
        val effMinX = when {
            raw.minX <= LIVING_MIN_X -> raw.minX
            leftWallX != null -> minOf(raw.minX, maxOf(LIVING_MIN_X, leftWallX + .15f))
            hasDeepFrontWall && wideSpan -> LIVING_MIN_X
            else -> raw.minX
        }
        val effMaxX = when {
            raw.maxX >= LIVING_MAX_X -> raw.maxX
            rightWallX != null -> maxOf(raw.maxX, minOf(LIVING_MAX_X, rightWallX - .15f))
            hasDeepFrontWall && wideSpan -> LIVING_MAX_X
            else -> raw.maxX
        }
        return FloorBounds(effMinX, effMaxX, farZ, raw.maxZ)
    }

    private fun isGrandOpenFloor(eff: FloorBounds, surfaces: List<RoomSurface>) =
        eff.maxX - eff.minX >= 7f && eff.maxZ - eff.minZ >= 6f && eff.minZ <= -4.40f &&
            surfaces.none { it.isLive && it.category == WALL && isFrontLivingWall(it) && it.center.z > -4.80f }

    private fun RoomSurface.inset(raw: FloorBounds, eff: FloorBounds, margin: Float): FloorBounds {
        val safe = floorBounds(margin)
        return safe.copy(
            minX = if (eff.minX < raw.minX) minOf(safe.minX, eff.minX + margin) else safe.minX,
            maxX = if (eff.maxX > raw.maxX) maxOf(safe.maxX, eff.maxX - margin) else safe.maxX,
            minZ = if (eff.minZ != raw.minZ) eff.minZ + margin else safe.minZ,
        )
    }

    private fun RoomSurface.placementBounds(
        landmark: Boolean, sleigh: Boolean, surfaces: List<RoomSurface>,
    ): FloorBounds? {
        if (width / 2 <= FLOOR_MARGIN || depth / 2 <= FLOOR_MARGIN) return null
        val raw = floorBounds()
        val eff = effectiveFloorBounds(raw, surfaces)
        // A distant display wall can trim the hall behind the entire viewing arc.
        val grand = isGrandOpenFloor(eff, surfaces) || isGrandOpenFloor(raw, surfaces)
        if (grand) {
            val safe = floorBounds(if (landmark) LANDMARK_MARGIN else FLOOR_MARGIN)
            val arc = if (landmark) FloorBounds(-2.75f, 2.75f, -4.25f, -1.70f)
                else FloorBounds(-2.20f, 2.20f, -3.65f, -2.05f)
            return FloorBounds(
                maxOf(safe.minX, arc.minX), minOf(safe.maxX, arc.maxX),
                maxOf(safe.minZ, arc.minZ), minOf(safe.maxZ, arc.maxZ), grand = true,
            ).takeIf { it.minX < it.maxX && it.minZ < it.maxZ }
        }
        val left = maxOf(eff.minX, LIVING_MIN_X)
        val right = minOf(eff.maxX, LIVING_MAX_X)
        val (visMinX, visMaxX) = if (right - left >= 1f) left to right else eff.minX to eff.maxX
        val visMinZ = maxOf(eff.minZ, LIVING_FAR_Z)
        val visMaxZ = minOf(eff.maxZ, LIVING_NEAR_Z)
        if (visMaxZ < visMinZ) {
            val margin = if (landmark) LANDMARK_MARGIN else FLOOR_MARGIN
            return inset(raw, eff, margin).takeIf { it.minX <= it.maxX && it.minZ <= it.maxZ }
        }

        // Relax padding on small patches, never the plane margin or workbench clearance.
        val bounds = if (landmark) {
            val lmSafe = inset(raw, eff, LANDMARK_MARGIN)
            val padX = if (sleigh && visMaxX - visMinX >= 4.2f + 2 * .45f) .45f else .12f
            val padZ = .12f
            val nearPad = .25f
            val minX = maxOf(lmSafe.minX, visMinX + padX)
            val maxX = minOf(lmSafe.maxX, visMaxX - padX)
            val minZ = maxOf(lmSafe.minZ, visMinZ + padZ)
            val maxZ = minOf(lmSafe.maxZ, visMaxZ - nearPad)
            FloorBounds(
                if (minX <= maxX) minX else maxOf(lmSafe.minX, visMinX),
                if (minX <= maxX) maxX else minOf(lmSafe.maxX, visMaxX),
                if (minZ <= maxZ) minZ else maxOf(lmSafe.minZ, visMinZ),
                if (minZ <= maxZ) maxZ else minOf(lmSafe.maxZ, visMaxZ),
            )
        } else {
            val safe = inset(raw, eff, FLOOR_MARGIN)
            val minX = maxOf(safe.minX, visMinX + .30f, -2.10f)
            val maxX = minOf(safe.maxX, visMaxX - .30f, 2.20f)
            val baseMinZ = maxOf(safe.minZ, visMinZ + .25f, -3.50f)
            val baseMaxZ = minOf(safe.maxZ, visMaxZ - .20f, -2.05f)
            val maxZ = if (baseMaxZ - baseMinZ >= .65f) baseMaxZ
                else maxOf(baseMaxZ, minOf(safe.maxZ, -1f, baseMinZ + 1.35f))
            FloorBounds(
                if (minX < maxX) minX else maxOf(safe.minX, -2.10f),
                if (minX < maxX) maxX else minOf(safe.maxX, 2.20f),
                baseMinZ, maxZ,
            )
        }
        return bounds.takeIf { it.minX <= it.maxX && it.minZ <= it.maxZ }
            ?: inset(raw, eff, if (landmark) LANDMARK_MARGIN else FLOOR_MARGIN)
                .takeIf { it.minX <= it.maxX && it.minZ <= it.maxZ }
    }

    private val floorDisplayAnchors = listOf(
        1.45f to -2.18f, -1.52f to -2.62f, -1.18f to -2.42f, 1.15f to -2.02f,
        -.05f to -2.60f, -.58f to -2.68f, .78f to -2.02f, -.82f to -2.12f,
    )

    private val creatureAnchors = listOf(
        -1.60f to -2.15f, -1.05f to -3.05f, -.35f to -2.25f, 1.92f to -2.10f,
        .05f to -3.15f, .60f to -2.06f, 1.10f to -3.10f, 1.28f to -2.40f,
        -1.00f to -2.40f, -2.10f to -2.48f, -.50f to -2.90f, .20f to -2.55f,
    )

    private fun gridAxis(min: Float, max: Float, step: Float) = buildList {
        add(min)
        for (i in 1..((max - min) / step).toInt()) {
            val value = min + i * step
            if (value < max) add(value)
        }
        if (min < max) add(max)
    }

    // Test the exact drop first. Only a blocked drop pays for a grid search.
    private inline fun nearestSlot(
        x: Float, y: Float, minX: Float, maxX: Float, minY: Float, maxY: Float, step: Float,
        slot: (Float, Float) -> PlacementResult?,
    ): PlacementResult? {
        val aimX = x.coerceIn(minX, maxX)
        val aimY = y.coerceIn(minY, maxY)
        slot(aimX, aimY)?.let { return it }
        val xs = gridAxis(minX, maxX, step)
        val ys = gridAxis(minY, maxY, step)
        var best: PlacementResult? = null
        var closest = Float.POSITIVE_INFINITY
        for (gy in ys) for (gx in xs) {
            val dx = gx - aimX
            val dy = gy - aimY
            val distanceSquared = dx * dx + dy * dy
            if (distanceSquared >= closest) continue
            best = slot(gx, gy) ?: continue
            closest = distanceSquared
        }
        return best
    }

    private fun FloorBounds.landmarkAnchor(id: String): Pair<Float, Float> {
        val span = maxX - minX
        val center = (minX + maxX) * .5f
        if (minZ > LIVING_NEAR_Z) {
            val farZ = if (abs(maxZ) >= abs(minZ)) (maxZ - .22f).coerceAtLeast(minZ)
                else (minZ + .22f).coerceAtMost(maxZ)
            val nearShift = if (farZ >= 0f) -.35f else .35f
            return when (id) {
                "fireplace" -> (if (span < 4.2f) minX else center - 1.85f) to farZ
                "santa_sleigh" -> center to (farZ + nearShift).coerceIn(minZ, maxZ)
                else -> (if (span < 4.2f) maxX else center + 1.85f) to farZ
            }
        }
        if (grand) {
            val shift = when {
                span < 4.45f -> center + .025f
                minX > -2.25f -> minX + 2.25f
                maxX < 2.20f -> maxX - 2.20f
                else -> 0f
            }
            return when (id) {
                "fireplace" -> -2.25f + shift to -3.65f
                "santa_sleigh" -> (if (span < 4.45f) center else .92f + shift) to -3.05f
                else -> 2.20f + shift to -3.55f
            }
        }
        return when (id) {
            "fireplace" -> (if (span < 4.2f) minX else -2.12f) to -3.25f
            "santa_sleigh" -> when {
                span < 4.2f -> center - .08f to (if (span >= 2.50f) minZ else minZ + .38f)
                minZ > -3.25f -> .85f to minZ + .38f
                else -> .85f to -2.80f
            }
            else -> if (span < 4.2f) maxX to -3.18f else 2.05f to (if (minZ > -3.25f) minZ else -3.18f)
        }
    }

    private fun FloorBounds.homes(): List<Pair<Float, Float>> {
        if (grand || minX <= -2.05f && maxX >= 2.15f && minZ <= -3.10f) return creatureAnchors
        val width = maxX - minX
        val midZ = (minZ + maxZ) * .5f
        return listOf(
            minX + width * .14f to maxZ, maxX - width * .14f to maxZ,
            minX + width * .14f to minZ, maxX - width * .14f to minZ,
            minX + width * .07f to midZ, maxX - width * .07f to midZ,
            minX to maxZ, maxX to maxZ,
        )
    }

    private fun floor(
        s: RoomSurface, role: SpatialRole, id: String, props: List<PlacedRoomProp>,
        creatures: List<RoomCreatureState>, surfaces: List<RoomSurface>, target: Vec3?,
        packFromEdge: Boolean = false, checkBench: Boolean = true, manualDrag: Boolean = false,
    ): PlacementResult? {
        val pedestal = role == TABLE_PROP
        val creature = role == FLOOR_CREATURE
        val manualFloor = manualDrag && !creature && target != null
        val bounds = if (manualFloor) {
            if (s.width <= 2 * LANDMARK_MARGIN || s.depth <= 2 * LANDMARK_MARGIN) return null
            val raw = s.floorBounds()
            s.inset(raw, s.effectiveFloorBounds(raw, surfaces), LANDMARK_MARGIN)
        } else if (pedestal) {
            if (s.width <= 2 * LANDMARK_MARGIN || s.depth <= 2 * LANDMARK_MARGIN) return null
            val safe = s.floorBounds(LANDMARK_MARGIN)
            FloorBounds(maxOf(-2.75f, safe.minX), minOf(2.75f, safe.maxX),
                maxOf(-4.25f, safe.minZ, s.effectiveFloorBounds(s.floorBounds(), surfaces).minZ + LANDMARK_MARGIN),
                minOf(-1.20f, safe.maxZ))
        } else s.placementBounds(!creature, id == "santa_sleigh", surfaces) ?: return null
        val (minX, maxX, minZ, maxZ) = bounds
        if (minX > maxX || minZ > maxZ) return null
        fun point(x: Float, z: Float) = Vec3(x.coerceIn(minX, maxX), s.center.y, z.coerceIn(minZ, maxZ))
        val yaw = if (pedestal) s.yawDeg else when (id) {
            "xmas_tree", "glowing_tree" -> -26f
            "fireplace" -> 34f
            "santa_sleigh" -> -32f
            else -> 0f
        }
        fun result(p: Vec3) = PlacementResult(s.id, p, yaw, minX, maxX, minZ, maxZ)
        val obstacles = surfaces.filter { it.category == OBSTACLE }
        val workbench = Vec3(0f, s.center.y, -1.45f)
        val r = if (pedestal) FLOOR_PROP_SPACING / 2 else radius(id)
        fun clearOfObstacles(p: Vec3) = obstacles.none {
            val delta = p - it.center
            val axis = it.right()
            abs(delta.dot(axis)) < it.width / 2 + r &&
                abs(-delta.x * axis.z + delta.z * axis.x) < it.depth / 2 + r
        }
        if (manualFloor) {
            val spacing = if (pedestal) MANUAL_TABLE_SPACING else .55f
            val step = if (pedestal) MANUAL_TABLE_SPACING else .15f
            val neighbors = props.filter { it.role == role && (!pedestal || it.surfaceId == s.id) }
            return nearestSlot(target.x, target.z, minX, maxX, minZ, maxZ, step) { x, z ->
                val p = Vec3(x, s.center.y, z)
                if (clearOfObstacles(p) && neighbors.none { it.position.distanceTo(p) < spacing }) result(p) else null
            }
        }
        fun free(
            p: Vec3, creatureSep: Float = r + .21f, tight: Boolean = false,
        ): Boolean {
            if ((creature || pedestal) && checkBench && p.distanceTo(workbench) < .85f) return false
            for (prop in props) {
                val gap = when {
                    prop.role == FLOOR_LANDMARK -> if (tight) .55f else r + radius(prop.elementId)
                    prop.role == TABLE_PROP && (pedestal || prop.surfaceId == s.id) ->
                        r + (if (prop.surfaceId == s.id) FLOOR_PROP_SPACING / 2 else TABLE_SPACING / 2)
                    else -> continue
                }
                if (prop.position.distanceTo(p) < gap) return false
            }
            if (creatures.any { it.homePosition.distanceTo(p) < creatureSep }) return false
            return clearOfObstacles(p)
        }
        if (pedestal) {
            if (minX <= -1.8f && maxX >= 1.8f && minZ <= -3.0f) {
                for ((ax, az) in floorDisplayAnchors) {
                    if (ax !in minX..maxX || az !in minZ..maxZ) continue
                    val p = Vec3(ax, s.center.y, az)
                    if (free(p)) return result(p)
                }
            }
            // Keep the center aisle and the back row for creatures and future landmarks.
            fun edgeSlot(step: Float): PlacementResult? {
                val xs = gridAxis(minX, maxX, step).sortedByDescending { abs(it) }
                val zs = gridAxis(minZ, maxZ, step).sortedBy { abs(it - maxOf(-2.45f, minZ + 1f)) }
                for (z in zs) for (x in xs) {
                    val p = point(x, z)
                    if (free(p)) return result(p)
                }
                return null
            }
            // A narrow gap between a nightstand and a creature can fall between grid samples.
            return edgeSlot(.125f) ?: if (maxX - minX < 3f || maxZ - minZ < 1.5f) edgeSlot(.0625f) else null
        }
        val anchors = if (creature) bounds.homes() else emptyList()
        val (x, z) = if (!creature) bounds.landmarkAnchor(id) else anchors[when (id) {
            "snowman" -> 0
            "penguin" -> 1
            "reindeer" -> 2
            "arctic_fox" -> 3
            "christmas_elf" -> 4
            else -> 5
        }]
        val aim = if (target == null) point(x, z) else point(target.x, target.z)
        val fine = maxX - minX < 3f || maxZ - minZ < 1.5f
        fun bestGrid(step: Float, spread: Boolean, tight: Boolean = false): PlacementResult? {
            val xs = gridAxis(minX, maxX, step)
            val zs = gridAxis(minZ, maxZ, step)
            var best: Vec3? = null
            var score = -Float.MAX_VALUE
            for (gz in zs) for (gx in xs) {
                val p = Vec3(gx, s.center.y, gz)
                if (!free(p, tight = tight)) continue
                val distance = if (spread) creatures.minOfOrNull { it.homePosition.distanceTo(p) } ?: 0f
                    else -p.distanceTo(aim)
                if (distance > score) {
                    best = p
                    score = distance
                }
            }
            return best?.let { result(it) }
        }
        if (packFromEdge) {
            for (cm in 0..((maxX - minX) * 100).toInt()) {
                val p = point(minX + cm / 100f, maxZ)
                if (free(p)) return result(p)
            }
        } else if (creature && target == null) {
            val wideSep = if (creatures.size < 5) .85f else .70f
            if (free(aim, wideSep)) return result(aim)
            for ((ax, az) in anchors) {
                val p = point(ax, az)
                if (free(p, wideSep)) return result(p)
            }
        } else if (free(aim)) return result(aim)

        // A creature may be standing on a future corner. Let the store rehome it
        // atomically instead of consuming the only slot for the sleigh.
        if (!creature && target == null && creatures.isNotEmpty() && !bounds.grand &&
            (maxX - minX < 4.2f || minZ > -3.25f) && free(aim, creatureSep = 0f)) return null

        val spread = creature && (target == null || packFromEdge)
        val step = when {
            packFromEdge -> .10f
            creature && fine -> .12f
            !creature && maxX - minX < 2.5f -> .05f
            else -> .20f
        }
        bestGrid(step, spread)?.let { return it }
        if (creature && fine) {
            bestGrid(.05f, spread)?.let { return it }
            // On very small floors the outer canopy can overhang a home. Keep the
            // footprint clear, without relaxing creature, workbench or obstacle spacing.
            if (maxZ > -2.05f || maxX - minX < 2f) {
                for ((ax, az) in anchors) {
                    val p = point(ax, az)
                    if (free(p, tight = true)) return result(p)
                }
                bestGrid(.05f, spread, tight = true)?.let { return it }
            }
        }
        return null
    }

    /** Retry a blocked automatic landmark at the far edge, only if every creature still fits. */
    internal fun makeRoomForLandmark(
        id: String, room: RoomSnapshot, props: List<PlacedRoomProp>, creatures: List<RoomCreatureState>,
    ): Pair<PlacementResult, List<RoomCreatureState>>? {
        val candidate = findSlot(FLOOR_LANDMARK, id, room, props, emptyList(), null)
        if (!candidate.available) return null
        val surfaces = RoomSurfaceModel.withFallbacks(room).surfaces
        val surface = surfaces.first { it.id == candidate.surfaceId }
        val compact = candidate.boundsMaxX - candidate.boundsMinX < 4.2f || candidate.boundsMinZ > -3.25f
        val slot = if (compact) candidate else {
            val farEdge = candidate.position.copy(z = candidate.boundsMinZ)
            floor(surface, FLOOR_LANDMARK, id, props, emptyList(), surfaces, farEdge) ?: return null
        }
        val occupied = props + PlacedRoomProp(0L, id, FLOOR_LANDMARK, surface.id, slot.position,
            slot.yawDeg, 1f, createdRevision = 0L)
        fun assignHomes(pack: Boolean): List<RoomCreatureState>? {
            val homes = mutableListOf<RoomCreatureState>()
            for (creature in creatures) {
                val plane = surfaces.firstOrNull { it.id == creature.surfaceId && it.category == FLOOR } ?: return null
                val home = floor(plane, FLOOR_CREATURE, creature.elementId, occupied, homes, surfaces,
                    if (compact && plane == surface) null else creature.homePosition,
                    packFromEdge = pack && plane == surface) ?: return null
                homes += home.creature(creature.creatureId, creature.elementId).copy(cheerCount = creature.cheerCount)
            }
            return homes
        }
        val homes = assignHomes(false) ?: assignHomes(true) ?: return null
        return slot to homes
    }

    fun reprojectPlacements(
        room: RoomSnapshot, props: List<PlacedRoomProp>, creatures: List<RoomCreatureState>,
    ) = reprojectPlacements(room, props, creatures, null)

    internal fun reprojectPlacements(
        room: RoomSnapshot, props: List<PlacedRoomProp>, creatures: List<RoomCreatureState>, previous: RoomSnapshot?,
    ): ReprojectedPlacements {
        val before = previous?.surfaces?.associateBy { it.id }.orEmpty()
        val after = room.surfaces.associateBy { it.id }
        // A refined pose keeps the anchor's local offset. A replacement anchor gets a fresh slot.
        fun target(id: String, position: Vec3): Vec3? {
            val next = after[id] ?: return null
            val old = before[id] ?: return position
            if (old.isLive != next.isLive || old.category != next.category) return null
            if (old.category == TABLE && isForwardTable(old) && !isForwardTable(next)) return null
            if (old == next) return position
            return next.reprojectFrom(old, position)
        }
        val newTable = previous != null && room.surfaces.any { it.category == TABLE && it.id !in before }
        val moved = mutableListOf<PlacedRoomProp>()
        val roaming = mutableListOf<RoomCreatureState>()
        for (prop in props) {
            if (prop.surfaceId == "room_mesh_free" || prop.surfaceId == "floor_free" || prop.surfaceId == "wall_free") {
                moved += prop
                continue
            }
            // Retry overflow when a table appears, never just because a save was loaded.
            val overflow = newTable && prop.role == TABLE_PROP && after[prop.surfaceId]?.category == FLOOR
            if (previous != null && !overflow && before[prop.surfaceId] != null &&
                before[prop.surfaceId] == after[prop.surfaceId]
            ) {
                moved += prop
                continue
            }
            val aim = if (overflow) null else target(prop.surfaceId, prop.position)
            val preferred = findSlot(prop.role, prop.elementId, room, moved, emptyList(), aim)
            val slot = if (!preferred.available && aim != null && prop.role == TABLE_PROP)
                findSlot(prop.role, prop.elementId, room, moved, emptyList(), null) else preferred
            val yawChange = (after[prop.surfaceId]?.yawDeg ?: 0f) - (before[prop.surfaceId]?.yawDeg ?: 0f)
            moved += if (!slot.available) prop else prop.copy(
                surfaceId = slot.surfaceId, position = slot.position,
                yawDeg = when {
                    aim == null || prop.surfaceId != slot.surfaceId -> slot.yawDeg
                    previous == null -> prop.yawDeg
                    prop.role == WALL_DECOR -> slot.yawDeg
                    prop.role == TABLE_PROP && prop.surfaceId in before -> prop.yawDeg + yawChange
                    else -> prop.yawDeg
                },
            )
        }
        val floor = if (previous == null) null else room.floorHeight()
        for (creature in creatures) {
            if (creature.surfaceId == "floor_free") {
                roaming += if (floor == null) creature else creature.copy(
                    floorY = floor, homePosition = creature.homePosition.copy(y = floor))
                continue
            }
            val slot = findSlot(FLOOR_CREATURE, creature.elementId, room, moved, roaming,
                target(creature.surfaceId, creature.homePosition))
            // A saved manual home may be closer to the bench or other objects than a spawn would be.
            val home = creature.homePosition
            val keepHome = previous == null && slot.surfaceId == creature.surfaceId && home.y == slot.floorY &&
                home.x in slot.boundsMinX..slot.boundsMaxX && home.z in slot.boundsMinZ..slot.boundsMaxZ
            roaming += if (!slot.available) creature else slot.creature(creature.creatureId, creature.elementId)
                .copy(homePosition = if (keepHome) home else slot.position, cheerCount = creature.cheerCount)
        }
        return ReprojectedPlacements(moved, roaming)
    }
}

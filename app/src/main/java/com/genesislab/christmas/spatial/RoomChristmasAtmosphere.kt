package com.genesislab.christmas.spatial

import android.util.Log
import androidx.annotation.MainThread
import com.genesislab.christmas.core.model.AtmosphereState
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.RoomSource
import com.genesislab.christmas.core.model.RoomSurface
import com.genesislab.christmas.core.model.SurfaceCategory
import com.genesislab.christmas.core.room.RoomSurfaceModel
import com.pico.spatial.core.ecs.AnchorComponent
import com.pico.spatial.core.ecs.AnchorEntity
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Job
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Stage-space weather and decorations, with only the exhalation following the camera. */
@MainThread
internal class RoomChristmasAtmosphere(private val stage: Entity, private val r: SceneResourceRegistry) {
    private val root = stage.child("christmas_atmosphere")
    private val mounts = ArrayList<Job>()
    private val mood = RoomMoodLights(root, r)
    private var frontWall: RoomSurface? = null
    private var mode = AtmosphereState()
    private var floor: RoomSurface? = null
    private lateinit var room: LivingRoom
    private var ceilingY = 2.65f
    private var floorY = 0f
    private var tables = emptyList<RoomSurface>()
    private var lightingTables = emptyList<RoomSurface>()
    private var time = 0f
    private var shimmerLeft = 0f
    private var frostLevel = 0f
    private var frostTarget = 0f
    private var snow: Snowfall? = null
    private var motes: GoldenMotes? = null
    private var frost: Frost? = null
    private var garlands: FestiveGarlands? = null
    private var breath: ColdBreath? = null
    private var sleigh: Sleigh? = null

    fun sync(snapshot: GameSnapshot) {
        val surfaces = snapshot.room.surfaces
        val ground = surfaces.filter { it.category == SurfaceCategory.FLOOR }.maxByOrNull { it.width * it.depth }
            ?: RoomSurfaceModel.defaultLivingRoomSnapshot().surfaces.first { it.category == SurfaceCategory.FLOOR }
        val ceilings = surfaces.filter { it.category == SurfaceCategory.CEILING && it.center.y > ground.center.y }
        val ceiling = (ceilings.filter { abs(it.center.x) <= 2.8f }.maxByOrNull { it.width * it.depth }
            ?: ceilings.maxByOrNull { it.width * it.depth })?.center?.y ?: (ground.center.y + 2.65f)
        val isLiveRoom = snapshot.room.source == RoomSource.LIVE_PICO_PLANES ||
            snapshot.room.source == RoomSource.LIVE_PICO_PLANES_AND_MESH || surfaces.any { it.isLive }
        val desks = selectTables(surfaces, liveOnly = isLiveRoom)
        val roomTables = surfaces.filter {
            it.category == SurfaceCategory.TABLE && (!isLiveRoom || it.isLive)
        }
        val walls = surfaces.filter {
            it.category == SurfaceCategory.WALL && it.center.z in -6.5f..-1.5f &&
                abs(it.center.x) <= 3.5f && it.normal.normalized().z > .35f
        }
        val wall = walls.filter { it.center.z in -5.2f..-1.8f }.maxByOrNull { it.width * it.depth }
            ?: walls.maxByOrNull { it.width * it.depth }
        val wallChanged = frontWall != wall
        val roomChanged = floor != ground || ceilingY != ceiling
        val tablesChanged = desks != tables
        val previous = mode
        if (floor != ground) room = LivingRoom(ground)
        floor = ground
        floorY = ground.center.y
        ceilingY = ceiling
        tables = desks
        mode = snapshot.atmosphere
        if (roomChanged || wallChanged || lightingTables != roomTables) {
            frontWall = wall
            lightingTables = roomTables
            mood.layout(room, ceilingY, frontWall, lightingTables)
        }
        mood.syncMode(mode, snapshot.props.any { it.elementId == "fireplace" },
            snapshot.props.any { it.elementId == "glowing_tree" || it.elementId == "xmas_tree" })
        frostTarget = when {
            mode.wonderlandFrostActive -> 1f
            mode.snowfallActive -> .86f
            else -> 0f
        }
        val cold = frostTarget > 0f
        val festive = mode.auroraActive || mode.warmLightsActive

        // Create pools on the enabling snapshot. No frame callback creates or mounts entities.
        if (snow == null && mode.snowfallActive) snow = Snowfall()
        if (mode.snowfallActive && (roomChanged || !previous.snowfallActive)) {
            snow?.layout(reseed = !previous.snowfallActive)
        }
        snow?.group?.show(mode.snowfallActive)
        if (motes == null && mode.warmLightsActive) motes = GoldenMotes()
        else if (roomChanged) motes?.layout()
        motes?.group?.show(mode.warmLightsActive)
        if (garlands == null && festive) garlands = FestiveGarlands()
        else if (roomChanged || wallChanged) garlands?.layout()
        garlands?.group?.show(festive)
        if (sleigh == null && mode.santaSleighFlying) sleigh = Sleigh()
        else if (roomChanged || wallChanged) sleigh?.layout()
        sleigh?.setFlying(mode.santaSleighFlying)

        if (cold && frost == null) frost = Frost()
        frost?.sync(cold, roomChanged || tablesChanged)
        if (cold && breath == null) breath = createBreath()
        breath?.setActive(cold)
    }

    private fun selectTables(surfaces: List<RoomSurface>, liveOnly: Boolean): List<RoomSurface> {
        val candidates = surfaces.filter {
            it.category == SurfaceCategory.TABLE && (!liveOnly || it.isLive) && abs(it.center.x) <= 2.6f &&
                it.center.z in -4.6f..-.35f && it.width >= .35f
        }.sortedByDescending { it.width * it.depth }
        if (candidates.isEmpty()) return emptyList()
        // Prefer the front TV console first so it is never crowded out by overlapping sub-planes.
        val console = candidates.firstOrNull {
            val x = it.center.x
            val z = it.center.z + 3.99f
            x * x + z * z <= .30f * .30f && abs(it.center.y - .71f) <= .15f
        } ?: candidates.firstOrNull { it.id == "table_console" }
            ?: candidates.firstOrNull { abs(it.center.x) <= .65f && it.center.z <= -1.9f }
        val selected = ArrayList<RoomSurface>(6)
        if (console != null) selected.add(console)
        for (candidate in candidates) {
            if (selected.size == 6) break
            if (selected.any {
                    val dx = it.center.x - candidate.center.x
                    val dz = it.center.z - candidate.center.z
                    it.id == candidate.id || (dx * dx + dz * dz <= .30f * .30f &&
                        abs(it.center.y - candidate.center.y) <= .15f)
                }) continue
            selected.add(candidate)
        }
        return selected
    }

    fun shimmer() {
        if (frost == null && floor != null) frost = Frost().also { it.sync(false, true) }
        shimmerLeft = 1.25f
    }

    fun update(dt: Float) {
        time += dt
        mood.tick(dt)
        if (mode.snowfallActive) snow?.tick(dt, mode.snowIntensity.coerceIn(0f, 2f))
        if (mode.warmLightsActive) motes?.tick(dt)
        if (mode.auroraActive || mode.warmLightsActive) garlands?.tick(dt)
        if (mode.santaSleighFlying) sleigh?.tick(dt)
        breath?.tick(dt)
        if (frostTarget > 0f || frostLevel > 0f || shimmerLeft > 0f) {
            if (frostLevel != frostTarget) {
                frostLevel = lerp(frostLevel, frostTarget, 1f - exp(-8f * dt))
                if (abs(frostLevel - frostTarget) < .001f) frostLevel = frostTarget
            }
            shimmerLeft = (shimmerLeft - dt).coerceAtLeast(0f)
            frost?.tick(dt)
        }
    }

    fun clear() {
        for (job in mounts) job.cancel()
        mounts.clear()
        mood.clear()
        frontWall = null
        frost?.clear()
        breath?.anchor?.destroy()
        breath = null
        snow = null
        motes = null
        frost = null
        garlands = null
        sleigh = null
        floor = null
        tables = emptyList()
        lightingTables = emptyList()
        root.destroy()
    }

    internal class LivingRoom(val ground: RoomSurface) {
        val yaw = ground.yawDeg * TAU / 360f
        val c = cos(yaw)
        val s = sin(yaw)
        private val halfX = (abs(c) * ground.width + abs(s) * ground.depth) * .5f
        private val halfZ = (abs(s) * ground.width + abs(c) * ground.depth) * .5f
        val floorMinX = ground.center.x - halfX
        val floorMaxX = ground.center.x + halfX
        val floorMinZ = ground.center.z - halfZ
        val floorMaxZ = ground.center.z + halfZ
        val centerX = if (halfX >= 1f) 0f.coerceIn(floorMinX + 1f, floorMaxX - 1f) else ground.center.x
        val centerZ = (-2.45f).coerceIn(floorMinZ, floorMaxZ)
        val spanX = (2f * halfX).coerceIn(2.4f, 5.8f)
        val spanZ = (2f * halfZ).coerceIn(2.0f, 3.4f)

        fun frontSpan(wall: RoomSurface?): Float {
            // Trust a narrow room's boundaries. A partial TV wall should still fill a wide living room.
            val width = wall?.width ?: spanX
            val target = when {
                spanX <= 3.6f -> minOf(width, spanX)
                spanX > 5.5f -> width.coerceIn(spanX - .30f, spanX)
                else -> width.coerceIn(spanX - .30f, spanX - .20f)
            }
            return target.coerceIn(2.4f, 5.8f)
        }

        fun frontCenter(wall: RoomSurface?, width: Float): Float {
            val x = wall?.center?.x?.coerceIn(-.4f, .4f) ?: centerX
            val margin = (halfX - width * .5f).coerceAtLeast(0f)
            return x.coerceIn(ground.center.x - margin, ground.center.x + margin)
        }
    }

    @MainThread
    private inner class Snowfall {
        val group = root.child("snowfall")
        private val anchors = Array(36) { group.child("drift_$it") }
        private val points = Array(anchors.size) { i ->
            LightPoint(anchors[i], "flake_$i", r.flake,
                r.unlitOpaque(if (i % 4 == 0) SNOW_ICE else SNOW_PURE), fadeable = false)
        }
        private val phases = FloatArray(points.size)
        private val baseScales = FloatArray(points.size)
        private val lastScales = arrayOfNulls<Vector3>(points.size)
        private var span = 0f
        private var tracks = emptyArray<Array<Vector3>>()
        private var tickAccum = 0f

        fun layout(reseed: Boolean) {
            group.transform().setPosition(Vector3(0f, floorY + .10f, 0f))
            val height = (ceilingY - floorY - .25f).coerceAtLeast(.01f)
            if (tracks.isEmpty() || abs(span - height) > .005f || (reseed && span != height)) {
                span = height
                // 4 wind tracks x 120 steps = 484 Vector3s total (vs 10,571 previously).
                tracks = Array(4) { i ->
                    trajectory(120) { t ->
                        val a = t * TAU * (1.1f + .16f * i) + i * 1.57f
                        Vector3(.09f * sin(a) + .035f * sin(2.3f * a), (1f - t) * span, .068f * cos(a * 1.43f))
                    }
                }
            }
            if (reseed) {
                seed(0, 8)
                seed(8, 16)
                seed(24, 12)
            }
            tier(0, 8, 1.90f, -2.0f, -1.35f, .015f, .026f)
            tier(8, 16, 2.55f, -3.2f, -2.0f, .020f, .032f)
            tier(24, 12, 2.65f, -4.1f, -3.2f, .022f, .034f)
            tickAccum = 0f
            tick(0f, mode.snowIntensity.coerceIn(0f, 2f), force = true)
        }

        private fun seed(start: Int, count: Int) {
            // 17 is coprime to 8, 16, and 12. Keep phases continuous across tracking refinements.
            for (j in 0 until count) phases[start + j] = ((j * 17 + 5) % count + .5f) / count
        }

        private fun tier(start: Int, count: Int, half: Float, back: Float, front: Float, minD: Float, maxD: Float) {
            // Reserve the complete wind excursion inside each band.
            val left = maxOf(-half, room.floorMinX) + .125f
            val right = minOf(half, room.floorMaxX) - .125f
            for (j in 0 until count) {
                val i = start + j
                val x = if (left <= right) lerp(left, right, (i * .618034f + .12f) % 1f)
                    else room.centerX.coerceIn(-half, half)
                val z = lerp(back + .068f, front - .068f, (i * .414214f + .36f) % 1f)
                anchors[i].transform().setPosition(Vector3(x, 0f, z))
                baseScales[i] = lerp(minD, maxD, (i * 13 % 23) / 22f)
                lastScales[i] = null
            }
        }

        fun tick(dt: Float, intensity: Float, force: Boolean = false) {
            tickAccum += dt
            if (!force && tickAccum < TICK_30HZ) return
            val step = tickAccum
            tickAccum = 0f
            val intensityScale = intensity.coerceIn(.25f, 1.35f)
            for (i in points.indices) {
                val point = points[i]
                val f = (phases[i] + step * (.28f + .041f * (i % 7)) / span) % 1f
                phases[i] = f
                val edge = (minOf(f, 1f - f) * 20f).coerceAtMost(1f)
                val scaleVec = Poses.size(baseScales[i] * edge * intensityScale)
                if (scaleVec !== lastScales[i]) {
                    lastScales[i] = scaleVec
                    point.tc.setScaleVector(scaleVec)
                }
                point.tc.setPosition(tracks[i % tracks.size].at(f))
                point.tc.setEulerAngles(Poses.tumble(time * (19f + (i % 6) * 4f) + i * 42f))
            }
        }
    }

    @MainThread
    private inner class GoldenMotes {
        val group = root.child("golden_dust")
        private val anchors = Array(10) { group.child("drift_$it") }
        private val points = Array(anchors.size) { i ->
            LightPoint(anchors[i], "mote_$i", r.diamond, r.unlitOpaque(GOLD), fadeable = false)
        }
        private val phases = FloatArray(points.size) { (it * .618034f) % 1f }
        private val lastScales = arrayOfNulls<Vector3>(points.size)
        private var tracks = emptyArray<Array<Vector3>>()
        private var span = 0f
        private var tickAccum = .016f // Half-phase staggered against Snowfall

        init { layout() }

        fun layout() {
            group.transform().setPosition(Vector3(room.centerX, floorY, room.centerZ))
            for (i in anchors.indices) {
                val x = ((i * .618034f + .12f) % 1f - .5f) * (room.spanX - .25f)
                val z = ((i * .414214f + .36f) % 1f - .5f) * (room.spanZ - .16f)
                anchors[i].transform().setPosition(Vector3(x, 0f, z))
            }
            val height = (ceilingY - floorY).coerceIn(1.8f, 2.85f)
            if (height == span) return
            span = height
            tracks = Array(4) { i ->
                trajectory(90) { f ->
                    val angle = f * TAU * 1.65f + i * 1.57f
                    Vector3(.12f * sin(angle), f * span, .074f * cos(angle * 1.43f))
                }
            }
            tick(0f, force = true)
        }

        fun tick(dt: Float, force: Boolean = false) {
            tickAccum += dt
            if (!force && tickAccum < TICK_30HZ) return
            val step = tickAccum
            tickAccum = 0f
            for (i in points.indices) {
                val p = points[i]
                val f = (phases[i] + step * (.13f + .018f * (i % 4)) / span) % 1f
                phases[i] = f
                val pulse = .7f + .3f * sin(time * 3f + i * 1.63f)
                val edge = (minOf(f, 1f - f) * 8f).coerceAtMost(1f)
                val scaleVec = Poses.size(.020f * pulse * edge)
                if (scaleVec !== lastScales[i]) {
                    lastScales[i] = scaleVec
                    p.tc.setScaleVector(scaleVec)
                }
                p.tc.setPosition(tracks[i % tracks.size].at(f))
                p.tc.setEulerAngles(Poses.tumble(time * (19f + (i % 6) * 4f) + i * 42f))
            }
        }
    }

    @MainThread
    private inner class Frost {
        private val mounds = root.child("snow_banks").apply { enabled = false }
        private val banks = ArrayList<Bank>(8)
        private val caps = ArrayList<Cap>(6)
        private val border = root.child("edge_frost").apply { enabled = false }
        private var moundsVisible = false
        private var borderVisible = false
        private var lastReveal = -1f
        private var glintAccum = .008f
        private val glints = Array(12) { i ->
            LightPoint(border, "glint_$i", r.diamond, r.unlitOpaque(ICE), fadeable = false)
        }
        private val glintVisible = BooleanArray(glints.size)

        fun sync(cold: Boolean, changed: Boolean) {
            val prepare = cold && banks.isEmpty()
            if (prepare) {
                // Mirrored blankets overlap at the back and follow both edges of the running lane.
                for (side in -1..1 step 2) bank(.81f * side, -3.66f, 0f, 1.05f)
                for (side in -1..1 step 2) bank(2.12f * side, -3.45f, 90f, 1.05f)
                for (side in -1..1 step 2) bank(1.96f * side, -2.82f, 90f, 1.02f)
                for (side in -1..1 step 2) bank(2.15f * side, -2.30f, 90f, .95f)
            }
            if (!prepare && !changed) return
            if (banks.isNotEmpty()) {
                for (bank in banks) bank.layout()
                for (i in caps.lastIndex downTo 0) {
                    if (tables.none { it.id == caps[i].id }) caps.removeAt(i).dispose()
                }
                for ((capIdx, table) in tables.withIndex()) {
                    val cap = caps.find { it.id == table.id } ?: Cap(table.id, capIdx).also { caps.add(it) }
                    cap.layout(table)
                }
            }
            layoutGlints()
            lastReveal = -1f
            tick(0f, force = true)
        }

        private fun bank(x: Float, z: Float, yaw: Float, scale: Float) {
            banks.add(Bank(banks.size, x, z, yaw, scale))
        }

        @MainThread
        private inner class Bank(
            val index: Int, val x: Float, val z: Float, val yaw: Float, val scale: Float,
        ) {
            private val model = "decor_floor_snow_blanket"
            private val size = modelSizes.getValue(model)
            private val holder = mounds.child("snow_bank_$index")
            val pose = holder.transform()
            var fit = scale
            var cx = x
            var cz = z
            private var holderVisible = true

            init {
                val native = holder.part("snow_cushion_proxy", r.sphere, r.unlitOpaque(SNOW_ICE),
                    size.w, size.h * .85f, size.d, y = size.h * .425f)
                mounts.add(r.mount(holder, native, model, delayMs = index * 24L))
                pose.setQuaternion(Poses.yaw(yaw))
            }

            fun layout() {
                // Inset by the rotated footprint in floor-local space, even for oblique live floors.
                val ground = room.ground
                val angle = yaw * TAU / 360f
                val c = abs(cos(angle - room.yaw))
                val s = abs(sin(angle - room.yaw))
                val w = c * size.w + s * size.d
                val d = s * size.w + c * size.d
                val dx = x - ground.center.x
                val dz = z - ground.center.z
                val localX = room.c * dx - room.s * dz
                val localZ = room.s * dx + room.c * dz
                val spanX = abs(cos(angle)) * size.w + abs(sin(angle)) * size.d
                val spanZ = abs(sin(angle)) * size.w + abs(cos(angle)) * size.d
                // Try full size first. If the floor edge would push snow into the central
                // lane, find the largest smaller Poses.size sample that leaves it open.
                val rearLimit = minOf(-1.85f, maxOf(-2.96f, room.floorMinZ + 1.30f))
                val laneHalfWidth = minOf(1.36f, room.spanX * .24f)
                var best = 0
                var limit = (minOf(scale, ground.width / w, ground.depth / d) * 1000f).toInt()
                var sample = limit
                while (sample > best) {
                    val half = sample * .0005f
                    val boundX = (ground.width * .5f - w * half).coerceAtLeast(0f)
                    val boundZ = (ground.depth * .5f - d * half).coerceAtLeast(0f)
                    val u = localX.coerceIn(-boundX, boundX)
                    val v = localZ.coerceIn(-boundZ, boundZ)
                    val px = ground.center.x + room.c * u + room.s * v
                    val pz = ground.center.z - room.s * u + room.c * v
                    val clearOfBench = abs(px) - spanX * half >= .72f || pz + spanZ * half <= -1.85f
                    if (clearOfBench && (abs(px - room.centerX) - spanX * half >= laneHalfWidth ||
                            pz + spanZ * half <= rearLimit)) {
                        best = sample
                        cx = px
                        cz = pz
                    } else limit = sample - 1
                    sample = (best + limit + 1) / 2
                }
                fit = best * .001f
                val show = best > 0
                if (holderVisible != show) {
                    holderVisible = show
                    holder.enabled = show
                }
                pose.setPosition(Vector3(cx, floorY, cz))
            }
        }

        @MainThread
        private inner class Cap(val id: String, capIdx: Int) {
            private val fit = mounds.child("ledge_$id")
            private val reveal = fit.child("reveal")
            val pose = reveal.transform()
            private val load: Job

            init {
                // Single lightweight snow-cap slab proxy until decor_ledge_snow.glb mounts (no 21-entity churn).
                val native = reveal.part("snow_eaves_proxy", r.box, r.unlitOpaque(SNOW_ICE),
                    1.88f, .068f, .28f, y = .034f)
                load = r.mount(reveal, native, "decor_ledge_snow", delayMs = capIdx * 24L)
            }

            fun layout(table: RoomSurface) {
                val p = table.center
                val yaw = table.yawDeg * TAU / 360f
                val towardUser = sin(yaw) * -p.x + cos(yaw) * -p.z
                val facingYaw = if (towardUser < 0f) table.yawDeg + 180f else table.yawDeg
                val forwardX = sin(facingYaw * TAU / 360f)
                val forwardZ = cos(facingYaw * TAU / 360f)
                val sx = (table.width / 1.88f).coerceIn(.32f, 1.55f)
                val sz = (table.depth / .28f).coerceIn(.85f, 1.30f)
                val baseShift = ((table.depth - .28f * sz) * .5f).coerceIn(0f, .22f)
                val shift = if (table.depth < .36f) baseShift + .17f else baseShift
                fit.transform().apply {
                    setPosition(Vector3(p.x + forwardX * shift, p.y + .004f, p.z + forwardZ * shift))
                    setQuaternion(yawRotation(facingYaw))
                    setScaleVector(Vector3(sx, 1f, sz))
                }
            }

            fun dispose() {
                load.cancel()
                fit.destroy()
            }
        }

        private fun layoutGlints() {
            for (i in glints.indices) {
                val visible = when {
                    i < 4 -> i * 2 < banks.size && banks[i * 2].fit > 0f
                    i < 8 -> true
                    else -> tables.isNotEmpty()
                }
                glintVisible[i] = visible
                glints[i].setVisible(visible)
                if (!visible) continue
                val position = when {
                    i < 4 -> {
                        val bank = banks[i * 2]
                        Vector3(bank.cx, floorY + .084f * bank.fit, bank.cz)
                    }
                    i < 8 -> {
                        val side = if (i % 2 == 0) -1f else 1f
                        val x = room.centerX + side * room.spanX * .43f
                        Vector3(x, floorY + .06f, room.centerZ + room.spanZ * .43f * sin(i * 2.37f))
                    }
                    else -> {
                        val table = tables[(i - 8) % tables.size]
                        val p = table.center
                        val yaw = table.yawDeg * TAU / 360f
                        val rightX = cos(yaw)
                        val rightZ = -sin(yaw)
                        val forwardX = -rightZ
                        val forwardZ = rightX
                        val side = if (forwardX * p.x + forwardZ * p.z > 0f) -1f else 1f
                        val across = (((i - 8) * .381966f + .18f) % 1f - .5f) * table.width * .91f
                        val overhang = if (table.depth < .36f) .17f else 0f
                        val depth = side * (table.depth * .5f + overhang)
                        Vector3(p.x + across * rightX + depth * forwardX, p.y + .069f,
                            p.z + across * rightZ + depth * forwardZ)
                    }
                }
                glints[i].tc.setPosition(position)
            }
        }

        fun tick(dt: Float, force: Boolean = false) {
            val showMounds = frostLevel > 0f
            if (moundsVisible != showMounds) {
                moundsVisible = showMounds
                mounds.enabled = showMounds
            }
            val amount = frostLevel
            if (showMounds && amount != lastReveal) {
                lastReveal = amount
                for (i in banks.indices) {
                    val bank = banks[i]
                    bank.pose.setScaleVector(Poses.size(bank.fit * amount))
                }
                for (i in caps.indices) caps[i].pose.setScaleVector(Poses.size(amount))
            }
            val showBorder = shimmerLeft > 0f || frostLevel > 0f
            if (borderVisible != showBorder) {
                borderVisible = showBorder
                border.enabled = showBorder
            }
            if (!showBorder) return
            glintAccum += dt
            if (!force && glintAccum < TICK_30HZ) return
            glintAccum = 0f
            val shimmer = sin(shimmerLeft * TAU / 2.5f)
            val intensity = maxOf(amount, shimmer).coerceIn(0f, 1f)
            for (i in glints.indices) {
                if (!glintVisible[i]) continue
                val pulse = .5f + .5f * sin(time * 2.8f + i * 2.4f)
                val p = glints[i]
                p.tc.setScaleVector(Poses.size((.019f + .026f * pulse) * intensity))
                p.tc.setEulerAngles(Poses.tumble(i * 29f + time * 31f))
            }
        }

        fun clear() {
            for (cap in caps) cap.dispose()
            caps.clear()
        }
    }

    @MainThread
    private inner class FestiveGarlands {
        val group = root.child("festive_garlands")
        private val anchors = Array(3) { group.child("garland_anchor_$it") }
        private val sways = Array(3) { anchors[it].child("garland_sway_$it") }
        private val swayPoses = Array(3) { sways[it].transform() }
        private val swayRoll = FloatArray(3)
        private val flyAnchors = Array(2) { group.child("firefly_$it") }
        private val bulbs = Array(14) { i ->
            val parent = when {
                i < 6 -> sways[0]
                i < 9 -> sways[1]
                i < 12 -> sways[2]
                else -> flyAnchors[i - 12]
            }
            val color = when (i % 4) {
                0 -> FLUOR_GOLD
                1 -> FLUOR_RUBY
                2 -> FLUOR_EMERALD
                else -> FLUOR_CYAN
            }
            FluorescentHalo(parent, "bulb_$i", r, color, diamondCore = true, singleQuad = true)
        }
        private val fireflies = Array(flyAnchors.size) { i ->
            trajectory(120) { t ->
                val a = TAU * t + i * 2.4f
                Vector3(.15f * sin(a), .095f * sin(2f * a), .17f * cos(a))
            }
        }
        private var tickAccum = 0f

        init {
            // Single lightweight bar proxy per garland tier until decor_ceiling_garland.glb mounts (no 180-entity churn).
            val pine = r.pbr("#146443")
            for ((idx, tier) in sways.withIndex()) {
                val native = tier.part("garland_proxy", r.box, pine, 4.0f, .14f, .14f, y = .04f)
                mounts.add(r.mount(tier, native, "decor_ceiling_garland", delayMs = idx * 24L))
            }
            for (i in 0 until 12) {
                val t = if (i < 6) (i + .5f) / 6f else (i % 3 + .5f) / 3f
                bulbs[i].tc.setPosition(Vector3(4.20f * (t - .5f), swagY(t) - .035f, .095f))
            }
            layout()
            tick(0f, force = true)
        }

        // Three identical catenaries in the centre-pivoted, unscaled model space.
        private fun swagY(t: Float): Float {
            val u = (t * 3f % 1f) * 2f - 1f
            return .21f - .31f * (cosh(1f) - cosh(u)) / (cosh(1f) - 1f)
        }

        fun layout() {
            val effCeilingY = floorY + (ceilingY - floorY).coerceIn(2.25f, 3.15f)
            val width = room.frontSpan(frontWall)
            val midX = room.frontCenter(frontWall, width)
            val wall = frontWall?.takeIf { it.center.z in -5.2f..-1.5f }
            val hasCloseFrontWall = wall != null
            val wallZ = if (wall != null) wall.center.z + .14f else -3.85f
            val ratio = ((width - .16f) / 4.20f).coerceIn(.55f, 1.24f)
            val clearance = effCeilingY - .04f - (floorY + 2.12f)
            val maxScaleY = (clearance / .68f).coerceIn(.32f, 1f)
            // A low ceiling can leave less than the nominal minimum height. Allow 4 mm
            // for pitch and only roll when the outermost branches have room to swing.
            val safeScaleY = minOf(maxScaleY, clearance / .684f)
            val frontScaleY = minOf(ratio * .68f, safeScaleY)
            swayRoll[0] = if (clearance >= .704f * frontScaleY) .38f else 0f
            val frontY = effCeilingY - .04f - .34f * frontScaleY
            anchors[0].transform().apply {
                setPosition(Vector3(midX, frontY, wallZ))
                setQuaternion(yawRotation(0f))
                setScaleVector(Vector3(ratio, frontScaleY, ratio * .72f))
            }

            val maxSideSpan = (-.55f - wallZ).coerceAtLeast(2.35f)
            val nominalRatio = minOf(.72f, maxSideSpan / 4.20f).coerceIn(.56f, .72f)
            // The minimum span would cross the user plane in a shallow tracked room.
            val sideRatio = minOf(nominalRatio, (-.55f - wallZ) / 4.204f)
            val sideHalfSpan = 2.10f * sideRatio
            val limitY = if (hasCloseFrontWall) safeScaleY else (clearance - .03f) / .684f
            val sideScaleY = minOf(sideRatio * .64f, limitY)
            swayRoll[1] = if (clearance >= .704f * sideScaleY + .03f) .38f else 0f
            swayRoll[2] = swayRoll[1]
            val sideY = effCeilingY - .04f - .34f * sideScaleY
            val sideScale = Vector3(sideRatio, sideScaleY, sideRatio * .68f)
            val angle = if (hasCloseFrontWall) 90f else 32f
            val archRad = 32f * TAU / 360f
            val frontHalf = 2.10f * ratio
            val offsetX = if (hasCloseFrontWall) width * .48f else frontHalf + sideHalfSpan * cos(archRad) - .10f
            val centerZ = wallZ + if (hasCloseFrontWall) sideHalfSpan else sideHalfSpan * sin(archRad)
            val archY = maxOf(effCeilingY - .18f - .34f * sideScaleY, floorY + 2.15f + .34f * sideScaleY)
            for (i in 1..2) {
                val sign = if (i == 1) -1f else 1f
                anchors[i].transform().apply {
                    setPosition(Vector3(midX + sign * offsetX, if (hasCloseFrontWall) sideY else archY, centerZ))
                    setQuaternion(yawRotation(-sign * angle))
                    setScaleVector(sideScale)
                }
            }
            for (i in flyAnchors.indices) {
                val x = midX + (i - .5f) * width * .56f
                flyAnchors[i].transform().setPosition(Vector3(x, effCeilingY - .46f, wallZ + .35f + .13f * i))
            }
        }

        fun tick(dt: Float, force: Boolean = false) {
            tickAccum += dt
            if (!force && tickAccum < TICK_20HZ) return
            tickAccum = 0f
            for (i in swayPoses.indices) {
                val breeze = time * .86f + i * 2.1f
                swayPoses[i].setEulerAngles(Poses.tilt(1.2f * sin(breeze), swayRoll[i] * cos(breeze * .77f)))
            }
            for (i in bulbs.indices) {
                val bulb = bulbs[i]
                if (i >= 12) {
                    bulb.tc.setPosition(fireflies[i - 12].at(time * (.07f + .008f * (i - 12)) % 1f))
                    val pulse = .5f + .5f * sin(time * 2.3f + i * 2.4f)
                    bulb.setGlow(.028f, .09f + .04f * pulse, .45f + .28f * pulse, .22f + .16f * pulse)
                    continue
                }
                val phase = time * (2.7f + i % 4 * .42f) + i * 2.4f
                val sparkle = if (mode.auroraActive) .20f * (.5f + .5f * sin(phase * 2.37f)) else 0f
                val wave = (.5f + .5f * sin(phase) + sparkle).coerceAtMost(1f)
                bulb.setGlow(.056f, .19f + .10f * wave, 1f, .56f + .28f * wave)
            }
        }
    }

    private fun createBreath(): ColdBreath? {
        var attached: Entity? = null
        return runCatching {
            val anchor = stage.child("breath_camera", AnchorEntity(AnchorTarget.createCameraTarget()))
            attached = anchor
            checkNotNull(anchor.components[AnchorComponent::class.java]).apply {
                trackingMode = AnchorComponent.TrackingMode.CONTINUOUS
                positionOffset = Vector3.ZERO
            }
            ColdBreath(anchor)
        }.onFailure {
            runCatching { attached?.destroy() }
            Log.w("ChristmasScene", "Camera breath unavailable", it)
        }.getOrNull()
    }

    @MainThread
    private inner class ColdBreath(val anchor: Entity) {
        private val emitter = anchor.child("breath_emitter")
        // Keep only 2 smaller lower-edge puffs active per exhale so HMD center stays free of stereo overdraw.
        private val puffs = Array(4) { i ->
            LightPoint(emitter, "mist_$i", r.quad, r.mist(BREATH_MIST)).apply {
                tc.setEulerAngles(EulerAngles(0f, 0f, i * 53f))
            }
        }
        private val ages = FloatArray(puffs.size) { 1.4f }
        private val tracks = Array(puffs.size) { i ->
            val side = (if (i % 2 == 0) 1f else -1f) * (.04f + .012f * (i % 3))
            trajectory(48) { t ->
                val curl = sin(t * TAU * .5f)
                Vector3(side * (t + .25f * curl * sin(t * TAU + i)), .05f * t + .008f * curl * sin(i.toFloat()),
                    -.36f * (1f - (1f - t) * (1f - t)))
            }
        }
        private var active = false
        private var anchorVisible = true
        private var untilExhale = .55f
        private var next = 0
        private var fade = 0f
        private var tickAccum = 0f

        init {
            emitter.transform().setPosition(Vector3(0f, -.20f, -.44f))
            for (puff in puffs) puff.setVisible(false)
            anchorVisible = false
            anchor.enabled = false
        }

        private fun setAnchorVisible(show: Boolean) {
            if (anchorVisible == show) return
            anchorVisible = show
            anchor.enabled = show
        }

        fun setActive(enabled: Boolean) {
            if (active == enabled) return
            active = enabled
            if (enabled) {
                setAnchorVisible(true)
                untilExhale = .55f
            } else {
                for (i in ages.indices) if (ages[i] < 0f) ages[i] = 1.4f
            }
        }

        fun tick(dt: Float) {
            if (!active && !anchorVisible) return
            tickAccum += dt
            if (tickAccum < TICK_30HZ) return
            val step = tickAccum
            tickAccum = 0f
            fade = (fade + (if (active) step else -step) * 3f).coerceIn(0f, 1f)
            if (active) {
                untilExhale -= step
                if (untilExhale <= 0f) {
                    for (j in 0 until 2) {
                        ages[next] = -untilExhale - j * .14f - step
                        next = (next + 1) % puffs.size
                    }
                    untilExhale += 3.1f
                }
            }
            for (i in puffs.indices) {
                if (ages[i] >= 1.4f) continue
                ages[i] += step
                if (ages[i] < 0f) continue
                val puff = puffs[i]
                if (ages[i] >= 1.4f || fade <= 0f) {
                    ages[i] = 1.4f
                    puff.setVisible(false)
                    continue
                }
                val t = ages[i] / 1.4f
                puff.setVisible(true)
                puff.tc.setPosition(tracks[i].at(t))
                puff.tc.setScaleVector(Poses.size(lerp(.032f, .105f, t)))
                puff.setOpacity(.24f * fade * sin(t * TAU * .5f), .008f)
            }
            if (fade <= 0f) setAnchorVisible(false)
        }
    }

    @MainThread
    private inner class Sleigh {
        private val group = root.child("sleigh_flight").apply { enabled = false }
        private val team = group.child("santa_team")
        private val pose = team.transform()
        private var flying = false
        private val route = trajectory(360) { t ->
            val a = t * TAU
            Vector3(1.55f * cos(a), .11f * sin(2f * a), .85f * sin(a))
        }
        private val heading = Array(route.size) { i ->
            val a = i.toFloat() / route.lastIndex * TAU
            val yaw = atan2(-1.55f * sin(a), .85f * cos(a)) * 360f / TAU
            EulerAngles(-3f * cos(2f * a), yaw, 4f + 3f * cos(2f * a))
        }
        private val rigs = arrayOfNulls<ArticulatedRig>(2)
        private val deer = Array(2) { i ->
            val lead = team.child("lead_$i")
            val stride = lead.child("stride")
            val native = stride.child("native_reindeer")
            nativeCreature(native, r, "reindeer", modelSizes.getValue("prop_reindeer"), "#C98449")
            mounts.add(r.mount(stride, native, "prop_reindeer", onMounted = { model ->
                rigs[i] = ArticulatedRig(model, "reindeer")
            }))
            val x = if (i == 0) -.19f else .19f
            lead.transform().apply {
                setScaleVector(Poses.size(.58f))
                setPosition(Vector3(x, .04f, .81f))
            }
            team.part("harness_$i", r.box, r.unlitOpaque(GOLD), .012f, .012f, .52f, x, .22f, .48f)
            stride.transform()
        }
        private val drops = Array(8) { i ->
            val anchor = group.child("gift_$i")
            val point = LightPoint(anchor, "gift_star", r.diamond, r.unlitOpaque(GOLD), fadeable = false)
            Drop(anchor, point)
        }
        private var phase = .64f
        private var nextDrop = 0
        private var untilDrop = 0f
        private var dropAccum = .024f
        private val deerAccum = floatArrayOf(0f, .016f)
        private var lastRouteIndex = -1
        private val flutter = trajectory(60) { t ->
            Vector3(.10f * sin(t * 12f), -.085f - 1.55f * t * t, .072f * sin(t * 8f))
        }

        init {
            val sled = team.child("sleigh")
            sled.transform().setScaleVector(Poses.size(.78f))
            val fallback = sled.child("native_sleigh")
            nativeSleigh(fallback, r)
            mounts.add(r.mount(sled, fallback, "prop_santa_sleigh"))
            layout()
        }

        fun layout() {
            val effCeilingY = floorY + (ceilingY - floorY).coerceIn(2.25f, 3.15f)
            val wallZ = frontWall?.center?.z ?: room.floorMinZ
            val minZ = minOf(wallZ + .95f, -1.55f)
            val sleighZ = (-2.35f).coerceIn(minZ, -1.55f)
            group.transform().setPosition(Vector3(room.centerX, minOf(effCeilingY - .72f, floorY + 2.15f), sleighZ))
        }

        fun setFlying(active: Boolean) {
            if (flying == active) return
            flying = active
            group.enabled = active
            if (!active) {
                for (drop in drops) drop.hide()
            }
        }

        fun tick(dt: Float) {
            phase = (phase + dt / 13.6f) % 1f
            val index = (phase * route.lastIndex).roundToInt()
            if (index != lastRouteIndex) {
                lastRouteIndex = index
                pose.setPosition(route[index])
                pose.setEulerAngles(heading[index])
            }
            for (i in deer.indices) {
                deerAccum[i] += dt
                if (deerAccum[i] < TICK_30HZ) continue
                deerAccum[i] = 0f
                val beat = time * 8.5f + i * 1.7f
                deer[i].setPosition(Poses.lift(.044f * sin(beat)))
                deer[i].setEulerAngles(Poses.tilt(5f * cos(beat), 0f))
                val rig = rigs[i] ?: continue
                val left = 36f * sin(beat)
                val right = 36f * sin(beat + .48f)
                rig.legFl?.setEulerAngles(Poses.jointPitch(left))
                rig.legFr?.setEulerAngles(Poses.jointPitch(right))
                rig.legBl?.setEulerAngles(Poses.jointPitch(-left))
                rig.legBr?.setEulerAngles(Poses.jointPitch(-right))
                rig.head?.setEulerAngles(Poses.headPose(-7f + 6f * cos(beat), 8f * sin(beat * .4f), 0f))
                rig.tail?.setEulerAngles(Poses.jointPitchYaw(-9f, 24f * sin(beat * 1.6f)))
            }
            dropAccum += dt
            if (dropAccum < TICK_30HZ) return
            val step = dropAccum
            dropAccum = 0f
            untilDrop -= step
            if (untilDrop <= 0f) {
                val drop = drops[nextDrop]
                drop.anchor.setPosition(route[index])
                drop.age = 0f
                drop.point.setVisible(true)
                nextDrop = (nextDrop + 1) % drops.size
                untilDrop += .24f
            }
            for (i in drops.indices) drops[i].tick(step, i)
        }

        @MainThread
        private inner class Drop(holder: Entity, val point: LightPoint) {
            val anchor = holder.transform()
            var age = 2f

            init {
                hide()
            }

            fun hide() {
                age = 2f
                point.setVisible(false)
            }

            fun tick(dt: Float, i: Int) {
                if (age >= 2f) return
                age += dt
                if (age >= 2f) {
                    hide()
                    return
                }
                val u = age * .5f
                val scaleFade = (1f - u * u).coerceAtLeast(0f)
                point.tc.setPosition(flutter.at(u))
                point.tc.setScaleVector(Poses.size((.044f + .012f * sin(time * 9f + i)) * scaleFade))
                point.tc.setEulerAngles(Poses.tumble(time * 100f + i * 15f))
            }
        }
    }

    private companion object {
        const val TICK_30HZ = .032f
        const val TICK_20HZ = .050f
    }
}

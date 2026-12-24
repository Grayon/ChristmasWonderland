package com.genesislab.christmas.spatial

import android.os.SystemClock
import androidx.annotation.MainThread
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.model.AccessoryHostType
import com.genesislab.christmas.core.model.AttachedAccessory
import com.genesislab.christmas.core.model.ElementDef
import com.genesislab.christmas.core.model.PlacedRoomProp
import com.genesislab.christmas.core.model.RoomSnapshot
import com.genesislab.christmas.core.model.SpatialRole
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.room.ResolvedDrop
import com.genesislab.christmas.core.room.ceilingHeight
import com.genesislab.christmas.core.room.floorHeight
import com.genesislab.christmas.core.room.resolveFreeDrop
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Job
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

internal fun Vec3.spatial() = Vector3(x, y, z)

internal data class PropSnapTarget(
    val propId: Long, val elementId: String, val highlightPosition: Vector3, val radius: Float, val distance: Float,
)

internal fun resolveDropSurface(
    p: Vector3, role: SpatialRole, room: RoomSnapshot, meshSampler: ((Float, Float, Float) -> Float?)?,
): ResolvedDrop = room.resolveFreeDrop(Vec3(p.x, p.y, p.z), role, meshSampler)

@MainThread
internal class RoomWorldRenderer(
    stage: Entity,
    private val resources: SceneResourceRegistry,
    private val catalog: ChristmasCatalog,
    private val targets: MutableSet<Entity>,
    private val meshSampler: ((Float, Float, Float) -> Float?)? = null,
) {
    private val root = stage.child("room_decor")
    private val props = ArrayList<Prop>()
    private var snowCapActive = false
    private val sparks = SparkPool(root.child("room_sparks"), resources, 42, GOLD, ICE, GOLD, RUBY, MINT, AMBER, CREAM)
    private var time = 0f
    private val draggedProps = LinkedHashMap<Long, Prop>()
    private var lastRoom: RoomSnapshot? = null
    private var moveOrder = 0L
    private var externalPreviewActive = false
    fun draggedPropId(pointerId: Long) = draggedProps[pointerId]?.data?.propId
    fun draggedElementId(pointerId: Long) = draggedProps[pointerId]?.data?.elementId
    fun draggedPosition(pointerId: Long) = draggedProps[pointerId]?.location

    /** Returns held-scale (visualSpanMeters, visualHeightMeters, isBottomPivot) for size-aware gaze pull framing. */
    fun visualMetrics(propId: Long): Triple<Float, Float, Boolean>? {
        val prop = props.find { it.data.propId == propId } ?: return null
        val heldScale = prop.heldDisplayScale
        return Triple(prop.size.span * heldScale, prop.size.h * heldScale, prop.size.pivot == Pivot.BOTTOM_CENTER)
    }

    fun previewExternalDrop(worldPos: Vector3, role: SpatialRole, room: RoomSnapshot, modelName: String? = null) {
        if (role == SpatialRole.INGREDIENT || role == SpatialRole.ROOM_ATMOSPHERE) {
            hideExternalDropPreview()
            return
        }
        externalPreviewActive = true
        if (!reticleVisible) {
            reticleVisible = true
            reticle.enabled = true
        }
        val drop = resolveDropSurface(worldPos, role, room, meshSampler)
        val p = drop.position
        val w = modelName?.let { modelSizes[it]?.w } ?: .36f
        val scale = (w / .36f).coerceIn(.55f, 2.2f)
        reticlePose.setScaleVector(Vector3(scale, scale, scale))
        if (role == SpatialRole.WALL_DECOR) {
            val yaw = if (drop.yawDeg.isFinite()) drop.yawDeg else 0f
            reticlePose.setEulerAngles(EulerAngles(90f, yaw, 0f))
            reticlePose.setPosition(p.spatial())
        } else {
            reticlePose.setQuaternion(Poses.yaw(0f))
            reticlePose.setPosition(Vector3(p.x, p.y + .014f, p.z))
        }
    }

    fun hideExternalDropPreview() {
        if (!externalPreviewActive) return
        externalPreviewActive = false
        if (draggedProps.isEmpty() && reticleVisible) {
            reticleVisible = false
            reticle.enabled = false
        }
    }

    fun releaseSpeedMps(pointerId: Long): Float {
        val prop = draggedProps[pointerId] ?: return 0f
        val now = SystemClock.uptimeMillis()
        if (now - prop.lastDragMs > 240L) return 0f
        val curSpeed = sqrt(prop.throwVx * prop.throwVx + prop.throwVy * prop.throwVy + prop.throwVz * prop.throwVz)
        val peakSpeed = sqrt(prop.peakVx * prop.peakVx + prop.peakVy * prop.peakVy + prop.peakVz * prop.peakVz)
        return if (now - prop.peakTimeMs <= 160L && peakSpeed > curSpeed) peakSpeed else curSpeed
    }

    fun predictDragDropWorld(pointerId: Long, room: RoomSnapshot): Vector3? {
        val prop = draggedProps[pointerId] ?: return null
        val now = SystemClock.uptimeMillis()
        val curSpeed = sqrt(prop.throwVx * prop.throwVx + prop.throwVy * prop.throwVy + prop.throwVz * prop.throwVz)
        val peakSpeed = sqrt(prop.peakVx * prop.peakVx + prop.peakVy * prop.peakVy + prop.peakVz * prop.peakVz)
        val usePeak = now - prop.peakTimeMs <= 160L && peakSpeed > curSpeed
        val vx = if (usePeak) prop.peakVx else prop.throwVx
        val vy = if (usePeak) prop.peakVy else prop.throwVy
        val vz = if (usePeak) prop.peakVz else prop.throwVz
        val speed = if (usePeak) peakSpeed else curSpeed
        val fresh = now - prop.lastDragMs <= 240L
        val loc = prop.location
        if (fresh && speed >= .55f) {
            val flightTime = (.38f + speed * .12f).coerceIn(.35f, .85f)
            val floor = room.floorHeight()
            val ceiling = room.ceilingHeight(floor)
            return Vector3(
                (loc.x + vx * flightTime).coerceIn(-6.5f, 6.5f),
                (loc.y + vy * flightTime * .35f).coerceIn(floor, ceiling - .15f),
                (loc.z + vz * flightTime).coerceIn(-6.5f, 6.5f),
            )
        }
        return loc
    }

    fun probe(probe: TargetProbe) {
        val reach = if (probe.gaze) .22f else .16f
        for (i in props.indices) {
            val prop = props[i]
            // Protect newly synthesized props while flying out from the workbench so hands don't snag them mid-launch.
            if (prop.pointer != null || prop.inFlight) continue
            val p = prop.location
            val dy = if (prop.size.pivot == Pivot.BOTTOM_CENTER) prop.size.h * prop.scale * .5f else 0f
            probe.consider(prop.hit, p.x, p.y + dy, p.z, reach, prop.size.span * prop.scale * .56f)
        }
    }

    private val reticle = root.child("drop_reticle").apply { enabled = false }
    private val reticlePose = reticle.transform()
    private var reticleVisible = false
    private val snapHalo = root.child("accessory_snap_halo").apply { enabled = false }
    private val snapPose = snapHalo.transform()
    private var snapVisible = false
    private var snapScale = 0f
    private val furnitureAccessoriesGroup = root.child("furniture_accessories")
    private val furnitureAccessories = ArrayList<MountedAccessory>()
    private val branchAngles = floatArrayOf(-52f, 38f, -12f, 68f, -72f, 14f, -34f, 52f)
    private val hookXs = floatArrayOf(-.35f, -.12f, .12f, .35f)

    init {
        reticle.part("reticle_ring", resources.torus(.20f, .014f), resources.unlitOpaque(FLUOR_GOLD))
        reticle.part("reticle_inner", resources.torus(.13f, .008f), resources.unlitOpaque("#FFFDF0"))
        LightPoint(reticle, "bloom", resources.floorQuad, resources.bloom(FLUOR_GOLD, .90f)).apply {
            tc.setScaleVector(Poses.size(.70f))
            setOpacity(1f)
        }
        snapHalo.part("snap_ring", resources.torus(.34f, .018f), resources.unlitOpaque(FLUOR_GOLD))
        snapHalo.part("snap_inner", resources.torus(.24f, .010f), resources.unlitOpaque("#FFFDF0"))
        LightPoint(snapHalo, "snap_glow", resources.floorQuad, resources.bloom(FLUOR_GOLD, .95f)).apply {
            tc.setScaleVector(Poses.size(1.12f))
            setOpacity(1f)
        }
    }

    fun setSnapHighlight(position: Vector3?, radius: Float = .35f) {
        val show = position != null
        if (snapVisible != show) {
            snapVisible = show
            snapHalo.enabled = show
        }
        snapScale = if (position == null) 0f else radius / .34f
        if (position != null) {
            snapPose.setPosition(position)
            pulseHighlight()
        }
    }

    private fun pulseHighlight() {
        snapPose.setScaleVector(Poses.size(snapScale * (1f + .045f * sin(time * 6f))))
    }

    fun beginDrag(pointerId: Long, propId: Long, room: RoomSnapshot): Boolean {
        val prop = props.find { it.data.propId == propId } ?: return false
        if (prop.inFlight || prop.pointer != null || pointerId in draggedProps) return false
        prop.path = null
        prop.inFlight = false
        prop.resetThrowState()
        prop.lastDragMs = SystemClock.uptimeMillis()
        draggedProps[pointerId] = prop
        prop.pointer = pointerId
        if (!reticleVisible) {
            reticleVisible = true
            reticle.enabled = true
        }
        preview(prop, room)
        return true
    }

    fun drag(
        pointerId: Long, delta: Vector3, room: RoomSnapshot, reeling: Boolean = false, minFloorY: Float = Float.NaN,
    ) {
        val prop = draggedProps[pointerId] ?: return
        val now = SystemClock.uptimeMillis()
        val dtSec = (now - prop.lastDragMs).coerceIn(8L, 80L) / 1000f
        prop.lastDragMs = now
        val roomFloor = room.floorHeight()
        val floor = if (minFloorY.isFinite()) minOf(roomFloor, minFloorY) else roomFloor
        val ceiling = room.ceilingHeight(roomFloor)
        val p = prop.location
        val next = Vector3((p.x + delta.x).coerceIn(-8f, 8f),
            (p.y + delta.y).coerceIn(floor, ceiling - .15f), (p.z + delta.z).coerceIn(-8f, 8f))
        if (reeling) {
            prop.throwVx = 0f
            prop.throwVy = 0f
            prop.throwVz = 0f
            prop.peakVx = 0f
            prop.peakVy = 0f
            prop.peakVz = 0f
            prop.peakTimeMs = 0L
        } else {
            prop.throwVx = lerp(prop.throwVx, (next.x - p.x) / dtSec, .40f)
            prop.throwVy = lerp(prop.throwVy, (next.y - p.y) / dtSec, .40f)
            prop.throwVz = lerp(prop.throwVz, (next.z - p.z) / dtSec, .40f)
            var speed = sqrt(prop.throwVx * prop.throwVx + prop.throwVy * prop.throwVy + prop.throwVz * prop.throwVz)
            if (speed > 6.5f) {
                val limit = 6.5f / speed
                prop.throwVx *= limit
                prop.throwVy *= limit
                prop.throwVz *= limit
                speed = 6.5f
            }
            val peakSpeed = sqrt(prop.peakVx * prop.peakVx + prop.peakVy * prop.peakVy + prop.peakVz * prop.peakVz)
            if (speed >= peakSpeed || now - prop.peakTimeMs > 140L) {
                prop.peakVx = prop.throwVx
                prop.peakVy = prop.throwVy
                prop.peakVz = prop.throwVz
                prop.peakTimeMs = now
            }
        }
        prop.location = next
        prop.base.setPosition(prop.location)
        preview(prop, room)
    }

    private fun preview(prop: Prop, room: RoomSnapshot) {
        lastRoom = room
        prop.order = ++moveOrder
        val drop = resolveDropSurface(prop.location, prop.data.role, room, meshSampler)
        val p = drop.position
        val scale = (prop.size.w * prop.scale / .36f).coerceAtLeast(.55f)
        reticlePose.setScaleVector(Vector3(scale, scale, scale))
        if (prop.data.role == SpatialRole.WALL_DECOR) {
            val yaw = if (drop.yawDeg.isFinite()) drop.yawDeg else prop.yaw
            reticlePose.setEulerAngles(EulerAngles(90f, yaw, 0f))
            reticlePose.setPosition(p.spatial())
        } else {
            reticlePose.setQuaternion(Poses.yaw(0f))
            reticlePose.setPosition(Vector3(p.x, p.y + .014f, p.z))
        }
    }

    private fun stopDrag(pointerId: Long): Prop? {
        val prop = draggedProps.remove(pointerId) ?: return null
        prop.pointer = null
        val latest = draggedProps.values.maxByOrNull { it.order }
        if (latest != null) lastRoom?.let { preview(latest, it) }
        else {
            reticleVisible = false
            reticle.enabled = false
        }
        return prop
    }

    fun endDrag(pointerId: Long, room: RoomSnapshot): Pair<Long, ResolvedDrop>? {
        val prop = stopDrag(pointerId) ?: return null
        val now = SystemClock.uptimeMillis()
        val curSpeed = sqrt(prop.throwVx * prop.throwVx + prop.throwVy * prop.throwVy + prop.throwVz * prop.throwVz)
        val peakSpeed = sqrt(prop.peakVx * prop.peakVx + prop.peakVy * prop.peakVy + prop.peakVz * prop.peakVz)
        val usePeak = now - prop.peakTimeMs <= 160L && peakSpeed > curSpeed
        val vx = if (usePeak) prop.peakVx else prop.throwVx
        val vy = if (usePeak) prop.peakVy else prop.throwVy
        val vz = if (usePeak) prop.peakVz else prop.throwVz
        val speed = if (usePeak) peakSpeed else curSpeed
        val fresh = now - prop.lastDragMs <= 240L
        if (fresh && speed >= 0.55f) {
            val flightTime = (0.38f + speed * 0.12f).coerceIn(0.35f, 0.85f)
            val floor = room.floorHeight()
            val ceiling = room.ceilingHeight(floor)
            val loc = prop.location
            val predicted = Vector3(
                (loc.x + vx * flightTime).coerceIn(-6.5f, 6.5f),
                (loc.y + vy * flightTime * 0.35f).coerceIn(floor, ceiling - .15f),
                (loc.z + vz * flightTime).coerceIn(-6.5f, 6.5f),
            )
            prop.pendingThrowArc = (0.18f + speed * 0.08f).coerceIn(0.20f, 0.65f)
            prop.pendingThrowDuration = flightTime
            return prop.data.propId to resolveDropSurface(predicted, prop.data.role, room, meshSampler)
        }
        prop.resetThrowState()
        return prop.data.propId to resolveDropSurface(prop.location, prop.data.role, room, meshSampler)
    }

    fun cancelDrag(pointerId: Long) {
        val prop = stopDrag(pointerId) ?: return
        prop.resetThrowState()
        prop.animate(prop.location, prop.scale, .35f, 0f)
    }

    fun snapBack(propId: Long) {
        val prop = props.find { it.data.propId == propId } ?: return
        val arc = prop.pendingThrowArc
        val duration = if (prop.pendingThrowDuration > 0f) prop.pendingThrowDuration else .35f
        prop.resetThrowState()
        prop.animate(prop.location, prop.scale, duration, arc)
    }

    fun findNearestAccessoryHost(worldPos: Vector3, excludePropId: Long? = null,
                                 maxDistance: Float = .88f): PropSnapTarget? {
        var best: Prop? = null
        var distance = maxDistance
        for (p in props) {
            if (p.data.propId == excludePropId) continue
            val offset = when (p.data.elementId) {
                "xmas_tree", "glowing_tree" -> p.size.h * .52f
                "fireplace" -> .72f
                "santa_sleigh" -> .45f
                else -> continue
            }
            val dx = worldPos.x - p.location.x
            val dy = worldPos.y - p.location.y - offset * p.scale
            val dz = worldPos.z - p.location.z
            if (abs(dz) > 1.85f) continue
            val dzw = dz * .35f
            val d = sqrt(dx * dx + dy * dy + dzw * dzw)
            if (d <= distance) {
                distance = d
                best = p
            }
        }
        val host = best ?: return null
        val id = host.data.elementId
        val loc = host.location
        val y = loc.y + .014f + if (id == "fireplace") .8f * host.scale else 0f
        val radius = if (id == "xmas_tree" || id == "glowing_tree") .60f else .50f
        return PropSnapTarget(host.data.propId, id, Vector3(loc.x, y, loc.z), radius, distance)
    }

    @MainThread
    private interface PropEffect {
        fun tick(dt: Float, flash: Float)
    }

    // Bake once per scene. Only the local emitter origin varies between prop instances.
    private val steamTracks = Array(2) { kind ->
        val rise = if (kind == 0) .17f else .22f
        Array(3) { i ->
            trajectory(60) { t ->
                val a = t * TAU * 1.15f + i * 2.4f
                val spread = .006f + .021f * t
                Vector3(spread * sin(a) + .016f * t, rise * t, spread * .65f * cos(a))
            }
        }
    }

    @MainThread
    private inner class Steam(visual: Entity, size: ModelSize, house: Boolean) : PropEffect {
        private val emitter = visual.child("warm_steam")
        private val puffs = Array(3) { LightPoint(emitter, "steam_$it", resources.crossedQuad, resources.mist(CREAM)) }
        private val paths = steamTracks[if (house) 1 else 0]
        private val start = if (house) .038f else .034f
        private val end = if (house) .108f else .096f
        private val opacity = if (house) .46f else .42f
        private var tickAccum = TICK_20HZ

        init {
            val origin = if (house) Vector3(-size.w * .24f, size.h * .88f, -size.d * .17f)
                else Vector3(0f, size.h * .95f, 0f)
            emitter.transform().setPosition(origin)
        }

        override fun tick(dt: Float, flash: Float) {
            tickAccum += dt
            if (tickAccum < TICK_20HZ) return
            tickAccum = 0f
            for (i in puffs.indices) {
                val t = (time * .65f + i / 3f) % 1f
                val puff = puffs[i]
                puff.tc.setPosition(paths[i].at(t))
                puff.tc.setScaleVector(Poses.size(lerp(start, end, t)))
                puff.setOpacity(opacity * sin(t * TAU * .5f), .01f)
            }
        }
    }

    private val smokeTracks = Array(2) { i ->
        trajectory(48) { t ->
            val curl = t * TAU * 1.12f + i * 2.8f
            Vector3((i - .5f) * .11f * (1f - .55f * t) + (.018f + .036f * t) * sin(curl),
                .22f + .34f * t, -.015f - .05f * t + .018f * cos(curl))
        }
    }

    private val emberTracks = Array(5) { i ->
        val x = -.18f + .36f * i / 4f
        val rise = .45f + .36f * ((i * 3) % 5) / 4f
        trajectory(64) { t ->
            val a = t * TAU * (1.1f + .13f * i) + i * 2.4f
            val radius = (.014f + .043f * t) * t
            Vector3(x * (1f - .28f * t) + radius * sin(a), rise * t,
                .05f + .23f * smooth((t * 2.4f).coerceAtMost(1f)) + radius * cos(a))
        }
    }

    @MainThread
    private inner class Wick(parent: Entity, index: Int, x: Float, y: Float, z: Float, spinning: Boolean = false) {
        private val anchor = parent.child("wick_$index")
        private val tongue = LightPoint(anchor, "tongue", resources.bottomCrossedQuad, resources.flameMat("#FFE89A"))
        private val halo = LightPoint(anchor, "halo", if (spinning) resources.crossedQuad else resources.quad,
            resources.bloom("#FF9A3C"))
        private val wick = if (spinning) index + 4 else index
        private val fps = 9.5f + .5f * (index % 2)
        private val offset = wick * 2
        private val phase = wick * 2.4f
        private val frequency = TAU * (6.15f + .86f * index)
        private var tickAccum = (index % 2) * .050f

        init {
            anchor.transform().setPosition(Vector3(x, y, z))
            halo.tc.setPosition(Poses.lift(.024f))
        }

        fun tick(dt: Float, flash: Float) {
            tickAccum += dt
            val init = dt == 0f
            if (!init && flash <= .05f && tickAccum < TICK_10HZ) return
            if (!init) tickAccum = 0f
            val frames = resources.candleFrames
            val flipbook = frames != null
            if (frames != null) tongue.setMaterial(frames[((time * fps).toInt() + offset) % frames.size])
            val a = time * frequency + phase
            val flicker = .67f * sin(a) + .33f * cos(a * .43f + phase)
            val baseW = if (flipbook) .032f else .022f
            val baseH = if (flipbook) .058f else .049f
            val height = baseH + .005f * flicker + .015f * flash
            tongue.tc.setScaleVector(Poses.flameScale(baseW - .002f * flicker, height))
            tongue.tc.setEulerAngles(Poses.flameTilt(
                (if (flipbook) 3f else 4f) * cos(a * .32f),
                (if (flipbook) 5f else 7f) * sin(a * .26f) + 1.8f * flicker,
            ))
            tongue.setOpacity(if (flipbook) .90f + .06f * flicker + .04f * flash
                else .76f + .09f * flicker + .15f * flash, .01f)
            halo.tc.setScaleVector(Poses.size(.119f + .014f * flicker + .064f * flash))
            halo.setOpacity(.29f + .045f * flicker + .18f * flash, .01f)
        }
    }

    @MainThread
    private inner class FlameSheet(
        parent: Entity, index: Int, x: Float, y: Float, z: Float, yaw: Float,
        private val width: Float, private val height: Float, private val fps: Float,
        private val offset: Int, private val innerGlow: Boolean = false, crossed: Boolean = false,
    ) {
        private val phase = index * 2.39996f
        private val anchor = parent.child("flame_sheet_$index")
        private val point = LightPoint(anchor, "flame",
            if (crossed) resources.bottomCrossedQuad else resources.bottomQuad,
            resources.flameMat(if (innerGlow) "#FFBA55" else "#FF8A24"))
        // Stagger across the 12 Hz period (~83ms / 4 ≈ 21ms) so at most 1 sheet swaps per frame.
        private var tickAccum = (index % 4) * .021f

        init {
            // Keep the firebox yaw on the anchor so local sway never overwrites it.
            anchor.transform().apply {
                setPosition(Vector3(x, y, z))
                setQuaternion(Poses.yaw(yaw))
            }
        }

        fun tick(dt: Float, flash: Float, wave: Float) {
            tickAccum += dt
            val init = dt == 0f
            if (!init && flash <= .05f && tickAccum < TICK_12HZ) return
            if (!init) tickAccum = 0f
            val frames = if (innerGlow) resources.hearthGlowFrames else resources.hearthBodyFrames
            if (frames != null) point.setMaterial(frames[((time * fps).toInt() + offset) and 15])
            val a = time * (fps * .28f) + phase
            val breath = .66f * sin(a) + .34f * cos(1.67f * a + phase)
            val sway = 4f * sin(.71f * a) + 2f * cos(1.23f * a + phase)
            point.tc.setEulerAngles(Poses.flameTilt(2f * cos(.54f * a), sway))
            point.tc.setScaleVector(Poses.flameScale(
                width * (1f - .05f * breath + .16f * flash),
                height * (1f + .07f * breath + .25f * flash),
            ))
            point.setOpacity(if (innerGlow) .52f + .18f * wave
                else lerp(.94f + .04f * breath, 1f, flash), .01f)
        }
    }

    @MainThread
    private inner class DynamicFireplaceFire(visual: Entity) : PropEffect {
        private val fireRoot = visual.child("fire_root")
        // 14 total trans/add draws: 3 criss-crossed hero flames + 1 inner glow + 2 smoke + 2 base glows + 1 reflection + 5 embers.
        private val sheets = arrayOf(
            FlameSheet(fireRoot, 0, -.105f, .002f, .028f, -18f, .29f, .33f, 10.5f, 0, crossed = true),
            FlameSheet(fireRoot, 1, .000f, .010f, .048f, 3f, .37f, .41f, 11.5f, 5, crossed = true),
            FlameSheet(fireRoot, 2, .105f, .004f, .024f, 20f, .28f, .31f, 10.0f, 10, crossed = true),
            FlameSheet(fireRoot, 3, .002f, .006f, .062f, -4f, .27f, .31f, 9.5f, 3, innerGlow = true),
        )
        private val smoke = Array(smokeTracks.size) { i ->
            LightPoint(fireRoot, "smoke_$i", resources.quad, resources.mist("#5A4A42"))
        }
        private val smokePhases = floatArrayOf(0f, .50f)
        private val glow = fireRoot.child("ember_bed")
        private val hot = LightPoint(glow, "hot_core", resources.quad, resources.bloom("#FFE68A"))
        private val fire = LightPoint(glow, "orange_fire", resources.quad, resources.bloom("#FF881E"))
        private val reflection = LightPoint(visual, "reflection", resources.floorQuad, resources.bloom("#FF6E1A"))
        private val embers = Array(emberTracks.size) { i ->
            val tint = when (i % 3) {
                0 -> "#FFE082"
                1 -> "#FF8B24"
                else -> "#FF5210"
            }
            LightPoint(fireRoot, "ember_$i", resources.quad, resources.bloom(tint))
        }
        // Lightweight opaque flame-tip crystals on the 4 mantel candles: zero transparent overdraw, zero material swaps.
        private val mantelTips = arrayOf(
            mantelTip(visual, 0, -.398f, .988f, -.060f),
            mantelTip(visual, 1, -.303f, .900f, .012f),
            mantelTip(visual, 2, .393f, .994f, -.041f),
            mantelTip(visual, 3, .302f, .910f, .019f),
        )
        private var glowAccum = TICK_20HZ
        private var smokeAccum = TICK_10HZ
        private var emberAccum = TICK_30HZ
        private var tipAccum = TICK_10HZ

        private fun mantelTip(parent: Entity, index: Int, x: Float, y: Float, z: Float) =
            LightPoint(parent, "mantel_tip_$index", resources.diamond, resources.unlitOpaque("#FFE694"),
                fadeable = false).apply {
                tc.setPosition(Vector3(x, y, z))
                tc.setScaleVector(Poses.flameScale(.020f, .042f))
            }

        init {
            fireRoot.transform().setPosition(Vector3(0f, .20f, .04f))
            glow.transform().setPosition(Vector3(0f, .040f, .071f))
            reflection.tc.setPosition(Vector3(0f, .009f, .55f))
            reflection.tc.setScaleVector(Vector3(1.15f, 1f, .85f))
        }

        override fun tick(dt: Float, flash: Float) {
            val wave = (.5f + .5f * hearthFlicker(time) + flash * .38f).coerceIn(0f, 1f)
            for (i in sheets.indices) sheets[i].tick(dt, flash, wave)

            glowAccum += dt
            if (flash > .05f || glowAccum >= TICK_20HZ) {
                glowAccum = 0f
                val slow = .72f * wave + .14f * (1f + sin(time * 5.3f))
                hot.tc.setScaleVector(Poses.flameScale(.23f + .08f * wave, .095f + .03f * wave))
                hot.setOpacity(.34f + .22f * wave, .008f)
                fire.tc.setScaleVector(Poses.flameScale(.36f + .08f * wave, .145f + .05f * wave))
                fire.setOpacity(.38f + .19f * wave, .008f)
                reflection.setOpacity(.42f + .32f * slow, .008f)
            }

            smokeAccum += dt
            if (smokeAccum >= TICK_10HZ) {
                smokeAccum = 0f
                val frames = resources.smokeFrames
                for (i in smoke.indices) {
                    val t = (time * .43f + smokePhases[i]) % 1f
                    val point = smoke[i]
                    val fps = 3.5f + .5f * i
                    if (frames != null) point.setMaterial(frames[((time * fps).toInt() + i) and 3])
                    point.tc.setPosition(smokeTracks[i].at(t))
                    point.tc.setScaleVector(Poses.size(.13f + .16f * t))
                    point.setOpacity((.18f + .05f * i) * sin(t * TAU * .5f), .01f)
                }
            }

            emberAccum += dt
            if (emberAccum >= TICK_30HZ) {
                emberAccum = 0f
                for (i in embers.indices) {
                    val t = (time * (.72f + (i % 5) * .085f) + i * .618034f) % 1f
                    val point = embers[i]
                    val spark = .5f + .5f * sin(time * (15f + i) + i * 1.74f)
                    point.tc.setPosition(emberTracks[i].at(t))
                    point.tc.setScaleVector(Poses.size(.018f + .020f * spark))
                    point.setOpacity((t * 12f).coerceAtMost(1f) * (1f - t * t) * (.56f + .44f * spark), .01f)
                }
            }

            tipAccum += dt
            if (tipAccum >= TICK_10HZ) {
                tipAccum = 0f
                for (i in mantelTips.indices) {
                    val sway = sin(time * (6.2f + i * .7f) + i * 2.1f)
                    mantelTips[i].tc.setScaleVector(Poses.flameScale(.020f, .042f + .007f * sway + .010f * flash))
                }
            }
        }
    }

    @MainThread
    private inner class TreeLights(visual: Entity, size: ModelSize) : PropEffect {
        // 12 total draws: 1 star topper (opaque core + bloom halo) + 10 single-quad glowing bulbs.
        private val topper = FluorescentHalo(visual, "star_halo", resources, FLUOR_GOLD, "#FFF7C2",
            diamondCore = true, singleQuad = true)
        private val bulbs = Array(10) { i ->
            val t = i / 9f
            val radius = lerp(.56f, .15f, t)
            val angle = t * TAU * 2.5f
            val color = when (i % 4) {
                0 -> FLUOR_GOLD
                1 -> FLUOR_RUBY
                2 -> FLUOR_CYAN
                else -> FLUOR_EMERALD
            }
            LightPoint(visual, "tree_light_$i", resources.quad, resources.bloom(color)).apply {
                tc.setPosition(Vector3(radius * sin(angle), lerp(.34f, 1.74f, t), radius * cos(angle)))
            }
        }
        private var tickAccum = TICK_18HZ

        init {
            topper.tc.setPosition(Vector3(0f, size.h * .97f, .01f))
        }

        override fun tick(dt: Float, flash: Float) {
            tickAccum += dt
            if (flash <= .05f && tickAccum < TICK_18HZ) return
            tickAccum = 0f
            val pulse = (.5f + .5f * sin(time * 3.2f) + flash).coerceAtMost(1f)
            topper.tc.setEulerAngles(Poses.tumble(time * 42f))
            topper.setGlow(.16f + .06f * pulse, .58f + .22f * pulse, 1f, .60f + .25f * pulse)
            for (i in bulbs.indices) {
                val wave = (.5f + .5f * sin(time * (2.8f + i % 5 * .34f) + i * 2.4f) + flash).coerceAtMost(1f)
                val bulb = bulbs[i]
                bulb.tc.setScaleVector(Poses.size(.20f + .11f * wave))
                bulb.setOpacity(.64f + .32f * wave, .01f)
            }
        }
    }

    @MainThread
    private inner class Candle(visual: Entity) : PropEffect {
        private val crimson = Wick(visual, 0, -.020f, .140f, -.008f, spinning = true)
        private val ivory = Wick(visual, 1, .026f, .096f, .016f, spinning = true)

        override fun tick(dt: Float, flash: Float) {
            crimson.tick(dt, flash)
            ivory.tick(dt, flash)
        }
    }

    @MainThread
    private inner class MountedAccessory(parent: Entity, var data: AttachedAccessory) {
        val holder = parent.child("accessory_${data.attachmentId}")
        private val load: Job = resources.mountAccessory(holder, data.accessoryElementId)

        fun place(pos: Vector3, scale: Float, pitch: Float = 0f, yaw: Float = 0f, roll: Float = 0f) {
            holder.transform().apply {
                setPosition(pos)
                setScaleVector(Poses.size(scale))
                setEulerAngles(EulerAngles(pitch, yaw, roll))
            }
        }

        fun placeOnFurniture() {
            val centered = data.accessoryElementId == "bell" || data.accessoryElementId == "ribbon"
            val p = data.position
            holder.transform().apply {
                setPosition(if (centered) Vector3(p.x, p.y + .055f, p.z) else p.spatial())
                setQuaternion(yawRotation(data.yawDeg))
                setScaleVector(Poses.size(if (centered) 1.55f else .95f))
            }
        }

        fun dispose() {
            load.cancel()
            holder.destroy()
        }
    }

    private fun syncAccessories(mounted: ArrayList<MountedAccessory>, attachments: List<AttachedAccessory>,
                                prop: Prop? = null) {
        val type = if (prop == null) AccessoryHostType.FURNITURE else AccessoryHostType.PROP
        val hostId = prop?.data?.propId?.toString()
        fun matches(a: AttachedAccessory) = a.hostType == type && (hostId == null || a.hostId == hostId)
        for (i in mounted.lastIndex downTo 0) {
            val old = mounted[i].data
            if (attachments.none { matches(it) && it.attachmentId == old.attachmentId &&
                    it.accessoryElementId == old.accessoryElementId }) {
                mounted.removeAt(i).dispose()
            }
        }
        for (a in attachments) {
            if (!matches(a)) continue
            val existing = mounted.find { it.data.attachmentId == a.attachmentId }
            if (existing?.data == a) continue
            val item = existing ?: MountedAccessory(prop?.visual ?: furnitureAccessoriesGroup, a).also { mounted.add(it) }
            item.data = a
            if (prop == null) item.placeOnFurniture() else prop.placeAccessory(item)
        }
    }

    @MainThread
    private inner class Prop(var data: PlacedRoomProp) {
        val accessories = ArrayList<MountedAccessory>()
        val hit = root.child("prop_${data.propId}")
        val base = hit.transform()
        val bounce = hit.child("bounce")
        val motion = bounce.transform()
        val turn = bounce.child("turn")
        val spin = turn.transform()
        lateinit var visual: Entity
        lateinit var size: ModelSize
        var load: Job? = null
        private var effect: PropEffect? = null
        // Keep the stored surface anchor unchanged. The visual and its hit box move together.
        private fun displayPosition(): Vector3 {
            val p = data.position
            val onTable = data.role == SpatialRole.TABLE_PROP && data.surfaceId != "floor_free" &&
                data.surfaceId != "room_mesh_free"
            return if (snowCapActive && onTable) Vector3(p.x, p.y + .055f, p.z) else p.spatial()
        }

        private val displayScale get() = if (data.role == SpatialRole.TABLE_PROP) data.scale * 1.18f else data.scale
        val heldDisplayScale: Float
            get() {
                val baseScale = displayScale
                val fullSpan = size.span * baseScale
                return if (fullSpan > .62f) baseScale * (.52f / fullSpan).coerceIn(.24f, 1f) else baseScale
            }
        var pointer: Long? = null
        var order = 0L
        var location = displayPosition()
        var yaw = data.yawDeg
        var startYaw = yaw
        var targetYaw = yawRotation(yaw)
        var scale = displayScale
        var startScale = scale
        var path: Array<Vector3>? = null
        var duration = 0f
        var elapsed = 0f
        private var turntableYaw = 0f
        private var spinRate = 0f
        private var tapTurn = 0f
        private var celebrating = 1f
        var upgraded = false
        var inFlight = false
        var throwVx = 0f
        var throwVy = 0f
        var throwVz = 0f
        var peakVx = 0f
        var peakVy = 0f
        var peakVz = 0f
        var peakTimeMs = 0L
        var lastDragMs = 0L
        var pendingThrowArc = 0f
        var pendingThrowDuration = 0f

        fun resetThrowState() {
            throwVx = 0f
            throwVy = 0f
            throwVz = 0f
            peakVx = 0f
            peakVy = 0f
            peakVz = 0f
            peakTimeMs = 0L
            pendingThrowArc = 0f
            pendingThrowDuration = 0f
        }

        init {
            base.setPosition(location)
            base.setQuaternion(targetYaw)
            base.setScaleVector(Vector3(scale, scale, scale))
            install()
            targets.add(hit)
        }

        fun install() {
            val def = catalog[data.elementId]
            spinRate = when (def.id) {
                "gift_box", "cocoa", "snow_globe", "candle", "candy_cane", "gingerbread_house" ->
                    16f + ((data.propId % 7L + 7L) % 7L).toFloat()
                "music_box" -> 38f
                else -> 0f
            }
            tapTurn = when (def.id) {
                "gift_box", "candy_cane" -> 360f
                "music_box" -> 720f
                else -> 0f
            }
            size = modelSizes.getValue(def.modelName)
            resources.attachInteractiveHitBox(hit, resources.boxShape(size), def.nameZh, "轻拍互动")
            visual = turn.child("visual_${data.elementId}")
            val fallback = visual.child("native_prop")
            nativeProp(fallback, def, size)
            load = resources.mount(visual, fallback, def.modelName)
            effect = when (def.id) {
                "cocoa", "gingerbread_house" -> Steam(visual, size, def.id == "gingerbread_house")
                "fireplace" -> {
                    resources.ensureFireFlipbooks(prioritizeHearth = true)
                    DynamicFireplaceFire(visual)
                }
                "glowing_tree" -> TreeLights(visual, size)
                "candle" -> {
                    resources.ensureFireFlipbooks(prioritizeHearth = false)
                    Candle(visual)
                }
                else -> null
            }
            effect?.tick(0f, 0f)
        }

        fun placeAccessory(item: MountedAccessory) {
            val slot = item.data.slotIndex
            val id = item.data.accessoryElementId
            val small = id == "santa_hat" || id == "stockings"
            when (data.elementId) {
                "xmas_tree", "glowing_tree" -> {
                    val i = slot.coerceIn(0, 7)
                    val t = i / 7f
                    val glowing = data.elementId == "glowing_tree"
                    val y = if (glowing) lerp(.56f, 1.66f, t) else lerp(.48f, 1.42f, t)
                    val r = if (glowing) lerp(.54f, .21f, t) else lerp(.47f, .17f, t)
                    val angle = branchAngles[i]
                    val rad = angle * TAU / 360f
                    val pos = Vector3(r * sin(rad), y, r * cos(rad))
                    when (id) {
                        "stockings" -> item.place(pos, .95f, 8f, angle)
                        "santa_hat" -> item.place(pos, .90f, -10f, angle, 10f)
                        else -> item.place(pos, 1.75f, yaw = angle)
                    }
                }
                "fireplace" -> {
                    val x = hookXs[slot.coerceIn(0, 3)]
                    when (id) {
                        "stockings" -> item.place(Vector3(x, .755f, .228f), .95f)
                        "santa_hat" -> item.place(Vector3(x * .65f, .80f, .08f), .82f, -5f, 0f, 10f)
                        else -> item.place(Vector3(x, .72f, .23f), 1.65f)
                    }
                }
                "santa_sleigh" -> {
                    val fit = if (small) .90f else 1.55f
                    when (slot.coerceIn(0, 2)) {
                        0 -> item.place(Vector3(-.34f, .44f, .15f), fit, yaw = -90f)
                        1 -> item.place(Vector3(.34f, .44f, .15f), fit, yaw = 90f)
                        else -> item.place(Vector3(0f, .50f, .56f), fit)
                    }
                }
                else -> item.place(Vector3(0f, size.h * .85f, size.d * .45f), if (small) .65f else 1.10f)
            }
        }

        private fun unload() {
            for (item in accessories) item.dispose()
            accessories.clear()
            load?.cancel()
            effect = null
        }

        fun dispose() {
            pointer?.let { stopDrag(it) }
            unload()
            targets.remove(hit)
            hit.destroy()
        }

        fun sync(next: PlacedRoomProp, capChanged: Boolean) {
            val old = data
            data = next
            if (old.elementId != next.elementId) {
                unload()
                visual.destroy()
                install()
                upgraded = true
                scale = displayScale
                base.setScaleVector(Vector3(scale, scale, scale))
                triggerPropInteraction(next.propId, next.elementId)
            }
            if (pointer != null) return
            if (capChanged && next.role == SpatialRole.TABLE_PROP) {
                val arc = pendingThrowArc
                val dur = if (pendingThrowDuration > 0f) pendingThrowDuration else .45f
                resetThrowState()
                animate(location, scale, dur, arc)
            } else if (old.surfaceId != next.surfaceId || old.position != next.position ||
                old.yawDeg != next.yawDeg || old.scale != next.scale || abs(scale - displayScale) > .005f) {
                val arc = pendingThrowArc
                val dur = if (pendingThrowDuration > 0f) pendingThrowDuration
                    else if (inFlight) (duration - elapsed).coerceAtLeast(.18f) else .45f
                resetThrowState()
                animate(location, scale, dur, arc)
            }
        }

        fun animate(from: Vector3, fromScale: Float, seconds: Float, height: Float) {
            location = from
            scale = fromScale
            startScale = scale
            startYaw = yaw
            targetYaw = yawRotation(data.yawDeg)
            elapsed = 0f
            duration = seconds
            path = flight(from, displayPosition(), height)
            base.setPosition(from)
            base.setScaleVector(Vector3(scale, scale, scale))
        }

        fun launch(origin: Vector3) {
            // An upgrade stays rooted at the existing tree, even when the event originated on the ring.
            if (upgraded || pointer != null) return
            inFlight = true
            val height = if (data.role == SpatialRole.FLOOR_LANDMARK) .55f else .36f
            animate(origin, .18f, .75f, height)
            val arc = checkNotNull(path)
            for (i in 1..12) {
                val t = i / 13f
                sparks.emit(arc.at(t), .055f, 1, style = Burst.TRAIL, delay = t * duration)
            }
        }

        private fun move(dt: Float) {
            val poses = path ?: return
            elapsed += dt
            val t = (elapsed / duration).coerceAtMost(1f)
            location = poses.at(t)
            yaw = startYaw + angleDelta(startYaw, data.yawDeg) * smooth(t)
            scale = lerp(startScale, displayScale, smooth(t))
            base.setPosition(location)
            base.setQuaternion(if (t == 1f) targetYaw else Poses.yaw(yaw))
            base.setScaleVector(Poses.size(scale))
            if (t == 1f) {
                path = null
                inFlight = false
                yaw = data.yawDeg
            }
        }

        fun celebrate() {
            // Keep the currently displayed angle even if a second tap interrupts the first.
            turntableYaw = (turntableYaw + tapTurn * smooth(celebrating)) % 360f
            celebrating = 0f
        }

        fun tick(dt: Float) {
            if (pointer == null) {
                move(dt)
            } else {
                val desired = heldDisplayScale
                if (abs(scale - desired) > .002f) {
                    scale = lerp(scale, desired, 1f - exp(-12f * dt))
                    base.setScaleVector(Poses.size(scale))
                }
            }
            val id = data.elementId
            effect?.tick(dt, 1f - celebrating)
            val active = celebrating < 1f
            if (active) celebrating = (celebrating + dt / .84f).coerceAtMost(1f)
            val t = celebrating
            if (spinRate > 0f) {
                turntableYaw = (turntableYaw + dt * spinRate) % 360f
                spin.setQuaternion(Poses.yaw(turntableYaw + if (active) tapTurn * smooth(t) else 0f))
            }
            if (!active) return
            val envelope = (1f - t) * sin(TAU * 2f * t)
            val hop = sin(t * TAU * .5f).coerceAtLeast(0f)
            when (id) {
                "gift_box", "candy_cane" -> {
                    motion.setPosition(Poses.lift(.17f * hop))
                    motion.setScaleVector(Poses.squash(-.14f * envelope))
                }
                "glowing_tree", "xmas_tree" -> {
                    motion.setEulerAngles(Poses.tilt(0f, envelope * 3.5f))
                }
                "music_box" -> {
                    motion.setPosition(Poses.lift(.026f * hop))
                }
                "fireplace", "candle" -> Unit
                else -> {
                    motion.setScaleVector(Poses.squash(.16f * envelope))
                    motion.setPosition(Poses.lift(.052f * hop))
                }
            }
        }
    }

    fun sync(items: List<PlacedRoomProp>, snowCapActive: Boolean, attachments: List<AttachedAccessory> = emptyList()) {
        val capChanged = this.snowCapActive != snowCapActive
        this.snowCapActive = snowCapActive
        if (items.isEmpty() && props.isNotEmpty()) resetEffects()
        for (i in props.lastIndex downTo 0) {
            val p = props[i]
            if (items.any { it.propId == p.data.propId }) continue
            p.dispose()
            props.removeAt(i)
        }
        for (item in items) {
            val existing = props.find { it.data.propId == item.propId }
            val prop = existing ?: Prop(item).also { props.add(it) }
            existing?.sync(item, capChanged)
            syncAccessories(prop.accessories, attachments, prop)
        }
        syncAccessories(furnitureAccessories, attachments)
    }

    fun idOf(entity: Entity) = props.find { it.hit.id == entity.id }?.data?.propId

    fun launch(propId: Long, origin: Vector3 = Vector3(0f, 1.24f, -.98f)) {
        props.find { it.data.propId == propId }?.launch(origin)
    }

    fun triggerPropInteraction(propId: Long, elementId: String) {
        val p = props.find { it.data.propId == propId } ?: return
        p.celebrate()
        val position = p.location
        val h = p.size.h * p.scale
        val anchored = if (p.data.role == SpatialRole.WALL_DECOR) 0f else h
        val top = Vector3(position.x, position.y + anchored, position.z)
        when (elementId) {
            "gift_box", "candy_cane" -> sparks.emit(top, .23f, 18, RUBY, GOLD)
            "xmas_tree", "glowing_tree" -> sparks.emit(top, p.size.w * .52f, 18, GOLD, MINT, Burst.SHOWER)
            "fireplace", "candle" -> {
                val fire = elementId == "fireplace"
                val yaw = p.data.yawDeg * TAU / 360f
                val flame = if (fire) Vector3(position.x + .22f * sin(yaw), position.y + .36f,
                    position.z + .22f * cos(yaw)) else top
                sparks.emit(flame, if (fire) .48f else .17f, 16, AMBER, GOLD, Burst.EMBERS)
            }
            "cocoa" -> sparks.emit(top, .19f, 6, CREAM, CREAM, Burst.STEAM)
            "music_box" -> sparks.emit(top, .26f, 12, GOLD, GOLD, Burst.NOTES)
            else -> {
                val accent = when (elementId) {
                    "stockings", "santa_sleigh" -> RUBY
                    "gingerbread_house" -> AMBER
                    "wreath" -> MINT
                    else -> ICE
                }
                sparks.emit(top, (p.size.span * .55f).coerceIn(.16f, .5f), 15, accent, GOLD)
            }
        }
    }

    fun celebratePlacement(propId: Long) {
        props.find { it.data.propId == propId }?.let { emitSparkBurst(it.location) }
    }

    fun celebrateAccessoryAttach(propId: Long) {
        val p = props.find { it.data.propId == propId } ?: return
        p.celebrate()
        val loc = p.location
        sparks.emit(Vector3(loc.x, loc.y + p.size.h * p.scale, loc.z), .42f, 12, GOLD, GOLD, Burst.SHOWER)
    }

    fun emitSparkBurst(position: Vector3) {
        sparks.emit(position, .25f, 16, GOLD, ICE)
    }

    fun shimmer() {
        for (p in props) sparks.emit(p.location, .22f, 3)
    }

    fun resetEffects() = sparks.reset()

    fun update(dt: Float) {
        time += dt
        if (snapScale > 0f) pulseHighlight()
        for (i in props.indices) props[i].tick(dt)
        sparks.update(dt)
    }

    fun clear() {
        for (prop in props) prop.dispose()
        props.clear()
        for (item in furnitureAccessories) item.dispose()
        furnitureAccessories.clear()
        root.destroy()
    }

    private fun nativeProp(parent: Entity, def: ElementDef, size: ModelSize) = with(resources) {
        val w = size.w
        val h = size.h
        val d = size.d
        val coat = pbr(def.accentHex)
        val trim = pbr(def.secondaryHex, emissive = true)
        when (def.id) {
            "xmas_tree", "glowing_tree" -> {
                parent.part("trunk", cylinder, pbr("#975130"), w * .16f, h * .28f, d * .16f, y = h * .14f)
                for (i in 0..2) {
                    val span = w * (1f - .21f * i)
                    parent.part("boughs_$i", cone, coat, span, h * .46f, span, y = h * (.35f + .18f * i))
                }
                parent.part("topper", diamond, unlitOpaque(GOLD), .13f * h, y = h * .935f)
            }
            "fireplace" -> {
                val brick = pbr("#9E4437")
                parent.part("back", box, pbr("#4B242A"), w, .76f, .06f, y = .38f, z = -.17f)
                parent.part("hearth", box, brick, w, .18f, d, y = .09f)
                parent.part("left_jamb", box, brick, .18f, .56f, d, x = -.41f, y = .46f)
                parent.part("right_jamb", box, brick, .18f, .56f, d, x = .41f, y = .46f)
                parent.part("mantel", box, trim, w, .09f, d, y = .755f)
                parent.part("coals", sphere, unlitOpaque("#FF5718"), .54f, .074f, .24f, y = .196f, z = .04f)
                parent.part("candle_left", cylinder, coat, .048f, .168f, .048f, -.398f, .884f, -.060f)
                parent.part("candle_inner_left", cylinder, trim, .044f, .080f, .044f, -.303f, .840f, .012f)
                parent.part("candle_right", cylinder, coat, .048f, .174f, .048f, .393f, .887f, -.041f)
                parent.part("candle_inner_right", cylinder, trim, .044f, .090f, .044f, .302f, .845f, .019f)
            }
            "santa_hat" -> nativeAccessory(parent, this, def.id)
            "santa_sleigh" -> nativeSleigh(parent, this)
            "wreath" -> {
                parent.part("holly", torus(w * .4f, w * .085f), coat, z = d / 2)
                    .transform().setEulerAngles(EulerAngles(90f, 0f, 0f))
                parent.part("bow", sphere, trim, .12f, y = -.21f, z = .12f)
            }
            "fairy_lights" -> for (i in 0..12) {
                val u = i / 12f
                parent.part("bulb_$i", sphere, if (i % 2 == 0) coat else trim, .046f,
                    x = (u - .5f) * (w - .05f), y = .11f * kotlin.math.cos(u * TAU), z = d / 2)
            }
            "ice_window", "stockings" -> {
                parent.part("trim", box, trim, w, .028f, d, y = h * .44f, z = d / 2)
                if (def.id == "ice_window") {
                    parent.part("frost", box, unlit(ICE, .18f), w, h, d, z = d / 2)
                    parent.part("snow", flake, unlitOpaque(ICE), w * .6f, z = d)
                } else for (i in -1..1) {
                    parent.part("stocking_${i + 1}", cylinder, coat, .13f, h * .89f, d, x = i * w * .32f, z = d / 2)
                }
            }
            "candle" -> {
                parent.part("crimson", cylinder, pbr("#B42038"), .050f, .145f, .050f, -.020f, .0725f, -.008f)
                parent.part("ivory", cylinder, pbr(CREAM), .043f, .096f, .043f, .025f, .048f, .016f)
            }
            "cocoa", "candy_cane", "snow_globe", "music_box" -> {
                parent.part("base", cylinder, coat, w * .85f, h * .64f, d, y = h * .32f)
                parent.part("rim", cylinder, trim, w * .91f, h * .09f, d, y = h * .64f)
                parent.part("crown", sphere, trim,
                    w * .48f, h * .36f, d * .48f, y = h * .82f)
            }
            else -> {
                parent.part("parcel", box, coat, w, h * .8f, d, y = h * .4f)
                parent.part("ribbon", box, trim, w * .18f, h * .82f, d * 1.01f, y = h * .41f)
                parent.part("cap", if (def.id == "gingerbread_house") cone else box, trim,
                    w, h * .21f, d, y = h * .895f)
            }
        }
    }

    private companion object {
        const val TICK_30HZ = .032f
        const val TICK_20HZ = .050f
        const val TICK_18HZ = .055f
        const val TICK_12HZ = .083f
        const val TICK_10HZ = .100f
    }
}

@MainThread
internal fun nativeSleigh(parent: Entity, r: SceneResourceRegistry) {
    parent.part("carriage", r.box, r.pbr("#C32742"), .66f, .32f, 1.09f, y = .32f)
    parent.part("sack", r.sphere, r.pbr(RUBY), .47f, .45f, .55f, y = .49f, z = -.18f)
    for (side in -1..1 step 2) parent.part("runner_${side + 1}", r.box, r.pbr(GOLD, true),
        .045f, .09f, 1.18f, x = side * .23f, y = .045f)
}

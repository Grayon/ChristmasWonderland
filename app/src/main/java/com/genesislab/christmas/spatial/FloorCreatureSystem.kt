package com.genesislab.christmas.spatial

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.MainThread
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.model.AccessoryHostType
import com.genesislab.christmas.core.model.AttachedAccessory
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.RoomCreatureState
import com.genesislab.christmas.core.model.SpatialRole
import com.genesislab.christmas.core.model.SurfaceCategory
import com.genesislab.christmas.core.model.Vec3
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Job
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Bind once per clone, looking up only species-relevant joints. The glTF nodes own their hinge translations and scales. */
@MainThread
internal class ArticulatedRig(modelRoot: Entity, species: String? = null) {
    private fun Entity.joint(name: String) = runCatching { findEntity(name) }.getOrNull()
    private fun Entity?.handle(): TransformComponent? =
        runCatching { this?.transform() }.getOrNull()

    private val quadruped = species == null || species == "reindeer" || species == "arctic_fox"
    private val bipedLegs = species == null || species == "christmas_elf" || species == "gingerbread_man"
    private val arms = species == null || species == "snowman" || species == "christmas_elf" || species == "gingerbread_man"
    private val penguin = species == null || species == "penguin"

    val headNode = modelRoot.joint("head")
    val tailNode = if (quadruped) modelRoot.joint("tail") else null
    val armRNode = if (arms) modelRoot.joint("arm_r") else null
    val body = if (species == null || species == "reindeer") modelRoot.joint("body").handle() else null
    val head = headNode.handle()
    val legFl = if (quadruped) modelRoot.joint("leg_fl").handle() else null
    val legFr = if (quadruped) modelRoot.joint("leg_fr").handle() else null
    val legBl = if (quadruped) modelRoot.joint("leg_bl").handle() else null
    val legBr = if (quadruped) modelRoot.joint("leg_br").handle() else null
    val legL = if (bipedLegs) modelRoot.joint("leg_l").handle() else null
    val legR = if (bipedLegs) modelRoot.joint("leg_r").handle() else null
    val tail = tailNode.handle()
    val wingL = if (penguin) modelRoot.joint("wing_l").handle() else null
    val wingR = if (penguin) modelRoot.joint("wing_r").handle() else null
    val footL = if (penguin) modelRoot.joint("foot_l").handle() else null
    val footR = if (penguin) modelRoot.joint("foot_r").handle() else null
    val armL = if (arms) modelRoot.joint("arm_l").handle() else null
    val armR = armRNode.handle()
}

internal data class CreatureSnapTarget(
    val creatureId: Long, val highlightPosition: Vector3, val radius: Float, val distance: Float,
)

@MainThread
internal class FloorCreatureSystem(
    stage: Entity,
    private val resources: SceneResourceRegistry,
    private val catalog: ChristmasCatalog,
    private val targets: MutableSet<Entity>,
    private val onCreatureLanded: (creatureId: Long, position: Vec3, tossed: Boolean, freeDrop: Boolean) -> Unit = { _, _, _, _ -> },
) {
    private val root = stage.child("floor_creatures")
    private val actors = ArrayList<Actor>()
    private val obstacles = ArrayList<Obstacle>()
    // All creatures on a given plane normally have identical patrol limits.
    // Retain only the latest pair so refinements cannot grow a history of old planes.
    private var sharedX: Axis? = null
    private var sharedZ: Axis? = null
    private val footsteps = SnowFootstepPool()
    private val stars = SparkPool(root.child("cheer_stars"), resources, 24, GOLD, ICE)
    private var lastSnapshot: GameSnapshot? = null

    private enum class Behavior { ROAM, PAUSE_CURIOUS, PLAYFUL_EMOTE, CHEER, HELD, THROWN }

    private val landingHandler = Handler(Looper.getMainLooper())
    private val heldActors = LinkedHashMap<Long, Actor>()
    private val airX = Axis(-8f, 8f, true)
    private val airZ = Axis(-8f, 8f, false)
    private var tossCursor = 0
    private var frameIndex = 0
    fun probe(probe: TargetProbe) {
        val reach = if (probe.gaze) .22f else .16f
        for (i in actors.indices) {
            val a = actors[i]
            if (a.eligible) probe.consider(a.hit, a.x, a.baseY + a.height * .5f, a.z, reach, a.height * .58f)
        }
    }

    fun beginGrab(pointerId: Long, creatureId: Long): Boolean {
        val actor = actors.find { it.state.creatureId == creatureId } ?: return false
        // Do not snag a newly synthesized creature while it is still flying out from the workbench to the floor.
        if (!actor.eligible || pointerId in heldActors || heldActors.containsValue(actor)) return false
        heldActors[pointerId] = actor
        actor.grab()
        return true
    }

    fun releaseSpeedMps(pointerId: Long): Float = heldActors[pointerId]?.currentReleaseSpeedMps() ?: 0f

    fun draggedPosition(pointerId: Long) = heldActors[pointerId]?.let { Vector3(it.x, it.baseY, it.z) }

    fun visualHeightOf(creatureId: Long): Float? = actors.find { it.state.creatureId == creatureId }?.heldHeight

    fun predictHeldDropWorld(pointerId: Long): Vector3? = heldActors[pointerId]?.predictDropWorld()

    fun cancelGrabForDisposal(pointerId: Long): Long? {
        val actor = heldActors.remove(pointerId) ?: return null
        return actor.state.creatureId
    }

    fun dragCreature(pointerId: Long, delta: Vector3, reeling: Boolean = false, minFloorY: Float = Float.NaN) {
        heldActors[pointerId]?.drag(delta, reeling, minFloorY)
    }

    fun releaseCreature(pointerId: Long, cancelled: Boolean = false) {
        heldActors.remove(pointerId)?.release(cancelled)
    }

    fun tossPlayfulCreature(): Boolean {
        // Keep a stable circular order, skipping actors that haven't reached the floor yet.
        val order = actors.sortedBy {
            when (it.state.elementId) {
                "penguin" -> 0
                "reindeer" -> 1
                "arctic_fox" -> 2
                else -> 3
            }
        }
        for (i in order.indices) {
            val index = (tossCursor + i) % order.size
            val actor = order[index]
            if (!actor.eligible) continue
            tossCursor = (index + 1) % order.size
            actor.toss()
            return true
        }
        return false
    }

    fun findNearestAccessoryHost(worldPos: Vector3, maxDistance: Float = .62f): CreatureSnapTarget? {
        var closest: Actor? = null
        var distance = maxDistance
        for (actor in actors) {
            if (!actor.eligible && !heldActors.containsValue(actor)) continue
            val dx = worldPos.x - actor.x
            val dy = worldPos.y - actor.baseY - actor.height * .72f
            val dz = worldPos.z - actor.z
            // Controller-ray drags mostly preserve the accessory's starting depth.
            if (abs(dz) > 1.55f) continue
            val dzw = dz * .32f
            val d = sqrt(dx * dx + dy * dy + dzw * dzw)
            if (d <= distance) {
                closest = actor
                distance = d
            }
        }
        val a = closest ?: return null
        return CreatureSnapTarget(a.state.creatureId, Vector3(a.x, a.baseY + .014f, a.z),
            (a.height * .55f).coerceIn(.26f, .42f), distance)
    }

    fun celebrateTossLanding(creatureId: Long) {
        val a = actors.find { it.state.creatureId == creatureId } ?: return
        stars.emit(Vector3(a.x, a.state.floorY + a.height, a.z), .32f, 14, GOLD, ICE, delay = .12f)
    }

    private var hasFireplace = false
    private var hearthX = 0f
    private var hearthZ = 0f

    private class Obstacle(val x: Float, val z: Float, val radius: Float, val halfW: Float = 0f,
                           val halfD: Float = 0f, yaw: Float = 0f) {
        private val c = cos(yaw * TAU / 360f)
        private val s = sin(yaw * TAU / 360f)
        var nx = 0f
        var nz = 0f

        // Signed edge clearance and outward normal, reused immediately by the main-thread caller.
        fun measure(px: Float, pz: Float): Float {
            val u = (px - x) * c - (pz - z) * s
            val v = (px - x) * s + (pz - z) * c
            val dx = u - u.coerceIn(-halfW, halfW)
            val dz = v - v.coerceIn(-halfD, halfD)
            val distance = sqrt(dx * dx + dz * dz)
            if (distance > .0001f) {
                nx = (dx * c + dz * s) / distance
                nz = (dz * c - dx * s) / distance
                return distance - radius
            }
            // A newly scanned obstacle may already surround the actor. Exit by its nearest face.
            val gapX = halfW - abs(u)
            val gapZ = halfD - abs(v)
            if (gapX < gapZ) {
                nx = if (u < 0f) -c else c
                nz = if (u < 0f) s else -s
            } else {
                nx = if (v < 0f) -s else s
                nz = if (v < 0f) -c else c
            }
            return -minOf(gapX, gapZ) - radius
        }
    }

    fun sync(snapshot: GameSnapshot) {
        val old = lastSnapshot
        lastSnapshot = snapshot
        if (old?.props != snapshot.props || old.room.surfaces != snapshot.room.surfaces) {
            obstacles.clear()
            obstacles.add(Obstacle(0f, -1.45f, .85f)) // Keep the alchemy ring approach clear.
            hasFireplace = false
            for (prop in snapshot.props) {
                if (prop.role != SpatialRole.FLOOR_LANDMARK) continue
                val radius = when (prop.elementId) {
                    "fireplace" -> {
                        hasFireplace = true
                        hearthX = prop.position.x
                        hearthZ = prop.position.z
                        .55f
                    }
                    "santa_sleigh" -> .55f
                    "xmas_tree" -> .58f
                    else -> .68f
                }
                obstacles.add(Obstacle(prop.position.x, prop.position.z, radius * prop.scale))
            }
            for (surface in snapshot.room.surfaces) {
                if (surface.category == SurfaceCategory.OBSTACLE) {
                    obstacles.add(Obstacle(surface.center.x, surface.center.z, 0f,
                        surface.width * .5f, surface.depth * .5f, surface.yawDeg))
                }
            }
        }
        for (i in actors.lastIndex downTo 0) {
            val actor = actors[i]
            if (snapshot.creatures.any {
                    it.creatureId == actor.state.creatureId && it.elementId == actor.state.elementId
                }) continue
            actor.dispose()
            actors.removeAt(i)
        }
        for (state in snapshot.creatures) {
            val actor = actors.find { it.state.creatureId == state.creatureId }
            if (actor == null) actors.add(Actor(state)) else actor.reproject(state)
        }
        for (actor in actors) actor.syncAttachments(snapshot.attachments)
        if (actors.isEmpty() && old?.creatures?.isNotEmpty() == true) {
            tossCursor = 0
            resetEffects()
        }
    }

    fun idOf(entity: Entity) = actors.find { it.hit.id == entity.id }?.state?.creatureId

    fun launch(id: Long, origin: Vector3 = Vector3(0f, 1.23f, -.98f)) {
        actors.find { it.state.creatureId == id }?.arrive(origin, .70f, .44f)
    }

    fun cheer(id: Long) {
        val actor = actors.find { it.state.creatureId == id } ?: return
        actor.cheer()
        stars.emit(Vector3(actor.x, actor.state.floorY + actor.height + .12f, actor.z), .29f, 24,
            delay = .13f + actor.arrivalRemaining)
    }

    fun update(dt: Float) {
        val parity = frameIndex++ and 1
        for (i in actors.indices) actors[i].tick(dt, i, parity)
        for (i in bursts.indices) bursts[i].tick(dt)
        footsteps.tick(dt)
        stars.update(dt)
    }

    fun resetEffects() {
        for (burst in bursts) burst.reset()
        footsteps.reset()
        stars.reset()
    }

    fun clear() {
        for (actor in actors) actor.dispose()
        landingHandler.removeCallbacksAndMessages(null)
        root.destroy()
        actors.clear()
        obstacles.clear()
        sharedX = null
        sharedZ = null
        lastSnapshot = null
    }

    private fun axis(min: Float, max: Float, horizontal: Boolean): Axis {
        val cached = if (horizontal) sharedX else sharedZ
        if (cached != null && cached.min == min && cached.max == max) return cached
        val samples = Axis(min, max, horizontal)
        if (horizontal) sharedX = samples else sharedZ = samples
        return samples
    }

    // Separate X and Z carriers allow arbitrary steering with reusable immutable translation values.
    // The endpoints are the exact limits of the inscribed patrol rectangle supplied by the store.
    private class Axis(val min: Float, val max: Float, horizontal: Boolean) {
        private val span = max - min
        private val points = trajectory(ceil(span * 100f).toInt().coerceIn(1, 1024)) { t ->
            val p = lerp(min, max, t).coerceIn(min, max)
            if (horizontal) Vector3(p, 0f, 0f) else Vector3(0f, 0f, p)
        }
        fun sample(value: Float) = points.at(if (span > 0f) (value - min) / span else 0f)
    }

    @MainThread
    private inner class SnowFootstepPool {
        private val group = root.child("snow_footsteps")
        @MainThread
        private inner class Step(index: Int) {
            private val holder = group.child("footstep_$index")
            private val xNode = holder.child("across")
            private val zNode = xNode.child("forward")
            val height = holder.transform()
            val across = xNode.transform()
            val forward = zNode.transform()
            val puff = LightPoint(zNode, "powder", resources.crossedQuad, resources.mist("#F2FAFF"))
            var age = .55f
        }

        private val steps = Array(18) { Step(it) }
        private val tracks = Array(6) { i ->
            val angle = i * 2.39996f
            trajectory(24) { t ->
                val scatter = .049f * t * (2f - t)
                Vector3(scatter * sin(angle), .011f + .08f * t, scatter * cos(angle))
            }
        }
        private var cursor = 0
        private var activeCount = 0
        private var tickAccum = 0f

        init { reset() }

        fun emit(floor: Vector3, rangeX: Axis, rangeZ: Axis, px: Float, pz: Float) {
            val step = steps[cursor]
            cursor = (cursor + 1) % steps.size
            if (step.age >= .55f) activeCount++
            step.height.setPosition(floor)
            step.across.setPosition(rangeX.sample(px))
            step.forward.setPosition(rangeZ.sample(pz))
            step.age = 0f
            step.puff.setVisible(true)
        }

        fun tick(dt: Float) {
            if (activeCount <= 0) return
            tickAccum += dt
            if (tickAccum < TICK_30HZ) return
            val stepDt = tickAccum
            tickAccum = 0f
            for (i in steps.indices) {
                val step = steps[i]
                if (step.age >= .55f) continue
                val puff = step.puff
                step.age += stepDt
                if (step.age >= .55f) {
                    puff.setVisible(false)
                    activeCount = (activeCount - 1).coerceAtLeast(0)
                    continue
                }
                val t = step.age / .55f
                puff.tc.setPosition(tracks[i % tracks.size].at(t))
                puff.tc.setScaleVector(Poses.size(.040f + .068f * t))
                puff.setOpacity(.52f * (1f - t), .01f)
            }
        }

        fun reset() {
            for (step in steps) {
                step.puff.setVisible(false)
                step.age = .55f
            }
            activeCount = 0
            cursor = 0
            tickAccum = 0f
        }
    }

    // Physics events sample these local paths. SparkPool.emit builds world-space paths and
    // is reserved for input or snapshot callbacks, outside the ECS frame.
    private val burstTracks = Array(8) { i ->
        val angle = i * 2.39996f
        trajectory(24) { t ->
            val radius = (.14f + .035f * (i % 4)) * t * (2f - t)
            Vector3(sin(angle) * radius, .24f * t * (1.55f - t), cos(angle) * radius)
        }
    }
    private val bursts = Array(3) { AirBurst(it) }
    private var burstCursor = 0

    @MainThread
    private inner class AirBurst(index: Int) {
        private val group = root.child("air_burst_$index").apply { enabled = false }
        private val east = group.child("across")
        private val north = east.child("forward")
        private val origin = north.child("altitude")
        private val base = group.transform()
        private val across = east.transform()
        private val forward = north.transform()
        private val altitude = origin.transform()
        private val points = Array(burstTracks.size) {
            LightPoint(origin, "star_$it", resources.diamond, resources.unlitOpaque(GOLD), fadeable = false)
        }
        private var age = .45f
        private var active = false

        fun emit(floor: Vector3, px: Vector3, pz: Vector3, height: Float) {
            base.setPosition(floor)
            across.setPosition(px)
            forward.setPosition(pz)
            altitude.setPosition(Poses.altitude(height))
            age = 0f
            if (!active) {
                active = true
                group.enabled = true
            }
        }

        fun tick(dt: Float) {
            if (!active) return
            age += dt
            if (age >= .45f) return reset()
            val t = age / .45f
            val fade = 1f - t * t
            for (i in points.indices) {
                val point = points[i]
                point.tc.setPosition(burstTracks[i].at(t))
                point.tc.setScaleVector(Poses.size((.036f - .016f * t) * fade))
                point.tc.setEulerAngles(Poses.tumble(37f * i + 180f * t))
            }
        }

        fun reset() {
            age = .45f
            if (active) {
                active = false
                group.enabled = false
            }
        }
    }

    private val muzzleTracks = Array(3) { i ->
        trajectory(32) { t ->
            Vector3(.022f * t * sin(5f * t + 2.4f * i), .065f * t * t, .18f * t)
        }
    }

    @MainThread
    private inner class MuzzleMist(gait: Entity, size: ModelSize, deer: Boolean) {
        val emitter = gait.child("frosty_breath")
        private var phase = 0f
        private var tickAccum = 0f
        private val puffs = Array(3) { LightPoint(emitter, "wisp_$it", resources.crossedQuad, resources.mist(BREATH_MIST)) }

        init {
            emitter.transform().setPosition(if (deer) Vector3(0f, size.h * .59f, size.d * .50f)
                else Vector3(0f, size.h * .72f, size.d * .48f))
            for (puff in puffs) puff.setVisible(false)
        }

        fun exhale() {
            phase = 0f
            tickAccum = TICK_30HZ
        }

        fun tick(dt: Float) {
            tickAccum += dt
            if (tickAccum < TICK_30HZ) return
            val step = tickAccum
            tickAccum = 0f
            phase = (phase + step) % 2.2f
            for (i in puffs.indices) {
                val t = (phase - .10f * i) / .91f
                val puff = puffs[i]
                val visible = t > 0f && t < 1f
                puff.setVisible(visible)
                if (!visible) continue
                puff.tc.setPosition(muzzleTracks[i].at(t))
                puff.tc.setScaleVector(Poses.size(.032f + .092f * t))
                puff.setOpacity(.38f * sin(t * TAU * .5f), .01f)
            }
        }
    }

    @MainThread
    private inner class Actor(var state: RoomCreatureState) {
        val anchor = root.child("patrol_${state.creatureId}")
        private val base = anchor.transform()
        private val across = anchor.child("east_west")
        private val forward = across.child("north_south")
        private val alongX = across.transform()
        private val alongZ = forward.transform()
        val hit = forward.child("creature_${state.creatureId}_${state.elementId}")
        private val body = hit.transform()
        private val gait = hit.child("stride")
        private val pose = gait.transform()
        private val def = catalog[state.elementId]
        private val size = modelSizes.getValue(def.modelName)
        private val scaleMultiplier = if (state.elementId == "reindeer") 1.18f else 1.22f
        private val targetScale = def.targetScale * scaleMultiplier
        val height = size.h * targetScale
        private val heldScale = if (height > .54f) targetScale * (.48f / height).coerceIn(.58f, 1f) else targetScale
        val heldHeight = size.h * heldScale
        private val mist = when (state.elementId) {
            "snowman", "reindeer" -> MuzzleMist(gait, size, state.elementId == "reindeer")
            else -> null
        }
        private val halo = when (state.elementId) {
            "reindeer" -> FluorescentHalo(gait, "ruby_nose", resources, "#FF2438", "#FFD2D6").apply {
                tc.setPosition(Vector3(0f, .419f, .309f))
            }
            "arctic_fox" -> FluorescentHalo(gait, "tail_star", resources, FLUOR_CYAN, "#EEFCFF").apply {
                tc.setPosition(Vector3(-.133f, .312f, -.131f))
            }
            "christmas_elf" -> FluorescentHalo(gait, "lantern", resources, FLUOR_GOLD, "#FFFBE0").apply {
                tc.setPosition(Vector3(-.164f, .125f, .106f))
            }
            else -> null
        }
        private var untilStep = 0f
        private var effectTime = abs((state.creatureId % 31).toFloat()) * .37f
        private var haloAccum = TICK_20HZ
        private var jointAccum = TICK_30HZ
        private var lastAlongX: Vector3? = null
        private var lastAlongZ: Vector3? = null
        private var lastBodyPos: Vector3? = null
        private var lastBodyRot: Quat? = null
        private var lastPoseRot: EulerAngles? = null
        private var lastPoseScale: Vector3? = null
        private val fallback = gait.child("native_creature")
        val load: Job
        private var rangeX = axis(state.patrolMinX, state.patrolMaxX, true)
        private var rangeZ = axis(state.patrolMinZ, state.patrolMaxZ, false)
        private var floor = Vector3(0f, state.floorY, 0f)
        private var arriving: Array<Vector3>? = null
        private var duration = 0f
        private var currentScale = targetScale
        private var startScale = currentScale
        var arrivalRemaining = 0f
        private var current = state.homePosition.spatial()
        private var rig: ArticulatedRig? = null
        private val individuality = abs((state.creatureId % 997L).toFloat()) * .618034f % 1f
        private var seed = individuality * TAU
        private var depthSeed = (individuality * 5.38f) % 1f
        private var stride = seed
        private var yaw = 0f
        private var twist = 0f
        private var nextTurn = 0f
        private var destX = current.x
        private var destZ = current.z
        var x = current.x
        var z = current.z
        private var vx = 0f
        private var vz = 0f
        private var moveAmp = 0f
        private var behavior = Behavior.ROAM
        private var age = 0f
        private var lifetime = 3.5f + 3f * individuality
        private var lookAtFire = false
        private var gaze = 0f
        private val repelRadius = 1.05f
        private val mountedAccessories = ArrayList<CreatureAccessory>()
        private val airborne get() = behavior == Behavior.HELD || behavior == Behavior.THROWN
        val eligible get() = !airborne && arriving == null
        private var holdX = x
        private var holdY = state.floorY
        val baseY get() = if (airborne) holdY else state.floorY
        private var holdZ = z
        private var throwVx = 0f
        private var throwVy = 0f
        private var throwVz = 0f
        private var peakThrowVx = 0f
        private var peakThrowVy = 0f
        private var peakThrowVz = 0f
        private var peakThrowUptimeMs = 0L
        private var throwPitch = 0f
        private var throwRoll = 0f
        private var throwSpin = 0f
        private var bounceSquash = 0f
        private var danglingTime = 0f
        private var bounceCount = 0
        private var lastDragUptimeMs = 0L
        private var wasTossed = false
        private var apexSparked = false
        private var landedX = 0f
        private var landedY = 0f
        private var landedZ = 0f
        private var landedTossed = false
        // Construct the immutable store payload off the frame stack, once per landing.
        private val reportLanding = Runnable {
            onCreatureLanded(state.creatureId, Vec3(landedX, landedY, landedZ), landedTossed, true)
        }

        init {
            resources.attachInteractiveHitBox(hit, resources.boxShape(size, .36f), def.nameZh, "轻拍为它加油")
            targets.add(hit)
            nativeCreature(fallback, resources, state.elementId, size, def.accentHex)
            load = resources.mount(gait, fallback, def.modelName, onMounted = { modelRoot -> bindRig(modelRoot) })
            ground()
        }

        private fun bindRig(modelRoot: Entity) {
            val bound = ArticulatedRig(modelRoot, state.elementId)
            rig = bound
            jointAccum = TICK_30HZ
            for (item in mountedAccessories) if (item.data.slotIndex == 0) item.place()
            follow(mist?.emitter, bound.headNode)
            when (state.elementId) {
                "reindeer" -> follow(halo?.root, bound.headNode)
                "arctic_fox" -> follow(halo?.root, bound.tailNode)
                "christmas_elf" -> follow(halo?.root, bound.armRNode)
            }
        }

        @MainThread
        private inner class CreatureAccessory(val data: AttachedAccessory) {
            private val holder = gait.child("accessory_${data.attachmentId}")
            private val job = resources.mountAccessory(holder, data.accessoryElementId)

            init { place() }

            fun place() {
                val head = rig?.headNode
                val crown = data.slotIndex == 0
                val centered = data.accessoryElementId == "bell" || data.accessoryElementId == "ribbon"
                val tc = holder.transform()
                if (!crown) {
                    val chest = when (state.elementId) {
                        "reindeer" -> Vector3(0f, .35f, .20f)
                        "arctic_fox" -> Vector3(.038f, .19f, .18f)
                        "penguin" -> Vector3(0f, .21f, .12f)
                        "snowman" -> Vector3(0f, .31f, .125f)
                        "christmas_elf" -> Vector3(.022f, .26f, .095f)
                        "gingerbread_man" -> Vector3(0f, .27f, .060f)
                        else -> Vector3(0f, size.h * .55f, size.d * .45f)
                    }
                    tc.setPosition(chest)
                    tc.setScaleVector(Poses.size(if (centered) .90f else .55f))
                    return
                }
                fun fit(y: Float, z: Float, pitch: Float, roll: Float, hatScale: Float) {
                    tc.setPosition(Vector3(0f, y, z))
                    tc.setEulerAngles(EulerAngles(pitch, 0f, roll))
                    val scale = when (data.accessoryElementId) {
                        "santa_hat" -> hatScale
                        "stockings" -> .55f
                        else -> 1f
                    }
                    tc.setScaleVector(Poses.size(scale))
                }
                if (head == null || !holder.setParent(head)) {
                    fit(size.h * .85f, 0f, 0f, 0f, .72f)
                    return
                }
                when (state.elementId) {
                    "reindeer" -> fit(.138f, .015f, -8f, 8f, .72f)
                    "arctic_fox" -> fit(.140f, .018f, -6f, 12f, .68f)
                    "penguin" -> fit(.185f, .005f, -5f, 10f, .78f)
                    "snowman" -> fit(.190f, 0f, -4f, 10f, .80f)
                    "christmas_elf" -> fit(.205f, 0f, -5f, 8f, .82f)
                    "gingerbread_man" -> fit(.140f, 0f, -4f, 8f, .68f)
                    else -> fit(size.h * .25f, 0f, 0f, 0f, .72f)
                }
            }

            fun dispose() {
                job.cancel()
                holder.destroy()
            }
        }

        fun syncAttachments(attachments: List<AttachedAccessory>) {
            for (i in mountedAccessories.lastIndex downTo 0) {
                if (mountedAccessories[i].data !in attachments) mountedAccessories.removeAt(i).dispose()
            }
            val host = state.creatureId.toString()
            for (a in attachments) {
                if (a.hostType != AccessoryHostType.CREATURE || a.hostId != host) continue
                if (mountedAccessories.none { it.data.attachmentId == a.attachmentId }) {
                    mountedAccessories.add(CreatureAccessory(a))
                }
            }
        }

        fun dispose() {
            heldActors.values.remove(this)
            landingHandler.removeCallbacks(reportLanding)
            load.cancel()
            for (item in mountedAccessories) item.dispose()
            mountedAccessories.clear()
            targets.remove(hit)
            anchor.destroy()
        }

        private fun follow(attachment: Entity?, joint: Entity?) {
            if (attachment == null || joint == null) return
            // The mounted floor model is identity in gait space, and the hinges are model-local.
            runCatching {
                val tc = attachment.transform()
                val origin = tc.position
                val pivot = joint.transform().position
                val offset = Vector3(origin.x - pivot.x, origin.y - pivot.y, origin.z - pivot.z)
                if (attachment.setParent(joint)) {
                    runCatching { tc.setPosition(offset) }.onFailure {
                        if (attachment.setParent(gait)) tc.setPosition(origin)
                    }
                }
            }
        }

        private fun ground() {
            base.setPosition(floor)
            val sx = rangeX.sample(x)
            val sz = rangeZ.sample(z)
            lastAlongX = sx
            lastAlongZ = sz
            alongX.setPosition(sx)
            alongZ.setPosition(sz)
            currentScale = targetScale
            body.setScaleVector(Poses.size(currentScale))
        }

        fun arrive(from: Vector3, seconds: Float, hop: Float) {
            if (airborne) return
            duration = seconds
            arrivalRemaining = seconds
            current = from
            arriving = flight(from, Vector3(x, state.floorY, z), hop)
            base.setPosition(from)
            lastAlongX = Vector3.ZERO
            lastAlongZ = Vector3.ZERO
            lastBodyPos = Vector3.ZERO
            alongX.setPosition(Vector3.ZERO)
            alongZ.setPosition(Vector3.ZERO)
            body.setPosition(Vector3.ZERO)
            if (hop > 0f) currentScale = .18f
            startScale = currentScale
            body.setScaleVector(Poses.size(currentScale))
        }

        fun reproject(next: RoomCreatureState) {
            val old = state
            state = next
            val planeChanged = old.surfaceId != next.surfaceId || old.floorY != next.floorY ||
                old.patrolMinX != next.patrolMinX || old.patrolMaxX != next.patrolMaxX ||
                old.patrolMinZ != next.patrolMinZ || old.patrolMaxZ != next.patrolMaxZ
            if (!planeChanged && old.homePosition == next.homePosition) return
            if (rangeX.min != next.patrolMinX || rangeX.max != next.patrolMaxX) {
                rangeX = axis(next.patrolMinX, next.patrolMaxX, true)
            }
            if (rangeZ.min != next.patrolMinZ || rangeZ.max != next.patrolMaxZ) {
                rangeZ = axis(next.patrolMinZ, next.patrolMaxZ, false)
            }
            if (old.floorY != next.floorY) floor = Vector3(0f, next.floorY, 0f)
            if (airborne) {
                holdY = next.floorY + (holdY - old.floorY)
                base.setPosition(floor)
                applyAirPosition()
                return
            }
            if (!planeChanged && abs(x - next.homePosition.x) <= .15f && abs(z - next.homePosition.z) <= .15f) return
            val from = if (arriving != null) current else Vector3(x, old.floorY, z)
            val retainOffset = planeChanged && next.surfaceId != "floor_free"
            val dx = if (retainOffset) x - old.homePosition.x else 0f
            val dz = if (retainOffset) z - old.homePosition.z else 0f
            x = (next.homePosition.x + dx).coerceIn(rangeX.min, rangeX.max)
            z = (next.homePosition.z + dz).coerceIn(rangeZ.min, rangeZ.max)
            nextTurn = 0f
            // A bounds-only refinement must not repeatedly pause walking. If an anchor
            // moves mid-flight, preserve the displayed scale and the remaining flight time.
            if (arriving == null && from.x == x && from.y == next.floorY && from.z == z) return
            val seconds = if (arriving == null) .45f else arrivalRemaining.coerceAtLeast(.1f)
            arrive(from, seconds, 0f)
        }

        fun cheer() {
            if (airborne) return
            // A tap can interrupt a twirl. Preserve the displayed heading through the handoff.
            yaw = (yaw + twist) % 360f
            twist = 0f
            enter(Behavior.CHEER)
        }

        private fun enter(next: Behavior) {
            behavior = next
            age = 0f
            val variation = .5f + .5f * sin(seed + effectTime * 1.17f)
            lifetime = when {
                next == Behavior.ROAM -> {
                    nextTurn = 0f
                    3.5f + 3f * variation
                }
                next == Behavior.PAUSE_CURIOUS -> {
                    lookAtFire = hasFireplace && variation > .45f
                    mist?.exhale()
                    1.6f + 1.2f * variation
                }
                next == Behavior.PLAYFUL_EMOTE -> {
                    nextTurn = 0f
                    1.4f + .8f * variation
                }
                else -> 1.35f // CHEER
            }
        }

        private fun applyAirPosition() {
            x = holdX
            z = holdZ
            val sx = airX.sample(x)
            if (sx !== lastAlongX) {
                lastAlongX = sx
                alongX.setPosition(sx)
            }
            val sz = airZ.sample(z)
            if (sz !== lastAlongZ) {
                lastAlongZ = sz
                alongZ.setPosition(sz)
            }
            val alt = Poses.altitude(holdY - state.floorY)
            if (alt !== lastBodyPos) {
                lastBodyPos = alt
                body.setPosition(alt)
            }
        }

        private fun resetMotion() {
            yaw = (yaw + twist + throwSpin) % 360f
            twist = 0f
            throwSpin = 0f
            throwPitch = 0f
            throwRoll = 0f
            throwVx = 0f
            throwVy = 0f
            throwVz = 0f
            bounceSquash = 0f
            vx = 0f
            vz = 0f
            moveAmp = 0f
            val rot = Poses.yaw(yaw)
            val flat = Poses.tilt(0f, 0f)
            val unit = Poses.squash(0f)
            lastBodyRot = rot
            lastPoseRot = flat
            lastPoseScale = unit
            body.setQuaternion(rot)
            pose.setEulerAngles(flat)
            pose.setScaleVector(unit)
        }

        private fun liftOff(height: Float) {
            arriving = null
            arrivalRemaining = 0f
            ground()
            resetMotion()
            danglingTime = 0f
            bounceCount = 0
            wasTossed = false
            apexSparked = false
            holdX = x
            holdY = state.floorY + height
            holdZ = z
            applyAirPosition()
        }

        fun grab() {
            landingHandler.removeCallbacks(reportLanding)
            liftOff(.14f)
            behavior = Behavior.HELD
            peakThrowVx = 0f
            peakThrowVy = 0f
            peakThrowVz = 0f
            peakThrowUptimeMs = 0L
            lastDragUptimeMs = SystemClock.uptimeMillis()
            stars.emit(Vector3(x, holdY, z), .14f, 8)
        }

        fun drag(delta: Vector3, reeling: Boolean, minFloorY: Float = Float.NaN) {
            val now = SystemClock.uptimeMillis()
            val dtSec = (now - lastDragUptimeMs).coerceIn(8L, 80L) / 1000f
            lastDragUptimeMs = now
            val effFloor = if (minFloorY.isFinite()) minOf(state.floorY, minFloorY) else state.floorY
            val nextX = (holdX + delta.x).coerceIn(airX.min, airX.max)
            val nextY = (holdY + delta.y).coerceIn(effFloor + .08f, maxOf(state.floorY, effFloor) + 2.2f)
            val nextZ = (holdZ + delta.z).coerceIn(airZ.min, airZ.max)
            if (reeling) {
                throwVx = 0f
                throwVy = 0f
                throwVz = 0f
                peakThrowVx = 0f
                peakThrowVy = 0f
                peakThrowVz = 0f
                peakThrowUptimeMs = 0L
            } else {
                throwVx = lerp(throwVx, (nextX - holdX) / dtSec, .40f)
                throwVy = lerp(throwVy, (nextY - holdY) / dtSec, .40f)
                throwVz = lerp(throwVz, (nextZ - holdZ) / dtSec, .40f)
                val speed = throwSpeed()
                if (speed > 6.5f) {
                    val limit = 6.5f / speed
                    throwVx *= limit
                    throwVy *= limit
                    throwVz *= limit
                }
                val clampedSpeed = throwSpeed()
                val peakSpeed = sqrt(peakThrowVx * peakThrowVx + peakThrowVy * peakThrowVy + peakThrowVz * peakThrowVz)
                if (clampedSpeed >= peakSpeed || now - peakThrowUptimeMs > 140L) {
                    peakThrowVx = throwVx
                    peakThrowVy = throwVy
                    peakThrowVz = throwVz
                    peakThrowUptimeMs = now
                }
            }
            holdX = nextX
            holdY = nextY
            holdZ = nextZ
            applyAirPosition()
        }

        private fun throwSpeed() = sqrt(throwVx * throwVx + throwVy * throwVy + throwVz * throwVz)

        fun currentReleaseSpeedMps(): Float {
            val now = SystemClock.uptimeMillis()
            if (now - lastDragUptimeMs > 240L) return 0f
            val curSpeed = throwSpeed()
            val peakSpeed = sqrt(peakThrowVx * peakThrowVx + peakThrowVy * peakThrowVy + peakThrowVz * peakThrowVz)
            return if (now - peakThrowUptimeMs <= 160L && peakSpeed > curSpeed) peakSpeed else curSpeed
        }

        fun predictDropWorld(): Vector3 {
            val now = SystemClock.uptimeMillis()
            val fresh = now - lastDragUptimeMs <= 240L
            val curSpeed = throwSpeed()
            val peakSpeed = sqrt(peakThrowVx * peakThrowVx + peakThrowVy * peakThrowVy + peakThrowVz * peakThrowVz)
            val usePeak = now - peakThrowUptimeMs <= 160L && peakSpeed > curSpeed
            val vx = if (usePeak) peakThrowVx else throwVx
            val vy = if (usePeak) peakThrowVy else throwVy
            val vz = if (usePeak) peakThrowVz else throwVz
            val speed = if (usePeak) peakSpeed else curSpeed
            if (fresh && speed >= .45f) {
                val flightTime = (.34f + speed * .12f).coerceIn(.32f, .80f)
                return Vector3(
                    (holdX + vx * flightTime).coerceIn(airX.min, airX.max),
                    (holdY + vy * flightTime * .35f).coerceIn(state.floorY, state.floorY + 2f),
                    (holdZ + vz * flightTime).coerceIn(airZ.min, airZ.max),
                )
            }
            return Vector3(holdX, holdY, holdZ)
        }

        fun release(cancelled: Boolean) {
            if (cancelled) {
                resetMotion()
                enter(Behavior.PAUSE_CURIOUS)
                val from = Vector3(x, holdY, z)
                x = state.homePosition.x
                z = state.homePosition.z
                arrive(from, .25f, 0f)
                return
            }
            val now = SystemClock.uptimeMillis()
            val fresh = now - lastDragUptimeMs <= 240L
            val curSpeed = throwSpeed()
            val peakSpeed = sqrt(peakThrowVx * peakThrowVx + peakThrowVy * peakThrowVy + peakThrowVz * peakThrowVz)
            if (now - peakThrowUptimeMs <= 160L && peakSpeed > curSpeed) {
                throwVx = peakThrowVx
                throwVy = peakThrowVy
                throwVz = peakThrowVz
            }
            if (fresh && throwSpeed() >= .38f) {
                throwVy = maxOf(throwVy, 1.4f)
                launchThrow(true)
            } else {
                throwVx = 0f
                throwVy = 0f
                throwVz = 0f
                launchThrow(false)
            }
        }

        fun toss() {
            liftOff(.16f)
            throwVx = if (x < (rangeX.min + rangeX.max) * .5f) 1.6f else -1.6f
            throwVy = 2.6f
            throwVz = if (z < (rangeZ.min + rangeZ.max) * .5f) .4f else -.4f
            launchThrow(true)
        }

        private fun launchThrow(tossed: Boolean) {
            behavior = Behavior.THROWN
            wasTossed = tossed
            bounceCount = 0
            bounceSquash = 0f
            apexSparked = false
            if (tossed) stars.emit(Vector3(x, holdY + height * .5f, z), .26f, 14)
        }

        private fun tickHeld(dt: Float, runJoints: Boolean) {
            danglingTime += dt
            if (abs(currentScale - heldScale) > .002f) {
                currentScale = lerp(currentScale, heldScale, 1f - exp(-12f * dt))
                body.setScaleVector(Poses.size(currentScale))
            }
            val face = atan2(-x, -z) * 360f / TAU
            yaw = (yaw + angleDelta(yaw, face) * (1f - exp(-5f * dt))) % 360f
            val alt = Poses.altitude(holdY - state.floorY)
            if (alt !== lastBodyPos) {
                lastBodyPos = alt
                body.setPosition(alt)
            }
            val rot = Poses.yaw(yaw)
            if (rot !== lastBodyRot) {
                lastBodyRot = rot
                body.setQuaternion(rot)
            }
            val pRot = Poses.jointPitchRoll(10f * sin(danglingTime * 9f), 14f * sin(danglingTime * 7.5f))
            if (pRot !== lastPoseRot) {
                lastPoseRot = pRot
                pose.setEulerAngles(pRot)
            }
            val pScale = Poses.squash(.06f * sin(danglingTime * 12f))
            if (pScale !== lastPoseScale) {
                lastPoseScale = pScale
                pose.setScaleVector(pScale)
            }
            if (runJoints) rig?.let { articulateHeld(it, state.elementId, danglingTime) }
        }

        private fun burst(altitude: Float) {
            bursts[burstCursor].emit(floor, airX.sample(x), airZ.sample(z), altitude)
            burstCursor = (burstCursor + 1) % bursts.size
        }

        private fun tickThrown(dt: Float, runJoints: Boolean) {
            danglingTime += dt
            if (abs(currentScale - targetScale) > .002f) {
                currentScale = lerp(currentScale, targetScale, 1f - exp(-10f * dt))
                body.setScaleVector(Poses.size(currentScale))
            }
            throwVy -= 9.8f * dt
            val drag = 1f - .008f * (dt * 60f)
            throwVx *= drag
            throwVz *= drag
            holdX += throwVx * dt
            holdY += throwVy * dt
            holdZ += throwVz * dt
            if (holdX < airX.min || holdX > airX.max) {
                holdX = holdX.coerceIn(airX.min, airX.max)
                throwVx *= -.55f
            }
            if (holdZ < airZ.min || holdZ > airZ.max) {
                holdZ = holdZ.coerceIn(airZ.min, airZ.max)
                throwVz *= -.55f
            }
            if (holdY >= state.floorY + 2.15f) {
                holdY = state.floorY + 2.15f
                throwVy = -abs(throwVy) * .55f
            }
            bounceSquash = (bounceSquash - dt * 8f).coerceAtLeast(0f)
            holdY = maxOf(state.floorY, holdY)
            applyAirPosition()
            if (wasTossed) {
                throwSpin = (throwSpin + dt * 260f) % 360f
                throwPitch = (-throwVy * 8f).coerceIn(-32f, 32f)
                throwRoll = 18f * sin(danglingTime * 10f) - throwVx * 3f
                if (!apexSparked && throwVy <= 0f) {
                    apexSparked = true
                    burst(holdY - state.floorY + height * .5f)
                }
            }
            if (holdY <= state.floorY) {
                footsteps.emit(floor, airX, airZ, x, z)
                if (abs(throwVy) > .9f && bounceCount < 2) {
                    throwVy = abs(throwVy) * .42f
                    throwVx *= .62f
                    throwVz *= .62f
                    bounceCount++
                    bounceSquash = 1f
                } else {
                    land()
                    return
                }
            }
            val rot = Poses.yaw(yaw + throwSpin)
            if (rot !== lastBodyRot) {
                lastBodyRot = rot
                body.setQuaternion(rot)
            }
            val pRot = Poses.jointPitchRoll(throwPitch, throwRoll)
            if (pRot !== lastPoseRot) {
                lastPoseRot = pRot
                pose.setEulerAngles(pRot)
            }
            val pScale = Poses.squash(-.18f * bounceSquash)
            if (pScale !== lastPoseScale) {
                lastPoseScale = pScale
                pose.setScaleVector(pScale)
            }
            if (runJoints) rig?.let { articulateHeld(it, state.elementId, danglingTime) }
        }

        private fun land() {
            resetMotion()
            enter(Behavior.CHEER)
            burst(height * .55f)
            landedX = x
            landedY = state.floorY
            landedZ = z
            landedTossed = wasTossed || bounceCount > 0
            landingHandler.post(reportLanding)
        }

        private fun articulateHeld(j: ArticulatedRig, type: String, t: Float) {
            val kick = 38f * sin(t * 19f)
            val wave = sin(t * 15f)
            j.head?.setEulerAngles(Poses.headPose(-14f + 7f * wave, 17f * sin(6f * t), 13f * cos(8f * t)))
            when (type) {
                "reindeer", "arctic_fox" -> {
                    j.legFl?.setEulerAngles(Poses.jointPitch(kick - 12f))
                    j.legFr?.setEulerAngles(Poses.jointPitch(-kick - 12f))
                    j.legBl?.setEulerAngles(Poses.jointPitch(12f - kick))
                    j.legBr?.setEulerAngles(Poses.jointPitch(12f + kick))
                    if (type == "arctic_fox") {
                        j.tail?.setEulerAngles(Poses.jointPitchYaw(28f * cos(t * 20f), 44f * sin(t * 20f)))
                    } else {
                        j.body?.setEulerAngles(Poses.jointPitch(3f * wave))
                        j.tail?.setEulerAngles(Poses.jointYaw(33f * wave))
                    }
                }
                "penguin" -> {
                    val flap = 39f + 25f * sin(t * 23f)
                    j.wingL?.setEulerAngles(Poses.jointPitchRoll(12f, flap))
                    j.wingR?.setEulerAngles(Poses.jointPitchRoll(12f, -flap))
                    j.footL?.setEulerAngles(Poses.jointPitch(kick))
                    j.footR?.setEulerAngles(Poses.jointPitch(-kick))
                }
                "snowman" -> {
                    j.armL?.setEulerAngles(Poses.jointPitchRoll(kick, 32f + 26f * wave))
                    j.armR?.setEulerAngles(Poses.jointPitchRoll(-kick, -32f + 26f * wave))
                }
                "christmas_elf" -> {
                    j.legL?.setEulerAngles(Poses.jointPitch(kick))
                    j.legR?.setEulerAngles(Poses.jointPitch(-kick))
                    j.armL?.setEulerAngles(Poses.jointPitchRoll(-kick, 46f))
                    j.armR?.setEulerAngles(Poses.jointPitchRoll(-26f + 17f * wave, -34f - 21f * wave))
                }
                "gingerbread_man" -> {
                    val spread = 41f + 18f * wave
                    j.legL?.setEulerAngles(Poses.jointPitchRoll(kick, spread * .55f))
                    j.legR?.setEulerAngles(Poses.jointPitchRoll(-kick, -spread * .55f))
                    j.armL?.setEulerAngles(Poses.jointPitchRoll(-12f, spread))
                    j.armR?.setEulerAngles(Poses.jointPitchRoll(-12f, -spread))
                }
            }
        }

        private fun chooseWaypoint() {
            var best = -Float.MAX_VALUE
            // Golden-angle samples across X, with an independent irrational step along Z.
            for (sample in 0 until 6) {
                seed = (seed + 2.3999631f) % TAU
                depthSeed = (depthSeed + .41421356f) % 1f
                val px = lerp(rangeX.min, rangeX.max, seed / TAU)
                val pz = lerp(rangeZ.min, rangeZ.max, depthSeed)
                var clearance = 4f
                for (i in obstacles.indices) {
                    clearance = minOf(clearance, obstacles[i].measure(px, pz) - .24f)
                }
                for (i in actors.indices) {
                    val other = actors[i]
                    if (other === this || other.airborne) continue
                    val dx = px - other.x
                    val dz = pz - other.z
                    clearance = minOf(clearance, sqrt(dx * dx + dz * dz) - repelRadius)
                    if (other.nextTurn > 0f && other.behavior == Behavior.ROAM) {
                        val rx = px - other.destX
                        val rz = pz - other.destZ
                        clearance = minOf(clearance, sqrt(rx * rx + rz * rz) - .76f)
                    }
                }
                val dx = px - x
                val dz = pz - z
                val travel = sqrt(dx * dx + dz * dz)
                val score = clearance + .15f * minOf(travel, 2.5f) - (.72f - travel).coerceAtLeast(0f)
                if (score > best) {
                    best = score
                    destX = px
                    destZ = pz
                }
            }
            nextTurn = 2.6f + .8f * sin(seed)
        }

        private fun steer(dt: Float, speed: Float, curve: Float) {
            val cheering = behavior == Behavior.CHEER
            if (speed > 0f && !cheering) {
                nextTurn -= dt
                if (nextTurn <= 0f || abs(destX - x) + abs(destZ - z) < .14f) chooseWaypoint()
            }
            val dx = if (cheering) -x else destX - x
            val dz = if (cheering) -z else destZ - z
            val factor = speed / sqrt(dx * dx + dz * dz).coerceAtLeast(.001f)
            var ax = (dx + curve * dz) * factor
            var az = (dz - curve * dx) * factor
            for (i in obstacles.indices) {
                val obstacle = obstacles[i]
                val gap = obstacle.measure(x, z)
                if (gap >= .67f) continue
                val nx = obstacle.nx
                val nz = obstacle.nz
                val pressure = ((.67f - gap) / .46f).coerceIn(0f, 1f)
                val toward = (-(ax * nx + az * nz)).coerceAtLeast(0f)
                val side = if (az * nx - ax * nz >= 0f) 1f else -1f
                val turn = side * toward * pressure
                val push = toward * pressure + 2.9f * (.38f - gap).coerceAtLeast(0f)
                ax += nx * push - nz * turn
                az += nz * push + nx * turn
            }
            for (i in actors.indices) {
                val other = actors[i]
                if (other === this || !other.eligible) continue
                var nx = x - other.x
                var nz = z - other.z
                val d2 = nx * nx + nz * nz
                if (d2 >= repelRadius * repelRadius) continue
                val distance = sqrt(d2)
                if (distance < .0001f) {
                    nx = if (state.creatureId > other.state.creatureId) 1f else -1f
                    nz = 0f
                } else {
                    nx /= distance
                    nz /= distance
                }
                val intrusion = repelRadius - distance
                val pressure = (intrusion / .19f).coerceAtMost(1f)
                val closing = (-(ax * nx + az * nz)).coerceAtLeast(0f)
                val push = closing * pressure + 6f * intrusion * intrusion / distance.coerceAtLeast(.22f)
                // Pass to the same relative side so a head-on pair does not lock nose to nose.
                val turn = .84f * closing * pressure
                ax += nx * push - nz * turn
                az += nz * push + nx * turn
            }
            val limit = maxOf(speed, .48f)
            val clamp = limit / sqrt(ax * ax + az * az).coerceAtLeast(limit)
            val response = 1f - exp(-11f * dt)
            vx = lerp(vx, ax * clamp, response)
            vz = lerp(vz, az * clamp, response)
            constrainVelocity(dt, limit)
            x = (x + vx * dt).coerceIn(rangeX.min, rangeX.max)
            z = (z + vz * dt).coerceIn(rangeZ.min, rangeZ.max)
            val sx = rangeX.sample(x)
            if (sx !== lastAlongX) {
                lastAlongX = sx
                alongX.setPosition(sx)
            }
            val sz = rangeZ.sample(z)
            if (sz !== lastAlongZ) {
                lastAlongZ = sz
                alongZ.setPosition(sz)
            }
        }

        // Steering forces can cancel near a corner or push a neighbour into a landmark.
        // Remove only excess inward speed, retaining tangent motion along each boundary.
        private fun constrainVelocity(dt: Float, limit: Float) {
            val minGap = if (actors.size <= 6) .92f else .76f
            for (pass in 0 until 2) {
                for (i in actors.indices) {
                    val other = actors[i]
                    if (other === this || !other.eligible) continue
                    val dx = x - other.x
                    val dz = z - other.z
                    val d2 = dx * dx + dz * dz
                    if (d2 >= repelRadius * repelRadius || d2 < .00000001f) continue
                    val d = sqrt(d2)
                    limitApproach(dx / d, dz / d, d - minGap)
                }
                for (i in obstacles.indices) {
                    val obstacle = obstacles[i]
                    val gap = obstacle.measure(x, z)
                    if (gap < .40f) limitApproach(obstacle.nx, obstacle.nz, gap - .235f)
                }
                vx = vx.coerceIn((rangeX.min - x) / dt, (rangeX.max - x) / dt)
                vz = vz.coerceIn((rangeZ.min - z) / dt, (rangeZ.max - z) / dt)
            }
            val scale = limit / sqrt(vx * vx + vz * vz).coerceAtLeast(limit)
            vx *= scale
            vz *= scale
        }

        private fun limitApproach(nx: Float, nz: Float, clearance: Float) {
            val excess = -(vx * nx + vz * nz) - (clearance * 9f).coerceAtLeast(-.42f)
            if (excess > 0f) {
                vx += nx * excess
                vz += nz * excess
            }
        }

        fun tick(dt: Float, actorIndex: Int, frameParity: Int) {
            effectTime += dt
            mist?.tick(dt)
            if (halo != null) {
                haloAccum += dt
                if (haloAccum >= TICK_20HZ) {
                    haloAccum = 0f
                    val wave = .5f + .5f * sin(effectTime * 5.2f)
                    val diameter = if (state.elementId == "christmas_elf") .095f else .065f
                    halo.setGlow(diameter, diameter * (2.4f + .9f * wave),
                        .82f + .18f * wave, .58f + .26f * wave)
                }
            }
            jointAccum += dt
            val runJoints = jointAccum >= TICK_30HZ ||
                (jointAccum >= .020f && (actorIndex and 1) == frameParity)
            if (runJoints) jointAccum = 0f
            if (behavior == Behavior.HELD) return tickHeld(dt, runJoints)
            if (behavior == Behavior.THROWN) return tickThrown(dt, runJoints)
            val path = arriving
            if (path != null) {
                arrivalRemaining = (arrivalRemaining - dt).coerceAtLeast(0f)
                val t = 1f - arrivalRemaining / duration
                current = path.at(t)
                base.setPosition(current)
                currentScale = lerp(startScale, targetScale, smooth(t))
                body.setScaleVector(Poses.size(currentScale))
                if (arrivalRemaining <= 0f) {
                    arriving = null
                    ground()
                }
                return
            }
            age += dt
            if (age >= lifetime) {
                when {
                    behavior == Behavior.ROAM -> enter(Behavior.PAUSE_CURIOUS)
                    behavior == Behavior.PAUSE_CURIOUS -> enter(Behavior.PLAYFUL_EMOTE)
                    else -> enter(Behavior.ROAM)
                }
            }
            val t = age / lifetime
            val type = state.elementId
            val playing = behavior == Behavior.PLAYFUL_EMOTE
            val cheering = behavior == Behavior.CHEER
            val curious = behavior == Behavior.PAUSE_CURIOUS
            val envelope = sin(t * TAU * .5f)
            val play = if (playing) envelope else 0f
            val cheer = if (cheering) abs(sin(t * TAU)) else 0f
            val slide = if (playing && type == "penguin") smooth((minOf(t, 1f - t) * 4.8f).coerceAtMost(1f)) else 0f
            val speed = when {
                cheering -> .36f * cheer
                curious -> 0f
                playing -> when (type) {
                    "penguin" -> 1.12f * slide
                    "arctic_fox" -> .79f * play
                    else -> 0f
                }
                type == "snowman" -> .45f
                type == "penguin" -> .56f
                type == "reindeer" -> .72f
                type == "arctic_fox" -> .68f + .07f * sin(effectTime * 2.8f)
                type == "gingerbread_man" -> .64f
                else -> .54f
            }
            val curve = when {
                cheering || playing -> 0f
                type == "arctic_fox" -> .42f * sin(effectTime * 2.4f)
                else -> .14f * sin(effectTime * 1.7f)
            }
            val oldX = x
            val oldZ = z
            // Skip steering, velocity constraints, and X/Z transform writes while stationary.
            if (speed > .001f) {
                steer(dt, speed, curve)
            } else if (vx != 0f || vz != 0f) {
                vx = 0f
                vz = 0f
            }
            val dx = x - oldX
            val dz = z - oldZ
            val actual = if (dx != 0f || dz != 0f) sqrt(dx * dx + dz * dz) / dt else 0f
            val fire = curious && lookAtFire && hasFireplace
            val face = when {
                fire -> atan2(hearthX - x, hearthZ - z) * 360f / TAU
                curious || cheering -> atan2(-x, -z) * 360f / TAU
                actual > .035f -> atan2(dx, dz) * 360f / TAU
                else -> yaw
            }
            val turn = angleDelta(yaw, face)
            // Let the eyes lead the turn, then let the body catch up without staring straight ahead.
            val lead = if (curious) turn.coerceIn(-24f, 24f) * .72f else 0f
            val response = if (curious) 2.8f else 9f
            yaw = (yaw + (turn - lead) * (1f - exp(-response * dt))) % 360f
            val look = if (curious || cheering) angleDelta(yaw, face).coerceIn(-40f, 40f) else 0f
            gaze = lerp(gaze, look, 1f - exp(-8f * dt))

            if (actual > .22f) {
                untilStep -= dt
                if (untilStep <= 0f) {
                    val yawRad = yaw * TAU / 360f
                    val spray = slide > .2f
                    val side = if (spray) .085f * sin(effectTime * 39f) else 0f
                    footsteps.emit(floor, rangeX, rangeZ, x - sin(yawRad) * .12f + cos(yawRad) * side,
                        z - cos(yawRad) * .12f - sin(yawRad) * side)
                    untilStep = if (spray) .055f else .30f + .04f * sin(effectTime * 3f)
                }
            } else untilStep = 0f
            moveAmp = lerp(moveAmp, (actual * 2.6f).coerceAtMost(1f), 1f - exp(-14f * dt))
            stride = (stride + dt * moveAmp * when (type) {
                "snowman" -> 6.4f
                "penguin" -> 11.3f
                "gingerbread_man" -> 14.2f
                "reindeer" -> 9.9f
                else -> 10.4f
            }) % TAU
            val attention = if (curious) smooth((minOf(t, 1f - t) * 5f).coerceAtMost(1f)) else 0f
            animateGait(type, t, turn, play, cheer, slide)
            if (!runJoints) return
            val joints = rig ?: return
            articulate(joints, type, t, play, cheer, slide, attention)
        }

        private fun animateGait(type: String, t: Float, turn: Float, play: Float, cheer: Float, slide: Float) {
            val step = sin(stride) * moveAmp
            val bounce = abs(step)
            var pitch = 0f
            var roll = 0f
            var stretch = 0f
            var lift = 0f
            twist = 0f
            when (type) {
                "snowman" -> {
                    val doubleHop = behavior == Behavior.PLAYFUL_EMOTE || behavior == Behavior.CHEER
                    val hop = if (doubleHop) abs(sin(t * TAU)) else bounce
                    val energy = if (doubleHop) 1f else moveAmp
                    lift = (.14f + .075f * play) * hop
                    roll = 10f * step + 8f * play * sin(t * TAU)
                    pitch = 6f * cos(stride) * moveAmp
                    stretch = (.20f * hop - .10f * energy).coerceIn(-.10f, .10f)
                }
                "penguin" -> {
                    lift = .037f * bounce * (1f - slide) + size.d * targetScale * .39f * slide
                    roll = 16f * step * (1f - slide)
                    stretch = .06f * bounce - .10f * slide
                }
                "reindeer" -> {
                    lift = (.081f + .022f * step) * bounce + .19f * play
                    pitch = 6f * cos(stride * 2f) * moveAmp - 15f * play
                    roll = 4f * step
                    stretch = .094f * bounce - .044f * moveAmp
                }
                "arctic_fox" -> {
                    lift = .068f * bounce + .19f * play
                    roll = (-turn * .22f).coerceIn(-13f, 13f) * moveAmp
                    pitch = 6f * cos(stride * 2f) * moveAmp - 13f * play * cos(t * TAU * .5f)
                    stretch = .13f * bounce - .061f * moveAmp
                    if (behavior == Behavior.PLAYFUL_EMOTE) twist = 360f * smooth(t)
                }
                "gingerbread_man" -> {
                    lift = .072f * bounce + .245f * play
                    roll = 10f * step + 9f * play * sin(t * TAU)
                    twist = 13f * cos(stride) * moveAmp
                    stretch = .078f * sin(stride * 2f) * moveAmp
                }
                else -> {
                    lift = .052f * bounce + .112f * play
                    roll = 8f * step + 8f * play
                    stretch = .12f * bounce - .06f * moveAmp
                    if (behavior == Behavior.PLAYFUL_EMOTE) twist = 360f * smooth(t)
                }
            }
            if (behavior == Behavior.CHEER) {
                lift = .25f * cheer
                pitch = -9f * cheer
                roll = 12f * sin(t * TAU * 2f)
                if (type != "snowman") stretch = .09f * sin(t * TAU * 2f)
            }
            val nextPos = Poses.lift(lift)
            if (nextPos !== lastBodyPos) {
                lastBodyPos = nextPos
                body.setPosition(nextPos)
            }
            val nextRot = Poses.yaw(yaw + twist)
            if (nextRot !== lastBodyRot) {
                lastBodyRot = nextRot
                body.setQuaternion(nextRot)
            }
            val nextPoseRot = if (slide > 0f) Poses.slide(slide) else Poses.tilt(pitch, roll)
            if (nextPoseRot !== lastPoseRot) {
                lastPoseRot = nextPoseRot
                pose.setEulerAngles(nextPoseRot)
            }
            val nextPoseScale = Poses.squash(stretch)
            if (nextPoseScale !== lastPoseScale) {
                lastPoseScale = nextPoseScale
                pose.setScaleVector(nextPoseScale)
            }
        }

        private fun articulate(j: ArticulatedRig, type: String, t: Float, play: Float, cheer: Float,
                               slide: Float, attention: Float) {
            val clock = effectTime
            val step = sin(stride) * moveAmp
            val joy = play + cheer
            val glance = sin(clock * 1.87f) * (1f - attention)
            val nod = lerp(sin(clock * 2.67f), cos(2f * stride), moveAmp)
            when (type) {
                "reindeer" -> {
                    val trot = 32f * step * (1f - joy)
                    j.legFl?.setEulerAngles(Poses.jointPitch(trot - 42f * joy))
                    j.legFr?.setEulerAngles(Poses.jointPitch(-trot - 42f * joy))
                    j.legBl?.setEulerAngles(Poses.jointPitch(-trot + 24f * joy))
                    j.legBr?.setEulerAngles(Poses.jointPitch(trot + 24f * joy))
                    j.body?.setEulerAngles(Poses.jointPitch(-5f * joy + 2f * step))
                    j.head?.setEulerAngles(Poses.headPose(10f * nod - 14f * joy - 5f * attention,
                        22f * glance + gaze, 9f * attention))
                    j.tail?.setEulerAngles(Poses.jointYaw(28f * sin(clock * 7.6f)))
                }
                "arctic_fox" -> {
                    val left = 38f * step
                    val right = 38f * sin(stride + .35f) * moveAmp
                    j.legFl?.setEulerAngles(Poses.jointPitch(left - 19f * joy))
                    j.legFr?.setEulerAngles(Poses.jointPitch(right - 19f * joy))
                    j.legBl?.setEulerAngles(Poses.jointPitch(-left + 22f * joy))
                    j.legBr?.setEulerAngles(Poses.jointPitch(-right + 22f * joy))
                    val cock = lerp(16f * sin(clock * 2.21f), 23f, attention)
                    j.head?.setEulerAngles(Poses.headPose(6f * nod - 9f * joy, 24f * glance + gaze, cock))
                    val wag = lerp(sin(clock * 5.2f), sin(clock * 14.8f), joy)
                    j.tail?.setEulerAngles(Poses.jointPitchYaw(10f * cos(clock * 4.1f), 36f * wag))
                }
                "penguin" -> {
                    val burst = if (behavior == Behavior.PLAYFUL_EMOTE || behavior == Behavior.CHEER)
                        smooth((minOf(t, 1f - t) * 7f).coerceAtMost(1f)) else 0f
                    val doubleFlap = sin(4f * TAU * t + .85f * sin(2f * TAU * t))
                    val flap = 40f + 22f * lerp(sin(clock * 7.7f), doubleFlap, burst)
                    val kick = lerp(26f * step, 19f * sin(clock * 19f), slide)
                    j.wingL?.setEulerAngles(Poses.jointPitchRoll(38f * slide, flap))
                    j.wingR?.setEulerAngles(Poses.jointPitchRoll(38f * slide, -flap))
                    j.footL?.setEulerAngles(Poses.jointPitch(kick + 36f * slide))
                    j.footR?.setEulerAngles(Poses.jointPitch(-kick + 36f * slide))
                    j.head?.setEulerAngles(Poses.headPose(5f * nod - 21f * slide - 9f * cheer,
                        16f * glance + gaze, 14f * sin(clock * 4.2f)))
                }
                "snowman" -> {
                    val wave = sin(clock * 5.9f)
                    val both = maxOf(attention, joy)
                    val high = 21f + 19f * sin(clock * 10.4f)
                    val l = lerp(40f * wave, high, both)
                    val r = lerp(40f * wave, -high, both)
                    j.armL?.setEulerAngles(Poses.jointPitchRoll(16f * cos(clock * 5.9f), l))
                    j.armR?.setEulerAngles(Poses.jointPitchRoll(-16f * cos(clock * 5.9f), r))
                    j.head?.setEulerAngles(Poses.headPose(8f * nod, 16f * glance + gaze, 18f * sin(clock * 3.4f)))
                }
                "christmas_elf" -> {
                    val inspect = maxOf(attention, joy)
                    j.legL?.setEulerAngles(Poses.jointPitch(30f * step - 24f * joy))
                    j.legR?.setEulerAngles(Poses.jointPitch(-30f * step + 24f * joy))
                    j.armL?.setEulerAngles(Poses.jointPitchRoll(-34f * step, 52f * joy))
                    j.armR?.setEulerAngles(Poses.jointPitchRoll(lerp(34f * step, -36f, inspect), -32f * inspect))
                    j.head?.setEulerAngles(Poses.headPose(10f * nod - 9f * joy, 22f * glance + gaze, -11f * inspect))
                }
                "gingerbread_man" -> {
                    val wave = joy * (37f + 18f * sin(clock * 13f))
                    j.legL?.setEulerAngles(Poses.jointPitchRoll(42f * step, 25f * joy))
                    j.legR?.setEulerAngles(Poses.jointPitchRoll(-42f * step, -25f * joy))
                    j.armL?.setEulerAngles(Poses.jointPitchRoll(-44f * step, wave))
                    j.armR?.setEulerAngles(Poses.jointPitchRoll(44f * step, -wave))
                    j.head?.setEulerAngles(Poses.headPose(-9f * joy, 20f * glance + gaze, 18f * sin(clock * 4.9f)))
                }
            }
        }
    }

    private companion object {
        const val TICK_30HZ = .032f
        const val TICK_20HZ = .050f
    }
}

@MainThread
internal fun nativeCreature(parent: Entity, r: SceneResourceRegistry, type: String, size: ModelSize, color: String) {
    val h = size.h
    val w = size.w
    val d = size.d
    val coat = r.pbr(when (type) {
        "penguin" -> "#20385B"
        "snowman", "arctic_fox" -> "#E2F7FF"
        else -> color
    })
    val scarf = r.pbr(RUBY)
    val dark = r.pbr("#34232C")
    parent.part("body", r.sphere, coat, w * .85f, h * .6f, d * .84f, y = h * .30f)
    parent.part("head", r.sphere, coat, w * .72f, h * .42f, d * .63f, y = h * .71f, z = d * .13f)
    parent.part("scarf", r.cylinder, scarf, .72f * w, .078f * h, d * .69f, y = .53f * h)
    for (side in -1..1 step 2) {
        val sign = side + 1
        parent.part("eye_$sign", r.sphere, dark, .045f * h, x = side * .13f * w, y = h * .74f, z = .42f * d)
        if (type == "reindeer" || type == "arctic_fox") {
            parent.part("ear_$sign", r.cone, coat, .18f * w, .22f * h, .13f * d,
                x = side * w * .21f, y = .89f * h, z = .12f * d)
        }
    }
    parent.part("nose", r.sphere, if (type == "reindeer") scarf else r.pbr(AMBER), .092f * h,
        y = .65f * h, z = .45f * d)
    if (type == "christmas_elf") parent.part("hat", r.cone, scarf, w * .78f, h * .24f, w * .78f, y = h * .88f)
}

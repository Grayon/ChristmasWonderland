package com.genesislab.christmas.spatial

import android.os.SystemClock
import androidx.annotation.MainThread
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.ORB_LIMIT
import com.genesislab.christmas.core.model.OrbInstance
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.xr.TwoHandOrbMath
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Job
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@MainThread
internal class WorkbenchRingView(
    stage: Entity,
    private val resources: SceneResourceRegistry,
    private val catalog: ChristmasCatalog,
    private val targets: MutableSet<Entity>,
) {
    private val anchorRoot = stage.child("workbench")
    var anchorPosition = Vector3(0f, .90f, -.64f)
        private set
    var anchorYawDeg = 0f
        private set
    private var c = 1f
    private var s = 0f
    private val handleOffset = Vector3(0f, -.012f, .275f)
    // Placed low and well to the outer front-right of the turntable so crafting & forward throws never touch it,
    // while aligning naturally with the 14-28cm hand-front hold depth when intentionally discarding a room item.
    private val trashOffset = Vector3(.56f, -.180f, -.16f)
    private val handle = resources.moveHandle(anchorRoot, "workbench_move_handle", "拖动调整合成台位置",
        Vector3(.26f, .055f, .065f))
    val handleEntities = setOf(handle)

    private val carouselOrbit = Array(720) { i ->
        val rad = i * .5f * TAU / 360f
        Vector3(CAROUSEL_RADIUS * sin(rad), .059f, -CAROUSEL_RADIUS * cos(rad))
    }
    private var carouselYawDeg = 0f
    private var carouselSpeed = CAROUSEL_IDLE_DEG_PER_SEC

    private fun slotHomeAt(slotIndex: Int, baseYawDeg: Float = carouselYawDeg): Vector3 {
        val deg = baseYawDeg + ((slotIndex % ORB_LIMIT + ORB_LIMIT) % ORB_LIMIT) * (360f / ORB_LIMIT)
        return carouselOrbit[((deg * 2f).roundToInt() % 720 + 720) % 720]
    }

    fun setAnchorPose(pos: Vector3, yawDeg: Float) {
        if (!pos.isFinite() || !yawDeg.isFinite()) return
        anchorPosition = pos
        anchorYawDeg = yawDeg
        val rad = yawDeg * TAU / 360f
        c = cos(rad)
        s = sin(rad)
        anchorRoot.transform().apply {
            setPosition(pos)
            setEulerAngles(EulerAngles(0f, yawDeg, 0f))
        }
    }

    fun moveAnchorBy(delta: Vector3, floorY: Float, ceilingY: Float) {
        val p = anchorPosition + delta
        val minY = floorY + .42f
        setAnchorPose(Vector3(p.x.coerceIn(-8f, 8f), p.y.coerceIn(minY, maxOf(minY, ceilingY - .35f)),
            p.z.coerceIn(-8f, 8f)), anchorYawDeg)
    }

    fun workbenchCenterWorld() = anchorPosition + Vector3(0f, .059f, 0f)
    fun worldToLocal(p: Vector3) = worldDeltaToLocal(p - anchorPosition)
    fun localToWorld(p: Vector3) = anchorPosition + Vector3(c * p.x + s * p.z, p.y, c * p.z - s * p.x)
    fun worldDeltaToLocal(delta: Vector3) =
        Vector3(c * delta.x - s * delta.z, delta.y, s * delta.x + c * delta.z)

    private val ring = anchorRoot.child("holly_ring")
    private val ringTransform = ring.transform()
    private val breath = trajectory(32) { Vector3(0f, .008f * it, 0f) }
    private val shake = trajectory(32) { Vector3((it - .5f) * .04f, 0f, 0f) }
    private val orbs = ArrayList<Orb>(ORB_LIMIT)
    private val sparks = SparkPool(anchorRoot.child("alchemy_sparks"), resources, 28, GOLD, ICE, RUBY)
    private val arc = anchorRoot.child("magnetic_arc")
    private var arcVisible = false
    private val beads = Array(9) { i ->
        LightPoint(arc, "crystal_$i", resources.diamond, resources.unlitOpaque(if (i % 2 == 0) GOLD else ICE),
            fadeable = false)
    }
    private val trashBin = anchorRoot.child("trash_bin")
    private val trashVisual = trashBin.child("trash_bin_visual")
    private val trashVisualTransform = trashVisual.transform()
    private val trashVortex = trashVisual.child("trash_vortex")
    private val trashVortexTransform = trashVortex.transform()
    private val trashHalo = trashVisual.child("trash_capture_halo")
    private var trashHighlighted = false
    private var trashPulseAge = 1f
    private var lastTrashScale: Vector3? = null
    private var lastVortexRot: Quat? = null
    private val ringLoad: Job
    private val draggedByPointer = LinkedHashMap<Long, Orb>()
    private var magnet: Orb? = null
    private var time = 0f
    private var lastRingPos: Vector3? = null
    private var lastRingRot: Quat? = null

    init {
        setAnchorPose(anchorPosition, anchorYawDeg)
        handle.transform().setPosition(handleOffset)
        val initPos = breath.at(.5f)
        val initRot = Poses.yaw(0f)
        lastRingPos = initPos
        lastRingRot = initRot
        ringTransform.setPosition(initPos)
        ringTransform.setScaleVector(Vector3(.98f, .98f, .98f))
        // Initialize shared immutable pose samples before the first ECS frame.
        ringTransform.setQuaternion(initRot)
        val fallback = ring.child("evergreen")
        fallback.part("holly", resources.torus(.235f, .014f), resources.pbr("#176343"))
        fallback.part("gilt", resources.torus(.254f, .0024f), resources.unlitOpaque(GOLD))
        ringLoad = resources.mount(ring, fallback, "workbench_holly_ring")
        arc.enabled = false
        mountTrashBin()
    }

    private fun mountTrashBin() {
        trashBin.transform().setPosition(trashOffset)
        // Pure visual receptacle (no CollisionComponent) so it never intercepts pointer rays or nearby orb grabs.
        // SDK torus meshes lie in the horizontal XZ plane by default (matching drop_reticle and holly_ring).
        trashVisual.part("bin_pedestal", resources.torus(.062f, .006f), resources.pbr(GOLD, emissive = true), y = -.066f)
        trashVisual.part("bin_lower", resources.cylinder, resources.pbr("#8E1E32"), .116f, .070f, .116f, y = -.031f)
        trashVisual.part("bin_upper", resources.cylinder, resources.pbr("#B4253E"), .142f, .068f, .142f, y = .033f)
        for (i in 0 until 4) {
            val rad = i * TAU * .25f + TAU * .125f
            trashVisual.part(
                "bin_rib_$i", resources.box, resources.pbr(GOLD),
                .010f, .128f, .010f, x = .065f * cos(rad), y = .002f, z = .065f * sin(rad),
            )
        }
        trashVisual.part("bin_rim", resources.torus(.073f, .0065f), resources.unlitOpaque(GOLD), y = .068f)
        trashVisual.part("bin_portal", resources.cylinder, resources.pbr("#240A1C"), .134f, .007f, .134f, y = .064f)
        trashVortexTransform.setPosition(Vector3(0f, .074f, 0f))
        trashVortex.part("cross_a", resources.box, resources.unlitOpaque(FLUOR_RUBY), .072f, .005f, .011f)
        trashVortex.part("cross_b", resources.box, resources.unlitOpaque(FLUOR_RUBY), .011f, .005f, .072f)
        for (i in 0 until 4) {
            val rad = i * TAU * .25f
            trashVortex.part(
                "mote_$i", resources.diamond, resources.unlitOpaque(if (i % 2 == 0) GOLD else FLUOR_RUBY),
                .014f, x = .048f * cos(rad), y = .005f, z = .048f * sin(rad),
            )
        }
        trashHalo.transform().setPosition(Vector3(0f, .078f, 0f))
        trashHalo.part("halo_outer", resources.torus(.114f, .0055f), resources.unlitOpaque(FLUOR_RUBY))
        trashHalo.part("halo_inner", resources.torus(.088f, .0038f), resources.unlitOpaque(GOLD))
        LightPoint(trashHalo, "halo_bloom", resources.floorQuad, resources.bloom(FLUOR_RUBY, .85f)).apply {
            tc.setScaleVector(Poses.size(.28f))
            setOpacity(1f)
        }
        trashHalo.enabled = false
    }

    fun trashBinMouthWorld(): Vector3 =
        localToWorld(Vector3(trashOffset.x, trashOffset.y + .072f, trashOffset.z))

    fun setTrashHighlight(active: Boolean) {
        if (trashHighlighted == active) return
        trashHighlighted = active
        trashHalo.enabled = active
    }

    fun celebrateTrashDiscard() {
        trashPulseAge = 0f
        sparks.emit(Vector3(trashOffset.x, trashOffset.y + .10f, trashOffset.z), .19f, 18, RUBY, GOLD)
    }

    @MainThread
    private inner class Orb(val state: OrbInstance) {
        val def = catalog[state.elementId]
        var pointer: Long? = null
        val anchor = anchorRoot.child("slot_${state.slotIndex}_${state.instanceId}")
        val anchorTransform = anchor.transform()
        val hit = anchor.child("orb_${state.instanceId}_${state.elementId}")
        val hitTransform = hit.transform()
        val visual = hit.child("orb_visual")
        val visualTransform = visual.transform()
        // Keep near-eye orb idle state 100% opaque; show active gold ring + soft glow ONLY while active.
        val halo = hit.part("selection_halo", resources.torus(.065f, .0026f), resources.unlitOpaque(GOLD))
        val haloTransform = halo.transform()
        private var haloVisible = false
        private var lastHitPos: Vector3? = null
        private var lastVisualRot: Quat? = null
        private var lastHaloScale: Vector3? = null
        val load: Job
        var position = slotHomeAt(state.slotIndex)
        var offset = 0f
        var lift = 0f
        private val cruiseRate = 26f + (state.slotIndex % 4) * 4f
        private var spinRate = cruiseRate
        var angle = 0f
        var selected = false
        var rejectAge = 1f
        var returning: Array<Vector3>? = null
        var returnAge = 0f
        var throwVx = 0f
        var throwVy = 0f
        var throwVz = 0f
        var peakVx = 0f
        var peakVy = 0f
        var peakVz = 0f
        var peakTimeMs = 0L
        var lastDragMs = 0L

        fun resetThrowState() {
            throwVx = 0f
            throwVy = 0f
            throwVz = 0f
            peakVx = 0f
            peakVy = 0f
            peakVz = 0f
            peakTimeMs = 0L
            lastDragMs = 0L
        }

        init {
            anchorTransform.setPosition(position)
            resources.attachInteractiveHitBox(hit, resources.sphereShape(.064f), def.nameZh, "点选或拖动合成")
            targets.add(hit)
            LightPoint(halo, "active_aura", resources.quad, resources.bloom(def.accentHex, .42f)).apply {
                tc.setScaleVector(Poses.size(.145f))
                setOpacity(1f)
            }
            halo.enabled = false
            val native = visual.part("pearl", resources.sphere, resources.pbr(def.accentHex), .082f)
            val size = modelSizes.getValue(def.modelName)
            val scale = when (size.pivot) {
                Pivot.CENTER -> .98f
                Pivot.BOTTOM_CENTER, Pivot.TOP_CENTER, Pivot.LEDGE_TOP -> .080f / size.span
                Pivot.BACK_CENTER -> .084f / size.span
            }
            val y = when (size.pivot) {
                Pivot.BOTTOM_CENTER -> -size.h * scale * .5f
                Pivot.TOP_CENTER -> size.h * scale * .5f
                else -> 0f
            }
            val z = if (size.pivot == Pivot.BACK_CENTER) -size.d * scale * .5f else 0f
            load = resources.mount(visual, native, def.modelName, scale, y, z)
        }

        fun move(p: Vector3) {
            position = p
            anchorTransform.setPosition(p)
        }

        fun resetHitOffset() {
            lastHitPos = Vector3.ZERO
            hitTransform.setPosition(Vector3.ZERO)
        }

        fun tick(dt: Float) {
            val path = returning
            if (path != null) {
                returnAge += dt
                if (returnAge >= .48f) {
                    returning = null
                    move(slotHomeAt(state.slotIndex))
                } else move(path.at(returnAge / .48f))
            } else if (pointer == null) {
                val homeNow = slotHomeAt(state.slotIndex)
                if (homeNow !== position) move(homeNow)
            }
            lift = lerp(lift, if (selected) .045f else 0f, 1f - exp(-13f * dt))
            val phase = time * 2.3f + state.slotIndex * 1.7f
            val settle = if (returning == null) 1f else smooth(returnAge / .48f)
            offset = if (pointer != null) 0f else (lift + .006f * sin(phase)) * settle
            val nextHitPos = Poses.lift(offset)
            if (nextHitPos !== lastHitPos) {
                lastHitPos = nextHitPos
                hitTransform.setPosition(nextHitPos)
            }
            spinRate = lerp(spinRate, if (selected || pointer != null) 96f else cruiseRate, 1f - exp(-10f * dt))
            angle = (angle + dt * spinRate) % 360f
            val nextRot = Poses.yaw(angle)
            if (nextRot !== lastVisualRot) {
                lastVisualRot = nextRot
                visualTransform.setQuaternion(nextRot)
            }
            if (rejectAge < .36f) {
                rejectAge += dt
                val f = (1f - rejectAge / .36f).coerceAtLeast(0f)
                visualTransform.setPosition(shake.at(.5f + .5f * f * sin(rejectAge * 65f)))
            }
            val lit = selected || pointer != null || this === magnet
            if (haloVisible != lit) {
                haloVisible = lit
                halo.enabled = lit
            }
            if (lit) {
                val nextScale = Poses.size(1f + .06f * sin(time * 7f))
                if (nextScale !== lastHaloScale) {
                    lastHaloScale = nextScale
                    haloTransform.setScaleVector(nextScale)
                }
            }
        }
    }

    fun sync(snapshot: GameSnapshot) {
        for (i in orbs.lastIndex downTo 0) {
            val orb = orbs[i]
            if (orb.state in snapshot.orbs) continue
            orb.pointer?.let { release(it) }
            if (orb === magnet) showArc(orb, null)
            targets.remove(orb.hit)
            orb.load.cancel()
            orb.anchor.destroy()
            orbs.removeAt(i)
        }
        for (state in snapshot.orbs) {
            val orb = orbs.find { it.state.instanceId == state.instanceId } ?: Orb(state).also { orbs.add(it) }
            val selected = snapshot.selectedOrbId == state.instanceId
            if (orb.selected != selected) {
                orb.selected = selected
                orb.hit.components[AccessibilityComponent::class.java]?.value =
                    if (selected) "已选，点另一球合成" else "点选或拖动合成"
            }
        }
    }

    fun idOf(entity: Entity) = orbs.find { it.hit.id == entity.id }?.state?.instanceId
    fun probe(probe: TargetProbe) {
        val a = anchorPosition
        val reach = if (probe.gaze) .14f else .12f
        for (i in orbs.indices) {
            val orb = orbs[i]
            if (orb.pointer != null) continue
            val p = orb.position
            probe.consider(orb.hit, a.x + c * p.x + s * p.z, a.y + p.y + orb.offset,
                a.z + c * p.z - s * p.x, reach)
        }
        val p = localToWorld(handleOffset)
        probe.consider(handle, p.x, p.y, p.z, .16f, .11f)
    }

    fun draggedId(pointerId: Long) = draggedByPointer[pointerId]?.state?.instanceId
    fun draggedElementId(pointerId: Long) = draggedByPointer[pointerId]?.state?.elementId
    fun draggedWorldPosition(pointerId: Long) = draggedByPointer[pointerId]?.let { localToWorld(it.position) }
    fun pointerFor(id: Long) = orbs.find { it.state.instanceId == id }?.pointer

    fun lockedOrbIds(): Set<Long> {
        if (draggedByPointer.isEmpty() && magnet == null) return emptySet()
        val ids = HashSet<Long>(draggedByPointer.size + 1)
        for (orb in draggedByPointer.values) ids.add(orb.state.instanceId)
        magnet?.let { ids.add(it.state.instanceId) }
        return ids
    }

    fun begin(pointerId: Long, id: Long): Boolean {
        val orb = orbs.find { it.state.instanceId == id } ?: return false
        if (orb.pointer != null || pointerId in draggedByPointer) return false
        draggedByPointer[pointerId] = orb
        orb.pointer = pointerId
        orb.returning = null
        orb.resetThrowState()
        orb.lastDragMs = SystemClock.uptimeMillis()
        val at = orb.position
        orb.move(Vector3(at.x, at.y + orb.offset, at.z))
        orb.offset = 0f
        orb.resetHitOffset()
        return true
    }

    fun autoFusePartner(pointerId: Long) = draggedByPointer[pointerId]?.let { updateMagnet(it) }

    fun drag(pointerId: Long, delta: Vector3, reeling: Boolean = false): Long? {
        val orb = draggedByPointer[pointerId] ?: return null
        val now = SystemClock.uptimeMillis()
        val prevWorld = localToWorld(orb.position)
        val dtSec = (now - orb.lastDragMs).coerceIn(8L, 80L) / 1000f
        orb.lastDragMs = now
        val local = orb.position + worldDeltaToLocal(delta)
        val p = localToWorld(local)
        val nextLocal = if (p.x in -8f..8f && p.y in -3.5f..4.5f && p.z in -8f..8f) local else
            worldToLocal(Vector3(p.x.coerceIn(-8f, 8f), p.y.coerceIn(-3.5f, 4.5f), p.z.coerceIn(-8f, 8f)))
        orb.move(nextLocal)
        val nextWorld = localToWorld(nextLocal)
        if (reeling) {
            orb.resetThrowState()
            orb.lastDragMs = now
        } else {
            orb.throwVx = lerp(orb.throwVx, (nextWorld.x - prevWorld.x) / dtSec, .42f)
            orb.throwVy = lerp(orb.throwVy, (nextWorld.y - prevWorld.y) / dtSec, .42f)
            orb.throwVz = lerp(orb.throwVz, (nextWorld.z - prevWorld.z) / dtSec, .42f)
            var speed = sqrt(orb.throwVx * orb.throwVx + orb.throwVy * orb.throwVy + orb.throwVz * orb.throwVz)
            if (speed > 6.5f) {
                val limit = 6.5f / speed
                orb.throwVx *= limit
                orb.throwVy *= limit
                orb.throwVz *= limit
                speed = 6.5f
            }
            val peakSpeed = sqrt(orb.peakVx * orb.peakVx + orb.peakVy * orb.peakVy + orb.peakVz * orb.peakVz)
            if (speed >= peakSpeed || now - orb.peakTimeMs > 140L) {
                orb.peakVx = orb.throwVx
                orb.peakVy = orb.throwVy
                orb.peakVz = orb.throwVz
                orb.peakTimeMs = now
            }
        }
        return updateMagnet(orb)
    }

    private fun nearest(from: Orb, releasing: Boolean): Orb? {
        var target: Orb? = null
        var best = Float.MAX_VALUE
        for (i in orbs.indices) {
            val other = orbs[i]
            if (other === from) continue
            val d = distance(from, other)
            val held = other.pointer != null
            val near = when {
                !held -> d < .115f
                releasing -> TwoHandOrbMath.shouldCombineOnRelease(d)
                else -> TwoHandOrbMath.shouldLightArc(d)
            }
            if (!near || (target?.pointer != null && !held)) continue
            if (d < best || (held && target?.pointer == null)) {
                best = d
                target = other
            }
        }
        return target
    }

    private fun distance(a: Orb, b: Orb): Float {
        val dx = b.position.x - a.position.x
        val dy = b.position.y + b.offset - a.position.y
        val dz = b.position.z - a.position.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun updateMagnet(from: Orb): Long? {
        val target = nearest(from, releasing = false)
        showArc(from, target)
        return if (target?.pointer != null && TwoHandOrbMath.shouldAutoFuseHeldOrbs(distance(from, target)))
            target.state.instanceId else null
    }

    private fun showArc(from: Orb, target: Orb?) {
        val p = from.position
        magnet = target
        val showArc = target != null
        if (arcVisible != showArc) {
            arcVisible = showArc
            arc.enabled = showArc
        }
        if (target == null) return
        val q = target.position
        for (i in beads.indices) {
            val t = (i + 1) * .1f
            beads[i].tc.setPosition(Vector3(lerp(p.x, q.x, t),
                lerp(p.y, q.y + target.offset, t) + .055f * sin(t * TAU * .5f), lerp(p.z, q.z, t)))
        }
    }

    fun partnerId(pointerId: Long) = draggedByPointer[pointerId]?.let {
        nearest(it, releasing = true)?.state?.instanceId
    }

    fun outsideRing(pointerId: Long): Boolean {
        val p = draggedByPointer[pointerId]?.position ?: return false
        val y = p.y - .059f
        return p.x * p.x + y * y + p.z * p.z > .30f * .30f
    }

    /** Predicts world-space landing spot when releasing or flick-throwing a dragged orb into the room. */
    fun predictedOrbDropWorld(pointerId: Long, floorY: Float, ceilingY: Float): Pair<Vector3, Boolean>? {
        val orb = draggedByPointer[pointerId] ?: return null
        val worldNow = localToWorld(orb.position)
        val now = SystemClock.uptimeMillis()
        val curSpeed = sqrt(orb.throwVx * orb.throwVx + orb.throwVy * orb.throwVy + orb.throwVz * orb.throwVz)
        val peakSpeed = sqrt(orb.peakVx * orb.peakVx + orb.peakVy * orb.peakVy + orb.peakVz * orb.peakVz)
        val usePeak = now - orb.peakTimeMs <= 160L && peakSpeed > curSpeed
        val vx = if (usePeak) orb.peakVx else orb.throwVx
        val vy = if (usePeak) orb.peakVy else orb.throwVy
        val vz = if (usePeak) orb.peakVz else orb.throwVz
        val speed = if (usePeak) peakSpeed else curSpeed
        val fresh = now - orb.lastDragMs <= 240L
        val targetWorld = if (fresh && speed >= .55f) {
            val flightTime = (.36f + speed * .13f).coerceIn(.34f, .88f)
            Vector3(
                (worldNow.x + vx * flightTime).coerceIn(-6.5f, 6.5f),
                (worldNow.y + vy * flightTime * .40f).coerceIn(floorY, ceilingY - .15f),
                (worldNow.z + vz * flightTime).coerceIn(-6.5f, 6.5f),
            )
        } else worldNow
        val localTarget = worldToLocal(targetWorld)
        val ly = localTarget.y - .059f
        val isOutside = outsideRing(pointerId) ||
            (localTarget.x * localTarget.x + ly * ly + localTarget.z * localTarget.z > .33f * .33f)
        return targetWorld to isOutside
    }

    fun release(pointerId: Long) {
        val orb = draggedByPointer.remove(pointerId) ?: return
        orb.pointer = null
        orb.resetThrowState()
        val p = orb.position
        val q = slotHomeAt(orb.state.slotIndex, carouselYawDeg + carouselSpeed * .48f)
        orb.returnAge = 0f
        orb.returning = trajectory(32) { t ->
            val spring = 1f - exp(-6f * t) * cos(8f * t) * (1f - t)
            Vector3(lerp(p.x, q.x, spring), lerp(p.y, q.y, spring), lerp(p.z, q.z, spring))
        }
        showArc(orb, null)
        draggedByPointer.values.firstOrNull()?.let { updateMagnet(it) }
    }

    fun discover(midpoint: Vec3, first: Boolean) {
        sparks.emit(Vector3(midpoint.x, .059f, midpoint.z + .98f), if (first) .21f else .14f, if (first) 24 else 14)
    }

    fun reject(first: Long, second: Long) {
        for (orb in orbs) if (orb.state.instanceId == first || orb.state.instanceId == second) orb.rejectAge = 0f
    }

    fun resetEffects() = sparks.reset()

    fun update(dt: Float) {
        time += dt
        val desiredSpeed = if (magnet != null) 3.2f else CAROUSEL_IDLE_DEG_PER_SEC
        carouselSpeed = lerp(carouselSpeed, desiredSpeed, 1f - exp(-8f * dt))
        carouselYawDeg = (carouselYawDeg + dt * carouselSpeed) % 360f
        val nextRingRot = Poses.yaw(carouselYawDeg)
        if (nextRingRot !== lastRingRot) {
            lastRingRot = nextRingRot
            ringTransform.setQuaternion(nextRingRot)
        }
        val nextRingPos = breath.at(.5f + .5f * sin(time * 1.8f))
        if (nextRingPos !== lastRingPos) {
            lastRingPos = nextRingPos
            ringTransform.setPosition(nextRingPos)
        }
        for (i in orbs.indices) orbs[i].tick(dt)
        if (magnet != null) for (i in beads.indices) {
            val wave = .5f + .5f * sin(time * 14f - i * .82f)
            val bead = beads[i]
            bead.tc.setScaleVector(Poses.size(.006f + wave * .008f))
            bead.tc.setEulerAngles(Poses.tumble(time * 90f + i * 10f))
        }
        val vortexRate = if (trashHighlighted) 240f else 54f
        val nextVortexRot = Poses.yaw(time * vortexRate)
        if (nextVortexRot !== lastVortexRot) {
            lastVortexRot = nextVortexRot
            trashVortexTransform.setQuaternion(nextVortexRot)
        }
        if (trashPulseAge < .42f) trashPulseAge += dt
        val pulseBoost = if (trashPulseAge < .42f) .20f * sin((trashPulseAge / .42f) * TAU * .5f) else 0f
        val targetTrashScale = when {
            trashHighlighted -> 1.16f + .04f * sin(time * 9f) + pulseBoost
            pulseBoost > 0f -> 1f + pulseBoost
            else -> 1f
        }
        val nextTrashScale = Poses.size(targetTrashScale)
        if (nextTrashScale !== lastTrashScale) {
            lastTrashScale = nextTrashScale
            trashVisualTransform.setScaleVector(nextTrashScale)
        }
        sparks.update(dt)
    }

    private companion object {
        const val CAROUSEL_RADIUS = .235f
        const val CAROUSEL_IDLE_DEG_PER_SEC = 14f
    }

    fun clear() {
        draggedByPointer.clear()
        magnet = null
        ringLoad.cancel()
        for (orb in orbs) orb.load.cancel()
        orbs.clear()
        targets.clear()
        anchorRoot.destroy()
    }
}

package com.genesislab.christmas.spatial

import androidx.annotation.MainThread
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.model.GameSnapshot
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
    private val handleOffset = Vector3(0f, -.012f, .245f)
    private val handle = resources.moveHandle(anchorRoot, "workbench_move_handle", "拖动调整合成台位置",
        Vector3(.26f, .055f, .065f))
    val handleEntities = setOf(handle)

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
    private val orbs = ArrayList<Orb>(8)
    private val sparks = SparkPool(anchorRoot.child("alchemy_sparks"), resources, 24, GOLD, ICE)
    private val arc = anchorRoot.child("magnetic_arc")
    private var arcVisible = false
    private val beads = Array(9) { i ->
        LightPoint(arc, "crystal_$i", resources.diamond, resources.unlitOpaque(if (i % 2 == 0) GOLD else ICE),
            fadeable = false)
    }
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
        ringTransform.setScaleVector(Vector3(.86f, .86f, .86f))
        // Initialize shared immutable pose samples before the first ECS frame.
        ringTransform.setQuaternion(initRot)
        val fallback = ring.child("evergreen")
        fallback.part("holly", resources.torus(.232f, .014f), resources.pbr("#176343"))
        fallback.part("gilt", resources.torus(.251f, .002f), resources.unlitOpaque(GOLD))
        ringLoad = resources.mount(ring, fallback, "workbench_holly_ring")
        arc.enabled = false
    }

    @MainThread
    private inner class Orb(val state: OrbInstance) {
        val def = catalog[state.elementId]
        private val theta = (state.slotIndex % 4 * 2 + state.slotIndex / 4) * Math.PI / 4
        val slot = Vec3(.19f * sin(theta).toFloat(), .059f, -.19f * cos(theta).toFloat())
        var pointer: Long? = null
        val home = Vector3(slot.x, slot.y, slot.z)
        val anchor = anchorRoot.child("slot_${state.slotIndex}")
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
        var position = home
        var offset = 0f
        var lift = 0f
        private val cruiseRate = 26f + (state.slotIndex % 4) * 4f
        private var spinRate = cruiseRate
        var angle = 0f
        var selected = false
        var rejectAge = 1f
        var returning: Array<Vector3>? = null
        var returnAge = 0f

        init {
            anchorTransform.setPosition(home)
            resources.attachInteractiveHitBox(hit, resources.sphereShape(.068f), def.nameZh, "点选或拖动合成")
            targets.add(hit)
            LightPoint(halo, "active_aura", resources.quad, resources.bloom(def.accentHex, .42f)).apply {
                tc.setScaleVector(Poses.size(.145f))
                setOpacity(1f)
            }
            halo.enabled = false
            val native = visual.part("pearl", resources.sphere, resources.pbr(def.accentHex), .088f)
            val size = modelSizes.getValue(def.modelName)
            val scale = when (size.pivot) {
                Pivot.CENTER -> 1.04f
                Pivot.BOTTOM_CENTER, Pivot.TOP_CENTER, Pivot.LEDGE_TOP -> .084f / size.span
                Pivot.BACK_CENTER -> .088f / size.span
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
                    move(home)
                } else move(path.at(returnAge / .48f))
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
        val reach = if (probe.gaze) .14f else .085f
        for (i in orbs.indices) {
            val orb = orbs[i]
            if (orb.pointer != null) continue
            val p = orb.position
            probe.consider(orb.hit, a.x + c * p.x + s * p.z, a.y + p.y + orb.offset,
                a.z + c * p.z - s * p.x, reach)
        }
        if (!probe.gaze) {
            val p = localToWorld(handleOffset)
            probe.consider(handle, p.x, p.y, p.z, .11f)
        }
    }

    fun draggedId(pointerId: Long) = draggedByPointer[pointerId]?.state?.instanceId
    fun draggedElementId(pointerId: Long) = draggedByPointer[pointerId]?.state?.elementId
    fun draggedWorldPosition(pointerId: Long) = draggedByPointer[pointerId]?.let { localToWorld(it.position) }
    fun pointerFor(id: Long) = orbs.find { it.state.instanceId == id }?.pointer

    fun begin(pointerId: Long, id: Long): Boolean {
        val orb = orbs.find { it.state.instanceId == id } ?: return false
        if (orb.pointer != null || pointerId in draggedByPointer) return false
        draggedByPointer[pointerId] = orb
        orb.pointer = pointerId
        orb.returning = null
        val at = orb.position
        orb.move(Vector3(at.x, at.y + orb.offset, at.z))
        orb.offset = 0f
        orb.resetHitOffset()
        return true
    }

    fun autoFusePartner(pointerId: Long) = draggedByPointer[pointerId]?.let { updateMagnet(it) }

    fun drag(pointerId: Long, delta: Vector3): Long? {
        val orb = draggedByPointer[pointerId] ?: return null
        val local = orb.position + worldDeltaToLocal(delta)
        val p = localToWorld(local)
        orb.move(if (p.x in -8f..8f && p.y in -1f..4f && p.z in -8f..8f) local else
            worldToLocal(Vector3(p.x.coerceIn(-8f, 8f), p.y.coerceIn(-1f, 4f), p.z.coerceIn(-8f, 8f))))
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
                !held -> d < .14f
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
        return p.x * p.x + y * y + p.z * p.z > .34f * .34f
    }

    fun release(pointerId: Long) {
        val orb = draggedByPointer.remove(pointerId) ?: return
        orb.pointer = null
        val p = orb.position
        val q = orb.home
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
        val nextRingRot = Poses.yaw(time * 4.5f)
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
        sparks.update(dt)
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

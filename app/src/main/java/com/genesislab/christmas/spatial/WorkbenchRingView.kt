package com.genesislab.christmas.spatial

import androidx.annotation.MainThread
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.OrbInstance
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.model.isAccessoryElement
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Job
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

@MainThread
internal class WorkbenchRingView(
    stage: Entity,
    private val resources: SceneResourceRegistry,
    private val catalog: ChristmasCatalog,
    private val targets: MutableSet<Entity>,
) {
    private val root = stage.child("workbench")
    private val ring = root.child("holly_ring")
    private val ringTransform = ring.transform()
    private val breath = trajectory(32) { Vector3(0f, 1.141f + .008f * it, -.98f) }
    private val shake = trajectory(32) { Vector3((it - .5f) * .04f, 0f, 0f) }
    private val orbs = ArrayList<Orb>(8)
    private val sparks = SparkPool(root.child("alchemy_sparks"), resources, 24, GOLD, ICE)
    private val arc = root.child("magnetic_arc")
    private var arcVisible = false
    private val beads = Array(9) { i ->
        LightPoint(arc, "crystal_$i", resources.diamond, resources.unlitOpaque(if (i % 2 == 0) GOLD else ICE),
            fadeable = false)
    }
    private val ringLoad: Job
    private var dragged: Orb? = null
    private var magnet: Orb? = null
    private var time = 0f
    private var lastRingPos: Vector3? = null
    private var lastRingRot: Quat? = null

    init {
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
        val slot = ChristmasGameStore.orbPosition(state.slotIndex)
        val home = Vector3(slot.x, slot.y, slot.z)
        val anchor = root.child("slot_${state.slotIndex}")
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
            offset = if (this === dragged) 0f else (lift + .006f * sin(phase)) * settle
            val nextHitPos = Poses.lift(offset)
            if (nextHitPos !== lastHitPos) {
                lastHitPos = nextHitPos
                hitTransform.setPosition(nextHitPos)
            }
            spinRate = lerp(spinRate, if (selected || this === dragged) 96f else cruiseRate, 1f - exp(-10f * dt))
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
            val lit = selected || this === dragged || this === magnet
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
            if (orb === dragged || orb === magnet) release()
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
    val dragging get() = dragged != null
    val draggedId get() = dragged?.state?.instanceId

    val draggedElementId: String? get() = dragged?.state?.elementId
    val draggedPosition: Vector3? get() = dragged?.position
    val hasPartner get() = magnet != null

    fun begin(id: Long): Boolean {
        if (dragging) return false
        val orb = orbs.find { it.state.instanceId == id } ?: return false
        dragged = orb
        orb.returning = null
        val at = orb.position
        orb.move(Vector3(at.x, at.y + orb.offset, at.z))
        orb.offset = 0f
        orb.resetHitOffset()
        return true
    }

    fun drag(delta: Vector3) {
        val orb = dragged ?: return
        val p = orb.position
        val next = if (isAccessoryElement(orb.state.elementId)) {
            Vector3((p.x + delta.x).coerceIn(-3.2f, 3.2f), (p.y + delta.y).coerceIn(.10f, 2.55f),
                (p.z + delta.z).coerceIn(-4.5f, -.45f))
        } else {
            Vector3((p.x + delta.x).coerceIn(-.62f, .62f), (p.y + delta.y).coerceIn(.84f, 1.66f),
                (p.z + delta.z).coerceIn(-1.55f, -.50f))
        }
        orb.move(next)
        updateMagnet()
    }

    private fun updateMagnet() {
        val from = dragged ?: return
        val p = from.position
        var best = .14f * .14f
        var target: Orb? = null
        for (other in orbs) {
            if (other === from) continue
            val dx = other.position.x - p.x
            val dy = other.position.y + other.offset - p.y
            val dz = other.position.z - p.z
            val d2 = dx * dx + dy * dy + dz * dz
            if (d2 < best) {
                best = d2
                target = other
            }
        }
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

    fun partnerId(): Long? {
        updateMagnet()
        return magnet?.state?.instanceId
    }

    fun outsideRing(): Boolean {
        val p = dragged?.position ?: return false
        val y = p.y - 1.20f
        val z = p.z + .98f
        return p.x * p.x + y * y + z * z > .34f * .34f
    }

    fun release() {
        val orb = dragged ?: return
        val p = orb.position
        val q = orb.home
        orb.returnAge = 0f
        orb.returning = trajectory(32) { t ->
            val spring = 1f - exp(-6f * t) * cos(8f * t) * (1f - t)
            Vector3(lerp(p.x, q.x, spring), lerp(p.y, q.y, spring), lerp(p.z, q.z, spring))
        }
        dragged = null
        magnet = null
        if (arcVisible) {
            arcVisible = false
            arc.enabled = false
        }
    }

    fun discover(midpoint: Vec3, first: Boolean) {
        sparks.emit(Vector3(midpoint.x, midpoint.y, midpoint.z), if (first) .21f else .14f, if (first) 24 else 14)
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
        dragged = null
        magnet = null
        ringLoad.cancel()
        for (orb in orbs) orb.load.cancel()
        orbs.clear()
        targets.clear()
        root.destroy()
    }
}

package com.genesislab.christmas.spatial

import androidx.annotation.MainThread
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.PlacedRoomProp
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

@MainThread
internal class ChristmasLightingRig(stage: Entity) {
    private val root = stage.child("christmas_lighting_rig")
    private val hearth = root.child("hearth_light")
    private val tree = root.child("tree_light")
    private val accent = root.child("console_light")
    // PointLightComponent in PICO Spatial SDK 6.3.4 does not cast shadows; tighten radii to reduce overlap.
    private val fireLight = PointLightComponent(Color4(1f, .48f, .12f, 1f), 0f, 3.6f)
    private val treeLight = PointLightComponent(Color4(1f, .82f, .40f, 1f), 0f, 3.6f)
    private val consoleLight = PointLightComponent(Color4(1f, .88f, .68f, 1f), 1800f, 3.2f)
    private var hearthEnabled = false
    private var treeEnabled = false
    private var lastFireIntensity = 0f
    private var lastTreeIntensity = 0f
    private var lastConsoleIntensity = 1800f
    private var warmth = 0f
    private var disposed = false
    private var glowing = false
    private var festive = false
    private var flare = 0f
    private var time = 0f
    private var tickAccum = 0f

    init {
        root.child("festive_key").apply {
            transform().setEulerAngles(EulerAngles(-36f, 24f, 0f))
            components.set(DirectionalLightComponent(Color4(1f, .94f, .84f, 1f), 2600f, false).apply {
                castsShadowEnabled = false
            })
        }
        root.child("winter_rim").apply {
            transform().setEulerAngles(EulerAngles(-22f, -148f, 0f))
            components.set(DirectionalLightComponent(Color4(.72f, .88f, 1f, 1f), 950f, false).apply {
                castsShadowEnabled = false
            })
        }
        hearth.components.set(fireLight)
        tree.components.set(treeLight)
        hearth.enabled = false
        tree.enabled = false
        accent.transform().setPosition(Vector3(0f, 1.45f, -2.2f))
        accent.components.set(consoleLight)
    }

    fun sync(snapshot: GameSnapshot) {
        if (disposed) return
        val props = snapshot.props
        val fireplace = props.firstOrNull { it.elementId == "fireplace" }
        val fir = props.firstOrNull { it.elementId == "glowing_tree" }
            ?: props.firstOrNull { it.elementId == "xmas_tree" }
        if (fireplace == null) flare = 0f
        hearthEnabled = place(hearth, fireLight, hearthEnabled, fireplace, .36f, .28f)
        if (!hearthEnabled) lastFireIntensity = 0f
        treeEnabled = place(tree, treeLight, treeEnabled, fir, 1.15f, .25f)
        if (!treeEnabled) lastTreeIntensity = 0f
        glowing = fir?.elementId == "glowing_tree"
        festive = fireplace != null || snapshot.atmosphere.warmLightsActive || snapshot.atmosphere.auroraActive
        tickLights(0f, force = true)
    }

    private fun place(node: Entity, light: PointLightComponent, wasEnabled: Boolean,
                      prop: PlacedRoomProp?, y: Float, z: Float): Boolean {
        val active = prop != null
        if (prop == null) {
            if (wasEnabled) light.intensity = 0f
        } else {
            val p = prop.position
            val yaw = prop.yawDeg * TAU / 360f
            node.transform().setPosition(Vector3(p.x + z * sin(yaw), p.y + y, p.z + z * cos(yaw)))
        }
        if (wasEnabled != active) node.enabled = active
        return active
    }

    fun pulseFireplace() {
        if (!disposed && hearthEnabled) {
            flare = 1f
            tickLights(0f, force = true)
        }
    }

    fun update(dt: Float) {
        if (disposed) return
        time += dt
        tickAccum += dt
        if (tickAccum < LIGHT_TICK_INTERVAL) return
        val step = tickAccum
        tickAccum = 0f
        tickLights(step, force = false)
    }

    private fun tickLights(step: Float, force: Boolean) {
        if (hearthEnabled) {
            flare = (flare - step * 2.5f).coerceAtLeast(0f)
            val next = 5800f + hearthFlicker(time) * 1800f + flare * flare * 2000f
            lastFireIntensity = applyIntensity(fireLight, lastFireIntensity, next, force)
        }
        if (treeEnabled) {
            val next = if (glowing) 4000f + 400f * sin(time * 1.65f)
                else 3300f + 350f * sin(time * 1.4f)
            lastTreeIntensity = applyIntensity(treeLight, lastTreeIntensity, next, force)
        }
        warmth = lerp(warmth, if (festive) 1f else 0f, 1f - exp(-2.4f * step))
        val consoleNext = 1800f + warmth * (780f + 175f * sin(time * 1.1f) + 65f * cos(time * 1.67f))
        lastConsoleIntensity = applyIntensity(consoleLight, lastConsoleIntensity, consoleNext, force)
    }

    private fun applyIntensity(light: PointLightComponent, current: Float, next: Float, force: Boolean): Float {
        val delta = abs(next - current)
        if (!force && delta <= maxOf(.015f, abs(current) * .015f)) return current
        light.intensity = next
        return next
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        root.destroy()
    }

    private companion object {
        const val LIGHT_TICK_INTERVAL = .050f // 20 Hz
    }
}

internal fun hearthFlicker(t: Float) =
    sin(t * 9.3f) * .42f + sin(t * 19.7f) * .28f + cos(t * 33.1f) * .19f + sin(t * 55.7f) * .11f

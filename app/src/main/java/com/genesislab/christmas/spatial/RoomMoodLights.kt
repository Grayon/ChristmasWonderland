package com.genesislab.christmas.spatial

import androidx.annotation.MainThread
import com.genesislab.christmas.core.model.AtmosphereState
import com.genesislab.christmas.core.model.RoomSurface
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Permanent fixtures. Tracking refinements move their anchors without rebuilding any lights. */
@MainThread
internal class RoomMoodLights(parent: Entity, private val r: SceneResourceRegistry) {
    private val root = parent.child("room_mood_lights")
    private val front = FrontStrips()
    private val halo = TvHalo()
    private val leftWash = CornerWash("left_corner", 28f)
    private val rightWash = CornerWash("right_corner", -28f)
    private val console = root.child("console_lighting")
    private val consoleCore = LightPoint(console, "amber_core", r.box, r.unlitOpaque("#FFD685"), fadeable = false)
    private val consoleGlow = LightPoint(console, "front_glow", r.quad, r.stripGlow("#FFA238"))
    private val consolePool = LightPoint(console, "floor_wash", r.floorQuad, r.bloom("#FF9830"))
    private var consoleVisible = false
    private var time = 0f
    private var tickAccum = 0f
    private var warmth = 0f
    private var winter = 0f
    private var holiday = 0f
    private var warmthTarget = 0f
    private var winterTarget = 0f
    private var holidayTarget = 0f

    init {
        console.enabled = false
    }

    @MainThread
    private inner class FrontStrips {
        private val anchor = root.child("front_strips")
        private val cove = anchor.child("cove")
        private val core = LightPoint(cove, "led", r.box, r.unlitOpaque("#FFECC4"), fadeable = false)
        private val ribbon = LightPoint(cove, "ribbon", r.quad, r.stripGlow("#FFD98A"))
        private val base = anchor.child("baseboard")
        private val hairline = LightPoint(base, "led", r.box, r.unlitOpaque("#FFC862"), fadeable = false)
        private val pool = LightPoint(base, "gold_floor", r.floorQuad, r.bloom("#FFC862"))
        private val frost = LightPoint(base, "ice_wash", r.floorQuad, r.bloom("#7CD8FF"))
        private val waveGroup = cove.child("holiday_wave")
        private var visible = true
        private var waveActive = false
        private var iceActive = false
        private val accents = Array(3) { i ->
            val tint = when (i) {
                0 -> "#FF5263"
                1 -> "#FFE098"
                else -> "#4BFF9C"
            }
            LightPoint(waveGroup, "accent_$i", r.quad, r.stripGlow(tint)).apply {
                tc.setPosition(Vector3((i + .5f) / 3f - .5f, -.030f, .013f))
                tc.setScaleVector(Vector3(1.06f / 3f, .20f, 1f))
                tc.setEulerAngles(EulerAngles(26f, 0f, 0f))
            }
        }

        init {
            waveGroup.enabled = false
            frost.setVisible(false)
            core.tc.setScaleVector(Vector3(1f, .014f, .014f))
            ribbon.tc.setPosition(Vector3(0f, -.058f, .010f))
            ribbon.tc.setScaleVector(Vector3(1f, .44f, 1f))
            ribbon.tc.setEulerAngles(EulerAngles(18f, 0f, 0f))
            base.transform().setPosition(Vector3(0f, .025f, 0f))
            hairline.tc.setScaleVector(Vector3(1f, .011f, .011f))
            pool.tc.setPosition(Vector3(0f, -.012f, .11f))
            pool.tc.setScaleVector(Vector3(1.04f, 1f, .46f))
            frost.tc.setPosition(Vector3(0f, -.010f, .14f))
            frost.tc.setScaleVector(Vector3(1.04f, 1f, .50f))
        }

        fun show(enabled: Boolean) {
            if (visible == enabled) return
            visible = enabled
            anchor.enabled = enabled
        }

        fun layout(floorY: Float, coveY: Float, frontWallZ: Float, midX: Float, width: Float) {
            anchor.transform().apply {
                setPosition(Vector3(midX, floorY, frontWallZ + .04f))
                setScaleVector(Vector3(width, 1f, 1f))
            }
            cove.transform().setPosition(Vector3(0f, coveY - floorY, 0f))
        }

        fun illuminate(high: Float, low: Float) {
            if (!visible) return
            ribbon.setOpacity(high * .62f, OPACITY_EPSILON)
            pool.setOpacity(low * (.54f - .16f * winter), OPACITY_EPSILON)
            val showIce = winter > .001f
            if (iceActive != showIce) {
                iceActive = showIce
                frost.setVisible(iceActive)
            }
            if (iceActive) frost.setOpacity(winter * (.28f + .07f * sin(time * 1.65f)), OPACITY_EPSILON)
            val showWave = holiday > .001f
            if (waveActive != showWave) {
                waveActive = showWave
                waveGroup.enabled = waveActive
            }
            if (!waveActive) return
            for (i in accents.indices) {
                val wave = .5f + .5f * sin(time * 2.15f - i * 1.45f)
                accents[i].setOpacity(holiday * (.07f + .36f * wave * wave), OPACITY_EPSILON)
            }
        }
    }

    @MainThread
    private inner class TvHalo {
        private val anchor = root.child("tv_backlight")
        private val artGlow = LightPoint(root, "wall_art_glow", r.quad, r.bloom("#FFAD55"))
        private var visible = true
        private var tvMode = false
        private var anchorShown = true

        // 4 single-layer perimeter strips leave the centre of the 1.85 x 1.05 m screen clear.
        private fun edge(name: String, tint: String, x: Float, y: Float,
                         width: Float, height: Float) = LightPoint(anchor, name, r.quad, r.bloom(tint)).apply {
            tc.setPosition(Vector3(x, y, 0f))
            tc.setScaleVector(Vector3(width, height, 1f))
        }

        private val strips = arrayOf(
            edge("glow_top", "#FFD67A", 0f, .565f, 2.24f, .44f),
            edge("glow_bottom", "#FFAC48", 0f, -.545f, 2.18f, .36f),
            edge("glow_left", "#FFA240", -.970f, 0f, .46f, 1.42f),
            edge("glow_right", "#FFA240", .970f, 0f, .46f, 1.42f),
        )

        private fun setAnchorVisible(show: Boolean) {
            if (anchorShown == show) return
            anchorShown = show
            anchor.enabled = show
        }

        fun hide() {
            visible = false
            setAnchorVisible(false)
            artGlow.setVisible(false)
        }

        fun layout(tvWallCenterX: Float, floorY: Float, coveY: Float, frontWallZ: Float,
                   stripWidth: Float, tvCenterY: Float?, livingRoomTvMode: Boolean) {
            visible = true
            tvMode = livingRoomTvMode
            setAnchorVisible(tvMode)
            artGlow.setVisible(!tvMode)
            if (tvMode) {
                val tvY = (tvCenterY ?: (floorY + 1.48f)).coerceIn(floorY + 1.05f, coveY - .58f)
                anchor.transform().setPosition(Vector3(tvWallCenterX, tvY, frontWallZ + .03f))
            } else {
                val wallArtY = floorY + (coveY - floorY) * .54f
                artGlow.tc.setPosition(Vector3(tvWallCenterX, wallArtY, frontWallZ + .035f))
                artGlow.tc.setScaleVector(Vector3(stripWidth * .62f, (coveY - floorY) * .58f, 1f))
            }
        }

        fun illuminate(pulse: Float) {
            if (!visible) return
            if (!tvMode) {
                artGlow.setOpacity((.11f + .17f * warmth) * pulse, OPACITY_EPSILON)
                return
            }
            val base = (.24f + .36f * warmth + .12f * holiday) * pulse
            for (i in strips.indices) {
                val shimmer = if (holiday > .001f) .04f * holiday * sin(time * 1.35f + i * 1.57f) else 0f
                strips[i].setOpacity(base + shimmer, OPACITY_EPSILON)
            }
        }
    }

    @MainThread
    private inner class CornerWash(name: String, yaw: Float) {
        private val anchor = root.child(name)
        private val plume = LightPoint(anchor, "warm_plume", r.quad, r.bloom("#FFB85C"))

        init {
            anchor.transform().setQuaternion(Poses.yaw(yaw))
            plume.tc.setScaleVector(Vector3(1.05f, 1.24f, 1f))
        }

        fun layout(x: Float, floorY: Float, frontWallZ: Float) {
            anchor.transform().setPosition(Vector3(x, floorY + .65f, frontWallZ + .14f))
        }

        fun illuminate(level: Float) {
            plume.setOpacity(.44f * level, OPACITY_EPSILON)
        }
    }

    fun layout(room: RoomChristmasAtmosphere.LivingRoom, ceilingY: Float, frontWall: RoomSurface?,
               tables: List<RoomSurface>) {
        val floorY = room.ground.center.y
        val effCeilingY = floorY + (ceilingY - floorY).coerceIn(2.25f, 3.15f)
        val coveY = effCeilingY - .12f
        val frontWallZ = (frontWall?.center?.z ?: room.floorMinZ + .04f).coerceIn(-5.2f, -1.6f)
        val stripWidth = room.frontSpan(frontWall)
        val midX = room.frontCenter(frontWall, stripWidth)
        val tvWallCenterX = frontWall?.center?.x?.coerceIn(-.4f, .4f) ?: midX
        val tvConsole = tables.firstOrNull {
            abs(it.center.x - tvWallCenterX) <= .85f && it.center.z in -4.8f..-1.9f &&
                abs(it.center.z - frontWallZ) <= 1.25f && it.width >= 1.1f
        }
        val hasFrontWall = !room.ground.isLive ||
            (frontWall != null && frontWall.isLive && frontWall.center.z in -5.2f..-1.6f)
        front.show(hasFrontWall)
        if (hasFrontWall) {
            val livingRoomTvMode = frontWallZ in -4.8f..-2.2f && tvConsole != null
            val tvCenterY = tvConsole?.let { it.center.y + .84f }
            front.layout(floorY, coveY, frontWallZ, midX, stripWidth)
            halo.layout(tvWallCenterX, floorY, coveY, frontWallZ, stripWidth, tvCenterY, livingRoomTvMode)
        } else {
            halo.hide()
        }
        leftWash.layout(midX - stripWidth * .46f, floorY, frontWallZ)
        rightWash.layout(midX + stripWidth * .46f, floorY, frontWallZ)

        val table = tvConsole ?: tables.firstOrNull { abs(it.center.x) <= 1.2f && it.center.z in -4.8f..-1.4f }
        val showConsole = table != null
        if (consoleVisible != showConsole) {
            consoleVisible = showConsole
            console.enabled = showConsole
        }
        if (table != null) layoutConsole(table, floorY)
        applyMood(0f)
    }

    private fun layoutConsole(table: RoomSurface, floorY: Float) {
        val p = table.center
        val consoleWidth = if (table.width >= 1.6f) maxOf(table.width, 2.55f).coerceAtMost(3.2f)
            else table.width.coerceIn(.45f, 2.55f)
        val y = (p.y - .07f).coerceAtLeast(floorY + .04f)
        val yaw = table.yawDeg * TAU / 360f
        val facing = if (sin(yaw) * p.x + cos(yaw) * p.z > 0f) -1f else 1f
        val lip = .06f * facing
        console.transform().apply {
            setPosition(Vector3(p.x, y, p.z))
            setQuaternion(yawRotation(table.yawDeg))
            setScaleVector(Vector3(consoleWidth, 1f, 1f))
        }
        consoleCore.tc.setPosition(Vector3(0f, 0f, lip))
        consoleCore.tc.setScaleVector(Vector3(1f, .012f, .012f))
        consoleGlow.tc.setPosition(Vector3(0f, -.055f, lip + .008f * facing))
        consoleGlow.tc.setEulerAngles(EulerAngles(22f * facing, 0f, 0f))
        consoleGlow.tc.setScaleVector(Vector3(1.02f, .30f, 1f))
        consolePool.tc.setPosition(Vector3(0f, floorY + .010f - y, lip + .14f * facing))
        consolePool.tc.setScaleVector(Vector3(1.12f, 1f, .68f))
    }

    fun syncMode(mode: AtmosphereState, hasFireplace: Boolean, hasTree: Boolean) {
        val fire = if (hasFireplace) .24f else 0f
        val tree = if (hasTree) .19f else 0f
        val bulbs = if (mode.warmLightsActive) .34f else 0f
        val sky = if (mode.auroraActive) .29f else 0f
        val snow = if (mode.snowfallActive) .48f else 0f
        val frost = if (mode.wonderlandFrostActive) .37f else 0f
        winterTarget = (snow + frost + sky).coerceAtMost(1f)
        holidayTarget = (bulbs * 1.6f + sky * 2f + winterTarget * .47f).coerceAtMost(1f)
        // Reserve the last rise for the finale, even when every other effect is already on.
        warmthTarget = if (mode.santaSleighFlying) 1f else
            .70f * (fire + tree + bulbs + sky + .23f * winterTarget)
        tickAccum = TICK_INTERVAL
    }

    fun tick(dt: Float) {
        time += dt
        tickAccum += dt
        if (tickAccum < TICK_INTERVAL) return
        val step = tickAccum
        tickAccum = 0f
        applyMood(step)
    }

    private fun applyMood(step: Float) {
        if (step > 0f) {
            val response = 1f - exp(-2.3f * step)
            warmth = lerp(warmth, warmthTarget, response)
            winter = lerp(winter, winterTarget, response)
            holiday = lerp(holiday, holidayTarget, response)
        }
        val pulse = 1f + .026f * sin(time * 1.07f)
        val high = (.32f + .63f * warmth) * pulse
        val low = (.38f + .54f * warmth) * pulse
        front.illuminate(high, low)
        halo.illuminate(pulse)
        if (consoleVisible) {
            val consoleLevel = (.55f + .40f * warmth) * pulse
            consoleGlow.setOpacity(.65f * consoleLevel, OPACITY_EPSILON)
            consolePool.setOpacity(.54f * consoleLevel, OPACITY_EPSILON)
        }
        val corner = .48f + .47f * warmth
        leftWash.illuminate(corner * pulse)
        rightWash.illuminate(corner * (1f + .026f * sin(time * 1.07f + .85f)))
    }

    fun clear() = root.destroy()

    private companion object {
        const val TICK_INTERVAL = .065f // ~15 Hz
        const val OPACITY_EPSILON = .008f
    }
}

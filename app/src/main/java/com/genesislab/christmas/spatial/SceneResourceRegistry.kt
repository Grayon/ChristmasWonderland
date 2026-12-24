package com.genesislab.christmas.spatial

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal const val GOLD = "#FFD872"
internal const val ICE = "#BFF4FF"
internal const val RUBY = "#FF475B"
internal const val MINT = "#53FBA9"
internal const val AMBER = "#FF923A"
internal const val FLUOR_GOLD = "#FFE178"
internal const val FLUOR_RUBY = "#FF4262"
internal const val FLUOR_EMERALD = "#45FF9E"
internal const val FLUOR_CYAN = "#5CEBFF"
internal const val SNOW_PURE = "#FFFFFF"
internal const val SNOW_ICE = "#DCF5FF"
internal const val BREATH_MIST = "#EEF7FF"
internal const val TAU = 6.2831855f

internal enum class Pivot { CENTER, BOTTOM_CENTER, TOP_CENTER, BACK_CENTER, LEDGE_TOP }

internal class ModelSize(val w: Float, val h: Float, val d: Float, val pivot: Pivot) {
    val span = maxOf(w, h, d)
}

// assets/models/manifest.json v1, metres. All models face +Z in their own space.
internal val modelSizes = mapOf(
    "elem_snow" to ModelSize(0.095941f, 0.095941f, 0.011598f, Pivot.CENTER),
    "elem_pine" to ModelSize(0.056887f, 0.076774f, 0.0444f, Pivot.CENTER),
    "elem_flame" to ModelSize(0.073726f, 0.085362f, 0.061887f, Pivot.CENTER),
    "elem_starlight" to ModelSize(0.094999f, 0.094999f, 0.034727f, Pivot.CENTER),
    "elem_magic_dust" to ModelSize(0.086639f, 0.09286f, 0.02665f, Pivot.CENTER),
    "elem_ice_crystal" to ModelSize(0.07536f, 0.087389f, 0.045187f, Pivot.CENTER),
    "elem_bell" to ModelSize(0.069972f, 0.078824f, 0.069972f, Pivot.CENTER),
    "elem_sugar" to ModelSize(0.076135f, 0.068918f, 0.073757f, Pivot.CENTER),
    "elem_gingerbread" to ModelSize(0.093079f, 0.095373f, 0.028074f, Pivot.CENTER),
    "elem_ribbon" to ModelSize(0.092539f, 0.079143f, 0.030229f, Pivot.CENTER),
    "elem_frost" to ModelSize(0.084371f, 0.095918f, 0.013702f, Pivot.CENTER),
    "elem_snowfall" to ModelSize(0.07555f, 0.075999f, 0.029783f, Pivot.CENTER),
    "elem_wonderland" to ModelSize(0.070487f, 0.095749f, 0.024429f, Pivot.CENTER),
    "elem_aurora" to ModelSize(0.091142f, 0.089133f, 0.031927f, Pivot.CENTER),
    "elem_santa_miracle" to ModelSize(0.094968f, 0.095155f, 0.020543f, Pivot.CENTER),
    "prop_santa_hat" to ModelSize(0.220574f, 0.24f, 0.220574f, Pivot.BOTTOM_CENTER),
    "prop_mini_stocking" to ModelSize(0.14f, 0.22f, 0.08f, Pivot.TOP_CENTER),
    "prop_cocoa" to ModelSize(0.120457f, 0.13f, 0.092777f, Pivot.BOTTOM_CENTER),
    "prop_candle" to ModelSize(0.154637f, 0.18f, 0.154637f, Pivot.BOTTOM_CENTER),
    "prop_gift_box" to ModelSize(0.24f, 0.235f, 0.24f, Pivot.BOTTOM_CENTER),
    "prop_candy_cane" to ModelSize(0.216072f, 0.2f, 0.208085f, Pivot.BOTTOM_CENTER),
    "prop_snow_globe" to ModelSize(0.176321f, 0.21f, 0.1719f, Pivot.BOTTOM_CENTER),
    "prop_gingerbread_house" to ModelSize(0.30f, 0.28f, 0.24f, Pivot.BOTTOM_CENTER),
    "prop_music_box" to ModelSize(0.191027f, 0.22f, 0.165f, Pivot.BOTTOM_CENTER),
    "prop_snowman" to ModelSize(0.427623f, 0.58f, 0.296313f, Pivot.BOTTOM_CENTER),
    "prop_penguin" to ModelSize(0.438862f, 0.46f, 0.266740f, Pivot.BOTTOM_CENTER),
    "prop_reindeer" to ModelSize(0.416842f, 0.68f, 0.64f, Pivot.BOTTOM_CENTER),
    "prop_arctic_fox" to ModelSize(0.373343f, 0.44f, 0.58f, Pivot.BOTTOM_CENTER),
    "prop_gingerbread_man" to ModelSize(0.401583f, 0.46f, 0.106997f, Pivot.BOTTOM_CENTER),
    "prop_christmas_elf" to ModelSize(0.421158f, 0.54f, 0.275029f, Pivot.BOTTOM_CENTER),
    "prop_fireplace" to ModelSize(1.05f, 0.98f, 0.42f, Pivot.BOTTOM_CENTER),
    "prop_santa_sleigh" to ModelSize(0.68f, 0.72f, 1.2f, Pivot.BOTTOM_CENTER),
    "prop_wreath" to ModelSize(0.58f, 0.58f, 0.173943f, Pivot.BACK_CENTER),
    "prop_stockings" to ModelSize(0.72f, 0.340367f, 0.133135f, Pivot.BACK_CENTER),
    "prop_ice_window" to ModelSize(0.82f, 1.05f, 0.06f, Pivot.BACK_CENTER),
    "prop_fairy_lights" to ModelSize(2.2f, 0.313582f, 0.048301f, Pivot.BACK_CENTER),
    "prop_xmas_tree" to ModelSize(1.16f, 1.75f, 1.16f, Pivot.BOTTOM_CENTER),
    "prop_glowing_tree" to ModelSize(1.36f, 2.05f, 1.36f, Pivot.BOTTOM_CENTER),
    "workbench_holly_ring" to ModelSize(0.54f, 0.034f, 0.54f, Pivot.CENTER),
    "decor_ceiling_garland" to ModelSize(4.20f, .68f, .26f, Pivot.CENTER),
    "decor_ledge_snow" to ModelSize(1.88f, .23f, .28f, Pivot.LEDGE_TOP),
    "decor_floor_snow_blanket" to ModelSize(1.50f, .075f, 1.15f, Pivot.BOTTOM_CENTER),
    "decor_snow_drift" to ModelSize(0.7f, 0.1f, 0.55f, Pivot.BOTTOM_CENTER),
)

internal fun sanitizeEntityName(raw: String): String = buildString(raw.length) {
    for (c in raw) {
        val ch = c.lowercaseChar()
        if (ch in 'a'..'z' || ch in '0'..'9') append(ch)
        else if (isNotEmpty() && last() != '_') append('_')
    }
    if (endsWith('_')) deleteCharAt(lastIndex)
    if (isEmpty()) append("entity")
}

internal fun parseHexColor(hex: String): Color4 {
    val digits = hex.removePrefix("#")
    require(digits.length == 6 || digits.length == 8)
    val bits = digits.toLong(16)
    fun channel(shift: Int): Float {
        val s = ((bits shr shift) and 255L) / 255f
        return if (s <= .04045f) s / 12.92f else ((s + .055f) / 1.055f).pow(2.4f)
    }
    val alpha = if (digits.length == 8) (bits shr 24) / 255f else 1f
    return Color4(channel(16), channel(8), channel(0), alpha)
}

@MainThread
internal fun Entity.transform() = checkNotNull(components[TransformComponent::class.java])

@MainThread
internal fun Entity.child(name: String, node: Entity = Entity()): Entity {
    try {
        node.setName(sanitizeEntityName(name))
        check(addChild(node)) { "Could not attach ${name}" }
        return node
    } catch (failure: Throwable) {
        runCatching { node.destroy() }
        throw failure
    }
}

@MainThread
internal fun Entity.show(visible: Boolean) {
    if (selfEnabled != visible) enabled = visible
}

internal fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun smooth(t: Float) = t * t * (3f - 2f * t)
internal fun angleDelta(from: Float, to: Float) = ((to - from) % 360f + 540f) % 360f - 180f
internal fun yawRotation(degrees: Float) = Quat(Vector3.UP, Math.toRadians(degrees.toDouble()).toFloat())

/** SDK math values are immutable. Sample motion on snapshot/input changes, never in System.update. */
internal inline fun trajectory(steps: Int, sample: (Float) -> Vector3) =
    Array(steps + 1) { sample(it.toFloat() / steps) }

internal fun Array<Vector3>.at(t: Float): Vector3 = this[(t.coerceIn(0f, 1f) * lastIndex).roundToInt()]

internal fun flight(from: Vector3, to: Vector3, height: Float) = trajectory(48) { t ->
    val u = smooth(t)
    Vector3(lerp(from.x, to.x, u), lerp(from.y, to.y, u) + 4f * height * t * (1f - t),
        lerp(from.z, to.z, u))
}

/** Shared pre-baked offsets and rotations (~6.2k objects). Avoid constructing math objects in animation loops. */
internal object Poses {
    private val altitudes = Array(321) { Vector3(0f, (it - 80) * .01f, 0f) }
    private val heights = Array(321) { Vector3(0f, (it - 160) * .0025f, 0f) }
    private val sizes = Array(381) { i ->
        val s = when {
            i <= 100 -> i * .001f
            i <= 200 -> .100f + (i - 100) * .005f
            else -> .600f + (i - 200) * .010f
        }
        Vector3(s, s, s)
    }
    private val yaws = Array(720) { yawRotation(it * .5f) }
    private val tiltAngles = FloatArray(33) { i ->
        when {
            i < 8 -> -16f + i * 1.5f
            i <= 24 -> -4f + (i - 8) * .5f
            else -> 5.5f + (i - 25) * 1.5f
        }
    }
    private val tilts = Array(33 * 33) { EulerAngles(tiltAngles[it / 33], 0f, tiltAngles[it % 33]) }
    private val slides = Array(73) { EulerAngles(it.toFloat(), 0f, 0f) }
    private val stretch = Array(81) {
        val amount = (it - 40) * .005f
        Vector3(1f - amount * .5f, 1f + amount, 1f - amount * .5f)
    }
    private val turns = Array(180) { EulerAngles(18f * sin(it * TAU / 180f), it * 2f, it * 2f) }

    // Finer spacing for tiny candle wicks, coarser for wide hearth sheets (25 x 28 = 700).
    private val flameSizes = Array(25 * 28) {
        val x = it / 28
        val y = it % 28
        val w = if (x <= 8) .008f + .003f * x else .032f + .025f * (x - 8)
        val h = if (y <= 10) .015f + .0055f * y else .070f + .025f * (y - 10)
        Vector3(w, h, w)
    }
    private val flameTilts = Array(13 * 21) { EulerAngles((it / 21 - 6) * 3f, 0f, (it % 21 - 10) * 3f) }
    private val pitches = Array(76) { EulerAngles(it * 2f - 75f, 0f, 0f) }
    private val rolls = Array(76) { EulerAngles(0f, 0f, it * 2f - 75f) }
    private val glances = Array(76) { EulerAngles(0f, it * 2f - 75f, 0f) }
    private val pitchRolls = Array(19 * 27) { EulerAngles(it / 27 * 5f - 45f, 0f, it % 27 * 5f - 65f) }
    private val pitchYaws = Array(13 * 19) { EulerAngles(it / 19 * 5f - 30f, it % 19 * 5f - 45f, 0f) }
    private val heads = Array(9 * 15 * 9) {
        EulerAngles(it / (15 * 9) * 6f - 24f, it / 9 % 15 * 6f - 42f, it % 9 * 6f - 24f)
    }

    private fun tiltIndex(deg: Float): Int = when {
        deg < -4f -> ((deg + 16f) / 1.5f).roundToInt().coerceIn(0, 7)
        deg > 4f -> 25 + ((deg - 5.5f) / 1.5f).roundToInt().coerceIn(0, 7)
        else -> 8 + ((deg + 4f) * 2f).roundToInt().coerceIn(0, 16)
    }

    fun flameScale(w: Float, h: Float): Vector3 {
        val x = if (w <= .032f) (w - .008f) / .003f else 8f + (w - .032f) * 40f
        val y = if (h <= .070f) (h - .015f) / .0055f else 10f + (h - .070f) * 40f
        return flameSizes[x.roundToInt().coerceIn(0, 24) * 28 + y.roundToInt().coerceIn(0, 27)]
    }

    fun flameTilt(pitchDeg: Float, swayZDeg: Float) = flameTilts[
        ((pitchDeg / 3f).roundToInt().coerceIn(-6, 6) + 6) * 21 + (swayZDeg / 3f).roundToInt().coerceIn(-10, 10) + 10
    ]
    private fun jointIndex(deg: Float) = ((deg + 75f) * .5f).roundToInt().coerceIn(0, 75)
    fun jointPitch(deg: Float) = pitches[jointIndex(deg)]
    fun jointRoll(deg: Float) = rolls[jointIndex(deg)]
    fun jointYaw(deg: Float) = glances[jointIndex(deg)]
    fun jointPitchRoll(pitchDeg: Float, rollDeg: Float) = pitchRolls[
        ((pitchDeg * .2f).roundToInt().coerceIn(-9, 9) + 9) * 27 +
            (rollDeg * .2f).roundToInt().coerceIn(-13, 13) + 13
    ]
    fun jointPitchYaw(pitchDeg: Float, yawDeg: Float) = pitchYaws[
        ((pitchDeg * .2f).roundToInt().coerceIn(-6, 6) + 6) * 19 +
            ((yawDeg + 45f) * .2f).roundToInt().coerceIn(0, 18)
    ]
    fun headPose(pitchDeg: Float, yawDeg: Float, rollDeg: Float) = heads[
        (((pitchDeg / 6f).roundToInt().coerceIn(-4, 4) + 4) * 15 +
            (yawDeg / 6f).roundToInt().coerceIn(-7, 7) + 7) * 9 +
            (rollDeg / 6f).roundToInt().coerceIn(-4, 4) + 4
    ]

    fun altitude(y: Float) = altitudes[(80 + (y * 100f).roundToInt()).coerceIn(0, 320)]
    fun lift(y: Float) = heights[(160 + (y * 400f).roundToInt()).coerceIn(0, 320)]
    fun size(diameter: Float): Vector3 {
        val idx = when {
            diameter <= .100f -> (diameter * 1000f).roundToInt().coerceIn(1, 100)
            diameter <= .600f -> 100 + ((diameter - .100f) * 200f).roundToInt().coerceIn(0, 100)
            else -> 200 + ((diameter - .600f) * 100f).roundToInt().coerceIn(0, 180)
        }
        return sizes[idx]
    }
    fun yaw(deg: Float) = yaws[((deg % 360f * 2f).roundToInt() + 720) % 720]
    fun tilt(pitch: Float, roll: Float) = tilts[tiltIndex(pitch) * 33 + tiltIndex(roll)]
    fun slide(amount: Float) = slides[(amount * 72f).roundToInt().coerceIn(0, 72)]
    fun squash(amount: Float) = stretch[40 + (amount * 200f).roundToInt().coerceIn(-40, 40)]
    fun tumble(deg: Float) = turns[((deg % 360f * .5f).roundToInt() + 180) % 180]
}

@MainThread
internal class SceneResourceRegistry(private val scope: CoroutineScope, private val assets: AssetManager? = null) {
    private val owned = ArrayList<Resource>()
    private val meshes = HashMap<String, MeshResource>()
    private val textures = HashMap<Sprite, TextureResource>()
    private val materials = HashMap<Finish, Material>()
    private val shapes = HashMap<String, ShapeResource>()
    private val physics = own(PhysicsMaterialResource())
    private val pending = HashMap<String, Deferred<Entity?>>()
    private val prototypes = HashMap<String, Entity>()
    private var closed = false

    var hearthBodyFrames: Array<Material>? = null
        private set
    var hearthGlowFrames: Array<Material>? = null
        private set
    var candleFrames: Array<Material>? = null
        private set
    var smokeFrames: Array<Material>? = null
        private set
    private var prewarmJob: Job? = null
    private var fireJob: Job? = null
    private var fireRequested = false
    private var spriteJob: Job? = null
    private val pendingSprites = LinkedHashSet<Sprite>()
    private val inFlightSprites = HashSet<Sprite>()
    private val spriteWaiters = HashMap<Sprite, ArrayList<UnlitMaterial>>()
    private var placeholderTex: TextureResource? = null

    /** Lazily decodes fire PNGs off MainThread and paces GPU uploads strictly to 1 texture per frame. */
    fun ensureFireFlipbooks(prioritizeHearth: Boolean = false) {
        if (closed || fireRequested) return
        fireRequested = true
        val manager = assets
        if (manager == null) {
            Log.w("ChristmasScene", "No fire assets available, using procedural flames")
            return
        }
        fireJob = scope.launch(Dispatchers.Main.immediate) {
            if (prioritizeHearth) {
                loadSequence(manager, "hearth", 16, 128)
                loadSequence(manager, "smoke", 4, 128)
                loadSequence(manager, "candle", 12, 128)
            } else {
                loadSequence(manager, "candle", 12, 128)
                loadSequence(manager, "hearth", 16, 128)
                loadSequence(manager, "smoke", 4, 128)
            }
        }
    }

    private suspend fun loadSequence(manager: AssetManager, kind: String, count: Int, expectedSize: Int) {
        // Other scene resources can be acquired between uploads. Track just this sequence for rollback.
        val staged = ArrayList<Resource>(count * 3)
        val body = ArrayList<Material>(count)
        val glow = if (kind == "hearth") ArrayList<Material>(count) else null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        try {
            repeat(count) { i ->
                val path = "textures/fire_${kind}_${i.toString().padStart(2, '0')}.png"
                // Keep the reference even if cancellation discards the Default dispatch result.
                var decoded: Bitmap? = null
                try {
                    withContext(Dispatchers.Default) {
                        manager.open(path).use { decoded = BitmapFactory.decodeStream(it, null, opts) }
                    }
                    if (closed) return
                    val bitmap = checkNotNull(decoded) { "Cannot decode $path" }
                    check(bitmap.width > 0 && bitmap.height > 0) {
                        "Invalid dimensions in $path"
                    }
                    if (bitmap.width != expectedSize && bitmap.width !in 64..256) {
                        Log.w("ChristmasScene", "Unexpected ${bitmap.width}x${bitmap.height} in $path (expected ${expectedSize}x$expectedSize)")
                    }
                    val texture = own(TextureResource.create(bitmap), staged)
                    body.add(spriteMaterial(texture, BlendingMode.TRANSPARENT, "#FFFFFF", staged = staged))
                    glow?.add(spriteMaterial(texture, BlendingMode.ADD, "#FFBA55", staged = staged))
                } finally {
                    decoded?.recycle()
                }
                // Strictly pace to 1 texture upload per frame to avoid MainThread stalls.
                delay(24L)
            }
            if (closed) return
            // Publish only complete sequences. The two hearth passes share each upload.
            when (kind) {
                "hearth" -> {
                    hearthBodyFrames = body.toTypedArray()
                    hearthGlowFrames = checkNotNull(glow).toTypedArray()
                }
                "candle" -> candleFrames = body.toTypedArray()
                "smoke" -> smokeFrames = body.toTypedArray()
            }
            Log.i("ChristmasScene", "Loaded $count $kind flipbook frames")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!closed) {
                for (i in staged.indices.reversed()) {
                    val resource = staged[i]
                    owned.remove(resource)
                    runCatching { resource.close() }
                }
                Log.w("ChristmasScene", "Using procedural fallback for $kind", error)
            }
        }
    }

    private fun <T : Resource> own(resource: T, staged: MutableList<Resource>? = null): T {
        owned.add(resource)
        staged?.add(resource)
        resource.toGlobal()
        return resource
    }

    val sphere get() = meshes.getOrPut("sphere") { own(MeshResource.createSphere(.5f)) }
    val box get() = meshes.getOrPut("box") { own(MeshResource.createBox(Vector3(1f, 1f, 1f))) }
    val cylinder get() = meshes.getOrPut("cylinder") { own(MeshResource.createCylinder(1f, .5f)) }
    val cone get() = meshes.getOrPut("cone") { own(MeshResource.createCone(1f, .5f)) }
    val diamond get() = crystal(4)
    val flake get() = crystal(6)
    val quad get() = spriteMesh("quad")
    val floorQuad get() = spriteMesh("floor_quad", floor = true)
    val crossedQuad get() = spriteMesh("crossed_quad", crossed = true)

    val bottomQuad get() = spriteMesh("bottom_quad", bottom = true)
    val bottomCrossedQuad get() = spriteMesh("bottom_crossed_quad", crossed = true, bottom = true)

    // Sprite finishes disable culling. Reverse triangles would double the additive light.
    private fun spriteMesh(name: String, floor: Boolean = false, crossed: Boolean = false,
                           bottom: Boolean = false) = meshes.getOrPut(name) {
        val vertices = ArrayList<Vector3>(8)
        val normals = ArrayList<Vector3>(8)
        val uv = ArrayList<Vector2>(8)
        val indices = ArrayList<Int>(12)
        fun face(a: Vector3, b: Vector3, c: Vector3, d: Vector3, normal: Vector3) {
            val start = vertices.size
            vertices.addAll(listOf(a, b, c, d))
            repeat(4) { normals.add(normal) }
            uv.addAll(listOf(Vector2(0f, 0f), Vector2(1f, 0f), Vector2(1f, 1f), Vector2(0f, 1f)))
            indices.addAll(listOf(start, start + 1, start + 2, start, start + 2, start + 3))
        }
        fun upright(yaw: Float) {
            val c = cos(yaw)
            val s = sin(yaw)
            val y = if (bottom) 0f else -.5f
            face(Vector3(-.5f * c, y, .5f * s), Vector3(.5f * c, y, -.5f * s),
                Vector3(.5f * c, y + 1f, -.5f * s), Vector3(-.5f * c, y + 1f, .5f * s),
                Vector3(s, 0f, c))
        }
        if (floor) {
            face(Vector3(-.5f, 0f, .5f), Vector3(.5f, 0f, .5f),
                Vector3(.5f, 0f, -.5f), Vector3(-.5f, 0f, -.5f), Vector3(0f, 1f, 0f))
        } else if (bottom && crossed) {
            upright(-32f * TAU / 360f)
            upright(32f * TAU / 360f)
        } else {
            upright(0f)
            if (crossed) upright(TAU * .25f)
        }
        own(MeshResource.createWithMeshModel(
            model = MeshModel(positions = vertices, triangleIndices = indices, normals = normals, uv0 = uv),
            name = name,
        ))
    }

    private enum class Sprite { BLOOM, MIST, FLAME, STRIP_GLOW }

    private fun placeholderTexture(): TextureResource =
        placeholderTex ?: uploadTexture(IntArray(16), 4).also { placeholderTex = it }

    private fun requestSpriteTexture(sprite: Sprite, waiter: UnlitMaterial) {
        spriteWaiters.getOrPut(sprite) { ArrayList() }.add(waiter)
        if (sprite !in inFlightSprites && sprite !in textures) pendingSprites.add(sprite)
        if (closed || spriteJob?.isActive == true || pendingSprites.isEmpty()) return
        spriteJob = scope.launch(Dispatchers.Main.immediate) {
            // Defer off startup frame 0 so initial spatial frame submits cleanly.
            delay(16L)
            while (!closed && pendingSprites.isNotEmpty()) {
                val next = pendingSprites.first()
                pendingSprites.remove(next)
                if (next in textures) continue
                inFlightSprites.add(next)
                try {
                    val pixels = withContext(Dispatchers.Default) { generateSpritePixels(next, SPRITE_SIZE) }
                    if (closed) return@launch
                    val texture = uploadTexture(pixels, SPRITE_SIZE)
                    textures[next] = texture
                    spriteWaiters.remove(next)?.forEach { mat ->
                        runCatching { mat.setBaseColorTexture(texture) }
                    }
                } finally {
                    inFlightSprites.remove(next)
                }
                if (pendingSprites.isNotEmpty()) delay(24L)
            }
        }
    }

    private fun generateSpritePixels(sprite: Sprite, size: Int): IntArray = when (sprite) {
        Sprite.FLAME, Sprite.STRIP_GLOW -> buildLightPixels(sprite, size)
        Sprite.BLOOM, Sprite.MIST -> buildRadialPixels(sprite, size)
    }

    private fun buildLightPixels(sprite: Sprite, size: Int): IntArray {
        val pixels = IntArray(size * size)
        // Leave two transparent black texels around the image, including the base of the wick.
        for (py in 2 until size - 2) for (px in 2 until size - 2) {
            val h = 1f - py / (size - 1f)
            val u = px / (size - 1f)
            pixels[py * size + px] = if (sprite == Sprite.FLAME) flamePixel(u, h) else {
                val nx = abs(2f * u - 1f)
                val ny = abs(2f * h - 1f)
                val feather = smooth(((.96f - ny) / .32f).coerceIn(0f, 1f))
                val ends = smooth(((.98f - nx) / .14f).coerceIn(0f, 1f))
                val energy = .53f * exp(-245f * ny * ny) + .47f * exp(-4.4f * ny * ny)
                val a = (255f * ends * feather * energy).roundToInt()
                if (a == 0) 0 else Color.argb(a, 255, 255, 255)
            }
        }
        return pixels
    }

    private fun flamePixel(u: Float, h: Float): Int {
        val t = ((h - .016f) / .968f).coerceIn(0f, 1f)
        val cx = .5f + (.025f + .085f * t) * sin(7.4f * t - .5f) + .042f * t * t
        val edge = 1f + .042f * sin(19f * t + 5f * u) + .025f * sin(32f * t - 3f * u)
        val width = .99f * sqrt(t) * (1f - t).pow(1.17f) * edge
        val distance = abs(u - cx)
        if (distance >= width || width <= 0f) return 0
        val radial = distance / width
        val feather = smooth(((width - distance) / (.009f + .16f * width)).coerceIn(0f, 1f))
        val alpha = (255f * feather * (1f - .27f * radial * radial) * (1f - .17f * t)).roundToInt()
        if (alpha == 0) return 0
        // Radial cooling gives the lower flame a luminous core and a thin amber rim.
        val heat = (t + .32f * radial * radial).coerceAtMost(1f)
        val gold = smooth(((heat - .16f) / .36f).coerceIn(0f, 1f))
        val red = smooth(((heat - .52f) / .41f).coerceIn(0f, 1f))
        val g = lerp(lerp(248f, 148f, gold), 59f, red)
        val b = lerp(lerp(210f, 34f, gold), 8f, red)
        return Color.argb(alpha, 255, g.roundToInt(), b.roundToInt())
    }

    private fun buildRadialPixels(sprite: Sprite, size: Int): IntArray {
        val samples = FloatArray(size * size)
        val mist = sprite == Sprite.MIST
        var peak = if (mist) 0f else 1f
        fun smoothstep(outer: Float, inner: Float, d: Float) =
            smooth(((outer - d) / (outer - inner)).coerceIn(0f, 1f))
        fun lobe(x: Float, y: Float, radius: Float) = exp(-(x * x + y * y) / (radius * radius))
        for (py in 0 until size) for (px in 0 until size) {
            val nx = 2f * px / (size - 1) - 1f
            val ny = 2f * py / (size - 1) - 1f
            val d = sqrt(nx * nx + ny * ny)
            val value = if (mist) {
                val cloud = lobe(nx + .05f, ny - .03f, .34f) +
                    .73f * lobe(nx + .36f, ny + .12f, .23f) +
                    .82f * lobe(nx - .29f, ny - .15f, .27f) +
                    .55f * lobe(nx - .13f, ny + .32f, .19f) +
                    .42f * lobe(nx + .21f, ny - .38f, .16f)
                peak = maxOf(peak, cloud)
                cloud * smoothstep(.92f, .48f, d)
            } else {
                exp(-4.8f * d * d) * smoothstep(.96f, .65f, d)
            }
            samples[py * size + px] = value
        }
        return IntArray(samples.size) { i ->
            val g = samples[i] / peak
            val alpha = (g * 255f).roundToInt().coerceIn(0, 255)
            val rgb = when {
                alpha == 0 -> 0
                mist -> 255
                else -> (g.pow(.25f) * 255f).roundToInt().coerceIn(0, 255)
            }
            Color.argb(alpha, rgb, rgb, rgb)
        }
    }

    private fun uploadTexture(pixels: IntArray, size: Int): TextureResource {
        val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        return try {
            own(TextureResource.create(bitmap))
        } finally {
            bitmap.recycle()
        }
    }

    fun torus(radius: Float, tube: Float) = meshes.getOrPut("torus_${radius}_$tube") {
        own(MeshResource.createTorus(radius + tube, (radius - tube).coerceAtLeast(0.001f)))
    }

    private fun crystal(points: Int) = meshes.getOrPut("crystal_$points") {
        val vertices = arrayListOf(Vector3(0f, 0f, .12f), Vector3(0f, 0f, -.12f))
        val indices = ArrayList<Int>()
        for (i in 0 until 2 * points) {
            val a = TAU * i / (2 * points)
            val r = if (i % 2 == 0) .5f else if (points == 6) .19f else .135f
            vertices.add(Vector3(cos(a) * r, sin(a) * r, 0f))
            val p = 2 + i
            val q = 2 + (i + 1) % (2 * points)
            indices.addAll(listOf(0, p, q, 1, q, p))
        }
        own(MeshResource.createWithMeshModel(model = MeshModel(vertices, indices), name = "crystal_$points"))
    }

    private data class Finish(
        val hex: String, val pbr: Boolean, val opacity: Float, val emissive: Boolean, val cull: MaterialCullingMode,
        val blend: BlendingMode, val texture: Sprite? = null,
    )

    fun unlitOpaque(hex: String, cull: MaterialCullingMode = MaterialCullingMode.BACK): Material =
        materials.getOrPut(Finish(hex, false, 1f, true, cull, BlendingMode.OPAQUE, null)) {
            own(UnlitMaterial.create(BlendingMode.OPAQUE)).apply {
                setBaseColor(parseHexColor(hex))
                setCullingMode(cull)
                setDepthWrite(true)
                setDepthTest(true)
            }
        }

    fun unlit(hex: String, opacity: Float = 1f, cull: MaterialCullingMode = MaterialCullingMode.NONE): Material =
        unlitFinish(hex, opacity, cull, BlendingMode.TRANSPARENT, null)

    fun bloom(hex: String, opacity: Float = 1f): Material =
        unlitFinish(hex, opacity, MaterialCullingMode.NONE, BlendingMode.ADD, Sprite.BLOOM)

    fun flameMat(tint: String = "#FFFFFF", opacity: Float = 1f): Material =
        unlitFinish(tint, opacity, MaterialCullingMode.NONE, BlendingMode.ADD, Sprite.FLAME)

    fun stripGlow(hex: String, opacity: Float = 1f): Material =
        unlitFinish(hex, opacity, MaterialCullingMode.NONE, BlendingMode.ADD, Sprite.STRIP_GLOW)

    fun mist(hex: String = BREATH_MIST, opacity: Float = 1f): Material =
        unlitFinish(hex, opacity, MaterialCullingMode.NONE, BlendingMode.TRANSPARENT, Sprite.MIST)

    private fun unlitFinish(hex: String, opacity: Float, cull: MaterialCullingMode,
                            blend: BlendingMode, sprite: Sprite?): Material =
        materials.getOrPut(Finish(hex, false, opacity, true, cull, blend, sprite)) {
            if (sprite == null) {
                spriteMaterial(null, blend, hex, opacity, cull)
            } else {
                val ready = textures[sprite]
                val mat = spriteMaterial(ready ?: placeholderTexture(), blend, hex, opacity, cull)
                if (ready == null) requestSpriteTexture(sprite, mat)
                mat
            }
        }

    private fun spriteMaterial(texture: TextureResource?, blend: BlendingMode, hex: String,
                               opacity: Float = 1f, cull: MaterialCullingMode = MaterialCullingMode.NONE,
                               staged: MutableList<Resource>? = null): UnlitMaterial =
        own(UnlitMaterial.create(blend), staged).apply {
            setBaseColor(parseHexColor(hex))
            if (texture != null) setBaseColorTexture(texture)
            setOpacity(opacity)
            setCullingMode(cull)
            setDepthWrite(false)
            setDepthTest(true)
        }

    fun pbr(hex: String, emissive: Boolean = false, opacity: Float = 1f,
            cull: MaterialCullingMode = MaterialCullingMode.BACK): Material {
        val blend = if (opacity < 1f) BlendingMode.TRANSPARENT else BlendingMode.OPAQUE
        return materials.getOrPut(Finish(hex, true, opacity, emissive, cull, blend)) {
            own(PhysicallyBasedMaterial.create(blend)).apply {
                val color = parseHexColor(hex)
                setBaseColor(color)
                setRoughness(.27f)
                setMetallic(.16f)
                if (emissive) setEmissiveColor(color)
                setCullingMode(cull)
                if (opacity < 1f) {
                    setDepthWrite(false)
                    setOpacity(opacity)
                }
            }
        }
    }

    fun sphereShape(radius: Float) = shapes.getOrPut("sphere_${(radius * 10000).roundToInt()}") {
        own(ShapeResource.createSphere(radius))
    }

    fun boxShape(size: Vector3): ShapeResource =
        shapes.getOrPut("box_${size.x}_${size.y}_${size.z}") { own(ShapeResource.createBox(size)) }

    fun moveHandle(parent: Entity, name: String, label: String, hitSize: Vector3): Entity =
        parent.child(name).also {
            it.part("gold_bar", box, unlitOpaque("#EBD79A"), .14f, .009f, .010f)
            attachInteractiveHitBox(it, boxShape(hitSize), label, "捏住拖动")
        }

    fun boxShape(size: ModelSize, minWidth: Float = .16f): ShapeResource {
        val w = maxOf(minWidth, size.w)
        val h = maxOf(.16f, size.h)
        val d = maxOf(.16f, size.d)
        val y = when (size.pivot) {
            Pivot.BOTTOM_CENTER -> h * .5f
            Pivot.TOP_CENTER -> -h * .5f
            else -> 0f
        }
        val z = if (size.pivot == Pivot.BACK_CENTER) d * .5f else 0f
        val key = listOf(w, h, d, y, z).joinToString("_") { (it * 10000).roundToInt().toString() }
        return shapes.getOrPut(key) {
            val base = ShapeResource.createBox(Vector3(w, h, d))
            try {
                own(base.offsetByTranslation(Vector3(0f, y, z)))
            } finally {
                base.close()
            }
        }
    }

    fun attachInteractiveHitBox(entity: Entity, shape: ShapeResource, label: String, value: String,
                                hover: Boolean = true) {
        entity.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = physics))
        entity.components.set(InteractableComponent())
        if (hover) entity.components.set(HoverEffectComponent())
        entity.components.set(AccessibilityComponent(label, value).apply { isAccessibilityElement = true })
    }

    private suspend fun load(modelName: String): Entity? {
        val entity = try {
            Entity.loadSuspend("asset://models/$modelName.glb")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("ChristmasScene", "Keeping native visual for $modelName", error)
            return null
        }
        if (!closed && currentCoroutineContext().isActive) return entity
        runCatching { entity.destroy() }
        return null
    }

    private suspend fun prototype(name: String): Entity? {
        prototypes[name]?.let { return it }
        // The producer belongs to the scene, so removing a single consumer cannot cancel its siblings.
        val task = pending.getOrPut(name) {
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    load(name)?.also { prototypes[name] = it }
                } finally {
                    pending.remove(name)
                }
            }
        }
        return task.await()
    }

    fun startPrewarm(modelNames: List<String>) {
        if (closed || prewarmJob != null) return
        prewarmJob = scope.launch {
            delay(120L)
            val started = SystemClock.uptimeMillis()
            var loadedCount = 0
            for (name in modelNames.distinct()) {
                if (closed || !isActive) return@launch
                if (name in prototypes) continue
                if (prototype(name) != null) loadedCount++
                delay(80L)
            }
            if (!closed && isActive) {
                Log.i("ChristmasPerf", "Prewarmed $loadedCount models in ${SystemClock.uptimeMillis() - started}ms")
            }
        }
    }

    suspend fun instantiateGlb(modelName: String): Entity? {
        if (closed) return null
        val proto = prototype(modelName) ?: return null
        if (closed || !currentCoroutineContext().isActive) return null
        return runCatching {
            proto.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true))
        }.getOrNull() ?: load(modelName)
    }

    /** A cancelled or replaced mount never retires a newer fallback. */
    @MainThread
    fun mount(parent: Entity, fallback: Entity, name: String, scale: Float = 1f,
              y: Float = 0f, z: Float = 0f, onMounted: ((Entity) -> Unit)? = null,
              delayMs: Long = 0L): Job = scope.launch {
        if (delayMs > 0L) delay(delayMs)
        val model = instantiateGlb(name) ?: return@launch
        var attached = false
        try {
            if (closed || !isActive || !parent.valid || !fallback.valid) return@launch
            model.setName(sanitizeEntityName(name))
            val transform = model.transform()
            transform.setPosition(Vector3(0f, y, z))
            transform.setScaleVector(Vector3(scale, scale, scale))
            attached = parent.addChild(model)
            if (attached) {
                try {
                    onMounted?.invoke(model)
                } finally {
                    fallback.destroy()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("ChristmasScene", "Cannot mount $name", error)
        } finally {
            if (!attached) runCatching { model.destroy() }
        }
    }

    fun closeAll() {
        if (closed) return
        closed = true
        fireJob?.cancel()
        spriteJob?.cancel()
        prewarmJob?.cancel()
        pendingSprites.clear()
        inFlightSprites.clear()
        spriteWaiters.clear()
        hearthBodyFrames = null
        hearthGlowFrames = null
        candleFrames = null
        smokeFrames = null
        placeholderTex = null
        pending.values.toList().forEach { it.cancel() }
        pending.clear()
        prototypes.values.forEach { runCatching { it.destroy() } }
        prototypes.clear()
        // Close materials before backing textures/meshes regardless of lazy upload order.
        for (i in owned.indices.reversed()) if (owned[i] is Material) runCatching { owned[i].close() }
        for (i in owned.indices.reversed()) if (owned[i] !is Material) runCatching { owned[i].close() }
        owned.clear()
        shapes.clear()
        materials.clear()
        textures.clear()
        meshes.clear()
    }

    private companion object {
        const val SPRITE_SIZE = 64
    }
}

@MainThread
internal fun Entity.part(name: String, mesh: MeshResource, material: Material, w: Float = 1f, h: Float = w,
                         d: Float = w, x: Float = 0f, y: Float = 0f, z: Float = 0f): Entity {
    val entity = child(name, ModelEntity(mesh, material))
    val tc = entity.transform()
    tc.setPosition(Vector3(x, y, z))
    tc.setScaleVector(Vector3(w, h, d))
    return entity
}

internal fun accessoryModelName(elementId: String): String = when (elementId) {
    "santa_hat" -> "prop_santa_hat"
    "stockings" -> "prop_mini_stocking"
    "bell" -> "elem_bell"
    "ribbon" -> "elem_ribbon"
    else -> "prop_santa_hat"
}

@MainThread
internal fun nativeAccessory(parent: Entity, r: SceneResourceRegistry, elementId: String) {
    val crimson = r.pbr("#C21B40")
    val plush = r.pbr("#FFFAF5")
    when (elementId) {
        "stockings" -> {
            parent.part("cuff", r.cylinder, plush, .10f, .05f, .08f, y = -.025f)
            parent.part("leg", r.cylinder, crimson, .082f, .13f, .07f, y = -.105f)
            parent.part("foot", r.sphere, crimson, .118f, .07f, .08f, .028f, -.185f)
        }
        "bell" -> {
            parent.part("bell", r.cone, r.pbr(GOLD), .07f, .064f, .07f, y = .007f)
            parent.part("clapper", r.sphere, r.pbr(GOLD), .02f, y = -.029f)
        }
        "ribbon" -> {
            parent.part("bow_left", r.sphere, crimson, .046f, .049f, .024f, x = -.023f)
            parent.part("bow_right", r.sphere, crimson, .046f, .049f, .024f, x = .023f)
            parent.part("knot", r.sphere, r.pbr(GOLD), .03f)
        }
        else -> {
            parent.part("brim", r.cylinder, plush, .22f, .05f, .22f, y = .025f)
            parent.part("cap", r.cone, crimson, .17f, .19f, .17f, y = .12f)
            parent.part("pom_pom", r.sphere, plush, .03f, y = .225f)
        }
    }
}

@MainThread
internal fun SceneResourceRegistry.mountAccessory(holder: Entity, elementId: String): Job {
    val fallback = holder.child("native_accessory")
    nativeAccessory(fallback, this, elementId)
    return mount(holder, fallback, accessoryModelName(elementId))
}

@MainThread
internal class LightPoint(
    parent: Entity, name: String, mesh: MeshResource, material: Material,
    fadeable: Boolean = true,
) {
    val node = parent.child(name, ModelEntity(mesh, material))
    val tc = node.transform()
    val model: ModelComponent? = node.components[ModelComponent::class.java]
    private var activeMaterial: Material? = material
    private var shown = true
    val fade: OpacityControllerComponent? =
        if (fadeable) OpacityControllerComponent(0f).also { node.components.set(it) } else null
    private var lastOpacity = 0f

    @MainThread
    fun setVisible(visible: Boolean) {
        if (shown == visible) return
        shown = visible
        node.enabled = visible
    }

    @MainThread
    fun setOpacity(value: Float, epsilon: Float = 0f) {
        val component = fade ?: return
        val clamped = value.coerceIn(0f, 1f)
        if (epsilon > 0f && abs(clamped - lastOpacity) < epsilon && clamped != 0f && clamped != 1f) return
        if (clamped == lastOpacity) return
        lastOpacity = clamped
        component.opacity = clamped
    }

    @MainThread
    fun setMaterial(material: Material) {
        if (activeMaterial === material) return
        model?.materials?.set(0, material)
        activeMaterial = material
    }
}

@MainThread
internal class FluorescentHalo(
    parent: Entity, name: String, r: SceneResourceRegistry, color: String,
    coreColor: String = "#FFFDF6", diamondCore: Boolean = false, singleQuad: Boolean = false,
) {
    val root = parent.child(name)
    val tc = root.transform()
    private val mesh = if (singleQuad) r.quad else r.crossedQuad
    private val halo = LightPoint(root, "halo", mesh, r.bloom(color))
    private val core = LightPoint(
        root, "core",
        if (diamondCore) r.diamond else mesh,
        if (diamondCore) r.unlitOpaque(coreColor) else r.bloom(coreColor),
        fadeable = !diamondCore,
    )
    private var lastCoreDiameter = -1f
    private var lastHaloDiameter = -1f

    fun setGlow(coreDiameter: Float, haloDiameter: Float, coreOpacity: Float, haloOpacity: Float) {
        if (coreDiameter != lastCoreDiameter) {
            lastCoreDiameter = coreDiameter
            core.tc.setScaleVector(Poses.size(coreDiameter))
        }
        if (haloDiameter != lastHaloDiameter) {
            lastHaloDiameter = haloDiameter
            halo.tc.setScaleVector(Poses.size(haloDiameter))
        }
        core.setOpacity(coreOpacity, .008f)
        halo.setOpacity(haloOpacity, .008f)
    }
}

internal const val CREAM = "#FFF2D9"
internal enum class Burst { POP, SHOWER, EMBERS, STEAM, NOTES, TRAIL }

/** Shared effect implementation. Each owner has a bounded pool with its own palette. */
@MainThread
internal class SparkPool(parent: Entity, registry: SceneResourceRegistry, count: Int, vararg palette: String) {
    private class Spark(val point: LightPoint, val color: String) {
        var path: Array<Vector3>? = null
        var age = 0f
        var life = 0f
        var diameter = 0f
    }

    private val particles = Array(count) { i ->
        val color = palette[i % palette.size]
        val steam = color == CREAM
        val mesh = if (steam) registry.crossedQuad else registry.diamond
        val material = if (steam) registry.mist(CREAM) else registry.unlitOpaque(color)
        val point = LightPoint(parent, "spark_$i", mesh, material, fadeable = steam)
        point.setVisible(false)
        Spark(point, color)
    }
    private var cursor = 0

    fun emit(origin: Vector3, radius: Float, number: Int, primary: String = GOLD, secondary: String = ICE,
             style: Burst = Burst.POP, delay: Float = 0f) {
        var emitted = 0
        for (index in particles.indices) {
            val slot = (cursor + index) % particles.size
            val spark = particles[slot]
            if (spark.color != primary && spark.color != secondary) continue
            val angle = emitted * 2.39996f + slot * .37f
            val variation = ((slot * 17 + emitted * 7) % 23) / 23f
            val distance = radius * (.45f + .55f * variation)
            val vx = cos(angle) * distance
            val vz = sin(angle) * distance
            val rise = radius * (.6f + ((slot * 13) % 17) * .065f)
            spark.point.setVisible(false)
            spark.age = -delay - if (style == Burst.SHOWER || style == Burst.STEAM) .035f * emitted else 0f
            spark.life = when (style) {
                Burst.TRAIL -> .29f
                Burst.STEAM, Burst.SHOWER, Burst.NOTES -> 1.15f
                else -> .52f + .32f * variation
            }
            spark.diameter = when (style) {
                Burst.STEAM -> .085f
                Burst.SHOWER -> .052f
                Burst.TRAIL -> .017f
                else -> (.016f + radius * .07f).coerceAtMost(.048f)
            } * (.7f + .5f * variation)
            // Bake immutable SDK positions once per emission (25 steps). The ECS clock only samples them.
            spark.path = trajectory(24) { t ->
                val u = 1f - (1f - t) * (1f - t)
                val spread = when (style) {
                    Burst.SHOWER -> .32f + t * .68f
                    Burst.STEAM -> .18f * sin(6f * t + angle)
                    Burst.EMBERS -> u * .43f
                    else -> u
                }
                val y = when (style) {
                    Burst.SHOWER -> -radius * 2.7f * t * t
                    Burst.TRAIL -> -.06f * t * t
                    Burst.STEAM, Burst.NOTES, Burst.EMBERS -> rise * t
                    Burst.POP -> rise * u - radius * .78f * t * t
                }
                Vector3(origin.x + vx * spread, origin.y + y, origin.z + vz * spread)
            }
            if (++emitted == number) {
                cursor = (slot + 1) % particles.size
                break
            }
        }
    }

    fun update(dt: Float) {
        for (i in particles.indices) {
            val spark = particles[i]
            val path = spark.path ?: continue
            spark.age += dt
            if (spark.age < 0f) continue
            val t = spark.age / spark.life
            val p = spark.point
            if (t >= 1f) {
                p.setVisible(false)
                spark.path = null
                continue
            }
            p.setVisible(true)
            p.tc.setPosition(path.at(t))
            val steam = spark.color == CREAM
            val fadeOut = 1f - t * t
            val pulse = if (steam) .35f + t else (.83f + .17f * sin(i + 14f * t)) * fadeOut
            p.tc.setScaleVector(Poses.size(spark.diameter * pulse))
            if (!steam) {
                p.tc.setEulerAngles(Poses.tumble(20f * i + t * 150f))
            } else {
                p.setOpacity(fadeOut * .48f, .01f)
            }
        }
    }

    fun reset() {
        for (spark in particles) {
            spark.point.setVisible(false)
            spark.path = null
        }
    }
}

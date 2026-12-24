package com.genesislab.christmas.core.model

import kotlin.math.sqrt

const val ORB_LIMIT = 10
const val PROP_LIMIT = 28
const val CREATURE_LIMIT = 10
const val HISTORY_LIMIT = 20
const val ATTACHMENT_LIMIT = 32
val BASIC_IDS = listOf("snow", "pine", "flame", "starlight")
val ACCESSORY_IDS = setOf("santa_hat", "stockings", "bell", "ribbon")
val TREE_LANDMARK_IDS = setOf("xmas_tree", "glowing_tree")

fun isAccessoryElement(id: String) = id in ACCESSORY_IDS

fun isSingletonRoomElement(id: String, role: SpatialRole): Boolean =
    role == SpatialRole.FLOOR_LANDMARK || role == SpatialRole.FLOOR_CREATURE

fun sameSingletonGroup(existingElementId: String, candidateElementId: String, role: SpatialRole): Boolean = when (role) {
    SpatialRole.FLOOR_LANDMARK -> existingElementId == candidateElementId ||
        (existingElementId in TREE_LANDMARK_IDS && candidateElementId in TREE_LANDMARK_IDS)
    SpatialRole.FLOOR_CREATURE -> existingElementId == candidateElementId
    else -> false
}

enum class ElementCategory { BASIC, MATERIAL, TABLE_GIFT, CREATURE, LANDMARK_WALL, WONDERLAND }
enum class SpatialRole { INGREDIENT, TABLE_PROP, FLOOR_CREATURE, FLOOR_LANDMARK, WALL_DECOR, ROOM_ATMOSPHERE }

data class ElementDef(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val category: ElementCategory,
    val spatialRole: SpatialRole,
    val modelName: String,
    val accentHex: String,
    val secondaryHex: String,
    val summaryZh: String,
    val targetScale: Float,
    val isBasic: Boolean,
)

data class RecipeDef(val a: String, val b: String, val result: String, val isPrimary: Boolean) {
    val key get() = keyOf(a, b)

    companion object {
        fun keyOf(a: String, b: String) = if (a <= b) a to b else b to a
    }
}

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(other: Vec3) = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scalar: Float) = Vec3(x * scalar, y * scalar, z * scalar)
    fun dot(other: Vec3) = x * other.x + y * other.y + z * other.z
    fun length() = sqrt(dot(this))
    fun distanceTo(other: Vec3) = (this - other).length()
    fun isFinite() = x.isFinite() && y.isFinite() && z.isFinite()
    fun normalized(): Vec3 {
        val len = length()
        return if (len.isFinite() && len > 1e-6f) this * (1f / len) else ZERO
    }

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
    }
}

enum class SurfaceCategory { FLOOR, TABLE, WALL, WINDOW, CEILING, OBSTACLE }
enum class RoomSource { INSTANT_FALLBACK, SIMULATED_LIVINGROOM, LIVE_PICO_PLANES, LIVE_PICO_PLANES_AND_MESH }

data class RoomSurface(
    val id: String,
    val category: SurfaceCategory,
    val center: Vec3,
    val normal: Vec3,
    val width: Float,
    val depth: Float,
    val yawDeg: Float = 0f,
    val isLive: Boolean = false,
)

data class RoomSnapshot(
    val source: RoomSource,
    val surfaces: List<RoomSurface>,
    val livePlaneCount: Int = 0,
    val liveMeshCount: Int = 0,
    val permissionGranted: Boolean = false,
    val revision: Long = 0L,
)

data class OrbInstance(val instanceId: Long, val elementId: String, val slotIndex: Int)

data class PlacedRoomProp(
    val propId: Long,
    val elementId: String,
    val role: SpatialRole,
    val surfaceId: String,
    val position: Vec3,
    val yawDeg: Float,
    val scale: Float,
    val interactionCount: Int = 0,
    val createdRevision: Long,
)

data class RoomCreatureState(
    val creatureId: Long,
    val elementId: String,
    val surfaceId: String,
    val homePosition: Vec3,
    val floorY: Float,
    val patrolMinX: Float,
    val patrolMaxX: Float,
    val patrolMinZ: Float,
    val patrolMaxZ: Float,
    val cheerCount: Int = 0,
)

enum class AccessoryHostType { CREATURE, PROP, FURNITURE }

data class AttachedAccessory(
    val attachmentId: Long,
    val accessoryElementId: String,
    val hostType: AccessoryHostType,
    val hostId: String, // Decimal creature/prop ID or a furniture surface ID.
    val slotIndex: Int, // Head/top, collar/front, or a numbered hook.
    val position: Vec3 = Vec3.ZERO, // World anchor for furniture only.
    val yawDeg: Float = 0f,
)

data class AtmosphereState(
    val snowfallActive: Boolean = false,
    val wonderlandFrostActive: Boolean = false,
    val warmLightsActive: Boolean = false,
    val auroraActive: Boolean = false,
    val santaSleighFlying: Boolean = false,
    val showFinaleCaption: Boolean = false,
    val showMeshScanOverlay: Boolean = false,
    val snowIntensity: Float = 1.0f,
)

enum class WonderlandLevel(val titleZh: String) {
    WINTER_RING("初见冬日"), TABLE("暖桌初饰"), CREATURES("萌宠满地"),
    LANDMARKS("圣诞主场"), SNOW("冰雪奇境"), FINALE("圣诞奇迹");

    val index get() = ordinal
    val label get() = "${index + 1}/6"
}

data class SynthesisRecord(
    val firstElementId: String,
    val secondElementId: String,
    val resultElementId: String,
    val isFirstDiscovery: Boolean,
)

data class GameSnapshot(
    val room: RoomSnapshot,
    val revision: Long = 0L,
    val discoveredIds: Set<String> = BASIC_IDS.toSet(),
    val orbs: List<OrbInstance> = BASIC_IDS.mapIndexed { slot, id -> OrbInstance(slot + 1L, id, slot) },
    val selectedOrbId: Long? = null,
    val props: List<PlacedRoomProp> = emptyList(),
    val creatures: List<RoomCreatureState> = emptyList(),
    val atmosphere: AtmosphereState = AtmosphereState(),
    val wonderlandLevel: Int = 0,
    val history: List<SynthesisRecord> = emptyList(),
    val events: List<GameEvent> = emptyList(),
    val isDemoMode: Boolean = false,
    val attachments: List<AttachedAccessory> = emptyList(),
) {
    val level get() = WonderlandLevel.entries[wonderlandLevel]
}

sealed interface GameEvent {
    val eventId: Long

    data class OrbSpawned(val instanceId: Long, val elementId: String, override val eventId: Long = 0) : GameEvent
    data class CombineSuccess(
        val resultId: String,
        val isFirstDiscovery: Boolean,
        val placedPropId: Long?,
        val creatureId: Long?,
        val role: SpatialRole,
        val midpoint: Vec3,
        override val eventId: Long = 0,
    ) : GameEvent
    data class CombineRejected(val firstId: Long, val secondId: Long, override val eventId: Long = 0) : GameEvent
    data class PropPlaced(val prop: PlacedRoomProp, val fromWorkbench: Boolean, override val eventId: Long = 0) : GameEvent
    data class PropRelocated(val prop: PlacedRoomProp, override val eventId: Long = 0) : GameEvent
    data class CreatureRelocated(
        val creature: RoomCreatureState, val tossed: Boolean = false, override val eventId: Long = 0,
    ) : GameEvent
    data class AccessoryAttached(val attachment: AttachedAccessory, override val eventId: Long = 0) : GameEvent
    data class PropInteracted(
        val propId: Long, val elementId: String, val position: Vec3, override val eventId: Long = 0,
    ) : GameEvent
    data class CreatureSpawned(val creature: RoomCreatureState, override val eventId: Long = 0) : GameEvent
    data class CreatureCheered(val creatureId: Long, val elementId: String, override val eventId: Long = 0) : GameEvent
    data class PropRemoved(
        val propId: Long, val elementId: String, val position: Vec3, override val eventId: Long = 0,
    ) : GameEvent
    data class CreatureRemoved(
        val creatureId: Long, val elementId: String, val position: Vec3, override val eventId: Long = 0,
    ) : GameEvent
    data class AtmosphereChanged(
        val elementId: String, val atmosphere: AtmosphereState, override val eventId: Long = 0,
    ) : GameEvent
    data class RoomMigratedToLive(
        val livePlaneCount: Int, val liveMeshCount: Int, override val eventId: Long = 0,
    ) : GameEvent
    data class WonderlandLevelUp(val newLevel: Int, override val eventId: Long = 0) : GameEvent
}

sealed interface GameCommand {
    data class SpawnOrb(val elementId: String) : GameCommand
    data class SelectOrb(val instanceId: Long) : GameCommand
    data object ClearOrbSelection : GameCommand
    data class CombineOrbs(val firstInstanceId: Long, val secondInstanceId: Long, val operationId: Long) : GameCommand
    data class CombineElements(
        val firstElementId: String,
        val secondElementId: String,
        val operationId: Long,
    ) : GameCommand
    data class DeployOrbToRoom(
        val instanceId: Long,
        val customTarget: Vec3? = null,
        val targetCategory: SurfaceCategory? = null,
        val freeSurfaceId: String? = null,
        val freeYawDeg: Float = Float.NaN,
    ) : GameCommand
    data class DeployElementFromCodex(val elementId: String) : GameCommand
    data class RemoveProp(val propId: Long) : GameCommand
    data class RemoveCreature(val creatureId: Long) : GameCommand
    data class DiscardOrb(val instanceId: Long) : GameCommand
    data class CycleWorkbenchOrbs(
        val lockedInstanceIds: Set<Long> = emptySet(),
        val replaceCount: Int = 2,
        val seed: Long = 0L,
        val fillOnly: Boolean = false,
        val protectRecentCrafts: Int = 2,
    ) : GameCommand
    data class InteractProp(val propId: Long) : GameCommand
    data class CheerCreature(val creatureId: Long) : GameCommand
    data class RelocateProp(
        val propId: Long,
        val newPosition: Vec3,
        val surfaceId: String = "",
        val yawDeg: Float = Float.NaN,
        val freePlacement: Boolean = false,
    ) : GameCommand {
        val targetPosition: Vec3 get() = newPosition
    }
    data class RotateProp(val propId: Long, val deltaYawDeg: Float = 45f) : GameCommand
    data class RelocateCreature(
        val creatureId: Long, val targetPosition: Vec3, val tossed: Boolean = false,
        val freeDrop: Boolean = false,
    ) : GameCommand
    data class AttachAccessory(
        val accessoryElementId: String,
        val hostType: AccessoryHostType,
        val hostId: String,
        val slotIndex: Int = -1,
        val position: Vec3? = null,
        val yawDeg: Float = 0f,
        val consumePropId: Long? = null,
    ) : GameCommand
    data class DetachAccessory(val attachmentId: Long) : GameCommand
    data class ToggleAtmosphere(
        val snowfall: Boolean? = null,
        val frost: Boolean? = null,
        val warmLights: Boolean? = null,
        val aurora: Boolean? = null,
        val sleighFlying: Boolean? = null,
        val meshOverlay: Boolean? = null,
    ) : GameCommand
    data object DismissFinaleCaption : GameCommand
    data object ReplayFinale : GameCommand
    data class UpdateRoomSnapshot(val room: RoomSnapshot) : GameCommand
    data object ClearWorkbench : GameCommand
    data object ClearRoomDecor : GameCommand
    data object ResetProgress : GameCommand
    data object StartGuidedDemo : GameCommand
    data object StopGuidedDemo : GameCommand
    data class ConsumeEvents(val upToId: Long) : GameCommand
}

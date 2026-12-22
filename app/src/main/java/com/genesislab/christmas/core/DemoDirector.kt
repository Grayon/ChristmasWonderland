package com.genesislab.christmas.core

import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.model.AccessoryHostType
import com.genesislab.christmas.core.model.GameCommand.*
import com.genesislab.christmas.core.model.GameSnapshot

/** Deterministic elapsed-time script. No sleeping, Android APIs or synthetic unlocks. */
class DemoDirector(private val store: ChristmasGameStore) {
    data class Step(val atMs: Long, val first: String, val second: String)

    data class DressUpBeat(
        val atMs: Long,
        val hostType: AccessoryHostType,
        val hostElementId: String,
        val accessories: List<String>, // Ordered by slot, starting at zero.
        val consumeLooseProp: Boolean = false,
    )

    private var session = -1L
    private var cursor = 0
    private var dressUpCursor = 0

    fun start(): GameSnapshot = store.dispatch(StartGuidedDemo).also(::syncSession)
    fun stop(): GameSnapshot = store.dispatch(StopGuidedDemo)

    private fun syncSession(state: GameSnapshot) {
        val token = state.orbs.first { it.slotIndex == 0 }.instanceId
        if (session != token) {
            session = token
            cursor = 0
            dressUpCursor = 0
        }
    }

    /** Can catch up after a delayed tick without replaying a craft or a dress-up beat. */
    fun advanceTo(elapsedMs: Long): GameSnapshot {
        val state = store.snapshot
        if (!state.isDemoMode) return state
        syncSession(state)
        while (store.snapshot.isDemoMode) {
            val next = nextTimeMs
            if (next >= DURATION_MS || next > elapsedMs) break
            val beat = dressUpBeats.getOrNull(dressUpCursor)
            if (beat != null && beat.atMs == next) {
                dressUpCursor++
                dressUp(beat)
                continue
            }
            val step = steps[cursor++]
            // Earlier discoveries may have rotated out of the four recent slots.
            for (id in listOf(step.first, step.second)) {
                if (store.snapshot.orbs.none { it.elementId == id }) store.dispatch(SpawnOrb(id))
            }
            val orbs = store.snapshot.orbs
            val a = orbs.firstOrNull { it.elementId == step.first } ?: continue
            val b = orbs.firstOrNull { it.elementId == step.second } ?: continue
            store.dispatch(CombineOrbs(a.instanceId, b.instanceId, -cursor.toLong()))
        }
        return if (elapsedMs >= DURATION_MS) stop() else store.snapshot
    }

    private fun dressUp(beat: DressUpBeat) {
        val scene = store.snapshot
        val hostId = when (beat.hostType) {
            AccessoryHostType.CREATURE -> scene.creatures.find { it.elementId == beat.hostElementId }?.creatureId
            AccessoryHostType.PROP -> scene.props.find { it.elementId == beat.hostElementId }?.propId
            AccessoryHostType.FURNITURE -> null
        } ?: return
        for ((slot, accessory) in beat.accessories.withIndex()) {
            val loose = if (beat.consumeLooseProp) scene.props.find { it.elementId == accessory } else null
            store.dispatch(AttachAccessory(
                accessory, beat.hostType, hostId.toString(), slot, consumePropId = loose?.propId,
            ))
        }
    }

    val nextTimeMs get() = minOf(
        steps.getOrNull(cursor)?.atMs ?: DURATION_MS,
        dressUpBeats.getOrNull(dressUpCursor)?.atMs ?: DURATION_MS,
        DURATION_MS,
    )

    companion object {
        const val DURATION_MS = 30_000L
        val steps = listOf(
            Step(400, "pine", "starlight"),              // 1. gift_box
            Step(1_500, "snow", "flame"),                // 2. cocoa
            Step(2_600, "pine", "flame"),                // 3. candle
            Step(3_700, "snow", "snow"),                 // 4. snowman
            Step(4_800, "snow", "pine"),                 // 5. penguin
            Step(5_900, "flame", "starlight"),           // 6. bell
            Step(7_000, "bell", "snow"),                 // 7. reindeer
            Step(8_100, "pine", "pine"),                 // 8. xmas_tree
            Step(9_200, "xmas_tree", "starlight"),       // 9. glowing_tree
            Step(10_300, "flame", "flame"),              // 10. fireplace
            Step(11_400, "snow", "starlight"),           // 11. ice_crystal
            Step(12_500, "ice_crystal", "snowman"),      // 12. snow_globe
            Step(13_600, "ice_crystal", "snow"),         // 13. frost
            Step(14_700, "frost", "snow"),               // 14. snowfall
            Step(15_800, "snowfall", "ice_crystal"),     // 15. winter_wonderland
            Step(16_900, "starlight", "starlight"),      // 16. magic_dust
            Step(18_000, "frost", "magic_dust"),         // 17. arctic_fox
            Step(19_100, "magic_dust", "gift_box"),      // 18. christmas_elf
            Step(20_200, "candle", "starlight"),         // 19. fairy_lights
            Step(21_300, "magic_dust", "flame"),         // 20. ribbon
            Step(22_200, "ribbon", "snow"),              // 21. santa_hat
            Step(23_100, "pine", "ribbon"),              // 22. wreath
            Step(24_000, "snowfall", "starlight"),       // 23. aurora
            Step(24_900, "reindeer", "gift_box"),        // 24. santa_sleigh
            Step(26_000, "glowing_tree", "santa_sleigh"), // 25. santa_miracle
        )
        val dressUpBeats = listOf(
            DressUpBeat(22_600, AccessoryHostType.CREATURE, "arctic_fox", listOf("santa_hat"), consumeLooseProp = true),
            DressUpBeat(26_500, AccessoryHostType.CREATURE, "reindeer", listOf("santa_hat")),
            DressUpBeat(27_100, AccessoryHostType.PROP, "fireplace", listOf("stockings", "stockings")),
            DressUpBeat(27_700, AccessoryHostType.PROP, "glowing_tree", listOf("bell", "stockings")),
        )
    }
}

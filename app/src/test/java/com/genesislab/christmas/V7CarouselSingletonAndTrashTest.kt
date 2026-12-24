package com.genesislab.christmas

import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.core.model.AccessoryHostType.CREATURE
import com.genesislab.christmas.core.model.AccessoryHostType.PROP
import com.genesislab.christmas.core.model.GameCommand.*
import com.genesislab.christmas.core.model.GameEvent.*
import com.genesislab.christmas.core.model.SpatialRole.*
import com.genesislab.christmas.core.model.SurfaceCategory.*
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

class V7CarouselSingletonAndTrashTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun positiveZAndTinyLiveFloorsAlwaysPlaceFireplaceAndChristmasTree() {
        val up = Vec3(0f, 1f, 0f)
        // Headset worn facing +Z: scanned floor lies entirely in z in [+0.4, +3.6] (outside the legacy -Z window).
        val plusZRoom = RoomSnapshot(
            source = RoomSource.LIVE_PICO_PLANES,
            surfaces = listOf(
                RoomSurface("floor_plus_z", FLOOR, Vec3(0f, .05f, 2.0f), up, 4.4f, 3.2f, isLive = true),
                RoomSurface("wall_plus_z", WALL, Vec3(0f, 1.45f, 3.6f), Vec3(0f, 0f, -1f), 4.0f, 2.5f, 180f, true),
            ),
            livePlaneCount = 2,
        )
        val store = ChristmasGameStore(catalog)
        store.dispatch(UpdateRoomSnapshot(plusZRoom))
        val afterFire = store.dispatch(CombineElements("flame", "flame", 1L))
        val fireplace = afterFire.props.single { it.elementId == "fireplace" }
        assertTrue(fireplace.position.isFinite())
        assertEquals(.05f, fireplace.position.y, .001f)
        assertTrue(fireplace.position.z > .5f)

        val afterTree = store.dispatch(CombineElements("pine", "pine", 2L))
        val tree = afterTree.props.single { it.elementId == "xmas_tree" }
        assertTrue(tree.position.isFinite())
        assertEquals(.05f, tree.position.y, .001f)
        assertTrue(tree.position.distanceTo(fireplace.position) >= 1.1f)

        // Tiny 0.5m x 0.5m scanned floor patch still places landmarks via emergency fallback rather than dropping them.
        val tinyStore = ChristmasGameStore(catalog)
        val tinyRoom = RoomSnapshot(
            source = RoomSource.LIVE_PICO_PLANES,
            surfaces = listOf(RoomSurface("tiny_patch", FLOOR, Vec3(0f, .12f, 1.2f), up, .5f, .5f, isLive = true)),
            livePlaneCount = 1,
        )
        tinyStore.dispatch(UpdateRoomSnapshot(tinyRoom))
        tinyStore.dispatch(CombineElements("flame", "flame", 10L))
        tinyStore.dispatch(CombineElements("pine", "pine", 11L))
        assertEquals(setOf("fireplace", "xmas_tree"), tinyStore.snapshot.props.map { it.elementId }.toSet())
    }

    @Test
    fun draggingOrbIntoRoomPlacesNewPropsAndRelocatesExistingSingletons() {
        val store = ChristmasGameStore(catalog)
        store.dispatch(CombineElements("flame", "flame", 1L)) // discovers & places 1st fireplace + spawns fireplace orb
        assertEquals(1, store.snapshot.props.count { it.elementId == "fireplace" })
        val firstFire = store.snapshot.props.single { it.elementId == "fireplace" }

        // Dragging/throwing the fireplace orb out of the workbench to a custom spot relocates the singleton fireplace!
        val fireOrb = store.snapshot.orbs.last { it.elementId == "fireplace" }
        val customSpot = Vec3(1.35f, 0f, -1.85f)
        val relocated = store.dispatch(
            DeployOrbToRoom(
                instanceId = fireOrb.instanceId,
                customTarget = customSpot,
                freeSurfaceId = "floor_free",
                freeYawDeg = -15f,
            )
        )
        assertEquals(1, relocated.props.count { it.elementId == "fireplace" })
        val movedFire = relocated.props.single { it.elementId == "fireplace" }
        assertEquals(firstFire.propId, movedFire.propId)
        assertEquals(customSpot, movedFire.position)
        assertEquals(-15f, movedFire.yawDeg, .001f)
        // Extra carousel orb was consumed when thrown into the room.
        assertTrue(relocated.orbs.none { it.instanceId == fireOrb.instanceId })

        // Multi-instance items (wreath / candle) spawn additional instances at each thrown drop spot.
        store.dispatch(CombineElements("pine", "flame", 2L)) // 1st candle
        val candleOrb = store.snapshot.orbs.last { it.elementId == "candle" }
        val secondCandleState = store.dispatch(
            DeployOrbToRoom(
                instanceId = candleOrb.instanceId,
                customTarget = Vec3(.42f, .48f, -2.10f),
                freeSurfaceId = "table_console",
            )
        )
        assertEquals(2, secondCandleState.props.count { it.elementId == "candle" })
    }

    @Test
    fun singletonCapLimitsLandmarksAndCreatureSpeciesWhileAllowingMultipleSmallPropsAndWreaths() {
        val store = ChristmasGameStore(catalog)
        var op = 0L
        // Landmarks: max 1 fireplace, max 1 tree (upgraded xmas_tree -> glowing_tree stays 1 total), max 1 sleigh.
        store.dispatch(CombineElements("flame", "flame", ++op))
        store.dispatch(CombineElements("flame", "flame", ++op))
        store.dispatch(DeployElementFromCodex("fireplace"))
        assertEquals(1, store.snapshot.props.count { it.elementId == "fireplace" })

        store.dispatch(CombineElements("pine", "pine", ++op))
        store.dispatch(CombineElements("xmas_tree", "starlight", ++op))
        // Crafting xmas_tree or glowing_tree again after glowing_tree exists must NOT spawn a 2nd tree!
        store.dispatch(CombineElements("pine", "pine", ++op))
        store.dispatch(CombineElements("xmas_tree", "starlight", ++op))
        store.dispatch(DeployElementFromCodex("xmas_tree"))
        store.dispatch(DeployElementFromCodex("glowing_tree"))
        assertEquals(1, store.snapshot.props.count { it.elementId in TREE_LANDMARK_IDS })
        assertEquals("glowing_tree", store.snapshot.props.single { it.elementId in TREE_LANDMARK_IDS }.elementId)

        // Creatures: max 1 per species, multiple distinct species allowed.
        store.dispatch(CombineElements("snow", "snow", ++op))
        store.dispatch(CombineElements("snow", "snow", ++op))
        store.dispatch(DeployElementFromCodex("snowman"))
        store.dispatch(CombineElements("snow", "pine", ++op))
        store.dispatch(DeployElementFromCodex("penguin"))
        assertEquals(listOf("snowman", "penguin"), store.snapshot.creatures.map { it.elementId })

        // Small props & wreaths: multiple instances allowed.
        store.dispatch(CombineElements("flame", "starlight", ++op)) // bell
        store.dispatch(CombineElements("pine", "bell", ++op)) // 1st wreath
        store.dispatch(DeployElementFromCodex("wreath")) // 2nd wreath
        store.dispatch(DeployElementFromCodex("wreath")) // 3rd wreath
        assertEquals(3, store.snapshot.props.count { it.elementId == "wreath" })
    }

    @Test
    fun carouselFillsTenSlotsProvidesDuplicateSelfPairsAndCyclesWithoutDiskSpam() {
        val saveFile = File(files.root, "carousel.json")
        val repo = ChristmasSaveRepo(saveFile)
        val writes = AtomicInteger(0)
        val store = ChristmasGameStore(catalog, repo, Executor {
            writes.incrementAndGet()
            it.run()
        })

        // Initial fill stocks all 10 carousel slots and provides self-pair duplicates for hands-only crafting.
        val stocked = store.dispatch(CycleWorkbenchOrbs(fillOnly = true, seed = 101L))
        assertEquals(ORB_LIMIT, stocked.orbs.size)
        assertEquals(0, writes.get()) // Carousel cycling never spams disk I/O.
        assertEquals(BASIC_IDS, stocked.orbs.take(4).map { it.elementId })
        val pairableBasics = BASIC_IDS.filter { id -> stocked.orbs.count { it.elementId == id } >= 2 }
        assertTrue("Expected at least 2 basic self-pair duplicates on 10-slot carousel", pairableBasics.size >= 2)

        // Fuse two DISTINCT snow orbs directly on the 3D carousel without touching the 2D panel!
        val targetElem = pairableBasics.first()
        val pairOrbs = stocked.orbs.filter { it.elementId == targetElem }.take(2)
        assertEquals(2, pairOrbs.size)
        assertNotEquals(pairOrbs[0].instanceId, pairOrbs[1].instanceId)
        val fused = store.dispatch(CombineOrbs(pairOrbs[0].instanceId, pairOrbs[1].instanceId, 1L))
        assertTrue(fused.events.last() is CombineSuccess)
        assertEquals(1, writes.get())
        assertEquals(fused.copy(events = emptyList()), ChristmasSaveRepo(saveFile).load(catalog))

        // Unlock more items, lock one extra orb + select another, and verify periodic cycling respects locks.
        store.dispatch(CombineElements("snow", "flame", 2L))
        store.dispatch(CombineElements("pine", "starlight", 3L))
        val refilled = store.dispatch(CycleWorkbenchOrbs(fillOnly = true, seed = 202L))
        assertEquals(ORB_LIMIT, refilled.orbs.size)
        val selected = refilled.orbs[4]
        val held = refilled.orbs[5]
        store.dispatch(SelectOrb(selected.instanceId))
        val writesBeforeCycle = writes.get()
        val cycled = store.dispatch(
            CycleWorkbenchOrbs(lockedInstanceIds = setOf(held.instanceId), replaceCount = 3, seed = 999L)
        )
        assertEquals(writesBeforeCycle, writes.get())
        assertEquals(ORB_LIMIT, cycled.orbs.size)
        assertEquals(BASIC_IDS, cycled.orbs.take(4).map { it.elementId })
        assertTrue(selected in cycled.orbs)
        assertTrue(held in cycled.orbs)
        assertTrue(cycled.orbs.all { it.elementId in cycled.discoveredIds })
        assertTrue(repo.save(cycled.copy(events = emptyList())))
    }

    @Test
    fun trashBinRemovesPropsCreaturesHostedAccessoriesAndExtraOrbsCleanly() {
        val saveFile = File(files.root, "trash.json")
        val repo = ChristmasSaveRepo(saveFile)
        val store = ChristmasGameStore(catalog, repo)
        var op = 0L
        store.dispatch(CombineElements("flame", "starlight", ++op)) // bell
        store.dispatch(CombineElements("pine", "bell", ++op)) // wreath #1
        store.dispatch(DeployElementFromCodex("wreath")) // wreath #2
        store.dispatch(CombineElements("pine", "pine", ++op)) // xmas_tree
        store.dispatch(CombineElements("snow", "snow", ++op)) // snowman
        store.dispatch(CombineElements("pine", "starlight", ++op)) // gift_box
        store.dispatch(CombineElements("gift_box", "snow", ++op)) // santa_hat

        val tree = store.snapshot.props.single { it.elementId == "xmas_tree" }
        val snowman = store.snapshot.creatures.single { it.elementId == "snowman" }
        store.dispatch(AttachAccessory("bell", PROP, tree.propId.toString()))
        store.dispatch(AttachAccessory("santa_hat", CREATURE, snowman.creatureId.toString()))
        assertEquals(2, store.snapshot.attachments.size)

        // Toss one wreath into the trash bin.
        val firstWreath = store.snapshot.props.first { it.elementId == "wreath" }
        val afterWreathTrash = store.dispatch(RemoveProp(firstWreath.propId))
        assertEquals(1, afterWreathTrash.props.count { it.elementId == "wreath" })
        assertTrue(afterWreathTrash.events.last() is PropRemoved)
        assertTrue("wreath" in afterWreathTrash.discoveredIds)

        // Toss the tree & snowman into the trash bin -> hosted attachments must also be cleaned up so save validates!
        val afterTreeTrash = store.dispatch(RemoveProp(tree.propId))
        assertTrue(afterTreeTrash.props.none { it.propId == tree.propId })
        assertTrue(afterTreeTrash.attachments.none { it.hostType == PROP && it.hostId == tree.propId.toString() })

        val afterSnowmanTrash = store.dispatch(RemoveCreature(snowman.creatureId))
        assertTrue(afterSnowmanTrash.creatures.isEmpty())
        assertTrue(afterSnowmanTrash.attachments.isEmpty())
        assertTrue(afterSnowmanTrash.events.last() is CreatureRemoved)

        // Reload from disk succeeds cleanly (no orphaned attachments!) and allows re-placing singleton snowman!
        assertNull(store.lastSaveError)
        assertEquals(afterSnowmanTrash.copy(events = emptyList()), ChristmasSaveRepo(saveFile).load(catalog))
        val respawned = store.dispatch(DeployElementFromCodex("snowman"))
        assertEquals(1, respawned.creatures.count { it.elementId == "snowman" })

        // DiscardOrb removes extra slot (>= 4) orbs while protecting basic slots (0..3).
        val basicSnow = store.snapshot.orbs.first { it.slotIndex == 0 }
        val extraOrb = store.snapshot.orbs.first { it.slotIndex >= BASIC_IDS.size }
        val afterBasicDiscard = store.dispatch(DiscardOrb(basicSnow.instanceId))
        assertTrue(basicSnow in afterBasicDiscard.orbs)
        val afterExtraDiscard = store.dispatch(DiscardOrb(extraOrb.instanceId))
        assertTrue(extraOrb !in afterExtraDiscard.orbs)
    }

    @Test
    fun carouselStronglyPrioritizesUpcomingCombinableRecipesAndProtectsFreshlyCraftedOrbs() {
        val store = ChristmasGameStore(catalog)
        var op = 0L
        // Unlock a mix of active crafting intermediates AND many finished dead-end props/creatures:
        store.dispatch(CombineElements("snow", "snow", ++op)) // snowman
        store.dispatch(CombineElements("snow", "pine", ++op)) // penguin (dead-end)
        store.dispatch(CombineElements("pine", "pine", ++op)) // xmas_tree
        store.dispatch(CombineElements("flame", "flame", ++op)) // fireplace
        store.dispatch(CombineElements("starlight", "starlight", ++op)) // magic_dust
        store.dispatch(CombineElements("snow", "flame", ++op)) // cocoa
        store.dispatch(CombineElements("pine", "flame", ++op)) // candle
        store.dispatch(CombineElements("pine", "starlight", ++op)) // gift_box
        store.dispatch(CombineElements("flame", "starlight", ++op)) // bell
        store.dispatch(CombineElements("bell", "starlight", ++op)) // music_box (dead-end)
        store.dispatch(CombineElements("magic_dust", "gift_box", ++op)) // christmas_elf (dead-end)
        store.dispatch(CombineElements("bell", "snow", ++op)) // reindeer
        store.dispatch(CombineElements("reindeer", "gift_box", ++op)) // santa_sleigh (dead-end)
        store.dispatch(CombineElements("magic_dust", "flame", ++op)) // ribbon
        store.dispatch(CombineElements("pine", "ribbon", ++op)) // wreath (dead-end)
        store.dispatch(CombineElements("fireplace", "ribbon", ++op)) // stockings (dead-end)

        // Now synthesize a brand-new intermediate ingredient: snow + starlight -> ice_crystal!
        // Undiscovered recipes using ice_crystal right now include:
        //   ice_crystal + snow -> frost (milestone toward snowfall!), ice_crystal + candle -> ice_window,
        //   ice_crystal + snowman -> snow_globe, ice_crystal + flame -> arctic_fox.
        val afterCrystal = store.dispatch(CombineElements("snow", "starlight", ++op))
        val freshCrystalOrb = afterCrystal.orbs.single { it.elementId == "ice_crystal" }

        // 1. Protection Period Check: even if we aggressively cycle 4 slots repeatedly while freshCrystalOrb
        //    is in its protection period (both store-level recent-craft protection AND controller time-window lock),
        //    the newly synthesized ice_crystal orb MUST NEVER be wiped out!
        store.dispatch(CycleWorkbenchOrbs(fillOnly = true, seed = 10L))
        repeat(6) { step ->
            val cycled = store.dispatch(
                CycleWorkbenchOrbs(
                    lockedInstanceIds = setOf(freshCrystalOrb.instanceId),
                    replaceCount = 4,
                    seed = 500L + step,
                )
            )
            assertTrue("Freshly synthesized orb must survive carousel rotation during protection window",
                freshCrystalOrb in cycled.orbs)
        }

        // Also verify store-level automatic recent-craft protection even WITHOUT passing lockedInstanceIds!
        val afterFrost = store.dispatch(CombineElements("ice_crystal", "snow", ++op))
        val freshFrostOrb = afterFrost.orbs.single { it.elementId == "frost" }
        val autoProtected = store.dispatch(CycleWorkbenchOrbs(replaceCount = 5, seed = 777L))
        assertTrue("Store-level recent-craft protection must keep newly crafted frost on the ring",
            freshFrostOrb in autoProtected.orbs)

        // 2. Smart Recipe Probability Check: across 40 carousel rotations, combinable inputs for remaining
        //    undiscovered recipes (like frost, ice_crystal, cocoa, bell, ribbon, magic_dust, xmas_tree, candle)
        //    must appear on the extra slots far more often than dead-end finished items (penguin, music_box,
        //    christmas_elf, santa_sleigh, wreath, stockings)!
        val deadEnds = setOf("penguin", "music_box", "christmas_elf", "santa_sleigh", "wreath", "stockings")
        var combinableAppearances = 0
        var deadEndAppearances = 0
        repeat(40) { step ->
            val s = store.dispatch(
                CycleWorkbenchOrbs(replaceCount = 3, seed = 10_000L + step * 37L, protectRecentCrafts = 0)
            )
            for (orb in s.orbs.filter { it.slotIndex >= BASIC_IDS.size }) {
                if (orb.elementId in deadEnds) deadEndAppearances++ else combinableAppearances++
            }
        }
        assertTrue(
            "Combinable upcoming recipe ingredients ($combinableAppearances) must appear much more often than dead-end items ($deadEndAppearances)",
            combinableAppearances > deadEndAppearances * 3,
        )
    }

    companion object {
        private val catalog = ChristmasCatalog.fromStream(
            File("src/main/assets", ChristmasCatalog.ASSET_PATH).inputStream()
        )
    }
}

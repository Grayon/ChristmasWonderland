package com.genesislab.christmas

import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.model.GameCommand.ClearOrbSelection
import com.genesislab.christmas.core.model.GameCommand.ClearWorkbench
import com.genesislab.christmas.core.model.GameCommand.CombineElements
import com.genesislab.christmas.core.model.GameCommand.CombineOrbs
import com.genesislab.christmas.core.model.GameCommand.ConsumeEvents
import com.genesislab.christmas.core.model.GameCommand.SelectOrb
import com.genesislab.christmas.core.model.GameCommand.StartGuidedDemo
import com.genesislab.christmas.core.model.GameCommand.StopGuidedDemo
import com.genesislab.christmas.core.model.GameEvent.AtmosphereChanged
import com.genesislab.christmas.core.model.GameEvent.CombineRejected
import com.genesislab.christmas.core.model.GameEvent.CombineSuccess
import com.genesislab.christmas.core.model.GameEvent.CreatureSpawned
import com.genesislab.christmas.core.model.GameEvent.OrbSpawned
import com.genesislab.christmas.core.model.GameEvent.PropPlaced
import com.genesislab.christmas.core.model.GameEvent.WonderlandLevelUp
import com.genesislab.christmas.core.model.SpatialRole
import com.genesislab.christmas.core.model.SynthesisRecord
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AlchemyPanelCommandTest {
    @get:Rule val files = TemporaryFolder()
    private val store = ChristmasGameStore(catalog)

    @Test
    fun validElementPairSynthesizesPlacesTablePropRecordsHistoryAndSpawnsOrb() {
        val starters = store.snapshot.orbs
        store.dispatch(SelectOrb(starters.first().instanceId))
        val state = store.dispatch(CombineElements("snow", "flame", 1L))
        val success = state.events.last() as CombineSuccess
        val placed = state.events.filterIsInstance<PropPlaced>().single()
        assertEquals("cocoa", success.resultId)
        assertTrue(success.isFirstDiscovery)
        assertEquals(SpatialRole.TABLE_PROP, success.role)
        assertTrue("cocoa" in state.discoveredIds)
        assertNull(state.selectedOrbId)
        assertEquals(state.props.single(), placed.prop)
        assertEquals("cocoa", placed.prop.elementId)
        assertTrue(placed.fromWorkbench)
        assertEquals(placed.prop.propId, success.placedPropId)
        assertNull(success.creatureId)
        assertEquals((ChristmasGameStore.orbPosition(0) + ChristmasGameStore.orbPosition(2)) * .5f, success.midpoint)
        assertEquals(SynthesisRecord("snow", "flame", "cocoa", true), state.history.first())
        assertTrue(state.orbs.containsAll(starters))
        assertEquals("cocoa", state.orbs.last().elementId)
        assertEquals(state.orbs.last().instanceId, state.events.filterIsInstance<OrbSpawned>().single().instanceId)
        assertEquals(1, state.wonderlandLevel)
        assertEquals(1, state.events.filterIsInstance<WonderlandLevelUp>().single().newLevel)
    }

    @Test
    fun duplicateElementPairPlacesSecondPropWithoutFirstDiscoveryOrOrbSpam() {
        val first = store.dispatch(CombineElements("snow", "flame", 1L))
        // The scene can drain every event before a repeated recipe skips spawning.
        val drained = store.dispatch(ConsumeEvents(first.events.last().eventId))
        assertTrue(drained.events.isEmpty())
        val second = store.dispatch(CombineElements("snow", "flame", 2L))
        assertEquals(2, second.props.size)
        assertEquals(2, second.history.size)
        assertFalse(second.history.first().isFirstDiscovery)
        val success = second.events.last() as CombineSuccess
        assertFalse(success.isFirstDiscovery)
        assertEquals(second.props.last().propId, success.placedPropId)
        assertNotEquals(first.props.single().propId, success.placedPropId)
        assertEquals(first.orbs, second.orbs)
        assertEquals(1, second.orbs.count { it.elementId == "cocoa" })
        assertTrue(second.events.none { it is OrbSpawned })
    }

    @Test
    fun duplicateOperationIdIsIdempotent() {
        val command = CombineElements("snow", "flame", 42L)
        val first = store.dispatch(command)
        assertSame(first, store.dispatch(command))
        assertSame(first, store.dispatch(CombineElements("pine", "pine", 42L)))
    }

    @Test
    fun invalidPairEmitsCombineRejectedWithoutMutatingProgress() {
        val cocoa = store.dispatch(CombineElements("snow", "flame", 1L))
        val before = store.dispatch(SelectOrb(cocoa.orbs.last().instanceId))
        val invalid = CombineElements("cocoa", "pine", 2L)
        val after = store.dispatch(invalid)
        assertNull(after.selectedOrbId)
        val rejection = CombineRejected(-1L, -1L, before.events.last().eventId + 1)
        assertEquals(before.copy(
            revision = before.revision + 1, selectedOrbId = null, events = before.events + rejection,
        ), after)
        assertSame(after, store.dispatch(invalid))
    }

    @Test
    fun undiscoveredElementGuardReturnsSameSnapshotWithoutEventOrBurningOpId() {
        val before = store.snapshot
        val command = CombineElements("snow", "bell", 77L)
        assertSame(before, store.dispatch(command))
        assertSame(before, store.dispatch(CombineElements("bell", "snow", 77L)))
        assertTrue(store.snapshot.events.isEmpty())
        store.dispatch(CombineElements("flame", "starlight", 1L))
        val unlocked = store.dispatch(command)
        assertEquals("reindeer", (unlocked.events.last() as CombineSuccess).resultId)
        assertSame(unlocked, store.dispatch(command))
    }

    @Test
    fun demoModeGuardBlocksCombineElementsWithoutMutation() {
        val demoBefore = store.dispatch(StartGuidedDemo)
        val command = CombineElements("snow", "flame", 88L)
        assertSame(demoBefore, store.dispatch(command))
        assertTrue(store.snapshot.events.isEmpty())
        store.dispatch(StopGuidedDemo)
        assertEquals("cocoa", store.dispatch(command).history.single().resultElementId)
    }

    @Test
    fun combineElementsSupportsSelfPairCreatureLandmarkUpgradeIngredientAndAtmosphere() {
        val winter = store.dispatch(CombineElements("snow", "snow", 1L))
        val snowman = winter.creatures.single()
        assertEquals("snowman", snowman.elementId)
        assertEquals(snowman, winter.events.filterIsInstance<CreatureSpawned>().single().creature)
        assertEquals(snowman.creatureId, (winter.events.last() as CombineSuccess).creatureId)
        assertEquals(2, winter.wonderlandLevel)

        val tree = store.dispatch(CombineElements("pine", "pine", 2L))
        val original = tree.props.single()
        assertEquals("xmas_tree", original.elementId)
        val lit = store.dispatch(CombineElements("xmas_tree", "starlight", 3L))
        val upgraded = lit.props.single()
        assertEquals("glowing_tree", upgraded.elementId)
        assertEquals(original.propId, upgraded.propId)
        assertEquals(original.position, upgraded.position)
        assertTrue(lit.orbs.containsAll(tree.orbs))
        assertTrue(lit.atmosphere.warmLightsActive)
        assertEquals(3, lit.wonderlandLevel)

        val crystal = store.dispatch(CombineElements("snow", "starlight", 4L))
        assertTrue(crystal.orbs.any { it.elementId == "ice_crystal" })
        assertEquals(lit.props, crystal.props)
        val ingredient = crystal.events.last() as CombineSuccess
        assertEquals(SpatialRole.INGREDIENT, ingredient.role)
        assertNull(ingredient.placedPropId)
        assertNull(ingredient.creatureId)

        val frost = store.dispatch(CombineElements("ice_crystal", "snow", 5L))
        assertEquals("frost", frost.history.first().resultElementId)
        val snow = store.dispatch(CombineElements("frost", "snow", 6L))
        assertTrue(snow.atmosphere.snowfallActive)
        assertEquals("snowfall", snow.events.filterIsInstance<AtmosphereChanged>().last().elementId)
        assertEquals(SpatialRole.ROOM_ATMOSPHERE, (snow.events.last() as CombineSuccess).role)
        assertEquals(4, snow.wonderlandLevel)
    }

    @Test
    fun combineElementsIsOrderInsensitiveAndPersistsToSaveRepo() {
        val file = File(files.root, "alchemy.json")
        val saving = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val crafted = saving.dispatch(CombineElements("flame", "snow", 1L))
        assertEquals(SynthesisRecord("flame", "snow", "cocoa", true), crafted.history.single())
        val expected = crafted.copy(events = emptyList())
        assertNull(saving.lastSaveError)
        assertEquals(expected, ChristmasSaveRepo(file).load(catalog))
        val rejected = saving.dispatch(CombineElements("cocoa", "pine", 2L))
        assertTrue(rejected.events.last() is CombineRejected)
        assertEquals(expected, ChristmasSaveRepo(file).load(catalog))
    }

    @Test
    fun offRingIngredientUsesRingCenterAndMissingResultIsRespawned() {
        store.dispatch(CombineElements("snow", "starlight", 1L))
        store.dispatch(ClearWorkbench)
        val frost = store.dispatch(CombineElements("ice_crystal", "snow", 2L))
        assertEquals(Vec3(0f, 1.20f, -.98f), (frost.events.last() as CombineSuccess).midpoint)
        assertTrue(frost.orbs.none { it.elementId == "ice_crystal" })
        val restored = store.dispatch(CombineElements("snow", "starlight", 3L))
        assertFalse((restored.events.last() as CombineSuccess).isFirstDiscovery)
        assertEquals(1, restored.orbs.count { it.elementId == "ice_crystal" })
        assertTrue(restored.orbs.containsAll(frost.orbs))
    }

    @Test
    fun clearingSelectionPreservesRingAndOrbCraftStillConsumesInputsAndSpawnsDuplicates() {
        val cocoa = store.dispatch(CombineElements("snow", "flame", 1L))
        val selected = store.dispatch(SelectOrb(cocoa.orbs.last().instanceId))
        val cleared = store.dispatch(ClearOrbSelection)
        assertEquals(selected.copy(revision = selected.revision + 1, selectedOrbId = null), cleared)
        assertSame(cleared, store.dispatch(ClearOrbSelection))
        val snow = cleared.orbs.single { it.elementId == "snow" }
        val flame = cleared.orbs.single { it.elementId == "flame" }
        val repeated = store.dispatch(CombineOrbs(snow.instanceId, flame.instanceId, 2L))
        assertEquals(2, repeated.orbs.count { it.elementId == "cocoa" })
        val consumed = repeated.orbs.last()
        val sugar = store.dispatch(CombineOrbs(consumed.instanceId, snow.instanceId, 3L))
        assertEquals("sugar", sugar.orbs.last().elementId)
        assertTrue(consumed !in sugar.orbs)
        assertTrue(snow in sugar.orbs)
    }

    companion object {
        private val catalog = ChristmasCatalog.fromStream(
            File("src/main/assets", ChristmasCatalog.ASSET_PATH).inputStream()
        )
    }
}

package com.genesislab.christmas

import com.genesislab.christmas.core.DemoDirector
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.alchemy.ChristmasHintEngine
import com.genesislab.christmas.core.json.MiniJson
import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.core.model.GameCommand.*
import com.genesislab.christmas.core.model.GameEvent.*
import com.genesislab.christmas.core.model.SpatialRole.*
import com.genesislab.christmas.core.model.SurfaceCategory.*
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import com.genesislab.christmas.core.room.PlacementResult
import com.genesislab.christmas.core.room.RoomPlacementDirector
import com.genesislab.christmas.core.room.RoomSurfaceModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor
import kotlin.math.abs

class ChristmasCoreTests {
    @get:Rule val files = TemporaryFolder()
    private val room = RoomSurfaceModel.defaultLivingRoomSnapshot()
    private val store = ChristmasGameStore(catalog)
    private var operation = 0L

    private fun ChristmasGameStore.orb(id: String) = snapshot.orbs.last { it.elementId == id }.instanceId

    private fun ChristmasGameStore.craft(a: String, b: String): GameSnapshot {
        // Recall non-starters exactly as a workbench user can. Never inject a discovery.
        for (id in setOf(a, b) - BASIC_IDS.toSet()) dispatch(SpawnOrb(id))
        val result = dispatch(CombineOrbs(orb(a), orb(b), ++operation))
        assertEquals(catalog.lookup(a, b)!!.result, (result.events.last() as CombineSuccess).resultId)
        return result
    }

    @Test fun graphIsCompleteUnorderedAndPrimaryOnlyReachable() {
        assertEquals(37, catalog.elements.size)
        assertEquals(37, catalog.byId.size)
        assertEquals(BASIC_IDS, catalog.elements.filter { it.isBasic }.map { it.id })
        assertEquals(listOf(11, 8, 6, 4, 4, 4), SpatialRole.entries.map { role ->
            catalog.elements.count { it.spatialRole == role }
        })
        for (e in catalog.elements) {
            assertTrue(e.id.matches(Regex("[a-z]+(_[a-z]+)*")))
            val prefix = if (e.spatialRole == INGREDIENT || e.spatialRole == ROOM_ATMOSPHERE) "elem_" else "prop_"
            assertEquals(prefix + e.id.removePrefix("winter_"), e.modelName)
            assertTrue(e.accentHex.matches(Regex("#[0-9A-F]{8}")))
            assertTrue(e.secondaryHex.matches(Regex("#[0-9A-F]{8}")))
        }
        assertTrue(catalog.recipes.size >= 48)
        val pairs = mutableSetOf<List<String>>()
        for (r in catalog.recipes) {
            assertTrue(pairs.add(listOf(r.a, r.b).sorted()))
            assertTrue(catalog.byId.keys.containsAll(listOf(r.a, r.b, r.result)))
            assertFalse(r.result in listOf(r.a, r.b) + BASIC_IDS)
            assertEquals(r, catalog.lookup(r.b, r.a))
        }
        val primary = catalog.recipes.filter { it.isPrimary }
        assertEquals(33, primary.size)
        assertEquals(33, primary.distinctBy { it.result }.size)
        val visited = BASIC_IDS.toMutableSet()
        do {
            val wave = primary.filter { it.a in visited && it.b in visited }.map { it.result } - visited
        } while (visited.addAll(wave))
        assertEquals(catalog.byId.keys, visited)
    }

    @Test fun catalogRejectsDuplicatesCyclesUnknownInputsAndContradictions() {
        val recipes = catalog.recipes
        val cocoa = recipes.single { it.result == "cocoa" }
        fun invalid(changes: List<RecipeDef>) {
            assertThrows(IllegalArgumentException::class.java) { ChristmasCatalog(catalog.elements, changes) }
        }
        invalid(recipes + cocoa.copy(a = cocoa.b, b = cocoa.a, isPrimary = false))
        invalid(recipes + RecipeDef("ghost", "pine", "cocoa", false))
        invalid(recipes + RecipeDef("aurora", "snow", "aurora", false))
        val sugar = catalog.primaryByResult.getValue("sugar")
        invalid(recipes - sugar + sugar.copy(a = "gingerbread", b = "cocoa"))
        invalid(recipes - sugar + sugar.copy(isPrimary = false))
    }

    @Test fun everyStarterPairWorksWithOnlyTheInitialFourOrbs() {
        val expected = listOf(
            listOf("snowman", "penguin", "cocoa", "ice_crystal"),
            listOf("xmas_tree", "candle", "gift_box"),
            listOf("fireplace", "bell"),
            listOf("magic_dust"),
        )
        for ((i, a) in BASIC_IDS.withIndex()) for ((j, b) in BASIC_IDS.drop(i).withIndex()) {
            val game = ChristmasGameStore(catalog)
            game.dispatch(SelectOrb(game.orb(a)))
            val result = game.dispatch(SelectOrb(game.orb(b)))
            val event = result.events.last() as CombineSuccess
            assertEquals(expected[i][j], event.resultId)
            assertTrue(event.isFirstDiscovery)
            assertTrue(result.discoveredIds.contains(event.resultId))
            assertEquals(BASIC_IDS, result.orbs.take(4).map { it.elementId })
            assertNull(result.selectedOrbId)
        }
    }

    @Test fun commandsAreIdempotentAndEventsCanBeConsumedReentrantly() {
        val seen = mutableListOf<Long>()
        store.addListener { s -> s.events.lastOrNull()?.let { store.dispatch(ConsumeEvents(it.eventId)) } }
        store.addListener { seen.add(it.revision) }
        val cmd = CombineOrbs(store.orb("snow"), store.orb("flame"), 31L)
        val committed = store.dispatch(cmd)
        val success = committed.events.last() as CombineSuccess
        assertEquals(committed.props.single().propId, success.placedPropId)
        assertEquals(listOf(1L), seen)
        assertEquals(1L, store.snapshot.revision)
        assertTrue(store.snapshot.events.isEmpty())
        assertEquals(1, store.dispatch(cmd).props.size)
        val before = store.snapshot
        assertSame(before, store.dispatch(SpawnOrb("santa_miracle")))
        assertSame(before, store.dispatch(DeployElementFromCodex("santa_miracle")))
        val rejected = store.dispatch(CombineOrbs(store.orb("cocoa"), store.orb("pine"), 32L))
        assertTrue(rejected.events.single() is CombineRejected)
        assertEquals(before.orbs, rejected.orbs)
        assertEquals(before.discoveredIds, rejected.discoveredIds)
    }

    @Test fun consoleFitsNinePropsAndManualDeploymentRespectsSurfaceType() {
        val first = store.craft("snow", "flame")
        val cocoa = first.props.single()
        val wrong = DeployOrbToRoom(store.orb("cocoa"), Vec3.ZERO, WALL)
        assertSame(first, store.dispatch(wrong))
        val move = RelocateProp(cocoa.propId, Vec3(-1.25f, 2f, -1.55f), "table_side_left", 25f)
        val moved = store.dispatch(move).props.first()
        assertEquals(Vec3(-1.25f, .56f, -1.55f), moved.position)
        assertEquals(25f, moved.yawDeg)
        assertEquals(1, store.dispatch(InteractProp(moved.propId)).props.first().interactionCount)
        val direct = store.dispatch(DeployOrbToRoom(store.orb("cocoa"), cocoa.position, TABLE))
        assertEquals(cocoa.position, direct.props.last().position)
        assertTrue((direct.events.last() as PropPlaced).fromWorkbench)

        val automatic = ChristmasGameStore(catalog)
        automatic.craft("snow", "flame")
        repeat(8) { automatic.dispatch(DeployElementFromCodex("cocoa")) }
        val props = automatic.snapshot.props
        assertEquals(9, props.size)
        assertTrue(props.take(4).all { it.surfaceId == "table_console" })
        assertTrue(props.take(4).map { it.position.x }.sorted().zipWithNext().all { (a, b) -> b - a >= .36f })
        assertEquals("table_side_left", props[4].surfaceId)
        assertEquals(.56f, props[4].position.y)
        val console = props.filter { it.surfaceId == "table_console" }
        assertEquals(8, console.size)
        assertTrue(console.all { it.position.y == .48f && abs(it.position.x) <= 1.1f })
        for ((index, prop) in props.withIndex()) {
            assertTrue(props.take(index).none {
                it.surfaceId == prop.surfaceId && it.position.distanceTo(prop.position) < .24f
            })
        }
    }

    @Test fun treeUpgradesInPlaceAndCreaturesAvoidLandmarksAndFeet() {
        val tree = store.craft("pine", "pine").props.single()
        assertEquals(Vec3(2.05f, 0f, -3.18f), tree.position)
        assertEquals(-26f, tree.yawDeg)
        store.dispatch(InteractProp(tree.propId))
        val lit = store.craft("xmas_tree", "starlight").props.single()
        assertEquals(tree.propId, lit.propId)
        assertEquals(tree.position, lit.position)
        assertEquals(1, lit.interactionCount)
        assertEquals("glowing_tree", lit.elementId)
        val fire = store.craft("flame", "flame").props.last()
        assertEquals(34f, fire.yawDeg)
        assertEquals(Vec3(-2.12f, 0f, -3.25f), fire.position)
        // Duplicate landmark synthesis celebrates the existing singleton instead of spawning clutter.
        assertEquals(2, store.craft("flame", "flame").props.size)
        assertEquals(2, store.craft("pine", "pine").props.size)

        store.craft("snow", "snow")
        // Duplicate creature deployments cheer the existing snowman rather than cloning it.
        repeat(3) { store.dispatch(DeployElementFromCodex("snowman")) }
        assertEquals(1, store.snapshot.creatures.count { it.elementId == "snowman" })
        assertEquals(3, store.snapshot.creatures.single().cheerCount)

        // Unlock and place all 6 distinct creature species and verify floor/landmark/workbench clearance.
        store.craft("snow", "pine") // penguin
        store.craft("flame", "starlight") // bell
        store.craft("bell", "snow") // reindeer
        store.craft("snow", "starlight") // ice_crystal
        store.craft("ice_crystal", "flame") // arctic_fox
        store.craft("snow", "flame") // cocoa
        store.craft("cocoa", "flame") // sugar
        store.craft("sugar", "flame") // gingerbread
        store.craft("gingerbread", "starlight") // gingerbread_man
        store.craft("starlight", "starlight") // magic_dust
        store.craft("magic_dust", "pine") // christmas_elf

        val creatures = store.snapshot.creatures
        assertEquals(6, creatures.size)
        assertEquals(6, creatures.map { it.elementId }.distinct().size)
        val firstFive = creatures.take(5).map { it.homePosition.x }
        assertTrue(firstFive.max() - firstFive.min() >= 2.5f)
        val floor = room.surfaces.single { it.category == FLOOR }
        for ((index, c) in creatures.withIndex()) {
            assertEquals(floor.id, c.surfaceId)
            assertEquals(floor.center.y, c.floorY)
            assertTrue(c.homePosition.x in c.patrolMinX..c.patrolMaxX)
            assertTrue(c.homePosition.z in c.patrolMinZ..c.patrolMaxZ)
            assertTrue(c.patrolMinX >= -2.101f && c.patrolMaxX <= 2.201f)
            assertTrue(c.patrolMaxX - c.patrolMinX >= 3.5f)
            assertEquals(-3.15f, c.patrolMinZ, .001f)
            assertEquals(-2.05f, c.patrolMaxZ, .001f)
            assertTrue(c.homePosition.distanceTo(Vec3(0f, c.floorY, -1.45f)) >= .85f)
            val separation = if (index < 5) .85f else .42f
            assertTrue(creatures.take(index).all { c.homePosition.distanceTo(it.homePosition) >= separation })
            assertTrue(c.homePosition.distanceTo(lit.position) >= .89f)
            assertTrue(c.homePosition.distanceTo(fire.position) >= .74f)
        }
        assertEquals(4, store.dispatch(CheerCreature(creatures.first().creatureId)).creatures.first().cheerCount)
    }

    @Test fun sleighPlacedFirstLeavesRoomForTheTreeAndItsUpgrade() {
        store.craft("flame", "starlight")
        val before = store.craft("bell", "snow").creatures
        val sleigh = store.craft("reindeer", "starlight").props.single()
        assertEquals(Vec3(.85f, 0f, -2.80f), sleigh.position)
        assertEquals(-32f, sleigh.yawDeg)
        store.craft("pine", "pine")
        val scene = store.craft("xmas_tree", "starlight")
        val tree = scene.props.single { it.elementId == "glowing_tree" }
        assertEquals(Vec3(2.05f, 0f, -3.18f), tree.position)
        assertEquals(sleigh, scene.props.single { it.elementId == "santa_sleigh" })
        assertTrue(sleigh.position.distanceTo(tree.position) >= 1.23f)
        assertEquals(before, scene.creatures)
    }

    @Test fun wallFlanksWindowAndFriezeFollowSurfaceNormals() {
        store.craft("flame", "starlight")
        store.craft("pine", "bell")
        store.craft("pine", "flame")
        store.craft("snow", "starlight")
        store.craft("ice_crystal", "candle")
        store.craft("candle", "starlight")
        store.craft("flame", "flame")
        store.craft("pine", "starlight")
        store.craft("fireplace", "gift_box")
        val wallProps = store.snapshot.props.filter { it.role == WALL_DECOR }
        assertEquals(4, wallProps.size)
        for (p in wallProps) {
            val surface = room.surfaces.single { it.id == p.surfaceId }
            assertEquals(if (p.elementId == "ice_window") WINDOW else WALL, surface.category)
            val distance = (p.position - surface.center).dot(surface.normal.normalized())
            assertEquals(if (p.elementId == "fairy_lights") .05f else .04f, distance, .0001f)
            assertEquals(surface.yawDeg, p.yawDeg)
            assertFalse(abs(p.position.x) <= .86f && p.position.y in .85f..1.98f)
        }
        val wreath = wallProps.single { it.elementId == "wreath" }
        assertEquals("wall_front", wreath.surfaceId)
        assertTrue(abs(wreath.position.x) >= 1.15f)
        assertEquals(1.28f, wreath.position.x, .001f)
        val opposite = store.dispatch(DeployElementFromCodex("wreath")).props.single {
            it.elementId == "wreath" && it.propId != wreath.propId
        }
        assertEquals("wall_front", opposite.surfaceId)
        assertTrue(abs(opposite.position.x) >= 1.15f)
        assertEquals(-wreath.position.x, opposite.position.x, .001f)
        assertEquals(2.06f, wallProps.single { it.elementId == "fairy_lights" }.position.y, .001f)
        val noWindow = room.copy(surfaces = room.surfaces.filterNot { it.category == WINDOW })
        val fallback = RoomPlacementDirector.selectPlacement(WALL_DECOR, "ice_window", noWindow, emptyList(), emptyList())
        assertEquals("wall_front", fallback.surfaceId)
        assertEquals(-1.42f, fallback.position.x, .001f)
    }

    @Test fun livePlanesRebindExistingPlacementsAndPreserveIdentityAndCounters() {
        store.craft("snow", "flame")
        store.craft("pine", "starlight")
        store.craft("snow", "snow")
        store.craft("pine", "pine")
        store.craft("flame", "starlight")
        store.craft("pine", "bell")
        val before = store.dispatch(CheerCreature(store.snapshot.creatures.single().creatureId))
        val surfaces = listOf(
            RoomSurface("near", TABLE, Vec3(.3f, .81f, -1.4f), Vec3(0f, 1f, 0f), 1.6f, .7f, 90f, true),
            RoomSurface("far", TABLE, Vec3(.3f, .6f, -2.2f), Vec3(0f, 1f, 0f), 2f, 1f, isLive = true),
            RoomSurface("small", FLOOR, Vec3(0f, 0f, -1.5f), Vec3(0f, 1f, 0f), 1.2f, 1.2f, isLive = true),
            RoomSurface("rug", FLOOR, Vec3(0f, .06f, -2.1f), Vec3(0f, 1f, 0f), 4f, 3f, 15f, true),
            RoomSurface("east", WALL, Vec3(2f, 1.5f, -2f), Vec3(-1f, 0f, 0f), 3.4f, 2f, -90f, true),
        )
        val live = RoomSnapshot(RoomSource.LIVE_PICO_PLANES_AND_MESH, surfaces, 5, 2, true, 1)
        val s = store.dispatch(UpdateRoomSnapshot(live))
        assertEquals(before.props.map { it.propId }, s.props.map { it.propId })
        val tables = s.props.filter { it.role == TABLE_PROP }
        assertEquals(2, tables.size)
        assertTrue(tables.all { it.surfaceId == "near" && it.position.y == .81f })
        assertTrue(abs(tables.first().position.z - tables.last().position.z) >= .24f)
        assertEquals("rug", s.props.single { it.role == FLOOR_LANDMARK }.surfaceId)
        val wall = s.props.single { it.role == WALL_DECOR }
        assertEquals("east", wall.surfaceId)
        assertEquals(-90f, wall.yawDeg)
        assertEquals(1.96f, wall.position.x, .001f)
        val c = s.creatures.single()
        assertEquals(before.creatures.single().creatureId, c.creatureId)
        assertEquals("rug", c.surfaceId)
        assertEquals(.06f, c.floorY)
        assertEquals(1, c.cheerCount)
        assertEquals(5, (s.events.last() as RoomMigratedToLive).livePlaneCount)
        val mesh = store.dispatch(UpdateRoomSnapshot(live.copy(liveMeshCount = 3, revision = 2)))
        assertEquals(s.props, mesh.props)
        assertEquals(s.creatures, mesh.creatures)
        assertEquals(1, mesh.events.filterIsInstance<RoomMigratedToLive>().size)
    }

    @Test fun multiRoomApartmentPrefersForwardLivingRoomConsoleWallAndFloorClearance() {
        val up = Vec3(0f, 1f, 0f)
        val planes = listOf(
            RoomSurface("floor_apt", FLOOR, Vec3(1.95f, .15f, -.73f), up, 6.56f, 4.36f, isLive = true),
            RoomSurface("kitchen_table", TABLE, Vec3(5.36f, .75f, -1f), up, 1.80f, .90f, isLive = true),
            RoomSurface("knee_table", TABLE, Vec3(0f, .45f, -.67f), up, 1f, .60f, isLive = true),
            RoomSurface("tv_console", TABLE, Vec3(0f, .71f, -3.99f), up, 1.89f, .24f, isLive = true),
            RoomSurface("back_wall", WALL, Vec3(0f, 1.60f, 1.45f), Vec3(0f, 0f, -1f), 2.81f, 2.50f, 180f, true),
            RoomSurface("tv_wall", WALL, Vec3(-.02f, 1.68f, -4.22f), Vec3(0f, 0f, 1f), 2.71f, 1.53f, isLive = true),
        )
        store.dispatch(UpdateRoomSnapshot(RoomSnapshot(RoomSource.LIVE_PICO_PLANES, planes, livePlaneCount = 97)))
        val demo = DemoDirector(store)
        demo.start()
        demo.advanceTo(2_600)
        repeat(3) { store.dispatch(DeployElementFromCodex("cocoa")) }
        assertEquals(6, store.snapshot.props.count { it.role == TABLE_PROP })
        val before = demo.advanceTo(19_100).creatures
        val scene = demo.advanceTo(26_000)
        assertEquals(before, scene.creatures)
        val table = scene.props.filter { it.role == TABLE_PROP }
        assertEquals(7, table.size) // Six initial props plus the snow globe.
        assertEquals(setOf("cocoa", "gift_box", "candle", "snow_globe"), table.map { it.elementId }.toSet())
        for (prop in table.take(4)) {
            assertEquals("tv_console", prop.surfaceId)
            assertTrue(abs(prop.position.x) < 1f)
            assertEquals(.71f, prop.position.y)
            assertEquals(-3.97f, prop.position.z, .001f)
        }
        assertTrue(table.take(4).map { it.position.x }.sorted().zipWithNext().all { (a, b) -> b - a >= .36f })
        assertTrue(table.drop(4).all { it.surfaceId == "knee_table" && it.position.y == .45f })
        assertTrue(table.drop(4).map { it.position.x }.sorted().zipWithNext().all { (a, b) -> b - a >= .24f })

        val walls = scene.props.filter { it.role == WALL_DECOR }
        assertTrue(walls.all { it.surfaceId == "tv_wall" && it.position.z < -3.5f })
        assertTrue(abs(walls.single { it.elementId == "wreath" }.position.x - (-.02f)) >= 1.15f)
        assertTrue(walls.single { it.elementId == "fairy_lights" }.position.y in 2.05f..2.38f)

        val landmarks = scene.props.filter { it.role == FLOOR_LANDMARK }
        assertEquals(mapOf("glowing_tree" to -26f, "fireplace" to 34f, "santa_sleigh" to -32f),
            landmarks.associate { it.elementId to it.yawDeg })
        assertTrue(landmarks.all { it.surfaceId == "floor_apt" })
        val tree = landmarks.single { it.elementId == "glowing_tree" }.position
        val fire = landmarks.single { it.elementId == "fireplace" }.position
        val sleigh = landmarks.single { it.elementId == "santa_sleigh" }.position
        assertEquals(Vec3(2.05f, .15f, -3.18f), tree)
        assertEquals(Vec3(-2.12f, .15f, -3.25f), fire)
        assertEquals(Vec3(.85f, .15f, -2.80f), sleigh)
        assertTrue(fire.distanceTo(tree) >= 3.6f)
        assertTrue(sleigh.distanceTo(tree) >= 1.23f)
        assertEquals(listOf("snowman", "penguin", "reindeer", "arctic_fox", "christmas_elf"),
            scene.creatures.map { it.elementId })
        val clearance = mapOf("glowing_tree" to .89f, "fireplace" to .74f, "santa_sleigh" to .76f)
        val xs = scene.creatures.map { it.homePosition.x }
        assertTrue(xs.max() - xs.min() >= 2.5f)
        val expectedX = listOf(-1.60f, -1.05f, -.35f, 1.92f, .05f)
        val expectedZ = listOf(-2.15f, -3.05f, -2.25f, -2.10f, -3.15f)
        for ((index, c) in scene.creatures.withIndex()) {
            assertEquals(Vec3(expectedX[index], .15f, expectedZ[index]), c.homePosition)
            assertTrue(c.homePosition.distanceTo(Vec3(0f, c.floorY, -1.45f)) >= .85f)
            assertTrue(landmarks.all { c.homePosition.distanceTo(it.position) >= clearance.getValue(it.elementId) })
            assertTrue(scene.creatures.take(index).all { c.homePosition.distanceTo(it.homePosition) >= .85f })
            assertEquals("floor_apt", c.surfaceId)
            assertTrue(c.patrolMaxX - c.patrolMinX >= 3.5f)
            assertEquals(-2.10f, c.patrolMinX, .001f)
            assertEquals(2.20f, c.patrolMaxX, .001f)
            assertEquals(-3.30f, c.patrolMinZ, .001f)
            assertEquals(-2.05f, c.patrolMaxZ, .001f)
            assertTrue(c.homePosition.x in c.patrolMinX..c.patrolMaxX)
            assertTrue(c.homePosition.z in c.patrolMinZ..c.patrolMaxZ)
        }
        // A partially scanned apartment may supply just the console, or multiple front walls.
        fun fireplace(surfaces: List<RoomSurface>): PlacementResult {
            val slot = RoomPlacementDirector.selectPlacement(FLOOR_LANDMARK, "fireplace",
                scene.room.copy(surfaces = surfaces), emptyList(), emptyList())
            assertTrue(slot.available)
            return slot
        }
        fun farBound(surfaces: List<RoomSurface>) = fireplace(surfaces).boundsMinZ
        val tvWall = planes.single { it.id == "tv_wall" }
        val nearWall = tvWall.copy(id = "near_wall", center = tvWall.center.copy(z = -3.85f))
        assertEquals(-3.53f, farBound(planes), .001f)
        assertEquals(-3.18f, farBound(planes + nearWall), .001f)
        assertEquals(-3.47f, farBound(planes - tvWall), .001f)
        assertEquals(-2.79f, farBound(planes.filter { it.center.z >= -2.91f }), .001f)

        val leftWall = RoomSurface("left_wall", WALL, Vec3(-2.05f, 1.5f, -2.5f),
            Vec3(1f, 0f, 0f), 3f, 2.5f, 90f, true)
        assertEquals(-1.78f, fireplace(planes + leftWall).position.x, .001f)
        val cardinalFloor = planes.single { it.category == FLOOR }.copy(width = 4.36f, depth = 6.56f, yawDeg = 90f)
        assertEquals(-2.12f, fireplace(listOf(cardinalFloor, tvWall)).position.x, .001f)
        val narrow = planes.single { it.category == FLOOR }.copy(center = Vec3(0f, .15f, -.73f), width = 2.6f)
        val confined = fireplace(listOf(narrow, tvWall))
        assertEquals(-1.18f, confined.boundsMinX, .001f)
        assertEquals(1.18f, confined.boundsMaxX, .001f)
        assertEquals(confined.boundsMinX, confined.position.x)

        val center = Vec3(0f, 1.20f, -.98f)
        for (slot in 0 until ORB_LIMIT) {
            val orb = ChristmasGameStore.orbPosition(slot)
            assertEquals(center.y, orb.y)
            assertEquals(.19f, orb.distanceTo(center), .0001f)
        }
    }

    @Test fun trackedPoseRefinementRetainsLocalOffsetsAndManualYaw() {
        val table = RoomSurface("tracked", TABLE, Vec3(0f, .7f, -1.5f), Vec3(0f, 1f, 0f), 2f, .6f, isLive = true)
        val live = RoomSnapshot(RoomSource.LIVE_PICO_PLANES, listOf(table), livePlaneCount = 1)
        store.dispatch(UpdateRoomSnapshot(live))
        val cup = store.craft("snow", "flame").props.single()
        store.dispatch(RelocateProp(cup.propId, Vec3(.42f, 1f, -1.5f), table.id, 15f))
        val refined = table.copy(center = Vec3(.2f, .72f, -2f), yawDeg = 90f)
        val state = store.dispatch(UpdateRoomSnapshot(live.copy(surfaces = listOf(refined), revision = 2)))
        val moved = state.props.single()
        assertEquals(cup.propId, moved.propId)
        assertEquals(.2f, moved.position.x, .0001f)
        assertEquals(.72f, moved.position.y, .0001f)
        assertEquals(-2.42f, moved.position.z, .0001f)
        assertEquals(105f, moved.yawDeg)
        assertTrue(state.room.surfaces.any { it.category == FLOOR })
        assertEquals(1, state.events.filterIsInstance<PropPlaced>().count { it.fromWorkbench })
    }

    @Test fun tiltedWallUsesAnOrthonormalPlaneBasis() {
        val wall = RoomSurface("tilted", WALL, Vec3(0f, 1.4f, -2f), Vec3(.2f, .1f, .8f), 3.5f, 2.4f, 14f, true)
        val slot = RoomPlacementDirector.selectPlacement(WALL_DECOR, "wreath",
            room.copy(surfaces = listOf(wall)), emptyList(), emptyList(), Vec3(.7f, 2.15f, -1.8f))
        assertTrue(slot.available)
        assertEquals(.04f, (slot.position - wall.center).dot(wall.normal.normalized()), .0001f)
        assertEquals(14f, slot.yawDeg)
    }

    @Test fun rotatedFloorBoundsStayInsideAndObstaclesBlockSpawn() {
        val floor = RoomSurface("floor", FLOOR, Vec3(0f, .1f, -2f), Vec3(0f, 1f, 0f), 4f, 2.8f, 45f, true)
        val wall = RoomSurface("deep_wall", WALL, Vec3(0f, 1.5f, -4.3f), Vec3(0f, 0f, 1f), 4f, 3f, isLive = true)
        for (yaw in listOf(15f, 45f)) {
            val rotated = floor.copy(yawDeg = yaw)
            val patch = room.copy(surfaces = listOf(rotated))
            val alone = RoomPlacementDirector.selectPlacement(FLOOR_CREATURE, "penguin", patch, emptyList(), emptyList())
            val tracked = RoomPlacementDirector.selectPlacement(FLOOR_CREATURE, "penguin",
                patch.copy(surfaces = listOf(rotated, wall)), emptyList(), emptyList())
            assertTrue(alone.available)
            assertEquals(alone, tracked)
        }
        val sofa = RoomSurface("sofa", OBSTACLE, floor.center, floor.normal, .64f, .5f, isLive = true)
        val result = RoomPlacementDirector.selectPlacement(
            FLOOR_CREATURE, "penguin", room.copy(surfaces = listOf(floor, sofa)), emptyList(), emptyList(), floor.center,
        )
        assertTrue(result.available)
        assertTrue(result.position.distanceTo(sofa.center) >= .46f)
        for (x in listOf(result.boundsMinX, result.boundsMaxX)) for (z in listOf(result.boundsMinZ, result.boundsMaxZ)) {
            val dx = x - floor.center.x
            val dz = z - floor.center.z
            assertTrue(abs((dx - dz) * .7071068f) <= floor.width / 2 - .349f)
            assertTrue(abs((dx + dz) * .7071068f) <= floor.depth / 2 - .349f)
        }
    }

    @Test fun hintsUseOnlyKnownInputsAndProgressThroughEveryLevelAndDiscovery() {
        val hints = ChristmasHintEngine(catalog)
        val levels = linkedSetOf(store.snapshot.wonderlandLevel)
        repeat(33) {
            val before = store.snapshot
            val hint = checkNotNull(hints.nextHint(before))
            assertTrue(hint.firstElementId in before.discoveredIds)
            assertTrue(hint.secondElementId in before.discoveredIds)
            assertFalse(hint.resultElementId in before.discoveredIds)
            val after = store.craft(hint.firstElementId, hint.secondElementId)
            assertTrue(hint.resultElementId in after.discoveredIds)
            assertTrue(after.orbs.size <= ORB_LIMIT)
            assertEquals(after.orbs.size, after.orbs.distinctBy { it.slotIndex }.size)
            levels.add(after.wonderlandLevel)
        }
        assertEquals((0..5).toList(), levels.toList())
        assertEquals("6/6", store.snapshot.level.label)
        assertEquals(catalog.byId.keys, store.snapshot.discoveredIds)
        assertNull(hints.nextHint(store.snapshot))
        assertEquals(HISTORY_LIMIT, store.snapshot.history.size)
        assertFalse(store.dispatch(DismissFinaleCaption).atmosphere.showFinaleCaption)
        assertTrue(store.dispatch(ReplayFinale).atmosphere.showFinaleCaption)
        val off = store.dispatch(ToggleAtmosphere(snowfall = false, aurora = false, meshOverlay = true))
        assertFalse(off.atmosphere.snowfallActive)
        assertFalse(off.atmosphere.auroraActive)
        assertTrue(off.atmosphere.showMeshScanOverlay)
        assertEquals(5, off.wonderlandLevel)
        assertEquals(BASIC_IDS, store.dispatch(ClearWorkbench).orbs.map { it.elementId })
        val cleared = store.dispatch(ClearRoomDecor)
        assertTrue(cleared.props.isEmpty() && cleared.creatures.isEmpty())
        assertEquals(AtmosphereState(), cleared.atmosphere)
        assertEquals(37, cleared.discoveredIds.size)
    }

    @Test fun capsAndPartialConsumptionAreEnforced() {
        val table = room.surfaces.first { it.category == TABLE }.copy(width = 10f, depth = 2f, isLive = true)
        store.dispatch(UpdateRoomSnapshot(room.copy(surfaces = listOf(table))))
        val initial = store.craft("snow", "flame")
        val cutoff = initial.events.first().eventId
        assertEquals(initial.events.drop(1), store.dispatch(ConsumeEvents(cutoff)).events)
        repeat(35) { store.dispatch(DeployElementFromCodex("cocoa")) }
        assertEquals(PROP_LIMIT, store.snapshot.props.size)
        assertEquals(PROP_LIMIT, store.snapshot.props.distinctBy { it.position }.size)
        assertTrue(store.snapshot.events.zipWithNext().all { (a, b) -> a.eventId < b.eventId })
    }

    @Test fun atomicRoundTripBackupRepairAndGenerationGuard() {
        val file = File(files.root, "room.json")
        val repo = ChristmasSaveRepo(file)
        val a = store.craft("snow", "flame").copy(events = emptyList())
        store.craft("snow", "snow")
        store.dispatch(InteractProp(a.props.single().propId))
        val b = store.dispatch(ToggleAtmosphere(snowfall = true)).copy(events = emptyList())
        assertNull(repo.load())
        assertTrue(repo.save(a))
        assertTrue(repo.save(b))
        assertFalse(repo.save(a))
        assertEquals(b, ChristmasSaveRepo(file).load(catalog))
        assertFalse(files.root.listFiles()!!.any { it.name.endsWith(".tmp") })
        file.writeText("{\"version\":1,\"revision\":")
        assertEquals(a, repo.load(catalog))
        assertEquals(a, ChristmasSaveRepo(file).load(catalog))
        assertTrue(repo.save(b))
        file.writeText(file.readText().replace("\"element\":\"cocoa\"", "\"element\":\"unknown\""))
        assertEquals(a, repo.load(catalog))
        val stale = repo.resetGeneration
        repo.reset()
        assertFalse(repo.save(b, stale))
        assertFalse(file.exists())
        assertFalse(File(files.root, "room.json.bak").exists())
        assertNull(ChristmasSaveRepo(file).load())
    }

    @Test fun resetFencesDelayedStoreWritesAndRestartsWithBasics() {
        val writes = ArrayDeque<Runnable>()
        val repo = ChristmasSaveRepo(File(files.root, "pending.json"))
        val game = ChristmasGameStore(catalog, repo, Executor { writes.addLast(it) })
        game.craft("snow", "snow")
        assertEquals(1, writes.size)
        val clean = game.dispatch(ResetProgress)
        assertEquals(BASIC_IDS.toSet(), clean.discoveredIds)
        assertEquals(0, clean.wonderlandLevel)
        assertEquals(2, writes.size)
        writes.removeFirst().run() // Stale pre-reset save is fenced by resetGeneration.
        assertNull(repo.load(catalog))
        writes.removeFirst().run() // Async file deletion runs on saveExecutor.
        val state = game.craft("snow", "pine")
        writes.removeFirst().run()
        assertNull(game.lastSaveError)
        val restored = ChristmasGameStore(catalog, repo)
        assertEquals(state.copy(events = emptyList()), restored.snapshot)
        assertTrue(restored.craft("snow", "snow").creatures.last().creatureId > state.creatures.first().creatureId)
    }

    @Test fun demoExecutesEveryRecipeOnceAndRestoresTheExactSessionWithoutWrites() {
        val file = File(files.root, "demo.json")
        val repo = ChristmasSaveRepo(file)
        val game = ChristmasGameStore(catalog, repo)
        game.craft("pine", "flame")
        val real = game.dispatch(SelectOrb(game.orb("starlight")))
        val bytes = file.readBytes()
        val backup = File(files.root, "demo.json.bak")
        val priorBytes = backup.readBytes()
        val demo = DemoDirector(game)
        assertTrue(demo.start().isDemoMode)
        assertEquals(4, game.snapshot.discoveredIds.size)
        val expected = listOf(
            "gift_box", "cocoa", "candle", "snowman", "penguin", "bell",
            "reindeer", "xmas_tree", "glowing_tree", "fireplace", "ice_crystal", "snow_globe",
            "frost", "snowfall", "winter_wonderland", "magic_dust", "arctic_fox", "christmas_elf",
            "fairy_lights", "ribbon", "santa_hat", "wreath", "aurora", "santa_sleigh", "santa_miracle",
        )
        assertEquals(expected.size, DemoDirector.steps.size)
        for ((i, step) in DemoDirector.steps.withIndex()) {
            assertTrue(catalog.lookup(step.first, step.second)!!.isPrimary)
            assertEquals(i, demo.advanceTo(step.atMs - 1).history.size)
            val scene = demo.advanceTo(step.atMs)
            assertEquals(expected[i], scene.history.first().resultElementId)
            assertSame(scene, demo.advanceTo(step.atMs))
            assertTrue(scene.isDemoMode)
            assertFalse(repo.save(scene))
        }
        val finale = demo.advanceTo(29_999)
        assertEquals(expected, finale.history.reversed().map { it.resultElementId })
        assertTrue(finale.events.none { it is CombineRejected })
        assertEquals(5, finale.wonderlandLevel)
        assertTrue("santa_miracle" in finale.discoveredIds)
        assertEquals(5, finale.creatures.size)
        assertEquals(4, finale.props.count { it.role == TABLE_PROP })
        assertEquals(9, finale.props.size)
        assertEquals(setOf("glowing_tree", "fireplace", "santa_sleigh", "wreath", "fairy_lights",
            "cocoa", "gift_box", "candle", "snow_globe"),
            finale.props.map { it.elementId }.toSet())
        assertEquals(6, finale.attachments.size)
        fun accessories(type: AccessoryHostType, id: Long) = finale.attachments
            .filter { it.hostType == type && it.hostId == id.toString() }
            .associate { it.slotIndex to it.accessoryElementId }
        for (animal in listOf("arctic_fox", "reindeer")) {
            val id = finale.creatures.single { it.elementId == animal }.creatureId
            assertEquals(mapOf(0 to "santa_hat"), accessories(AccessoryHostType.CREATURE, id))
        }
        val fireplace = finale.props.single { it.elementId == "fireplace" }
        val tree = finale.props.single { it.elementId == "glowing_tree" }
        assertEquals(mapOf(0 to "stockings", 1 to "stockings"), accessories(AccessoryHostType.PROP, fireplace.propId))
        assertEquals(mapOf(0 to "bell", 1 to "stockings"), accessories(AccessoryHostType.PROP, tree.propId))
        with(finale.atmosphere) {
            assertTrue(snowfallActive && wonderlandFrostActive && auroraActive && warmLightsActive)
            assertTrue(santaSleighFlying && showFinaleCaption)
        }
        assertSame(real, demo.advanceTo(30_000))
        assertArrayEquals(bytes, file.readBytes())
        assertArrayEquals(priorBytes, backup.readBytes())
        demo.start()
        assertEquals(3, demo.advanceTo(3_000).history.size)
        game.dispatch(ResetProgress)
        assertSame(real, demo.stop())
        assertArrayEquals(bytes, file.readBytes())
        assertEquals(real.discoveredIds, ChristmasGameStore(catalog, repo).snapshot.discoveredIds)
    }

    @Test fun strictJsonPreservesLongIdsUnicodeAndEscapedStrings() {
        val payload = mapOf("name" to "冬夜\u0000\n\"\\", "id" to 9_007_199_254_740_993L, "flags" to listOf(true, null))
        assertEquals(payload, MiniJson.parse(MiniJson.stringify(payload)))
        assertEquals("冰雪", MiniJson.parse("\"\\u51b0\\u96ea\""))
        for (bad in listOf("01", "[1,]", "1e999", "{} false", "{\"a\":1,\"a\":2}", "\"\\q\"", "[[[[")) {
            assertTrue(bad, runCatching { MiniJson.parse(bad) }.isFailure)
        }
        assertEquals(Vec3.ZERO, Vec3.ZERO.normalized())
        assertEquals(1f, Vec3(3f, 0f, -4f).normalized().length(), .0001f)
    }

    companion object {
        private val catalog = ChristmasCatalog.fromStream(
            File("src/main/assets", ChristmasCatalog.ASSET_PATH).inputStream()
        )
    }
}

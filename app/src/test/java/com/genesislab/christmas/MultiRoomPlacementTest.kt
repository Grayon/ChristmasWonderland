package com.genesislab.christmas

import com.genesislab.christmas.core.DemoDirector
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.core.model.GameCommand.*
import com.genesislab.christmas.core.model.SpatialRole.*
import com.genesislab.christmas.core.model.SurfaceCategory.*
import com.genesislab.christmas.core.room.RoomPlacementDirector
import com.genesislab.christmas.core.room.RoomSurfaceModel
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class MultiRoomPlacementTest {
    private val up = Vec3(0f, 1f, 0f)
    private val living = RoomSurfaceModel.defaultLivingRoomSnapshot()

    private fun live(vararg planes: RoomSurface) =
        RoomSnapshot(RoomSource.LIVE_PICO_PLANES, planes.toList(), planes.size)

    private fun floor(width: Float, depth: Float, z: Float, x: Float = 0f, yaw: Float = 0f) =
        RoomSurface("floor", FLOOR, Vec3(x, 0f, z), up, width, depth, yaw, true)

    private fun table(id: String, x: Float, z: Float, w: Float, d: Float, yaw: Float = 0f, y: Float = .8f) =
        RoomSurface(id, TABLE, Vec3(x, y, z), up, w, d, yaw, true)

    private fun wall(id: String, z: Float, w: Float, yaw: Float = 0f, x: Float = 0f): RoomSurface {
        val angle = Math.toRadians(yaw.toDouble())
        val normal = Vec3(sin(angle).toFloat(), 0f, cos(angle).toFloat())
        return RoomSurface(id, WALL, Vec3(x, 1.5f, z), normal, w, 2.6f, yaw, true)
    }

    private fun bedroom(small: Boolean = false, tiny: Boolean = false): RoomSnapshot {
        val width = if (small) 2.8f else 3.2f
        val depth = if (small) 2.5f else 2.8f
        val (w, d) = when {
            tiny -> .36f to .22f
            small -> .45f to .35f
            else -> .50f to .38f
        }
        return live(
            floor(width, depth, -depth / 2).copy(id = "bedroom"),
            table("left", -.98f, -1.7f, w, d), table("right", .98f, -1.7f, w, d),
            wall("bed_wall", if (small) -2.35f else -2.55f, width),
        )
    }

    private fun museum(vararg displays: RoomSurface, offset: Boolean = false): RoomSnapshot {
        val hall = if (offset) floor(10f, 10f, -6f, 2f) else floor(12f, 12f, -5f)
        return live(hall.copy(id = "hall"), wall("distant", -9.5f, 12f), wall("rear", 3f, 5f, 180f),
            wall("gallery", -5.5f, 8f, x = if (offset) 2f else 0f), *displays)
    }

    private fun demo(room: RoomSnapshot): ChristmasGameStore {
        val store = ChristmasGameStore(catalog)
        store.dispatch(UpdateRoomSnapshot(room))
        val demo = DemoDirector(store)
        demo.start()
        val finale = demo.advanceTo(DemoDirector.DURATION_MS - 1)
        assertEquals(DemoDirector.steps.size, finale.history.size)
        assertTrue(finale.atmosphere.santaSleighFlying)
        var operation = 0L
        fun craft(a: String, b: String) {
            for (id in setOf(a, b)) if (store.snapshot.orbs.none { it.elementId == id }) store.dispatch(SpawnOrb(id))
            fun orb(id: String) = store.snapshot.orbs.first { it.elementId == id }.instanceId
            val result = store.dispatch(CombineOrbs(orb(a), orb(b), ++operation))
            assertEquals(catalog.lookup(a, b)!!.result, result.history.first().resultElementId)
        }
        craft("cocoa", "flame")
        craft("sugar", "flame")
        craft("gingerbread", "gingerbread")
        craft("fireplace", "ribbon")
        craft("ice_crystal", "candle")
        return store
    }

    private fun GameSnapshot.prop(id: String) = props.single { it.elementId == id }
    private fun GameSnapshot.of(role: SpatialRole) = props.filter { it.role == role }

    private fun inside(plane: RoomSurface, p: Vec3, margin: Float) {
        val a = Math.toRadians(plane.yawDeg.toDouble())
        val delta = p - plane.center
        val x = delta.x * cos(a) - delta.z * sin(a)
        val z = delta.x * sin(a) + delta.z * cos(a)
        assertTrue("$p outside ${plane.id} at ($x, $z)", abs(x) <= plane.width / 2 - margin + .0001 &&
            abs(z) <= plane.depth / 2 - margin + .0001)
    }

    private fun separated(points: List<Vec3>, gap: Float) {
        for ((i, p) in points.withIndex()) for (q in points.take(i)) {
            assertTrue("$p and $q must be $gap m apart", p.distanceTo(q) >= gap)
        }
    }

    private fun verify(name: String, scene: GameSnapshot, creatureGap: Float, wallId: String) = with(scene) {
        val planes = room.surfaces.associateBy { it.id }
        val ground = room.surfaces.single { it.category == FLOOR }
        val landmarks = of(FLOOR_LANDMARK)
        val gifts = of(TABLE_PROP)
        val walls = of(WALL_DECOR)
        val bench = Vec3(0f, ground.center.y, -1.45f)
        val patrol = creatures.first()
        val spread = prop("glowing_tree").position.x - prop("fireplace").position.x
        fun describe(items: List<PlacedRoomProp>) = items.joinToString { "${it.elementId}@${it.surfaceId}=${it.position}" }
        println("$name spread=$spread landmarks=${describe(landmarks)} " +
            "patrol=${patrol.patrolMaxX - patrol.patrolMinX}x${patrol.patrolMaxZ - patrol.patrolMinZ} " +
            "clearance=${creatures.minOf { it.homePosition.distanceTo(bench) }} homes=${creatures.map { it.homePosition }} " +
            "tables=${gifts.map { it.surfaceId }} walls=${describe(walls)}")

        assertEquals(12, props.size)
        assertTrue(props.all { it.position.isFinite() && it.yawDeg.isFinite() })
        assertEquals(mapOf("fireplace" to 34f, "glowing_tree" to -26f, "santa_sleigh" to -32f),
            landmarks.associate { it.elementId to it.yawDeg })
        separated(landmarks.map { it.position }, 1.1f)
        for (p in landmarks) {
            assertEquals(ground.id, p.surfaceId)
            assertEquals(ground.center.y, p.position.y, .0001f)
            inside(ground, p.position, .119f)
        }
        assertEquals(listOf("snowman", "penguin", "reindeer", "arctic_fox", "christmas_elf"),
            creatures.map { it.elementId })
        separated(creatures.map { it.homePosition }, creatureGap)
        for (c in creatures) {
            assertEquals(ground.id, c.surfaceId)
            assertTrue(c.homePosition.isFinite())
            assertEquals(ground.center.y, c.homePosition.y, .0001f)
            assertTrue(c.patrolMinX < c.patrolMaxX && c.patrolMinZ < c.patrolMaxZ)
            assertTrue(c.homePosition.x in c.patrolMinX..c.patrolMaxX && c.homePosition.z in c.patrolMinZ..c.patrolMaxZ)
            assertTrue(c.homePosition.distanceTo(bench) >= .85f)
            assertTrue(landmarks.all { it.position.distanceTo(c.homePosition) >= .55f })
            for (x in listOf(c.patrolMinX, c.patrolMaxX)) for (z in listOf(c.patrolMinZ, c.patrolMaxZ)) {
                inside(ground, Vec3(x, c.floorY, z), .35f)
            }
        }
        assertEquals(listOf("gift_box", "cocoa", "candle", "snow_globe", "gingerbread_house"), gifts.map { it.elementId })
        separated(gifts.map { it.position }, .24f)
        for (p in gifts) {
            val plane = planes.getValue(p.surfaceId)
            assertTrue(abs(p.position.x) <= 3f && p.position.z in -4.8f..-.4f)
            assertEquals(plane.center.y, p.position.y, .0001f)
            assertEquals(plane.yawDeg, p.yawDeg, .0001f)
            inside(plane, p.position, .06f)
            if (plane.category == FLOOR) {
                assertTrue(p.position.distanceTo(bench) >= .85f)
                assertTrue(landmarks.all { it.position.distanceTo(p.position) >= .65f })
                assertTrue(creatures.all { it.homePosition.distanceTo(p.position) >= .33f })
            } else assertEquals(TABLE, plane.category)
        }
        assertEquals(setOf("wreath", "stockings", "fairy_lights", "ice_window"), walls.map { it.elementId }.toSet())
        separated(walls.map { it.position }, .52f)
        for (p in walls) {
            val plane = planes.getValue(p.surfaceId)
            assertEquals(if (wallId == "wall_front" && p.elementId == "ice_window") "window_left" else wallId, plane.id)
            assertEquals(plane.yawDeg, p.yawDeg, .0001f)
            assertEquals(if (p.elementId == "fairy_lights") .05f else .04f,
                (p.position - plane.center).dot(plane.normal.normalized()), .0001f)
        }
    }

    @Test fun livingRoomNightAndDayKeepTheOriginalStage() {
        // Day has tracked furniture and walls while floor tracking is still pending.
        val day = live(*living.surfaces.filter { it.category in setOf(TABLE, WALL, WINDOW) }
            .map { it.copy(isLive = true) }.toTypedArray())
        for ((name, room) in listOf("night" to living, "day" to day)) {
            val scene = demo(room).snapshot
            verify(name, scene, .85f, "wall_front")
            with(scene) {
                assertEquals(Vec3(-2.12f, 0f, -3.25f), prop("fireplace").position)
                assertEquals(Vec3(2.05f, 0f, -3.18f), prop("glowing_tree").position)
                assertEquals(Vec3(.85f, 0f, -2.80f), prop("santa_sleigh").position)
                assertEquals(4.17f, prop("glowing_tree").position.x - prop("fireplace").position.x, .001f)
                assertEquals(List(4) { "table_console" } + "table_side_left", of(TABLE_PROP).map { it.surfaceId })
                assertTrue(of(WALL_DECOR).none { abs(it.position.x) <= .86f && it.position.y in .85f..1.98f })
                assertEquals(listOf(-1.60f to -2.15f, -1.05f to -3.05f, -.35f to -2.25f, 1.92f to -2.10f, .05f to -3.15f),
                    creatures.map { it.homePosition.x to it.homePosition.z })
                for (c in creatures) {
                    assertEquals(4.30f, c.patrolMaxX - c.patrolMinX, .001f)
                    assertEquals(-3.15f, c.patrolMinZ, .001f)
                    assertEquals(-2.05f, c.patrolMaxZ, .001f)
                }
            }
        }
    }

    @Test fun compactBedroomsKeepTheBackRowAndShareNightstands() {
        for (small in listOf(false, true)) for (tiny in listOf(false, true)) {
            val scene = demo(bedroom(small, tiny)).snapshot
            verify("bedroom small=$small tiny=$tiny", scene, .42f, "bed_wall")
            val wallZ = scene.room.surfaces.single { it.id == "bed_wall" }.center.z
            val edge = if (small) 1.28f else 1.48f
            assertEquals(-edge, scene.prop("fireplace").position.x, .001f)
            assertEquals(edge, scene.prop("glowing_tree").position.x, .001f)
            assertEquals(-.08f, scene.prop("santa_sleigh").position.x, .001f)
            for (p in scene.of(FLOOR_LANDMARK)) assertEquals(wallZ + .27f, p.position.z, .001f)
            val tables = scene.of(TABLE_PROP).map { it.surfaceId }
            assertEquals(listOf("left", "right"), tables.take(2))
            assertEquals(when { tiny -> 3; small -> 1; else -> 0 }, tables.count { it == "bedroom" })
        }
    }

    @Test fun museumsKeepTheDisplayAndPatrolInFront() {
        val rear = table("table_console", 0f, 5f, 2f, 1f)
        val remote = table("remote", 6f, -8f, 2f, 1f)
        val plinth = table("plinth", 0f, -3f, 1.1f, .7f, y = .9f)
        for ((snapshot, surface) in listOf(museum() to "hall", museum(rear, remote) to "hall",
            museum(plinth) to "plinth", museum(offset = true) to "hall")) {
            val scene = demo(snapshot).snapshot
            verify("museum $surface", scene, .85f, "gallery")
            with(scene) {
                val gifts = of(TABLE_PROP)
                assertTrue(gifts.all { it.surfaceId == surface })
                if (surface == "hall") {
                    assertTrue(room.surfaces.none { !it.isLive && it.category == TABLE })
                    val ground = room.surfaces.single { it.id == "hall" }
                    val bench = Vec3(0f, ground.center.y, -1.45f)
                    separated(gifts.map { it.position }, .28f)
                    for (gift in gifts) {
                        val p = gift.position
                        assertEquals(ground.center.y, p.y, .0001f)
                        assertTrue(p.x in -2.2f..2.2f && p.z in -3.4f..-1.8f)
                        assertTrue(p.distanceTo(bench) >= .85f)
                        assertTrue(p.distanceTo(prop("fireplace").position) >= .14f + .53f)
                        assertTrue(p.distanceTo(prop("glowing_tree").position) >= .14f + .68f)
                        assertTrue(p.distanceTo(prop("santa_sleigh").position) >= .14f + .55f)
                        assertTrue(creatures.all { it.homePosition.distanceTo(p) >= .14f + .21f })
                    }
                }
                assertEquals(0f, prop("wreath").position.x, .001f)
                assertEquals(Vec3(-2.25f, 0f, -3.65f), prop("fireplace").position)
                assertEquals(Vec3(2.20f, 0f, -3.55f), prop("glowing_tree").position)
                assertEquals(Vec3(.92f, 0f, -3.05f), prop("santa_sleigh").position)
                assertTrue(prop("glowing_tree").position.distanceTo(prop("santa_sleigh").position) >= 1.23f)
                assertTrue(of(FLOOR_LANDMARK).all { it.position.x in -2.75f..2.75f && it.position.z in -4.25f..-1.70f })
                for (c in creatures) {
                    assertEquals(-2.2f, c.patrolMinX, .001f)
                    assertEquals(2.2f, c.patrolMaxX, .001f)
                    assertEquals(-3.65f, c.patrolMinZ, .001f)
                    assertEquals(-2.05f, c.patrolMaxZ, .001f)
                }
            }
        }
    }

    @Test fun rotatedFloorCornersAndTableOffsetsStayInPlaneSpace() {
        for (yaw in listOf(30f, 45f)) for (depth in listOf(4.6f, 4f, 2.8f)) {
            val scene = demo(live(floor(if (depth < 3f) 4f else 5f, depth, -2.15f, yaw = yaw),
                table("desk", -.75f, -2.2f, .55f, .40f, yaw), table("stand", .75f, -2.2f, .6f, .45f, yaw),
                wall("diagonal", -3.65f, 3.8f, yaw))).snapshot
            verify("rotated $yaw depth=$depth", scene, .42f, "diagonal")
            assertEquals(setOf("desk", "stand"), scene.of(TABLE_PROP).map { it.surfaceId }.toSet())
        }
    }

    @Test fun migratingTheWholeScenePreservesIdsAndCounters() {
        val store = demo(living)
        store.dispatch(CheerCreature(store.snapshot.creatures.first().creatureId))
        val before = store.dispatch(InteractProp(store.snapshot.prop("fireplace").propId))
        for ((room, wall) in listOf(bedroom() to "bed_wall", museum() to "gallery",
            bedroom(small = true, tiny = true) to "bed_wall", museum(offset = true) to "gallery")) {
            val scene = store.dispatch(UpdateRoomSnapshot(room))
            verify("migrated $wall", scene, if (wall == "gallery") .85f else .42f, wall)
            assertEquals(before.props.map { it.propId }, scene.props.map { it.propId })
            assertEquals(before.creatures.map { it.creatureId }, scene.creatures.map { it.creatureId })
            assertEquals(1, scene.creatures.first().cheerCount)
            assertEquals(1, scene.prop("fireplace").interactionCount)
        }
    }

    @Test fun aReusedConsoleIdCannotPullGiftsIntoTheNextRoom() {
        val store = demo(living)
        val rear = table("table_console", 0f, 5f, 1.8f, 1f)
        val scene = store.dispatch(UpdateRoomSnapshot(museum(rear)))
        verify("reused console", scene, .85f, "gallery")
        for (gift in scene.of(TABLE_PROP)) {
            assertEquals("hall", gift.surfaceId)
            assertEquals(0f, gift.position.y, .0001f)
        }
    }

    @Test fun shallowWideFloorAndPartialWallScansKeepPlacementsInView() {
        val ground = floor(4.6f, 4f, -2f)
        val room = live(ground, wall("front", -3.47f, 4.6f))
        fun slot(id: String) = RoomPlacementDirector.selectPlacement(FLOOR_LANDMARK, id, room, emptyList(), emptyList())
        assertEquals(-3.20f, slot("fireplace").position.z, .001f)
        assertEquals(-3.20f, slot("glowing_tree").position.z, .001f)
        assertEquals(.85f, slot("santa_sleigh").position.x, .001f)
        assertEquals(-2.82f, slot("santa_sleigh").position.z, .001f)
        val remote = wall("far", -9f, 4f)
        val back = wall("back", 1.5f, 8f, 180f)
        val wreath = RoomPlacementDirector.selectPlacement(WALL_DECOR, "wreath", live(back, remote),
            emptyList(), emptyList())
        assertEquals(remote.id, wreath.surfaceId)
        assertEquals(0f, wreath.position.x, .001f)
    }

    @Test fun floorOverlapOutranksAnAdjacentHallAndAnchorsTheFallbackConsole() {
        val local = floor(2.4f, 2.4f, -1.2f).copy(center = Vec3(0f, .14f, -1.2f))
        val neighbor = floor(16f, 12f, -4f, 10.5f).copy(id = "neighbor")
        val room = RoomSurfaceModel.withFallbacks(live(neighbor, local, table("rear", 0f, 5f, 1f, 1f)))
        assertEquals(room, RoomSurfaceModel.withFallbacks(room))
        assertTrue(room.surfaces.none { !it.isLive && it.category == TABLE })
        for ((role, id) in listOf(FLOOR_LANDMARK to "fireplace", FLOOR_CREATURE to "snowman", TABLE_PROP to "cocoa")) {
            val slot = RoomPlacementDirector.selectPlacement(role, id, room, emptyList(), emptyList())
            assertEquals(local.id, slot.surfaceId)
            assertEquals(local.center.y, slot.position.y, .0001f)
        }
        val remote = table("remote", 6f, -8f, 1f, 1f)
        val distantOnly = live(remote)
        val cocoa = RoomPlacementDirector.selectPlacement(TABLE_PROP, "cocoa", distantOnly, emptyList(), emptyList())
        assertEquals("floor_main", cocoa.surfaceId)
        assertEquals(0f, cocoa.position.y, .0001f)
        assertEquals(remote.id, RoomPlacementDirector.selectPlacement(
            TABLE_PROP, "cocoa", distantOnly, emptyList(), emptyList(), remote.center).surfaceId)

        val simulated = RoomSnapshot(RoomSource.SIMULATED_LIVINGROOM,
            listOf(living.surfaces.first { it.category == FLOOR }))
        val console = RoomSurfaceModel.withFallbacks(simulated).surfaces.single { it.id == "table_console" }
        assertFalse(console.isLive)
        assertEquals(.48f, console.center.y, .0001f)

        val rotated = local.copy(yawDeg = 30f)
        val partial = RoomSnapshot(RoomSource.LIVE_PICO_PLANES_AND_MESH, listOf(rotated, console))
        assertTrue(RoomSurfaceModel.withFallbacks(partial).surfaces.none { !it.isLive && it.category == TABLE })
        val gift = RoomPlacementDirector.selectPlacement(TABLE_PROP, "cocoa", partial, emptyList(), emptyList())
        assertEquals(rotated.id, gift.surfaceId)
        assertEquals(rotated.yawDeg, gift.yawDeg, .0001f)
    }

    @Test fun fullNightstandsSpillOnlyForAutomaticPlacementAndRespectObstacles() {
        val stand = table("stand", -.9f, -1.6f, .35f, .20f)
        val ground = floor(3.2f, 2.8f, -1.4f)
        val room = live(stand, ground)
        val gift = PlacedRoomProp(1L, "gift_box", TABLE_PROP, stand.id, stand.center, 0f, 1f, createdRevision = 1L)
        fun extra(room: RoomSnapshot, target: Vec3? = null) = RoomPlacementDirector.selectPlacement(
            TABLE_PROP, "cocoa", room, listOf(gift), emptyList(), target)
        assertFalse(extra(room, stand.center).available)
        val first = extra(room)
        assertEquals(ground.id, first.surfaceId)
        val obstacle = RoomSurface("chair", OBSTACLE, first.position, up, .5f, .5f, isLive = true)
        val next = extra(live(ground, stand, obstacle))
        assertEquals(ground.id, next.surfaceId)
        assertTrue(next.position.distanceTo(obstacle.center) >= .37f)
        assertTrue(next.position.distanceTo(Vec3(0f, 0f, -1.45f)) >= .85f)
    }

    @Test fun compactPackingUsesPairsTrianglesAndFourCorners() {
        for ((width, depth, capacity) in listOf(Triple(.45f, .35f, 2), Triple(.50f, .37f, 3), Triple(.60f, .45f, 4))) {
            val stand = table("stand", .9f, -2f, width, depth, 30f)
            val store = ChristmasGameStore(catalog)
            store.dispatch(UpdateRoomSnapshot(live(stand)))
            store.dispatch(CombineElements("snow", "flame", 1L))
            repeat(capacity) { store.dispatch(DeployElementFromCodex("cocoa")) }
            val gifts = store.snapshot.props
            assertEquals(capacity + 1, gifts.size)
            assertTrue(gifts.take(capacity).all { it.surfaceId == stand.id && it.yawDeg == 30f })
            for (p in gifts.take(capacity)) inside(stand, p.position, .065f)
            separated(gifts.map { it.position }, .24f)
            assertEquals("floor_main", gifts.last().surfaceId)
        }
    }

    companion object {
        private val catalog = ChristmasCatalog.fromStream(File("src/main/assets", ChristmasCatalog.ASSET_PATH).inputStream())
    }
}

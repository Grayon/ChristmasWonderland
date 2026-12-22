package com.genesislab.christmas

import com.genesislab.christmas.core.DemoDirector
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.json.MiniJson
import com.genesislab.christmas.core.json.obj
import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.core.model.AccessoryHostType.*
import com.genesislab.christmas.core.model.GameCommand.*
import com.genesislab.christmas.core.model.GameEvent.*
import com.genesislab.christmas.core.model.SurfaceCategory.*
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class V6InteractionAndAccessoryTest {
    @get:Rule val files = TemporaryFolder()
    private val store = ChristmasGameStore(catalog)
    private var operation = 0L
    private val invalid = Vec3(0f, Float.NaN, 0f)

    private fun ChristmasGameStore.craft(a: String, b: String): GameSnapshot {
        val scene = dispatch(CombineElements(a, b, ++operation))
        assertEquals(catalog.lookup(a, b)!!.result, (scene.events.last() as CombineSuccess).resultId)
        return scene
    }

    private fun ChristmasGameStore.move(prop: PlacedRoomProp, target: Vec3): PlacedRoomProp {
        val command = RelocateProp(prop.propId, target)
        assertEquals(target, command.targetPosition)
        val scene = dispatch(command)
        val result = scene.props.single { it.propId == prop.propId }
        assertEquals(result, (scene.events.last() as PropRelocated).prop)
        return result
    }

    private fun ChristmasGameStore.attach(command: AttachAccessory): AttachedAccessory {
        val before = snapshot
        val scene = dispatch(command)
        assertNotSame(before, scene)
        val result = scene.attachments.last()
        assertEquals(result, (scene.events.last() as AccessoryAttached).attachment)
        return result
    }

    @Test fun hatHasTwoUnorderedRecipesAndIsOneOfFourAccessories() {
        assertEquals(37, catalog.elements.size)
        assertEquals(56, catalog.recipes.size)
        assertEquals(RecipeDef("ribbon", "snow", "santa_hat", true), catalog.lookup("snow", "ribbon"))
        assertEquals(RecipeDef("gift_box", "snow", "santa_hat", false), catalog.lookup("snow", "gift_box"))
        assertEquals(SpatialRole.TABLE_PROP, catalog["santa_hat"].spatialRole)
        assertEquals("prop_santa_hat", catalog["santa_hat"].modelName)
        assertEquals(setOf("santa_hat", "stockings", "bell", "ribbon"), ACCESSORY_IDS)
        assertEquals(ACCESSORY_IDS, catalog.byId.keys.filter(::isAccessoryElement).toSet())
    }

    @Test fun freeDragSnapsTightlyAcrossTablesAndPreservesFloorDropOnReload() {
        val file = files.newFile()
        val game = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val cup = game.craft("snow", "flame").props.single()
        val gift = game.craft("pine", "starlight").props.last()
        val tight = game.move(gift, cup.position.copy(x = cup.position.x + .15f))
        assertEquals(.15f, tight.position.distanceTo(cup.position), .0001f)
        val nearby = game.move(gift, cup.position)
        assertTrue(nearby.position.distanceTo(cup.position) in .14f..0.24f)
        val side = game.snapshot.room.surfaces.single { it.id == "table_side_left" }
        val moved = game.move(gift, side.center.copy(y = 1f))
        assertEquals(side.id, moved.surfaceId)
        assertEquals(side.center, moved.position)
        val explicit = game.dispatch(RelocateProp(gift.propId, side.center, "floor_main", 27f)).props.last()
        assertEquals("floor_main", explicit.surfaceId)
        assertEquals(side.center.copy(y = 0f), explicit.position)
        val dropped = game.move(gift, Vec3(.12f, .7f, -.85f))
        assertEquals("floor_main", dropped.surfaceId)
        assertEquals(Vec3(.12f, 0f, -.85f), dropped.position)
        assertEquals(27f, dropped.yawDeg)
        assertEquals(dropped, ChristmasGameStore(catalog, ChristmasSaveRepo(file)).snapshot.props.last())
        val before = game.snapshot
        for (cmd in listOf(
            RelocateProp(gift.propId, invalid), RelocateProp(gift.propId, Vec3.ZERO, yawDeg = Float.POSITIVE_INFINITY),
            RelocateProp(gift.propId, Vec3.ZERO, "wall_front"), RelocateProp(gift.propId, Vec3.ZERO, "unknown"),
        )) assertSame(before, game.dispatch(cmd))
    }

    @Test fun manualLandmarksIgnoreCreaturesAndBenchButRespectLandmarksAndObstacles() {
        val creature = store.craft("snow", "snow").creatures.single()
        val tree = store.craft("pine", "pine").props.single()
        assertEquals(creature.homePosition, store.move(tree, creature.homePosition).position)
        val front = Vec3(0f, 0f, -1f)
        assertEquals(front, store.move(tree, front.copy(y = 1f)).position)
        val fire = store.craft("flame", "flame").props.last()
        val shifted = store.move(fire, front)
        assertTrue(shifted.position.distanceTo(front) in .55f..0.75f)
        val room = store.snapshot.room
        val chair = RoomSurface("chair", OBSTACLE, Vec3(-1.6f, .4f, -1.5f), Vec3(0f, 1f, 0f), .4f, .4f)
        store.dispatch(UpdateRoomSnapshot(room.copy(surfaces = room.surfaces + chair)))
        val blocked = chair.center.copy(y = 0f)
        assertTrue(store.move(tree, blocked).position.distanceTo(blocked) >= .88f)
        val cup = store.craft("snow", "flame").props.last()
        assertTrue(store.move(cup, blocked).position.distanceTo(blocked) >= .34f)
        val corner = store.move(cup, Vec3(9f, 0f, 9f)).position
        assertEquals(2.58f, corner.x, .0001f)
        assertEquals(0f, corner.y)
        assertEquals(-.52f, corner.z, .0001f)
    }

    @Test fun wallDropUsesNearestRectangleAndAllowsTheTvCenter() {
        store.craft("pine", "flame")
        val lights = store.craft("candle", "starlight").props.last()
        store.craft("flame", "starlight")
        val wreath = store.craft("pine", "bell").props.last()
        val room = store.snapshot.room
        val front = room.surfaces.single { it.category == WALL }
        val wide = front.copy(center = front.center.copy(x = 2f), width = 6f)
        val closerCenter = front.copy(id = "partition", center = Vec3(0f, 1.5f, -2f))
        store.dispatch(UpdateRoomSnapshot(room.copy(surfaces = room.surfaces - front + wide + closerCenter)))
        val target = Vec3(0f, 1.37f, -3.09f)
        val placed = store.move(wreath, target)
        assertEquals(front.id, placed.surfaceId)
        assertEquals(target.copy(z = front.center.z + .04f), placed.position)
        val strand = store.move(lights, target.copy(y = 1.57f))
        assertEquals(Vec3(0f, 1.57f, front.center.z + .05f), strand.position)
        val nearby = store.move(lights, target)
        assertTrue(nearby.position.distanceTo(placed.position) in .18f..0.4f)
    }

    @Test fun rotateWrapsInBothDirectionsAndPersists() {
        val file = files.newFile()
        val game = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val id = game.craft("snow", "flame").props.single().propId
        repeat(8) { index ->
            val scene = game.dispatch(RotateProp(id))
            assertEquals(((index + 1) * 45 % 360).toFloat(), scene.props.single().yawDeg)
            assertEquals(scene.props.single(), (scene.events.last() as PropRelocated).prop)
        }
        val rotated = game.dispatch(RotateProp(id, -45f))
        assertEquals(315f, rotated.props.single().yawDeg)
        assertSame(rotated, game.dispatch(RotateProp(id, Float.NaN)))
        assertSame(rotated, game.dispatch(RotateProp(-1)))
        assertEquals(rotated.props, ChristmasGameStore(catalog, ChristmasSaveRepo(file)).snapshot.props)
    }

    @Test fun creatureRelocationClampsToPatrolAtFloorHeightAndPersists() {
        val file = files.newFile()
        val game = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val c = game.craft("snow", "pine").creatures.single()
        val inside = Vec3(.1f, 3f, -2.6f)
        val move = game.dispatch(RelocateCreature(c.creatureId, inside))
        val moved = c.copy(homePosition = inside.copy(y = c.floorY))
        assertEquals(moved, move.creatures.single())
        val walk = move.events.last() as CreatureRelocated
        assertEquals(moved, walk.creature)
        assertFalse(walk.tossed)
        val scene = game.dispatch(RelocateCreature(c.creatureId, Vec3(-99f, 99f, 99f), tossed = true))
        val toss = scene.events.last() as CreatureRelocated
        assertTrue(toss.tossed)
        assertEquals(Vec3(c.patrolMinX, c.floorY, c.patrolMaxZ), toss.creature.homePosition)
        assertSame(scene, game.dispatch(RelocateCreature(c.creatureId, invalid)))
        assertSame(scene, game.dispatch(RelocateCreature(-1, inside)))
        assertEquals(scene.creatures, ChristmasGameStore(catalog, ChristmasSaveRepo(file)).snapshot.creatures)
    }

    @Test fun restoreRetainsManualChoicesEvenWhereAutomaticPlacementWouldAvoidThem() {
        val file = files.newFile()
        val game = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val pet = game.craft("snow", "pine").creatures.single()
        val front = Vec3(0f, pet.floorY, pet.patrolMaxZ)
        game.dispatch(RelocateCreature(pet.creatureId, front))
        game.craft("flame", "starlight")
        val wreath = game.craft("pine", "bell").props.single()
        game.move(wreath, Vec3(0f, 1.5f, -3.1f))
        val scene = game.dispatch(RotateProp(wreath.propId))
        val restored = ChristmasGameStore(catalog, ChristmasSaveRepo(file)).snapshot
        assertEquals(front, restored.creatures.single().homePosition)
        assertEquals(scene.props, restored.props)
    }

    @Test fun creatureSlotsReplaceIndependentlyAndConsumptionCleansUpHostedAccessories() {
        val id = store.craft("snow", "pine").creatures.single().creatureId.toString()
        store.craft("pine", "starlight")
        val hat = store.craft("gift_box", "snow").props.last()
        val loose = AttachAccessory("bell", PROP, hat.propId.toString())
        store.attach(loose)
        val before = store.snapshot
        assertSame(before, store.dispatch(loose.copy(consumePropId = hat.propId)))
        val wear = AttachAccessory("santa_hat", CREATURE, id)
        val first = store.attach(wear.copy(hostId = "00$id", consumePropId = hat.propId))
        assertEquals(id, first.hostId)
        assertEquals(0, first.slotIndex)
        assertTrue(store.snapshot.props.none { it.propId == hat.propId })
        assertEquals(listOf(first), store.snapshot.attachments)
        val head = store.attach(wear)
        assertTrue(head.attachmentId > first.attachmentId)
        for (name in listOf("bell", "ribbon", "stockings")) {
            val collar = store.attach(wear.copy(accessoryElementId = name, position = Vec3(1f, 1f, 1f)))
            assertEquals(1, collar.slotIndex)
            assertEquals(Vec3.ZERO, collar.position)
            assertEquals(listOf(head, collar), store.snapshot.attachments)
        }
        val removed = store.dispatch(DetachAccessory(head.attachmentId))
        assertEquals("stockings", removed.attachments.single().accessoryElementId)
        assertSame(removed, store.dispatch(DetachAccessory(head.attachmentId)))
        assertTrue(store.dispatch(ClearRoomDecor).attachments.isEmpty())
        store.attach(AttachAccessory("bell", FURNITURE, "desk", position = Vec3.ZERO))
        assertTrue(store.dispatch(ResetProgress).attachments.isEmpty())
    }

    @Test fun smartHooksFillGapsThenReplaceOldestAndSurviveTreeUpgrade() {
        fun fill(host: PlacedRoomProp, size: Int) {
            val id = host.propId.toString()
            val cmd = AttachAccessory("bell", PROP, "0$id")
            repeat(size) { slot ->
                val item = store.attach(cmd)
                assertEquals(id, item.hostId)
                assertEquals(slot, item.slotIndex)
            }
            val replaced = store.attach(cmd.copy(accessoryElementId = "stockings"))
            assertEquals(0, replaced.slotIndex)
            if (size > 1) {
                assertEquals(1, store.attach(cmd).slotIndex)
                store.dispatch(DetachAccessory(replaced.attachmentId))
                assertEquals(0, store.attach(cmd).slotIndex)
            }
            assertEquals(size, store.snapshot.attachments.count { it.hostId == id })
        }
        val tree = store.craft("pine", "pine").props.single()
        fill(tree, 8)
        val before = store.snapshot.attachments
        val upgrade = store.craft("xmas_tree", "starlight")
        assertEquals("glowing_tree", upgrade.props.single().elementId)
        assertEquals(tree.propId, upgrade.props.single().propId)
        assertEquals(before, upgrade.attachments)
        val onTree = AttachAccessory("ribbon", PROP, tree.propId.toString())
        assertEquals(2, store.attach(onTree).slotIndex)
        assertEquals(5, store.attach(onTree.copy(slotIndex = 5)).slotIndex)
        assertEquals(8, store.snapshot.attachments.size)
        fill(store.craft("flame", "flame").props.last(), 4)
        fill(store.craft("pine", "starlight").props.last(), 1)
        store.craft("flame", "starlight")
        store.craft("bell", "snow")
        fill(store.craft("reindeer", "gift_box").props.last(), 3)
    }

    @Test fun furnitureUsesAnchorProximityAndTracksOnlyRefinementsOfTheSameSurface() {
        val table = RoomSurface("desk", TABLE, Vec3(0f, .7f, -1.5f), Vec3(0f, 1f, 0f), 2f, .6f, isLive = true)
        val room = RoomSnapshot(RoomSource.LIVE_PICO_PLANES, listOf(table))
        store.dispatch(UpdateRoomSnapshot(room))
        val cmd = AttachAccessory("stockings", FURNITURE, table.id, position = table.center, yawDeg = 15f)
        val first = store.attach(cmd)
        assertEquals(table.center, first.position)
        assertEquals(15f, first.yawDeg)
        val second = store.attach(cmd.copy(position = table.center.copy(x = .4f)))
        val replacement = store.attach(cmd.copy(position = table.center.copy(x = .079f), slotIndex = 3))
        assertEquals(listOf(second, replacement), store.snapshot.attachments)
        val other = store.attach(cmd.copy(hostId = "sofa"))
        val refined = table.copy(center = Vec3(.2f, .72f, -2f), yawDeg = 90f)
        val moved = store.dispatch(UpdateRoomSnapshot(room.copy(surfaces = listOf(refined)))).attachments
        assertEquals(second.copy(position = Vec3(.2f, .72f, -2.4f), yawDeg = 105f), moved.first())
        assertEquals(other, moved.last())
        val changed = refined.copy(category = OBSTACLE, center = Vec3.ZERO)
        assertEquals(moved, store.dispatch(UpdateRoomSnapshot(room.copy(surfaces = listOf(changed)))).attachments)
    }

    @Test fun invalidTargetsAndFullCapacityNeverConsumeTheLooseProp() {
        val creature = store.craft("snow", "pine").creatures.single()
        store.craft("pine", "starlight")
        val loose = store.craft("gift_box", "snow").props.last()
        val wear = AttachAccessory("santa_hat", CREATURE, creature.creatureId.toString(), consumePropId = loose.propId)
        val hook = AttachAccessory("stockings", FURNITURE, "desk")
        val before = store.snapshot
        for (bad in listOf(
            wear.copy(accessoryElementId = "pine"), wear.copy(hostId = "missing"), wear.copy(hostId = "-1"),
            wear.copy(hostType = PROP, hostId = "-1"), wear.copy(yawDeg = Float.NaN),
            hook, hook.copy(position = invalid), hook.copy(hostId = " ", position = Vec3.ZERO),
        )) assertSame(before, store.dispatch(bad))
        assertEquals(32, ATTACHMENT_LIMIT)
        repeat(ATTACHMENT_LIMIT) { store.attach(hook.copy(position = Vec3(it * .1f, 0f, 0f))) }
        val full = store.snapshot
        assertEquals(32, full.attachments.size)
        assertSame(full, store.dispatch(wear))
        assertTrue(loose in store.snapshot.props)
        val replacement = store.attach(hook.copy(position = Vec3.ZERO))
        assertEquals(full.attachments.last().attachmentId + 1, replacement.attachmentId)
        store.dispatch(DetachAccessory(replacement.attachmentId))
        store.attach(wear)
        assertEquals(32, store.snapshot.attachments.size)
        assertFalse(loose in store.snapshot.props)
    }

    @Test fun v6RoundTripPreservesAllHostsAndContinuesInstanceIds() {
        val file = files.newFile()
        val game = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val pet = game.craft("snow", "pine").creatures.single()
        val gift = game.craft("pine", "starlight").props.single()
        game.craft("gift_box", "snow")
        game.move(gift, Vec3(.33f, 0f, -.9f))
        game.dispatch(RotateProp(gift.propId))
        game.dispatch(RelocateCreature(pet.creatureId, Vec3(.1f, 1f, -2.7f)))
        game.attach(AttachAccessory("santa_hat", CREATURE, pet.creatureId.toString()))
        game.attach(AttachAccessory("ribbon", PROP, gift.propId.toString()))
        val hook = AttachAccessory("stockings", FURNITURE, "sofa", position = Vec3(1f, .6f, -1f), yawDeg = 31f)
        val last = game.attach(hook)
        assertNull(game.lastSaveError)
        val saved = game.snapshot.copy(events = emptyList())
        assertEquals(saved, ChristmasSaveRepo(file).load(catalog))
        val loaded = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        assertEquals(saved, loaded.snapshot)
        val next = loaded.attach(hook.copy(position = Vec3.ZERO))
        assertEquals(last.attachmentId + 1, next.attachmentId)
        loaded.dispatch(DetachAccessory(next.attachmentId))
        assertEquals(saved.attachments, ChristmasSaveRepo(file).load(catalog)!!.attachments)
    }

    @Test fun legacySaveWithoutAttachmentsLoadsAndOrphanedV6SaveRecoversBackup() {
        val file = files.newFile()
        val repo = ChristmasSaveRepo(file)
        val game = ChristmasGameStore(catalog, repo)
        val cup = game.craft("snow", "flame").props.single()
        val legacy = MiniJson.parse(file.readText()).obj().filterKeys { it != "attachments" }
        val legacyFile = files.newFile("legacy.json")
        legacyFile.writeText(MiniJson.stringify(legacy))
        val old = ChristmasSaveRepo(legacyFile).load(catalog)!!
        assertEquals(emptyList<AttachedAccessory>(), old.attachments)
        assertEquals(listOf(cup), old.props)
        val item = game.attach(AttachAccessory("bell", PROP, cup.propId.toString()))
        for (bad in listOf(
            item.copy(attachmentId = cup.propId), item.copy(hostId = "999"), item.copy(hostType = CREATURE),
            item.copy(accessoryElementId = "pine"), item.copy(position = invalid), item.copy(slotIndex = -1),
            item.copy(yawDeg = Float.NaN), item.copy(hostId = ""),
        )) {
            assertThrows(IllegalArgumentException::class.java) { repo.save(game.snapshot.copy(attachments = listOf(bad))) }
        }
        val original = MiniJson.parse(file.readText()).obj()
        val orphan = (original["attachments"] as List<*>).single().obj() + ("hostId" to "999")
        file.writeText(MiniJson.stringify(original + ("attachments" to listOf(orphan))))
        assertEquals(old, ChristmasSaveRepo(file).load(catalog))
        assertEquals(emptyList<Any>(), MiniJson.parse(file.readText()).obj()["attachments"])
    }

    @Test fun demoInterleavesEveryBeatIdenticallyOnTicksAndSingleJumpWithoutSaving() {
        assertEquals(25, DemoDirector.steps.size)
        val beats = listOf(22_600L, 26_500L, 27_100L, 27_700L)
        assertEquals(beats, DemoDirector.dressUpBeats.map { it.atMs })
        val times = (DemoDirector.steps.map { it.atMs } + beats).sorted()
        fun runDemo(incremental: Boolean): GameSnapshot {
            val file = files.newFile()
            var writes = 0
            val game = ChristmasGameStore(catalog, ChristmasSaveRepo(file)) { task ->
                writes++
                task.run()
            }
            val cup = game.craft("snow", "flame").props.single()
            game.attach(AttachAccessory("ribbon", PROP, cup.propId.toString()))
            val session = game.snapshot
            val previousWrites = writes
            val bytes = file.readBytes()
            val demo = DemoDirector(game)
            demo.start()
            if (incremental) {
                for (time in times) {
                    assertEquals(time, demo.nextTimeMs)
                    val scene = demo.advanceTo(time)
                    assertSame(scene, demo.advanceTo(time))
                    if (time == 22_200L) assertEquals("santa_hat", scene.props.last().elementId)
                    if (time == 22_600L) {
                        assertTrue(scene.props.none { it.elementId == "santa_hat" })
                        val fox = scene.creatures.single { it.elementId == "arctic_fox" }
                        assertEquals(fox.creatureId.toString(), scene.attachments.single().hostId)
                    }
                }
            }
            val finale = demo.advanceTo(29_999)
            assertEquals(30_000L, demo.nextTimeMs)
            assertEquals(25, finale.history.size)
            assertEquals(9, finale.props.size)
            assertTrue(finale.props.none { it.elementId == "santa_hat" })
            assertEquals(6, finale.attachments.size)
            assertEquals(finale.attachments, finale.events.filterIsInstance<AccessoryAttached>().map { it.attachment })
            val hosts = finale.creatures.associate { it.creatureId.toString() to it.elementId } +
                finale.props.associate { it.propId.toString() to it.elementId }
            assertEquals(listOf(
                Triple("arctic_fox", 0, "santa_hat"), Triple("reindeer", 0, "santa_hat"),
                Triple("fireplace", 0, "stockings"), Triple("fireplace", 1, "stockings"),
                Triple("glowing_tree", 0, "bell"), Triple("glowing_tree", 1, "stockings"),
            ), finale.attachments.map { Triple(hosts.getValue(it.hostId), it.slotIndex, it.accessoryElementId) })
            assertSame(session, demo.advanceTo(30_000))
            demo.start()
            assertEquals(400L, demo.nextTimeMs)
            assertEquals(1, demo.advanceTo(22_600).attachments.size)
            assertSame(session, demo.stop())
            assertEquals(previousWrites, writes)
            assertArrayEquals(bytes, file.readBytes())
            return finale
        }
        assertEquals(runDemo(true), runDemo(false))
    }

    companion object {
        private val catalog = ChristmasCatalog.fromStream(File("src/main/assets", ChristmasCatalog.ASSET_PATH).inputStream())
    }
}

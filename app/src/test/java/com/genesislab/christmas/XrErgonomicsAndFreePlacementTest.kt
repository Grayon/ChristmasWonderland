package com.genesislab.christmas

import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.model.GameCommand.*
import com.genesislab.christmas.core.model.RoomSurface
import com.genesislab.christmas.core.model.SurfaceCategory
import com.genesislab.christmas.core.model.Vec3
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import com.genesislab.christmas.core.model.SpatialRole.*
import com.genesislab.christmas.core.room.RoomSurfaceModel
import com.genesislab.christmas.core.room.resolveFreeDrop
import com.genesislab.christmas.core.room.RoomMeshSurfaceIndex
import com.genesislab.christmas.core.room.buildUpwardTriangles
import com.genesislab.christmas.core.xr.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class XrErgonomicsAndFreePlacementTest {
    @get:Rule val files = TemporaryFolder()
    private val forward = Vec3(0f, 0f, -1f)
    private val eye = Vec3(0f, 1.22f, 0f)

    @Test fun seatedFallbackAndHorizontalCalibration() {
        val fallback = defaultSeatedWorkspacePose()
        assertEquals(Vec3(0f, .90f, -.64f), fallback.workbenchPos)
        assertTrue(eye.distanceTo(fallback.workbenchPos) < .75f)
        for (y in listOf(Float.NaN, .44f, 2.36f))
            assertEquals(fallback, computeWorkspacePoseFromHead(eye.copy(y = y), forward, 0f))
        assertEquals(fallback, computeWorkspacePoseFromHead(eye.copy(x = Float.NaN), forward, 0f))
        val seated = computeWorkspacePoseFromHead(eye, Vec3.ZERO, 0f)
        val standing = computeWorkspacePoseFromHead(eye.copy(y = 1.72f), Vec3(0f, -3f, -2f), 0f)
        assertEquals(.94f, seated.workbenchPos.y, .0001f)
        assertEquals(1.44f, standing.workbenchPos.y, .0001f)
        assertEquals(-.56f, standing.workbenchPos.z, .0001f)
        assertEquals(-.44f, seated.dockPos.x, .0001f)
        val low = computeWorkspacePoseFromHead(eye.copy(y = .5f), forward, .10f)
        assertEquals(.60f, low.workbenchPos.y, .0001f)
        assertEquals(.75f, low.dockPos.y, .0001f)
    }

    @Test fun lookingRightFacesPanelBackTowardEye() {
        val pose = computeWorkspacePoseFromHead(eye, Vec3(2f, 1f, 0f), 0f)
        assertEquals(-90f, pose.workbenchYawDeg, .0001f)
        assertEquals(.56f, pose.workbenchPos.x, .0001f)
        assertEquals(-70f, pose.dockYawDeg, .0001f)
        assertEquals(-.44f, pose.dockPos.z, .0001f)
        assertEquals(1.35f, pose.finalePos.x, .0001f)
        assertEquals(90f, computeWorkspacePoseFromHead(eye, Vec3(-1f, 0f, 0f), 0f).finaleYawDeg, .0001f)
    }

    @Test fun radialPullUsesOnePhysicalMotionAndPrefersReachableHand() {
        val drag = Vec3(.02f, .01f, .04f)
        fun pull(distance: Float, accum: Float) = GazeForcePullMath.computeForcePullDelta(
            eye, eye + forward * distance, drag, drag, accum)
        val near = pull(.8f, .04f)
        val far = pull(2f, .04f)
        assertTrue(far.delta.z > near.delta.z && far.delta.x > near.delta.x)
        assertEquals(.08f, far.pullAccumulator, .0001f)
        assertFalse(near.shouldEngageReelIn)
        assertFalse(pull(1.05f, .04f).shouldEngageReelIn)
        assertFalse(pull(2f, .039f).shouldEngageReelIn)
        assertTrue(far.shouldEngageReelIn)
        val hand = eye + forward * .5f
        assertEquals(hand, GazeForcePullMath.computeReelTarget(eye, forward, hand))
        val expected = eye + Vec3(0f, -.14f, -.62f)
        for (invalid in listOf(null, eye, eye + forward * 2f, hand.copy(y = Float.NaN)))
            assertEquals(expected, GazeForcePullMath.computeReelTarget(eye, forward, invalid))
    }

    @Test fun twoHandDistancesAreStrict() {
        assertTrue(TwoHandOrbMath.shouldLightArc(.159f))
        assertFalse(TwoHandOrbMath.shouldLightArc(.16f))
        assertTrue(TwoHandOrbMath.shouldAutoFuseHeldOrbs(.104f))
        assertFalse(TwoHandOrbMath.shouldAutoFuseHeldOrbs(.105f))
        assertTrue(TwoHandOrbMath.shouldCombineOnRelease(.179f))
        assertFalse(TwoHandOrbMath.shouldCombineOnRelease(.18f))
    }

    @Test fun supportIndexTestsExactTrianglesAndReplacesAnchors() {
        val index = RoomMeshSurfaceIndex()
        fun insert(id: String, y: Float) {
            val vertices = listOf(Vec3(0f, y, 0f), Vec3(0f, y, 1f), Vec3(1f, y, 0f), Vec3(0f, y + 1f, 0f))
            val triangles = buildUpwardTriangles(vertices, listOf(0, 1, 2, 0, 1, 3, 0, 2, 1))
            assertEquals(9, triangles.size)
            index.upsertMesh(id, triangles, 0f, 1f, 0f, 1f, y, y + 1f)
        }
        insert("floor", 0f)
        insert("table", .75f)
        assertEquals(.75f, index.sampleSupportHeight(.3f, .75f, .2f))
        assertEquals(0f, index.sampleSupportHeight(.3f, .74f, .2f))
        assertNull(index.sampleSupportHeight(.3f, -.1f, .2f))
        assertNull(index.sampleSupportHeight(.8f, 2f, .8f))
        assertNull(index.sampleSupportHeight(2f, 2f, 0f))
        insert("table", .82f)
        assertEquals(.82f, index.sampleSupportHeight(.3f, 1f, .2f))
        index.removeMesh("table")
        assertEquals(0f, index.sampleSupportHeight(.3f, 1f, .2f))
        index.clear()
        assertNull(index.sampleSupportHeight(0f, 1f, 0f))
    }

    @Test fun dropResolutionChecksTableEdgesBeforeSamplingTheMesh() {
        val room = RoomSurfaceModel.defaultLivingRoomSnapshot()
        val table = room.surfaces.first { it.category == SurfaceCategory.TABLE }
        val edge = table.center.copy(x = table.center.x + table.width / 2)
        val near = edge.copy(x = edge.x + .059f)
        val far = edge.copy(x = edge.x + .061f)
        val snapped = room.resolveFreeDrop(near, TABLE_PROP) { _, _, _ -> error("unexpected mesh query") }
        assertEquals(table.id, snapped.surfaceId)
        assertEquals(edge, snapped.position)
        assertEquals("floor_free", room.resolveFreeDrop(far, TABLE_PROP, null).surfaceId)
        assertEquals("floor_free", room.resolveFreeDrop(near.copy(y = near.y - .11f), TABLE_PROP, null).surfaceId)
        val mesh = room.resolveFreeDrop(far, TABLE_PROP) { x, top, z ->
            assertEquals(far.x, x, 0f)
            assertEquals(far.y + .10f, top, 0f)
            assertEquals(far.z, z, 0f)
            .36f
        }
        assertEquals("room_mesh_free", mesh.surfaceId)
        assertEquals(far.copy(y = .36f), mesh.position)
        val landmark = room.resolveFreeDrop(near, FLOOR_LANDMARK) { _, top, _ ->
            assertEquals(.25f, top, 0f)
            .08f
        }
        assertEquals(near.copy(y = .08f), landmark.position)
        assertEquals("floor_free", room.resolveFreeDrop(far, TABLE_PROP) { _, _, _ -> -.09f }.surfaceId)
    }

    @Test fun wallSnapAndFreeWallPersistence() {
        val file = files.newFile()
        val store = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val room = store.snapshot.room
        val wall = room.surfaces.first { it.category == SurfaceCategory.WALL }
        val close = wall.center + wall.normal * .44f
        assertEquals(wall.id, room.resolveFreeDrop(close, WALL_DECOR, null).surfaceId)
        val far = wall.center + wall.normal * .46f
        val free = room.resolveFreeDrop(far, WALL_DECOR, null)
        assertEquals("wall_free", free.surfaceId)
        assertEquals(far, free.position)
        store.dispatch(CombineElements("flame", "starlight", 1L))
        val wreath = store.dispatch(CombineElements("pine", "bell", 2L)).props.single()
        val moved = store.dispatch(RelocateProp(wreath.propId, far, freePlacement = true)).props.single()
        assertEquals("wall_free", moved.surfaceId)
        assertEquals(moved, ChristmasGameStore(catalog, ChristmasSaveRepo(file)).snapshot.props.single())
    }

    @Test fun candleBesideTableAndInsideObstacleSurvivesReloadAndRoomRefinement() {
        val file = files.newFile()
        fun open() = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val store = open()
        val candle = store.dispatch(CombineElements("pine", "flame", 1L)).props.single()
        assertEquals("candle", candle.elementId)
        val room = store.snapshot.room
        val table = room.surfaces.first { it.category == SurfaceCategory.TABLE }
        val p = Vec3(table.center.x, 0f, table.center.z + table.depth / 2 + .12f)
        val chair = RoomSurface("chair", SurfaceCategory.OBSTACLE, p, Vec3(0f, 1f, 0f), .6f, .6f)
        store.dispatch(UpdateRoomSnapshot(room.copy(surfaces = room.surfaces + chair)))
        val placed = store.dispatch(RelocateProp(candle.propId, p, freePlacement = true)).props.single()
        assertEquals(p, placed.position)
        assertEquals("floor_free", placed.surfaceId)
        val restored = open()
        assertEquals(placed, restored.snapshot.props.single())
        val changed = room.copy(surfaces = room.surfaces + chair.copy(width = .8f))
        assertEquals(placed, restored.dispatch(UpdateRoomSnapshot(changed)).props.single())
        val mesh = restored.dispatch(RelocateProp(candle.propId, p.copy(y = .34f), "room_mesh_free",
            freePlacement = true)).props.single()
        assertEquals("room_mesh_free", mesh.surfaceId)
        assertEquals(mesh, open().snapshot.props.single())
    }

    @Test fun freeCreatureHomeExtendsPatrolAndSurvivesStoreRestore() {
        val file = files.newFile()
        val store = ChristmasGameStore(catalog, ChristmasSaveRepo(file))
        val actor = store.dispatch(CombineElements("snow", "snow", 1L)).creatures.single()
        val p = Vec3(0f, actor.floorY, -.45f)
        assertTrue(p.z > actor.patrolMaxZ)
        val moved = store.dispatch(RelocateCreature(actor.creatureId, p, freeDrop = true)).creatures.single()
        assertEquals(p, moved.homePosition)
        assertEquals(.35f, moved.patrolMaxZ, .0001f)
        assertEquals(moved, ChristmasGameStore(catalog, ChristmasSaveRepo(file)).snapshot.creatures.single())
    }

    @Test fun pokeInteractionIsBlockedFromGrabbing() {
        assertFalse(isGrabAllowedInteraction(isPoke = true))
        assertTrue(isGrabAllowedInteraction(isPoke = false))
    }

    @Test fun openHandWithNoisyPinchNeverStartsGrab() {
        val gate = PinchAssistGate()
        assertFalse(PinchAssistGate.isPhysicallyPinched(valid = true, pinchValue = 0.90f, tipDist = 0.06f))
        assertTrue(PinchAssistGate.isPhysicallyOpen(valid = true, pinchValue = 0.90f, tipDist = 0.06f))
        var now = 1000L
        repeat(20) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.90f, tipDist = 0.06f, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
    }

    @Test fun unarmedHandStartingPinchedNeverStartsUntilOpen() {
        val gate = PinchAssistGate()
        var now = 0L
        repeat(10) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.98f, tipDist = 0.015f, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
        // Only 60ms open is insufficient (needs >= 80ms).
        repeat(2) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.10f, tipDist = 0.060f, dt = 0.03f, nowMs = now, externalDragActive = false),
            )
            now += 30L
        }
        repeat(10) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.98f, tipDist = 0.015f, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
        // Open >= 80ms arms the gate, then pinch >= 60ms triggers START.
        repeat(3) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.10f, tipDist = 0.060f, dt = 0.03f, nowMs = now, externalDragActive = false),
            )
            now += 30L
        }
        assertEquals(
            PinchAssistGate.PinchAction.NONE,
            gate.update(valid = true, pinchValue = 0.95f, tipDist = 0.018f, dt = 0.04f, nowMs = now, externalDragActive = false),
        )
        now += 40L
        assertEquals(
            PinchAssistGate.PinchAction.START,
            gate.update(valid = true, pinchValue = 0.95f, tipDist = 0.018f, dt = 0.03f, nowMs = now, externalDragActive = false),
        )
    }

    @Test fun cleanOpenThenPinchStartsExactlyOnce() {
        val gate = PinchAssistGate()
        var now = 0L
        repeat(5) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.20f, tipDist = 0.055f, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
        assertEquals(
            PinchAssistGate.PinchAction.NONE,
            gate.update(valid = true, pinchValue = 0.88f, tipDist = 0.025f, dt = 0.05f, nowMs = now, externalDragActive = false),
        )
        now += 50L
        assertEquals(
            PinchAssistGate.PinchAction.START,
            gate.update(valid = true, pinchValue = 0.88f, tipDist = 0.025f, dt = 0.02f, nowMs = now, externalDragActive = false),
        )
        now += 20L
        repeat(10) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.96f, tipDist = 0.012f, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
    }

    @Test fun nanTipDistRequiresHigherPinchThresholdAfterOpenArm() {
        val gate = PinchAssistGate()
        var now = 0L
        repeat(5) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.30f, tipDist = Float.NaN, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
        assertFalse(PinchAssistGate.isPhysicallyPinched(valid = true, pinchValue = 0.91f, tipDist = Float.NaN))
        assertTrue(PinchAssistGate.isPhysicallyPinched(valid = true, pinchValue = 0.92f, tipDist = Float.NaN))
        repeat(10) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.91f, tipDist = Float.NaN, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
        assertEquals(
            PinchAssistGate.PinchAction.NONE,
            gate.update(valid = true, pinchValue = 0.92f, tipDist = Float.NaN, dt = 0.04f, nowMs = now, externalDragActive = false),
        )
        now += 40L
        assertEquals(
            PinchAssistGate.PinchAction.START,
            gate.update(valid = true, pinchValue = 0.92f, tipDist = Float.NaN, dt = 0.03f, nowMs = now, externalDragActive = false),
        )
    }

    @Test fun releaseEnforcesCooldownAndOpenRearmBeforeNextStart() {
        fun startHolding(gate: PinchAssistGate, startMs: Long): Long {
            var now = startMs
            repeat(5) {
                assertEquals(
                    PinchAssistGate.PinchAction.NONE,
                    gate.update(true, 0.20f, 0.055f, 0.02f, now, false),
                )
                now += 20L
            }
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.95f, 0.020f, 0.04f, now, false))
            now += 40L
            assertEquals(PinchAssistGate.PinchAction.START, gate.update(true, 0.95f, 0.020f, 0.03f, now, false))
            return now + 30L
        }

        // Case 1: release via fingertip distance >= 0.036f even with high pinchValue.
        val gateByDist = PinchAssistGate()
        var now = startHolding(gateByDist, 0L)
        val releaseAt = now
        assertEquals(PinchAssistGate.PinchAction.RELEASE, gateByDist.update(true, 0.90f, 0.036f, 0.02f, releaseAt, false))
        // During 350ms cooldown even open + pinch must not start.
        now = releaseAt + 200L
        repeat(6) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gateByDist.update(true, 0.10f, 0.060f, 0.02f, now, false))
            now += 20L
        }
        // At releaseAt + 349ms still in cooldown.
        assertEquals(PinchAssistGate.PinchAction.NONE, gateByDist.update(true, 0.10f, 0.060f, 0.02f, releaseAt + 349L, false))
        // After cooldown ends, pinched hand without open re-arm still cannot start.
        now = releaseAt + 350L
        repeat(5) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gateByDist.update(true, 0.95f, 0.015f, 0.02f, now, false))
            now += 20L
        }
        // After cooldown + open >= 80ms + pinch >= 60ms, START fires again.
        startHolding(gateByDist, now)

        // Case 2: release via pinchValue <= 0.50f even with small tipDist.
        val gateByVal = PinchAssistGate()
        now = startHolding(gateByVal, 1000L)
        assertEquals(PinchAssistGate.PinchAction.RELEASE, gateByVal.update(true, 0.50f, 0.020f, 0.02f, now, false))
    }

    @Test fun notifyExternalDragEndedBlocksImmediateRegrab() {
        val gate = PinchAssistGate()
        // Arm first, then simulate external drag start/end.
        var now = 0L
        repeat(5) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.10f, 0.060f, 0.02f, now, false))
            now += 20L
        }
        gate.notifyExternalDragEnded(now)
        val endedAt = now
        // Immediately after release with hand still pinched: blocked for cooldown + open latch.
        now = endedAt + 20L
        repeat(20) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.96f, 0.015f, 0.02f, now, false))
            now += 20L
        }
        // Even well past 350ms, still blocked until open >= 80ms.
        assertTrue(now > endedAt + 350L)
        assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.96f, 0.015f, 0.08f, now, false))
        now += 80L
        // Open >= 80ms then pinch >= 60ms finally allows START.
        repeat(3) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.10f, 0.060f, 0.03f, now, false))
            now += 30L
        }
        assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.95f, 0.018f, 0.04f, now, false))
        now += 40L
        assertEquals(PinchAssistGate.PinchAction.START, gate.update(true, 0.95f, 0.018f, 0.03f, now, false))
    }

    @Test fun externalDragActiveReleasesActiveHoldAndResetsGate() {
        val gate = PinchAssistGate()
        var now = 0L
        repeat(5) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.10f, 0.060f, 0.02f, now, false))
            now += 20L
        }
        assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.95f, 0.018f, 0.04f, now, false))
        now += 40L
        assertEquals(PinchAssistGate.PinchAction.START, gate.update(true, 0.95f, 0.018f, 0.03f, now, false))
        now += 30L
        assertEquals(PinchAssistGate.PinchAction.RELEASE, gate.update(true, 0.95f, 0.018f, 0.02f, now, true))
        gate.reset()
        now += 20L
        repeat(5) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.95f, 0.018f, 0.02f, now, false))
            now += 20L
        }
    }

    companion object {
        private val catalog = ChristmasCatalog.fromStream(File("src/main/assets", ChristmasCatalog.ASSET_PATH).inputStream())
    }
}

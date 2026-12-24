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
        val expected = eye + Vec3(0f, -.22f, -.48f)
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
        val far = wall.center + wall.normal * 2.5f
        val snapped = room.resolveFreeDrop(far, WALL_DECOR, null)
        assertNotEquals("wall_free", snapped.surfaceId)
        assertEquals(wall.id, snapped.surfaceId)
        assertTrue(snapped.yawDeg.isFinite())
        assertEquals(wall.center.z + .035f, snapped.position.z, .001f)
        store.dispatch(CombineElements("flame", "starlight", 1L))
        val wreath = store.dispatch(CombineElements("pine", "bell", 2L)).props.single()
        val moved = store.dispatch(RelocateProp(wreath.propId, snapped.position, snapped.surfaceId, snapped.yawDeg, freePlacement = true)).props.single()
        assertEquals(wall.id, moved.surfaceId)
        assertEquals(snapped.position, moved.position)
        val reloaded = ChristmasGameStore(catalog, ChristmasSaveRepo(file)).snapshot.props.single()
        assertEquals(moved.propId, reloaded.propId)
        assertEquals(moved.elementId, reloaded.elementId)
        assertEquals(moved.surfaceId, reloaded.surfaceId)
        assertEquals(moved.yawDeg, reloaded.yawDeg, .01f)
        assertEquals(moved.position.x, reloaded.position.x, .006f)
        assertEquals(moved.position.y, reloaded.position.y, .006f)
        assertEquals(moved.position.z, reloaded.position.z, .006f)
    }

    @Test fun wallDecorWithoutWallSurfacesFallsBackToRoomWallsNeverFloats() {
        val floorOnly = RoomSurfaceModel.defaultLivingRoomSnapshot().copy(
            surfaces = listOf(RoomSurface("floor", SurfaceCategory.FLOOR, Vec3.ZERO, Vec3(0f, 1f, 0f), 4f, 4f)),
        )
        val drop = floorOnly.resolveFreeDrop(Vec3(0f, 1.5f, -1.0f), WALL_DECOR, null)
        assertNotEquals("wall_free", drop.surfaceId)
        assertTrue(drop.yawDeg.isFinite())
    }

    @Test fun gazeRaySelectPrefersFrontOccluderAndTightCorridor() {
        val frontDepth = GazeRaySelectMath.rayHitDepth(0f, 1.2f, 0f, 0f, 0f, -1f, 0.03f, 1.2f, -0.7f, 0.075f)
        val rearDepth = GazeRaySelectMath.rayHitDepth(0f, 1.2f, 0f, 0f, 0f, -1f, 0f, 1.2f, -3.0f, 0.075f)
        assertTrue(frontDepth.isFinite() && rearDepth.isFinite())
        assertTrue(GazeRaySelectMath.isBetterHit(frontDepth, 0.03f * 0.03f, rearDepth, 0f))
        assertFalse(GazeRaySelectMath.isBetterHit(rearDepth, 0f, frontDepth, 0.03f * 0.03f))
        // 0.25m off-axis at 2.0m is outside the tight ~1.6deg corridor (0.075 + 2.0*0.028 = 0.131m).
        assertFalse(GazeRaySelectMath.rayHitDepth(0f, 1.2f, 0f, 0f, 0f, -1f, 0.25f, 1.2f, -2.0f, 0.075f).isFinite())
        // Behind eye or beyond max depth is rejected.
        assertFalse(GazeRaySelectMath.rayHitDepth(0f, 1.2f, 0f, 0f, 0f, -1f, 0f, 1.2f, 0.5f, 0.075f).isFinite())
        assertFalse(GazeRaySelectMath.rayHitDepth(0f, 1.2f, 0f, 0f, 0f, -1f, 0f, 1.2f, -9.0f, 0.075f).isFinite())
    }

    @Test fun gazeHandSelectionPrefersTrackedHandAndSideFallback() {
        val trackedNear = eye + Vec3(-0.14f, -0.10f, -0.10f) // ~0.20m from eye
        val eyeOriginDevice = eye + Vec3(0f, 0f, -0.05f) // < 0.18m rejected
        assertEquals(trackedNear, GazeForcePullMath.selectHandPosition(eye, trackedNear, eyeOriginDevice))
        assertNull(GazeForcePullMath.selectHandPosition(eye, null, eyeOriginDevice))
        assertEquals(trackedNear, GazeForcePullMath.computeReelTarget(eye, forward, trackedNear, sideSign = -1f))
        val validDevice = eye + Vec3(0.22f, -0.18f, -0.35f)
        assertEquals(validDevice, GazeForcePullMath.selectHandPosition(eye, null, validDevice))
        val rightFallback = GazeForcePullMath.computeReelTarget(eye, forward, null, sideSign = 1f)
        val leftFallback = GazeForcePullMath.computeReelTarget(eye, forward, null, sideSign = -1f)
        assertTrue(rightFallback.x > eye.x && leftFallback.x < eye.x)
        assertEquals(0.20f, rightFallback.x - eye.x, .0001f)
        assertEquals(-0.20f, leftFallback.x - eye.x, .0001f)
    }

    @Test fun safePullTargetStaysAlongSightlineAndRejectsBehindHeadCoordinates() {
        // User sits rotated 90 deg looking toward +X at a prop at (2.4, 0.72, 0.0).
        val obj = Vec3(2.4f, 0.72f, 0f)
        val validHandInFront = eye + Vec3(0.42f, -0.18f, 0.14f)
        val targetToHand = GazeForcePullMath.computeSafePullTarget(
            eyePos = eye, objectPos = obj, trackedPinchPos = validHandInFront, floorY = 0f,
            bottomPivotOffset = 0.06f, visualSpan = 0.10f,
        )
        // Must hover 14–28 cm directly in front of the pinching hand (never buried at 0 cm, never 1m+ away on the floor).
        val handToTargetHoriz = kotlin.math.hypot(
            (targetToHand.x - validHandInFront.x).toDouble(),
            (targetToHand.z - validHandInFront.z).toDouble(),
        ).toFloat()
        assertTrue("Presented target must sit 14-28cm in front of pinching hand, was $handToTargetHoriz",
            handToTargetHoriz in 0.13f..0.29f)
        assertTrue("Presented target must stay airborne at hand height, was ${targetToHand.y}",
            targetToHand.y >= 0.85f)

        // Held miniature creatures/landmarks (~0.50-0.52m span) float slightly further ahead of fingers AND stay airborne!
        val reindeerTarget = GazeForcePullMath.computeSafePullTarget(
            eyePos = eye, objectPos = obj, trackedPinchPos = validHandInFront, floorY = 0f,
            bottomPivotOffset = 0.17f, visualSpan = 0.48f, minFloorClearance = 0.26f,
        )
        val treeTarget = GazeForcePullMath.computeSafePullTarget(
            eyePos = eye, objectPos = obj, trackedPinchPos = validHandInFront, floorY = 0f,
            bottomPivotOffset = 0.19f, visualSpan = 0.52f, minFloorClearance = 0.24f,
        )
        assertTrue(eye.distanceTo(reindeerTarget) > eye.distanceTo(targetToHand) + 0.06f)
        assertTrue(eye.distanceTo(treeTarget) > eye.distanceTo(reindeerTarget))
        assertTrue("Held reindeer and tree must hover well off the floor",
            reindeerTarget.y >= 0.70f && treeTarget.y >= 0.68f)

        // Bogus coordinate behind the user (-X) or far outside forward cone must NEVER be used;
        // fallback must stay airborne directly in front of the user rather than dropping onto the floor.
        val bogusBehind = eye + Vec3(-0.45f, -0.15f, 0.10f)
        val safeFallback = GazeForcePullMath.computeSafePullTarget(
            eyePos = eye, objectPos = Vec3(2.4f, 0f, 0f), trackedPinchPos = bogusBehind, floorY = 0f,
            bottomPivotOffset = 0.16f, visualSpan = 0.48f, headForward = Vec3(1f, 0f, 0f), minFloorClearance = 0.25f,
        )
        assertTrue("Safe pull target must be in front of user (+X)", safeFallback.x > eye.x + 0.45f)
        assertEquals(0f, safeFallback.z, .0001f)
        assertTrue("Fallback must stay airborne off the floor, was ${safeFallback.y}", safeFallback.y >= 0.50f)
    }

    @Test fun realHeadsetEyeOriginNegativeFloorAndSidewaysArmrestGazePullComeToHand() {
        // Real PICO DefaultStage often initializes origin near seated HMD eye height (eye.y ~ 0.05m, floorY ~ -1.12m).
        val realEye = Vec3(0f, 0.05f, 0f)
        val realFloor = -1.12f
        val headFwd = Vec3(0f, 0f, -1f)
        val workspace = computeWorkspacePoseFromHead(realEye, headFwd, realFloor)
        assertNotEquals(defaultSeatedWorkspacePose(), workspace)
        assertEquals(-0.23f, workspace.workbenchPos.y, .001f)

        // User gazes 50 deg to the left at a penguin on the floor (-1.8, -1.12, -1.5) while pinching with their
        // right hand resting comfortably on their right sofa armrest (+0.32, -0.35, -0.14).
        val floorPenguin = Vec3(-1.8f, realFloor, -1.5f)
        val rightArmrestHand = Vec3(0.32f, -0.35f, -0.14f)
        val pulled = GazeForcePullMath.computeSafePullTarget(
            eyePos = realEye,
            objectPos = floorPenguin,
            trackedPinchPos = rightArmrestHand,
            floorY = realFloor,
            bottomPivotOffset = 0.16f,
            visualSpan = 0.46f,
            headForward = headFwd,
            minFloorClearance = 0.26f,
        )
        // Must fly OVER to the user's right armrest hand (+X), lifted ~63cm above the -1.12m floor — NEVER stuck on the floor!
        assertTrue("Item must come over to the pinching right hand (+X), was ${pulled.x}", pulled.x > 0.40f)
        assertTrue("Item must hover high off the -1.12m floor at hand height, was ${pulled.y}",
            pulled.y >= realFloor + 0.55f)
        val distFromHand = rightArmrestHand.distanceTo(pulled)
        assertTrue("Item must hover right in front of the hand (14-34cm), was $distFromHand",
            distFromHand in 0.14f..0.34f)
    }

    @Test fun trashBinMouthRequiresTightMouthDwellAndRejectsBrushingOrFastThrows() {
        val mouth = Vec3(0.58f, 0.68f, -0.56f)
        // Right inside the 13.5cm mouth cylinder:
        val inside = Vec3(0.58f + 0.08f, 0.68f + 0.05f, -0.56f - 0.04f)
        assertTrue(TrashBinCaptureMath.isOverBinMouth(inside, mouth))
        // Brushing 22cm beside the bin or 25cm above it (e.g. throwing an item into the room) is NOT inside the mouth!
        assertFalse(TrashBinCaptureMath.isOverBinMouth(Vec3(0.58f - 0.22f, 0.68f, -0.56f), mouth))
        assertFalse(TrashBinCaptureMath.isOverBinMouth(Vec3(0.58f, 0.68f + 0.25f, -0.56f), mouth))
        assertFalse(TrashBinCaptureMath.isOverBinMouth(Vec3(0.58f, 0.68f - 0.15f, -0.56f), mouth))

        // Brief brush-past (< 0.22s dwell) or fast flick-throw (> 1.05 m/s) NEVER disposes!
        assertFalse(TrashBinCaptureMath.shouldDisposeOnRelease(dwellSeconds = 0.08f, overMouthNow = true, releaseSpeedMps = 0.1f))
        assertFalse(TrashBinCaptureMath.shouldDisposeOnRelease(dwellSeconds = 0.30f, overMouthNow = true, releaseSpeedMps = 1.8f))
        assertFalse(TrashBinCaptureMath.shouldDisposeOnRelease(dwellSeconds = 0.30f, overMouthNow = false, releaseSpeedMps = 0.1f))
        // Intentional pause (>= 0.22s) over the bin mouth + gentle release disposes cleanly.
        assertTrue(TrashBinCaptureMath.shouldDisposeOnRelease(dwellSeconds = 0.25f, overMouthNow = true, releaseSpeedMps = 0.3f))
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
        assertFalse(PinchAssistGate.isPhysicallyPinched(valid = true, pinchValue = 0.90f, tipDist = 0.065f))
        assertTrue(PinchAssistGate.isPhysicallyOpen(valid = true, pinchValue = 0.90f, tipDist = 0.065f))
        var now = 1000L
        repeat(20) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.90f, tipDist = 0.065f, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
    }

    @Test fun naturalBareHandPinchStartsImmediatelyWithRealisticBoneTipDistance() {
        val gate = PinchAssistGate()
        // First bare-hand pinch after launch works without requiring a wide pre-open gesture,
        // even when anatomical THUMB_TIP/INDEX_TIP bone centers sit ~3.4cm apart at pinchValue=0.80.
        assertTrue(PinchAssistGate.isPhysicallyPinched(valid = true, pinchValue = 0.80f, tipDist = 0.034f))
        assertEquals(
            PinchAssistGate.PinchAction.NONE,
            gate.update(valid = true, pinchValue = 0.80f, tipDist = 0.034f, dt = 0.02f, nowMs = 0L, externalDragActive = false),
        )
        assertEquals(
            PinchAssistGate.PinchAction.START,
            gate.update(valid = true, pinchValue = 0.80f, tipDist = 0.034f, dt = 0.02f, nowMs = 20L, externalDragActive = false),
        )
    }

    @Test fun cleanOpenThenPinchStartsExactlyOnce() {
        val gate = PinchAssistGate()
        var now = 0L
        repeat(4) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.20f, tipDist = 0.055f, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
        assertEquals(
            PinchAssistGate.PinchAction.NONE,
            gate.update(valid = true, pinchValue = 0.82f, tipDist = 0.030f, dt = 0.02f, nowMs = now, externalDragActive = false),
        )
        now += 20L
        assertEquals(
            PinchAssistGate.PinchAction.START,
            gate.update(valid = true, pinchValue = 0.82f, tipDist = 0.030f, dt = 0.02f, nowMs = now, externalDragActive = false),
        )
        now += 20L
        repeat(10) {
            assertEquals(
                PinchAssistGate.PinchAction.NONE,
                gate.update(valid = true, pinchValue = 0.92f, tipDist = 0.024f, dt = 0.02f, nowMs = now, externalDragActive = false),
            )
            now += 20L
        }
    }

    @Test fun nanTipDistAllowsNaturalPinchThreshold() {
        val gate = PinchAssistGate()
        assertFalse(PinchAssistGate.isPhysicallyPinched(valid = true, pinchValue = 0.77f, tipDist = Float.NaN))
        assertTrue(PinchAssistGate.isPhysicallyPinched(valid = true, pinchValue = 0.78f, tipDist = Float.NaN))
        assertEquals(
            PinchAssistGate.PinchAction.NONE,
            gate.update(valid = true, pinchValue = 0.78f, tipDist = Float.NaN, dt = 0.02f, nowMs = 0L, externalDragActive = false),
        )
        assertEquals(
            PinchAssistGate.PinchAction.START,
            gate.update(valid = true, pinchValue = 0.78f, tipDist = Float.NaN, dt = 0.02f, nowMs = 20L, externalDragActive = false),
        )
    }

    @Test fun releaseEnforcesCooldownAndOpenRearmBeforeNextStart() {
        fun startHolding(gate: PinchAssistGate, startMs: Long): Long {
            var now = startMs
            repeat(4) {
                assertEquals(
                    PinchAssistGate.PinchAction.NONE,
                    gate.update(true, 0.20f, 0.055f, 0.02f, now, false),
                )
                now += 20L
            }
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.85f, 0.028f, 0.02f, now, false))
            now += 20L
            assertEquals(PinchAssistGate.PinchAction.START, gate.update(true, 0.85f, 0.028f, 0.02f, now, false))
            return now + 20L
        }

        // Case 1: release via wide-open fingertip distance >= 0.055f even with high pinchValue.
        val gateByDist = PinchAssistGate()
        var now = startHolding(gateByDist, 0L)
        val releaseAt = now
        assertEquals(PinchAssistGate.PinchAction.RELEASE, gateByDist.update(true, 0.85f, 0.056f, 0.02f, releaseAt, false))
        // During 300ms cooldown even open + pinch must not start.
        now = releaseAt + 150L
        repeat(5) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gateByDist.update(true, 0.10f, 0.060f, 0.02f, now, false))
            now += 20L
        }
        assertEquals(PinchAssistGate.PinchAction.NONE, gateByDist.update(true, 0.10f, 0.060f, 0.02f, releaseAt + 299L, false))
        // After cooldown ends, pinched hand without open re-arm still cannot start.
        now = releaseAt + 300L
        repeat(5) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gateByDist.update(true, 0.90f, 0.025f, 0.02f, now, false))
            now += 20L
        }
        // After cooldown + open >= 60ms + pinch >= 35ms, START fires again.
        startHolding(gateByDist, now)

        // Case 2: release via pinchValue <= 0.52f.
        val gateByVal = PinchAssistGate()
        now = startHolding(gateByVal, 1000L)
        assertEquals(PinchAssistGate.PinchAction.RELEASE, gateByVal.update(true, 0.52f, 0.028f, 0.02f, now, false))
    }

    @Test fun notifyExternalDragEndedBlocksImmediateRegrab() {
        val gate = PinchAssistGate()
        val endedAt = 100L
        gate.notifyExternalDragEnded(endedAt)
        var now = endedAt + 20L
        repeat(18) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.92f, 0.025f, 0.02f, now, false))
            now += 20L
        }
        assertTrue(now > endedAt + 300L)
        // Still blocked until open >= 60ms.
        assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.92f, 0.025f, 0.08f, now, false))
        now += 80L
        repeat(3) {
            assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.10f, 0.060f, 0.025f, now, false))
            now += 25L
        }
        assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.85f, 0.028f, 0.02f, now, false))
        now += 20L
        assertEquals(PinchAssistGate.PinchAction.START, gate.update(true, 0.85f, 0.028f, 0.02f, now, false))
    }

    @Test fun externalDragActiveReleasesActiveHoldAndResetsGate() {
        val gate = PinchAssistGate()
        assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.85f, 0.028f, 0.02f, 0L, false))
        assertEquals(PinchAssistGate.PinchAction.START, gate.update(true, 0.85f, 0.028f, 0.02f, 20L, false))
        assertEquals(PinchAssistGate.PinchAction.RELEASE, gate.update(true, 0.85f, 0.028f, 0.02f, 40L, true))
        // Immediately disarmed after externalDragActive until cooldown + open.
        assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.85f, 0.028f, 0.04f, 60L, false))
        gate.reset()
        // reset() restores fresh launch armed state.
        assertEquals(PinchAssistGate.PinchAction.NONE, gate.update(true, 0.85f, 0.028f, 0.02f, 100L, false))
        assertEquals(PinchAssistGate.PinchAction.START, gate.update(true, 0.85f, 0.028f, 0.02f, 120L, false))
    }

    @Test fun reprojectPlacementsKeepsPropOnUnchangedLiveSurfaceWhenNewWallArrives() {
        val liveFloor = RoomSurface("live_floor", SurfaceCategory.FLOOR, Vec3(0f, 0f, -2f), Vec3(0f, 1f, 0f), 5f, 4f, isLive = true)
        val liveTable = RoomSurface("live_table", SurfaceCategory.TABLE, Vec3(0f, .72f, -2.2f), Vec3(0f, 1f, 0f), 1.4f, .7f, isLive = true)
        val prevRoom = RoomSurfaceModel.defaultLivingRoomSnapshot().copy(
            source = com.genesislab.christmas.core.model.RoomSource.LIVE_PICO_PLANES,
            surfaces = listOf(liveFloor, liveTable),
        )
        val prop = com.genesislab.christmas.core.model.PlacedRoomProp(
            propId = 42L, elementId = "gift_box", role = TABLE_PROP,
            surfaceId = "live_table", position = Vec3(0.18f, 0.72f, -2.15f), yawDeg = 12f, scale = 1f,
            createdRevision = 1L,
        )
        val extraWall = RoomSurface("live_wall_new", SurfaceCategory.WALL, Vec3(1.8f, 1.4f, -2.8f), Vec3(-1f, 0f, 0f), 2.5f, 2.4f, isLive = true)
        val nextRoom = prevRoom.copy(surfaces = prevRoom.surfaces + extraWall)
        val result = com.genesislab.christmas.core.room.RoomPlacementDirector.reprojectPlacements(
            nextRoom, listOf(prop), emptyList(), prevRoom,
        )
        assertEquals(prop, result.props.single())
    }

    companion object {
        private val catalog = ChristmasCatalog.fromStream(File("src/main/assets", ChristmasCatalog.ASSET_PATH).inputStream())
    }
}

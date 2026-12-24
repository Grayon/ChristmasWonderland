package com.genesislab.christmas.core.xr

import com.genesislab.christmas.core.model.Vec3
import kotlin.math.atan2
import kotlin.math.sqrt

data class WorkspacePose(
    val workbenchPos: Vec3, val workbenchYawDeg: Float,
    val dockPos: Vec3, val dockYawDeg: Float, val dockPitchDeg: Float,
    val finalePos: Vec3, val finaleYawDeg: Float,
)

fun defaultSeatedWorkspacePose() = WorkspacePose(
    Vec3(0f, .90f, -.64f), 0f,
    Vec3(-.46f, 1.14f, -.82f), 22f, -4f,
    Vec3(0f, 1.38f, -1.40f), 0f,
)

fun flatForward(v: Vec3): Vec3 {
    val length = sqrt(v.x * v.x + v.z * v.z)
    return if (!length.isFinite() || length < 1e-4f) Vec3(0f, 0f, -1f)
        else Vec3(v.x / length, 0f, v.z / length)
}

fun computeWorkspacePoseFromHead(eyePos: Vec3, headForward: Vec3, floorY: Float): WorkspacePose {
    if (!eyePos.isFinite() || !floorY.isFinite()) return defaultSeatedWorkspacePose()
    val heightRef = if (floorY < 0f) eyePos.y - floorY else eyePos.y
    if (heightRef !in .45f..2.35f || eyePos.y !in -3.0f..3.5f) return defaultSeatedWorkspacePose()
    val f = flatForward(headForward)
    val right = Vec3(-f.z, 0f, f.x)
    // The panel's local +Z must face back towards the eye.
    val yaw = Math.toDegrees(atan2(-f.x, -f.z).toDouble()).toFloat()
    val benchY = (eyePos.y - .28f).coerceIn(floorY + .50f, maxOf(floorY + .50f, eyePos.y - .16f))
    val dockY = (eyePos.y - .02f).coerceIn(floorY + .65f, maxOf(floorY + .65f, eyePos.y + .18f))
    return WorkspacePose(
        (eyePos + f * .56f).copy(y = benchY), yaw,
        (eyePos + f * .78f - right * .44f).copy(y = dockY), yaw + 20f, -4f,
        eyePos + f * 1.35f + Vec3(0f, .16f, 0f), yaw,
    )
}

object GazeForcePullMath {
    data class Result(val delta: Vec3, val pullAccumulator: Float, val shouldEngageReelIn: Boolean)

    fun computeForcePullDelta(
        eyePos: Vec3, objectPos: Vec3, dragDelta: Vec3, deviceDelta: Vec3, currentPullAccum: Float,
    ): Result {
        val offset = objectPos - eyePos
        val dist = offset.length()
        if (!dist.isFinite() || dist < 1e-4f || !dragDelta.isFinite() || !deviceDelta.isFinite())
            return Result(Vec3.ZERO, 0f, false)
        val dir = offset * (1f / dist)
        val radial = dragDelta.dot(dir)
        // The ray hit and device may report the same motion. Count it only once.
        val pull = maxOf(-radial, -deviceDelta.dot(dir), 0f)
        val next = (currentPullAccum + if (pull > 0f) pull else -radial).coerceAtLeast(0f)
        val gain = 1f + (dist - .85f).coerceAtLeast(0f) * 2.4f
        val lateral = (dragDelta - dir * radial) * (dist / .90f).coerceIn(1f, 2.2f)
        val delta = lateral + dir * (if (pull > 0f) -pull * gain else radial)
        return Result(delta, next, dist > 1.05f && next >= .08f)
    }

    fun selectHandPosition(eyePos: Vec3, trackedPinchPos: Vec3?, devicePos: Vec3?): Vec3? {
        if (trackedPinchPos != null && trackedPinchPos.isFinite()) {
            val d = eyePos.distanceTo(trackedPinchPos)
            if (d.isFinite() && d in 0.14f..1.15f) return trackedPinchPos
        }
        if (devicePos != null && devicePos.isFinite() && devicePos.length() > 1e-3f) {
            val d = eyePos.distanceTo(devicePos)
            if (d.isFinite() && d in 0.18f..1.15f) return devicePos
        }
        return null
    }

    fun computeReelTarget(eyePos: Vec3, flatFwd: Vec3, handPos: Vec3?, sideSign: Float = 0f): Vec3 {
        if (handPos != null && handPos.isFinite() && eyePos.distanceTo(handPos) in 0.14f..1.15f) {
            return handPos
        }
        val right = Vec3(-flatFwd.z, 0f, flatFwd.x)
        return eyePos + flatFwd * 0.48f + right * (sideSign * 0.20f) + Vec3(0f, -0.22f, 0f)
    }

    /**
     * Resolves a stage-space pull target hovering directly in front of the user's pinching hand (14–28 cm ahead
     * horizontally, lifted cleanly into mid-air off the floor) so objects reliably fly off the floor to the hand
     * while keeping their full 3D silhouette unobstructed in the user's sightline.
     */
    fun computeSafePullTarget(
        eyePos: Vec3,
        objectPos: Vec3,
        trackedPinchPos: Vec3?,
        floorY: Float,
        bottomPivotOffset: Float = 0f,
        visualSpan: Float = 0.10f,
        headForward: Vec3 = Vec3.ZERO,
        minFloorClearance: Float = 0f,
    ): Vec3 {
        if (!eyePos.isFinite() || !objectPos.isFinite()) return objectPos
        val safeFloor = if (floorY.isFinite()) floorY else (eyePos.y - 1.20f)
        val effSpan = if (visualSpan.isFinite() && visualSpan > 0f) visualSpan.coerceIn(0.08f, 0.65f) else 0.10f
        // Keep the item right in front of the pinched fingers (14–28 cm), never 1m+ away on the floor!
        val forwardFromHand = (0.12f + effSpan * 0.26f).coerceIn(0.14f, 0.28f)
        val minBaseY = safeFloor + minFloorClearance.coerceAtLeast(0f)

        val toObj = objectPos - eyePos
        val dist = toObj.length()
        val sightDir = if (dist.isFinite() && dist > 1e-4f) toObj * (1f / dist) else Vec3(0f, 0f, -1f)
        val hasHeadFwd = headForward.isFinite() &&
            (headForward.x * headForward.x + headForward.z * headForward.z) > 1e-4f
        val flatHead = if (hasHeadFwd) flatForward(headForward) else flatForward(sightDir)

        if (trackedPinchPos != null && trackedPinchPos.isFinite()) {
            val toHand = trackedPinchPos - eyePos
            val handDist = toHand.length()
            if (handDist.isFinite() && handDist in 0.10f..1.18f &&
                trackedPinchPos.y in (safeFloor - 0.15f)..(eyePos.y + 0.55f)
            ) {
                val flatHand = if (toHand.x * toHand.x + toHand.z * toHand.z > 1e-4f) {
                    flatForward(toHand)
                } else flatHead
                val handDir = toHand * (1f / handDist)
                // When headForward is known, accept the user's real hand anywhere in their front/armrest hemisphere
                // even while gazing sideways/down at a floor item; still reject corrupted behind-the-back poses.
                val inFrontWorkspace = if (hasHeadFwd) {
                    flatHand.dot(flatHead) >= -0.22f
                } else {
                    handDir.dot(sightDir) >= 0.25f
                }
                if (inFrontWorkspace) {
                    // Project strictly horizontally (y = 0) ahead of the hand so looking/holding low never pushes Y onto the floor.
                    val targetY = (trackedPinchPos.y + 0.02f - bottomPivotOffset).coerceAtLeast(minBaseY)
                    return Vec3(
                        trackedPinchPos.x + flatHand.x * forwardFromHand,
                        targetY,
                        trackedPinchPos.z + flatHand.z * forwardFromHand,
                    )
                }
            }
        }
        // Fallback when hand tracking is unavailable: hover in mid-air at comfortable arm's reach in front of the user,
        // never down along a floor-pointing gaze ray.
        val flatAim = flatForward(sightDir)
        val holdDist = (0.48f + effSpan * 0.22f).coerceIn(0.48f, 0.64f)
        val fallbackCenterY = (eyePos.y - 0.20f).coerceAtLeast(safeFloor + 0.48f)
        val fallbackY = (fallbackCenterY - bottomPivotOffset).coerceAtLeast(minBaseY)
        return Vec3(
            eyePos.x + flatAim.x * holdDist,
            fallbackY,
            eyePos.z + flatAim.z * holdDist,
        )
    }
}

object GazeRaySelectMath {
    const val MIN_DEPTH = 0.30f
    const val MAX_DEPTH = 8.0f
    const val DEPTH_OCCLUSION_MARGIN = 0.15f
    const val CORRIDOR_SLOPE = 0.028f

    fun rayHitDepth(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        px: Float, py: Float, pz: Float,
        visualRadius: Float,
    ): Float {
        val vx = px - ox
        val vy = py - oy
        val vz = pz - oz
        val proj = vx * dx + vy * dy + vz * dz
        if (!proj.isFinite() || proj !in MIN_DEPTH..MAX_DEPTH) return Float.POSITIVE_INFINITY
        val d2 = vx * vx + vy * vy + vz * vz
        if (!d2.isFinite()) return Float.POSITIVE_INFINITY
        val perp2 = (d2 - proj * proj).coerceAtLeast(0f)
        val r = visualRadius.coerceIn(0.065f, 0.24f) + proj * CORRIDOR_SLOPE
        return if (perp2 <= r * r) proj else Float.POSITIVE_INFINITY
    }

    fun isBetterHit(candProj: Float, candPerp2: Float, bestProj: Float, bestPerp2: Float): Boolean {
        if (!candProj.isFinite()) return false
        if (!bestProj.isFinite()) return true
        return candProj < bestProj - DEPTH_OCCLUSION_MARGIN ||
            (kotlin.math.abs(candProj - bestProj) <= DEPTH_OCCLUSION_MARGIN && candPerp2 < bestPerp2)
    }
}

object TwoHandOrbMath {
    fun shouldLightArc(dist: Float) = dist < .16f
    fun shouldAutoFuseHeldOrbs(dist: Float) = dist < .105f
    fun shouldCombineOnRelease(dist: Float) = dist < .18f
}

object TrashBinCaptureMath {
    const val MOUTH_RADIUS_METERS = 0.14f
    const val MOUTH_MIN_DY_METERS = -0.10f
    const val MOUTH_MAX_DY_METERS = 0.20f
    const val ARM_DWELL_SECONDS = 0.22f
    const val MAX_DROP_SPEED_MPS = 1.05f

    /** Strict cylindrical mouth check right above the trash bin rim (never a wide sphere or trajectory pass-through). */
    fun isOverBinMouth(itemPos: Vec3, binMouthPos: Vec3): Boolean {
        if (!itemPos.isFinite() || !binMouthPos.isFinite()) return false
        val dy = itemPos.y - binMouthPos.y
        if (dy !in MOUTH_MIN_DY_METERS..MOUTH_MAX_DY_METERS) return false
        val dx = itemPos.x - binMouthPos.x
        val dz = itemPos.z - binMouthPos.z
        return dx * dx + dz * dz <= MOUTH_RADIUS_METERS * MOUTH_RADIUS_METERS
    }

    fun shouldDisposeOnRelease(dwellSeconds: Float, overMouthNow: Boolean, releaseSpeedMps: Float): Boolean =
        overMouthNow &&
            dwellSeconds.isFinite() && dwellSeconds >= ARM_DWELL_SECONDS &&
            (!releaseSpeedMps.isFinite() || releaseSpeedMps <= MAX_DROP_SPEED_MPS)
}

fun isGrabAllowedInteraction(isPoke: Boolean): Boolean = !isPoke

/** Debounced pinch latch allowing natural bare-hand pinches while preventing open-hand false grabs and post-release sticky loops. */
class PinchAssistGate {
    enum class PinchAction { NONE, START, RELEASE }

    private var armed = true
    private var holding = false
    private var openDuration = 0f
    private var pinchDuration = 0f
    private var cooldownUntilMs = 0L

    fun update(
        valid: Boolean,
        pinchValue: Float,
        tipDist: Float,
        dt: Float,
        nowMs: Long,
        externalDragActive: Boolean,
    ): PinchAction {
        val safeDt = if (dt.isFinite() && dt > 0f) dt else 0f
        if (externalDragActive) {
            notifyExternalDragActive(nowMs)
            return if (holding) {
                holding = false
                PinchAction.RELEASE
            } else {
                PinchAction.NONE
            }
        }
        if (holding) {
            return if (shouldRelease(valid, pinchValue, tipDist)) {
                holding = false
                armed = false
                openDuration = 0f
                pinchDuration = 0f
                cooldownUntilMs = nowMs + RELEASE_COOLDOWN_MS
                PinchAction.RELEASE
            } else {
                PinchAction.NONE
            }
        }
        if (nowMs < cooldownUntilMs) {
            openDuration = 0f
            pinchDuration = 0f
            return PinchAction.NONE
        }
        if (!armed) {
            if (valid && isPhysicallyOpen(valid, pinchValue, tipDist)) {
                openDuration += safeDt
                if (openDuration >= OPEN_ARM_SECONDS) {
                    armed = true
                    pinchDuration = 0f
                }
            } else {
                openDuration = 0f
            }
            return PinchAction.NONE
        }
        if (!valid) {
            pinchDuration = 0f
            return PinchAction.NONE
        }
        if (isPhysicallyPinched(valid, pinchValue, tipDist)) {
            pinchDuration += safeDt
            if (pinchDuration >= PINCH_HOLD_SECONDS) {
                armed = false
                holding = true
                openDuration = 0f
                pinchDuration = 0f
                return PinchAction.START
            }
        } else {
            pinchDuration = 0f
            if (isPhysicallyOpen(valid, pinchValue, tipDist)) {
                openDuration += safeDt
            }
        }
        return PinchAction.NONE
    }

    fun notifyExternalDragActive(nowMs: Long) {
        armed = false
        openDuration = 0f
        pinchDuration = 0f
        cooldownUntilMs = maxOf(cooldownUntilMs, nowMs + RELEASE_COOLDOWN_MS)
    }

    fun notifyExternalDragEnded(nowMs: Long) {
        armed = false
        openDuration = 0f
        pinchDuration = 0f
        cooldownUntilMs = maxOf(cooldownUntilMs, nowMs + RELEASE_COOLDOWN_MS)
    }

    fun reset() {
        armed = true
        holding = false
        openDuration = 0f
        pinchDuration = 0f
        cooldownUntilMs = 0L
    }

    companion object {
        const val OPEN_ARM_SECONDS = 0.06f
        const val PINCH_HOLD_SECONDS = 0.035f
        const val RELEASE_COOLDOWN_MS = 300L
        private const val MIN_VALID_TIP_METERS = 0.002f
        private const val MAX_VALID_TIP_METERS = 0.25f
        private const val WIDE_OPEN_VETO_METERS = 0.058f
        private const val RELEASE_OPEN_METERS = 0.055f
        private const val REARM_OPEN_METERS = 0.046f

        private fun isValidTipMeters(tipDist: Float): Boolean =
            tipDist.isFinite() && tipDist in MIN_VALID_TIP_METERS..MAX_VALID_TIP_METERS

        fun isPhysicallyPinched(valid: Boolean, pinchValue: Float, tipDist: Float): Boolean =
            valid && pinchValue.isFinite() && pinchValue >= 0.78f &&
                !(isValidTipMeters(tipDist) && tipDist >= WIDE_OPEN_VETO_METERS)

        fun isPhysicallyOpen(valid: Boolean, pinchValue: Float, tipDist: Float): Boolean =
            !valid || !pinchValue.isFinite() || pinchValue <= 0.48f ||
                (isValidTipMeters(tipDist) && tipDist >= REARM_OPEN_METERS)

        fun shouldRelease(valid: Boolean, pinchValue: Float, tipDist: Float): Boolean =
            !valid || !pinchValue.isFinite() || pinchValue <= 0.52f ||
                (isValidTipMeters(tipDist) && tipDist >= RELEASE_OPEN_METERS)
    }
}

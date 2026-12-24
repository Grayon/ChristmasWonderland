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
    if (!eyePos.isFinite() || eyePos.y !in .45f..2.35f || !floorY.isFinite()) return defaultSeatedWorkspacePose()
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

    fun computeReelTarget(eyePos: Vec3, flatFwd: Vec3, handPos: Vec3?): Vec3 =
        if (handPos != null && handPos.isFinite() && eyePos.distanceTo(handPos) in .25f..1.10f) handPos
        else eyePos + flatFwd * .62f + Vec3(0f, -.14f, 0f)
}

object TwoHandOrbMath {
    fun shouldLightArc(dist: Float) = dist < .16f
    fun shouldAutoFuseHeldOrbs(dist: Float) = dist < .105f
    fun shouldCombineOnRelease(dist: Float) = dist < .18f
}

fun isGrabAllowedInteraction(isPoke: Boolean): Boolean = !isPoke

/** Debounced fingertip-gated latch preventing open-hand false grabs and post-release re-grabs. */
class PinchAssistGate {
    enum class PinchAction { NONE, START, RELEASE }

    private var armed = false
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
            armed = false
            openDuration = 0f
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
        armed = false
        holding = false
        openDuration = 0f
        pinchDuration = 0f
        cooldownUntilMs = 0L
    }

    companion object {
        const val OPEN_ARM_SECONDS = 0.08f
        const val PINCH_HOLD_SECONDS = 0.06f
        const val RELEASE_COOLDOWN_MS = 350L

        fun isPhysicallyPinched(valid: Boolean, pinchValue: Float, tipDist: Float): Boolean =
            valid && pinchValue.isFinite() && (
                if (tipDist.isFinite()) pinchValue >= 0.88f && tipDist <= 0.025f
                else pinchValue >= 0.92f
            )

        fun isPhysicallyOpen(valid: Boolean, pinchValue: Float, tipDist: Float): Boolean =
            !valid || !pinchValue.isFinite() || pinchValue <= 0.35f ||
                (tipDist.isFinite() && tipDist >= 0.042f)

        fun shouldRelease(valid: Boolean, pinchValue: Float, tipDist: Float): Boolean =
            !valid || !pinchValue.isFinite() || pinchValue <= 0.50f ||
                (tipDist.isFinite() && tipDist >= 0.036f)
    }
}

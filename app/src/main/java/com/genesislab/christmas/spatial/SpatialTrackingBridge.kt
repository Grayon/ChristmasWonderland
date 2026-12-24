package com.genesislab.christmas.spatial

import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.MainThread
import com.genesislab.christmas.room.EYE_PERMISSION
import com.genesislab.christmas.room.HAND_PERMISSION
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.eye.EyeTrackingProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlin.math.sqrt

/** Latest immutable SDK vectors, all expressed relative to the same stage root. */
@MainThread
internal class SpatialTrackingBridge {
    private var hmd: HMDTrackingProvider? = null
    private var hands: HandTrackingProvider? = null
    private var eyes: EyeTrackingProvider? = null
    private val forward = Vector3(0f, 0f, -1f)

    var hasHeadPose = false
        private set
    var headPos = Vector3.ZERO
        private set
    var headFwd = forward
        private set
    var hasLeftPinch = false
        private set
    var leftPinchValue = 0f
        private set
    var leftPinchPos = Vector3.ZERO
        private set
    var leftTipDist = Float.NaN
        private set
    var hasRightPinch = false
        private set
    var rightPinchValue = 0f
        private set
    var rightPinchPos = Vector3.ZERO
        private set
    var rightTipDist = Float.NaN
        private set
    var hasEyeGaze = false
        private set
    var eyeOrigin = Vector3.ZERO
        private set
    var eyeDir = forward
        private set

    fun start(context: Context) {
        if (hmd == null) hmd = runCatching { HMDTrackingProvider().also { it.start() } }.getOrNull()
        refreshPermissions(context)
    }

    fun refreshPermissions(context: Context) {
        fun granted(name: String) = runCatching {
            context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (granted(HAND_PERMISSION)) {
            if (hands == null) hands = runCatching { HandTrackingProvider().also { it.start() } }.getOrNull()
        } else {
            runCatching { hands?.stop() }
            hands = null
            hasLeftPinch = false
            hasRightPinch = false
            leftPinchValue = 0f
            rightPinchValue = 0f
            leftTipDist = Float.NaN
            rightTipDist = Float.NaN
        }
        if (granted(EYE_PERMISSION)) {
            if (eyes == null) eyes = runCatching { EyeTrackingProvider().also { it.start() } }.getOrNull()
        } else {
            runCatching { eyes?.stop() }
            eyes = null
            hasEyeGaze = false
        }
    }

    fun sample(rootEntity: Entity) {
        invalidate()
        runCatching {
            val pose = hmd?.latestData?.hmdPose ?: return@runCatching
            headPos = rootEntity.convertPositionFrom(pose.position, null)
            headFwd = rootEntity.convertRotationFrom(pose.rotation, null).rotateVector(forward)
            val fwdLen2 = headFwd.x * headFwd.x + headFwd.y * headFwd.y + headFwd.z * headFwd.z
            // On real PICO DefaultStage, local origin (0,0,0) may sit near launch eye height (headPos.y ~ 0m, floorY ~ -1.1m).
            hasHeadPose = headPos.isFinite() && headPos.y in -3.0f..3.5f && headFwd.isFinite() && fwdLen2 > 1e-4f
        }
        runCatching {
            val data = hands?.latestData ?: return@runCatching
            data.leftPinch?.let {
                if (it.isReady && it.pinchValue.isFinite()) {
                    leftPinchPos = rootEntity.convertPositionFrom(it.pinchPose.position, null)
                    leftPinchValue = it.pinchValue
                    hasLeftPinch = leftPinchPos.isFinite()
                    if (hasLeftPinch) leftTipDist = tipDistance(data.left)
                }
            }
            data.rightPinch?.let {
                if (it.isReady && it.pinchValue.isFinite()) {
                    rightPinchPos = rootEntity.convertPositionFrom(it.pinchPose.position, null)
                    rightPinchValue = it.pinchValue
                    hasRightPinch = rightPinchPos.isFinite()
                    if (hasRightPinch) rightTipDist = tipDistance(data.right)
                }
            }
        }
        runCatching {
            val pose = eyes?.latestData?.eyePose ?: return@runCatching
            eyeOrigin = rootEntity.convertPositionFrom(pose.position, null)
            eyeDir = rootEntity.convertRotationFrom(pose.rotation, null).rotateVector(forward)
            hasEyeGaze = eyeOrigin.isFinite() && eyeDir.isFinite()
        }
    }

    private fun tipDistance(pose: HandPose?): Float {
        if (pose == null) return Float.NaN
        val thumb = pose.joint(HandJoint.Index.THUMB_TIP)?.position ?: return Float.NaN
        val index = pose.joint(HandJoint.Index.INDEX_TIP)?.position ?: return Float.NaN
        val dx = thumb.x - index.x
        val dy = thumb.y - index.y
        val dz = thumb.z - index.z
        if (!dx.isFinite() || !dy.isFinite() || !dz.isFinite()) return Float.NaN
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        return if (d.isFinite()) d else Float.NaN
    }

    private fun invalidate() {
        hasHeadPose = false
        hasEyeGaze = false
        hasLeftPinch = false
        hasRightPinch = false
        leftPinchValue = 0f
        rightPinchValue = 0f
        leftTipDist = Float.NaN
        rightTipDist = Float.NaN
    }

    fun stop() {
        runCatching { hmd?.stop() }
        runCatching { hands?.stop() }
        runCatching { eyes?.stop() }
        hmd = null
        hands = null
        eyes = null
        invalidate()
    }
}

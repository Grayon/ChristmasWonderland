package com.genesislab.christmas.spatial

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import java.util.Arrays
import java.util.Locale

class ChristmasEcsSystem : com.pico.spatial.core.ecs.System() {
    private val samples = FloatArray(180)
    private val scratch = FloatArray(samples.size)
    private var cursor = 0
    private var windowElapsedSec = 0f
    private var windowFrames = 0
    private var windowSumMs = 0f
    private var windowMaxMs = 0f
    private var windowDrops50ms = 0
    private val handler = Handler(Looper.getMainLooper())
    private val report = PerfReport()

    // Format outside System.update. Both the producer and the queued report run on Main.
    private class PerfReport : Runnable {
        var fps = 0f
        var avgMs = 0f
        var p95Ms = 0f
        var maxMs = 0f
        var drops = 0

        override fun run() {
            Log.i("ChristmasPerf", String.format(Locale.US,
                "fps=%.1f avgMs=%.1f p95Ms=%.1f maxMs=%.1f drops50ms=%d", fps, avgMs, p95Ms, maxMs, drops))
        }
    }

    private fun record(rawDt: Float) {
        val ms = rawDt * 1000f
        samples[cursor] = ms
        cursor = (cursor + 1) % samples.size
        windowElapsedSec += rawDt
        windowFrames++
        windowSumMs += ms
        windowMaxMs = maxOf(windowMaxMs, ms)
        if (ms >= 50f) windowDrops50ms++
        if (windowElapsedSec < 3f) return

        // Nearest rank over the latest 180 samples. The other metrics cover the entire window.
        val count = minOf(windowFrames, samples.size)
        System.arraycopy(samples, 0, scratch, 0, count)
        Arrays.sort(scratch, 0, count)
        handler.removeCallbacks(report)
        report.fps = windowFrames / windowElapsedSec
        report.avgMs = windowSumMs / windowFrames
        report.p95Ms = scratch[(95 * count - 1) / 100]
        report.maxMs = windowMaxMs
        report.drops = windowDrops50ms
        handler.post(report)
        cursor = 0
        windowElapsedSec = 0f
        windowFrames = 0
        windowSumMs = 0f
        windowMaxMs = 0f
        windowDrops50ms = 0
    }

    @MainThread
    override fun update(context: SceneUpdateContext) {
        val frameOwners = owners
        if (frameOwners.isEmpty()) return
        val rawDt = context.deltaTime
        if (!rawDt.isFinite() || rawDt <= 0f) return
        record(rawDt)
        val dt = rawDt.coerceIn(0.0001f, 0.05f)
        val scene = context.scene
        // Copy on attach/detach only. A reentrant disposal cannot shift the active traversal.
        for (i in frameOwners.indices) {
            val owner = frameOwners[i]
            if (owner.rootEntity.scene === scene) owner.onFrame(dt)
        }
    }

    companion object {
        private var owners = emptyArray<ChristmasSceneController>()

        @MainThread
        internal fun attach(owner: ChristmasSceneController) {
            if (owner in owners) return
            if (owners.isEmpty()) registerSystem<ChristmasEcsSystem>()
            owners += owner
        }

        @MainThread
        internal fun detach(owner: ChristmasSceneController) {
            if (owner !in owners) return
            owners = owners.filterNot { it === owner }.toTypedArray()
            if (owners.isEmpty()) unregisterSystem<ChristmasEcsSystem>()
        }
    }
}

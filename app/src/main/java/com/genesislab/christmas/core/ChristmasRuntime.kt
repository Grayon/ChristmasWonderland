package com.genesislab.christmas.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.alchemy.ChristmasHintEngine
import com.genesislab.christmas.core.model.GameCommand
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import com.genesislab.christmas.core.persistence.DebouncedSaveDispatcher
import java.io.File

/** Process-scoped domain bridge. No Activity, Stage or view references are retained. */
object ChristmasRuntime {
    private val main = Handler(Looper.getMainLooper())
    private var saveDispatcher: DebouncedSaveDispatcher? = null
    lateinit var store: ChristmasGameStore
        private set
    val catalog get() = store.catalog
    lateinit var hints: ChristmasHintEngine
        private set
    lateinit var demo: DemoDirector
        private set

    fun initialize(context: Context) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (::store.isInitialized) return
        val catalog = ChristmasCatalog.fromStream(context.assets.open(ChristmasCatalog.ASSET_PATH))
        val repo = ChristmasSaveRepo(File(context.filesDir, "christmas_save.json"))
        val dispatcher = DebouncedSaveDispatcher(delayMs = 750L)
        saveDispatcher = dispatcher
        store = ChristmasGameStore(catalog, repo, dispatcher)
        hints = ChristmasHintEngine(catalog)
        demo = DemoDirector(store)
        observe { updateClock(it.isDemoMode) }
    }

    /** Flushes any pending debounced save immediately (call on pause/teardown). */
    fun flushSaves(blocking: Boolean = false) {
        saveDispatcher?.flush(blocking = blocking)
    }

    fun dispatch(command: GameCommand) {
        if (Looper.myLooper() == Looper.getMainLooper()) store.dispatch(command)
        else main.post { store.dispatch(command) }
    }

    /** Subscribe on the main thread. Call the returned function when the window or scene detaches. */
    fun observe(observer: (GameSnapshot) -> Unit): () -> Unit {
        check(Looper.myLooper() == Looper.getMainLooper())
        var active = true
        var last: GameSnapshot? = null
        fun deliver(state: GameSnapshot) {
            if (active && last !== state) {
                last = state
                observer(state)
            }
        }
        val listener: (GameSnapshot) -> Unit = {
            if (Looper.myLooper() == Looper.getMainLooper()) deliver(it)
            else main.post { deliver(store.snapshot) }
        }
        store.addListener(listener)
        deliver(store.snapshot)
        return {
            active = false
            store.removeListener(listener)
        }
    }

    private var startedAt: Long? = null
    private val tick = object : Runnable {
        override fun run() {
            val start = startedAt ?: return
            demo.advanceTo(SystemClock.uptimeMillis() - start)
            if (startedAt == start) main.postAtTime(this, start + demo.nextTimeMs)
        }
    }

    private fun updateClock(running: Boolean) {
        if (running && startedAt == null) {
            startedAt = SystemClock.uptimeMillis()
            main.post(tick)
        } else if (!running && startedAt != null) {
            startedAt = null
            main.removeCallbacks(tick)
        }
    }
}

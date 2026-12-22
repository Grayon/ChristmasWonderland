package com.genesislab.christmas.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ChristmasCue {
    PICKUP, COMBINE, DISCOVER, REJECT, PLACE_TABLE, PLACE_TREE,
    CREATURE_CHEER, GIFT_OPEN, SNOWFALL, FIREPLACE, AURORA, MIRACLE_FINALE,
}

private const val TAG = "ChristmasAudio"
private const val MAX_STREAMS = 8
private const val STARTUP_INIT_DELAY_MS = 50L
private const val BGM_VOLUME = 0.34f
private const val BGM_DUCKED_VOLUME = 0.14f
private val BGM_CANDIDATES = listOf(
    "audio/bgm_christmas_waltz.m4a",
    "audio/bgm_christmas_musicbox.wav",
)

/** Construct and drive on the main thread; asset opens & SoundPool/MediaPlayer setup run asynchronously on IO. */
class ChristmasAudioEngine @MainThread constructor(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val samples = IntArray(ChristmasCue.entries.size)
    private val ready = ConcurrentHashMap.newKeySet<Int>()
    private val lastPlayMs = LongArray(samples.size) { -60L }
    private val streams = IntArray(MAX_STREAMS)
    private var nextStream = 0
    private var pool: SoundPool? = null
    private var player: MediaPlayer? = null
    private var activeBgmPath: String? = null
    private var prepared = false
    private var playing = false
    private var bgmEnabled = true
    private var muted = false
    private var paused = false
    @Volatile
    private var released = false
    private var ducked = false
    private var finale: Job? = null
    private var fade: Job? = null
    private var volume = 0f

    init {
        scope.launch {
            delay(STARTUP_INIT_DELAY_MS)
            if (released) return@launch
            launch { loadEffectsAsync() }
            launch { loadMusicAsync(0) }
        }
    }

    private fun attributes(content: Int) = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(content)
        .build()

    private suspend fun loadEffectsAsync() {
        var loadedPool: SoundPool? = null
        var loadedIds: IntArray? = null
        try {
            withContext(Dispatchers.IO) {
                if (released) return@withContext
                val soundPool = audioCall("create effects") {
                    SoundPool.Builder()
                        .setAudioAttributes(attributes(AudioAttributes.CONTENT_TYPE_SONIFICATION))
                        .setMaxStreams(MAX_STREAMS)
                        .build()
                } ?: return@withContext
                loadedPool = soundPool
                audioCall("listen for effects") {
                    soundPool.setOnLoadCompleteListener { _, id, status ->
                        if (!released && status == 0) ready.add(id)
                        if (status != 0) Log.w(TAG, "Sample $id failed to load ($status)")
                    }
                }
                val ids = IntArray(ChristmasCue.entries.size)
                for (cue in ChristmasCue.entries) {
                    if (released) return@withContext
                    val path = "audio/sfx_${cue.name.lowercase()}.wav"
                    ids[cue.ordinal] = audioCall(path) {
                        appContext.assets.openFd(path).use { soundPool.load(it, 1) }
                    } ?: 0
                }
                loadedIds = ids
            }
            val soundPool = loadedPool ?: return
            val ids = loadedIds ?: return
            if (released) return
            System.arraycopy(ids, 0, samples, 0, ids.size)
            pool = soundPool
            loadedPool = null
        } finally {
            loadedPool?.let { orphan ->
                audioCall("release aborted sound pool") { orphan.release() }
            }
        }
    }

    private suspend fun loadMusicAsync(startIndex: Int) {
        if (released || startIndex >= BGM_CANDIDATES.size) return
        var loadedMusic: MediaPlayer? = null
        var loadedIndex = -1
        var loadedPath: String? = null
        try {
            withContext(Dispatchers.IO) {
                for (index in startIndex until BGM_CANDIDATES.size) {
                    if (released) return@withContext
                    val path = BGM_CANDIDATES[index]
                    val music = audioCall("create music") { MediaPlayer() } ?: return@withContext
                    val configured = audioCall("configure music ($path)") {
                        music.setAudioAttributes(attributes(AudioAttributes.CONTENT_TYPE_MUSIC))
                        appContext.assets.openFd(path).use {
                            music.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                        }
                        music.isLooping = true
                        true
                    }
                    if (configured == true && !released) {
                        loadedMusic = music
                        loadedIndex = index
                        loadedPath = path
                        return@withContext
                    }
                    audioCall("release unconfigured music") { music.release() }
                }
            }
            val music = loadedMusic ?: return
            val path = loadedPath ?: return
            if (released) return
            releaseMusic()
            player = music
            loadedMusic = null
            activeBgmPath = path
            val index = loadedIndex
            val started = audioCall("prepare music ($path)") {
                music.setOnErrorListener { failed, what, extra ->
                    Log.w(TAG, "Music playback failed for $path ($what, $extra)")
                    scope.launch {
                        if (player === failed) {
                            releaseMusic()
                            if (!released && index + 1 < BGM_CANDIDATES.size) {
                                Log.i(TAG, "Falling back to BGM asset: ${BGM_CANDIDATES[index + 1]}")
                                loadMusicAsync(index + 1)
                            }
                        }
                    }
                    true
                }
                music.setOnPreparedListener { readyPlayer ->
                    scope.launch {
                        if (player === readyPlayer && !released) {
                            prepared = true
                            activeBgmPath = path
                            Log.i(TAG, "BGM loaded and prepared: $path")
                            updateMusic()
                        }
                    }
                }
                music.prepareAsync()
                true
            }
            if (started == true) {
                Log.i(TAG, "Preparing BGM asset: $path")
            } else {
                releaseMusic()
                if (!released && index + 1 < BGM_CANDIDATES.size) {
                    loadMusicAsync(index + 1)
                }
            }
        } finally {
            loadedMusic?.let { orphan ->
                audioCall("release aborted music") { orphan.release() }
            }
        }
    }

    @MainThread
    fun play(cue: ChristmasCue, volume: Float = 0.7f, rate: Float = 1f) {
        if (released || paused || muted || !volume.isFinite() || !rate.isFinite()) return
        val soundPool = pool ?: return
        val index = cue.ordinal
        val sample = samples[index]
        val now = SystemClock.elapsedRealtime()
        if (sample !in ready || now - lastPlayMs[index] < 60L) return
        val gain = volume.coerceIn(0f, 1f)
        val stream = audioCall("play $cue") {
            soundPool.play(sample, gain, gain, 1, 0, rate.coerceIn(0.5f, 2f))
        } ?: return
        if (stream == 0) return
        lastPlayMs[index] = now
        streams[nextStream] = stream
        nextStream = (nextStream + 1) % MAX_STREAMS
        if (cue == ChristmasCue.MIRACLE_FINALE) {
            finale?.cancel()
            finale = scope.launch {
                delay((2200L / rate.coerceIn(0.5f, 2f)).toLong())
                finale = null
                updateMusic()
            }
            updateMusic()
        }
    }

    @MainThread
    fun setBgmEnabled(enabled: Boolean) {
        if (bgmEnabled == enabled || released) return
        bgmEnabled = enabled
        updateMusic()
    }

    @MainThread
    fun setBgmDucked(duck: Boolean) {
        if (ducked == duck || released) return
        ducked = duck
        updateMusic()
    }

    @MainThread
    fun setMuted(muted: Boolean) {
        if (this.muted == muted || released) return
        this.muted = muted
        if (muted) stopEffects()
        updateMusic()
    }

    @MainThread
    fun onPause() {
        if (paused || released) return
        paused = true
        stopEffects()
        updateMusic()
    }

    @MainThread
    fun onResume() {
        if (released) return
        paused = false
        updateMusic()
    }

    private fun stopEffects() {
        finale?.cancel()
        finale = null
        // A long cue can outlive more than eight short ones. Silence every stream
        // first, including any older IDs that have already left the ring.
        audioCall("pause effects") { pool?.autoPause() }
        for (id in streams) if (id != 0) audioCall("stop effect") { pool?.stop(id) }
        streams.fill(0)
    }

    private fun updateMusic() {
        val music = player ?: return
        if (!prepared || released) return
        fade?.cancel()
        if (paused || muted || !bgmEnabled) {
            if (playing) audioCall("pause music") { music.pause() }
            playing = false
            volume = 0f
            return
        }
        if (!playing) {
            playing = audioCall("start music") {
                music.setVolume(0f, 0f)
                music.start()
                true
            } ?: false
            if (!playing) return
        }
        val target = if (ducked || finale != null) BGM_DUCKED_VOLUME else BGM_VOLUME
        if (volume == target) return
        val start = volume
        val steps = if (target < start) 6 else 18
        fade = scope.launch {
            for (step in 1..steps) {
                volume = start + (target - start) * step / steps
                audioCall("fade music") { music.setVolume(volume, volume) }
                delay(16)
            }
        }
    }

    private fun releaseMusic() {
        fade?.cancel()
        prepared = false
        playing = false
        activeBgmPath = null
        volume = 0f
        val music = player
        player = null
        audioCall("release music") { music?.release() }
    }

    @MainThread
    fun release() {
        if (released) return
        released = true
        scope.cancel()
        releaseMusic()
        audioCall("release sound pool") { pool?.release() }
        pool = null
        ready.clear()
    }

    private inline fun <T> audioCall(operation: String, block: () -> T): T? =
        runCatching(block).onFailure { Log.w(TAG, "Could not $operation", it) }.getOrNull()
}

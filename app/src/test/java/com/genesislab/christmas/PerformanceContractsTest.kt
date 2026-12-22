package com.genesislab.christmas

import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.alchemy.ChristmasGameStore
import com.genesislab.christmas.core.model.BASIC_IDS
import com.genesislab.christmas.core.model.GameCommand.CheerCreature
import com.genesislab.christmas.core.model.GameCommand.CombineElements
import com.genesislab.christmas.core.model.GameCommand.ConsumeEvents
import com.genesislab.christmas.core.model.GameCommand.InteractProp
import com.genesislab.christmas.core.model.GameCommand.ResetProgress
import com.genesislab.christmas.core.model.GameCommand.SelectOrb
import com.genesislab.christmas.core.model.GameEvent.CreatureCheered
import com.genesislab.christmas.core.model.GameEvent.PropInteracted
import com.genesislab.christmas.core.persistence.ChristmasSaveRepo
import com.genesislab.christmas.core.persistence.DebouncedSaveDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

class PerformanceContractsTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun consumeEventsDrainsWithoutRevisionBumpOrObserverAmplification() {
        val store = ChristmasGameStore(catalog)
        val observedRevisions = mutableListOf<Long>()
        val observedEventCounts = mutableListOf<Int>()
        store.addListener { s ->
            s.events.lastOrNull()?.let { store.dispatch(ConsumeEvents(it.eventId)) }
        }
        store.addListener { s ->
            observedRevisions.add(s.revision)
            observedEventCounts.add(s.events.size)
        }

        val committed = store.dispatch(CombineElements("snow", "flame", 1L))
        assertEquals(1L, committed.revision)
        assertEquals(1L, store.snapshot.revision)
        assertTrue(store.snapshot.events.isEmpty())
        assertEquals(listOf(1L), observedRevisions)
        assertTrue(observedEventCounts.single() > 0)
        // Re-draining already-drained events is a no-op returning the same reference.
        val current = store.snapshot
        assertSame(current, store.dispatch(ConsumeEvents(committed.events.last().eventId)))

        // Non-ConsumeEvents reentrant commands still queue in strict order behind the active notification.
        val order = mutableListOf<Long>()
        val reentrant = ChristmasGameStore(catalog)
        val firstOrbId = reentrant.snapshot.orbs.first().instanceId
        reentrant.addListener { s ->
            if (s.revision == 1L) reentrant.dispatch(SelectOrb(firstOrbId))
        }
        reentrant.addListener { order.add(it.revision) }
        reentrant.dispatch(CombineElements("snow", "flame", 2L))
        assertEquals(listOf(1L, 2L), order)
        assertEquals(firstOrbId, reentrant.snapshot.selectedOrbId)
    }

    @Test
    fun interactPropAndCheerCreatureSkipDiskWritesWhilePreservingCountersAndEvents() {
        val file = File(files.root, "tap_skip.json")
        val writes = AtomicInteger(0)
        val store = ChristmasGameStore(catalog, ChristmasSaveRepo(file), Executor {
            writes.incrementAndGet()
            it.run()
        })
        val propId = store.dispatch(CombineElements("snow", "flame", 1L)).props.single().propId
        val creatureId = store.dispatch(CombineElements("snow", "snow", 2L)).creatures.single().creatureId
        val writesAfterCrafts = writes.get()
        assertEquals(2, writesAfterCrafts)

        val tapped = store.dispatch(InteractProp(propId))
        assertEquals(1, tapped.props.single().interactionCount)
        assertTrue(tapped.events.last() is PropInteracted)
        assertEquals(writesAfterCrafts, writes.get())

        val cheered = store.dispatch(CheerCreature(creatureId))
        assertEquals(1, cheered.creatures.single().cheerCount)
        assertTrue(cheered.events.last() is CreatureCheered)
        assertEquals(writesAfterCrafts, writes.get())
    }

    @Test
    fun debouncedDispatcherCoalescesBurstsFlushesOnDemandAndOrdersAsyncReset() {
        val file = File(files.root, "debounced.json")
        val repo = ChristmasSaveRepo(file)
        val dispatcher = DebouncedSaveDispatcher(delayMs = 5_000L)
        try {
            val store = ChristmasGameStore(catalog, repo, dispatcher)
            var op = 0L
            store.dispatch(CombineElements("snow", "flame", ++op))
            store.dispatch(CombineElements("pine", "flame", ++op))
            store.dispatch(CombineElements("pine", "starlight", ++op))
            val latest = store.dispatch(CombineElements("snow", "snow", ++op))

            // Still within the 5s debounce window, nothing has been flushed yet.
            assertFalse(file.exists())

            // Explicit flush writes the latest coalesced snapshot immediately.
            dispatcher.flush(blocking = true)
            assertEquals(latest.copy(events = emptyList()), ChristmasSaveRepo(file).load(catalog))
            assertFalse(files.root.listFiles()!!.any { it.name.endsWith(".tmp") })

            // Queue another debounced write, then ResetProgress immediately before it fires.
            store.dispatch(CombineElements("pine", "pine", ++op))
            val resetState = store.dispatch(ResetProgress)
            assertEquals(BASIC_IDS.toSet(), resetState.discoveredIds)
            dispatcher.flush(blocking = true)
            assertFalse(file.exists())
            assertFalse(File("${file.path}.bak").exists())
            assertNull(ChristmasSaveRepo(file).load(catalog))

            // A craft after reset still persists cleanly after the async delete.
            val afterReset = store.dispatch(CombineElements("snow", "pine", ++op))
            dispatcher.flush(blocking = true)
            assertEquals(afterReset.copy(events = emptyList()), ChristmasSaveRepo(file).load(catalog))
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun singleFsyncAtomicSavePreservesBackupRecoveryWithoutTempFiles() {
        val file = File(files.root, "atomic_single.json")
        val repo = ChristmasSaveRepo(file)
        val store = ChristmasGameStore(catalog)
        val s1 = store.dispatch(CombineElements("snow", "flame", 1L)).copy(events = emptyList())
        val s2 = store.dispatch(CombineElements("pine", "flame", 2L)).copy(events = emptyList())
        val s3 = store.dispatch(CombineElements("snow", "snow", 3L)).copy(events = emptyList())

        assertTrue(repo.save(s1))
        assertTrue(repo.save(s2))
        assertTrue(repo.save(s3))
        assertEquals(s3, ChristmasSaveRepo(file).load(catalog))
        assertFalse(files.root.listFiles()!!.any { it.name.endsWith(".tmp") })

        // Corrupt primary; backup must recover the immediately preceding fsync'd snapshot (s2).
        file.writeText("{corrupt")
        assertEquals(s2, ChristmasSaveRepo(file).load(catalog))
        assertEquals(s2, ChristmasSaveRepo(file).load(catalog))

        // Lock-free generation bump fences older saves before async deleteFiles runs.
        val staleGen = repo.resetGeneration
        val nextGen = repo.advanceResetGeneration()
        assertFalse(repo.save(s3, staleGen))
        repo.deleteFiles(nextGen)
        assertFalse(file.exists())
        assertFalse(File("${file.path}.bak").exists())
    }

    companion object {
        private val catalog = ChristmasCatalog.fromStream(
            File("src/main/assets", ChristmasCatalog.ASSET_PATH).inputStream(),
        )
    }
}

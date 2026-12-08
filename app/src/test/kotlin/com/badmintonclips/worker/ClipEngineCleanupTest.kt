package com.badmintonclips.worker

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClipEngineCleanupTest {

    @Test
    fun `chunk frames are discarded after predictions saved`() = runTest {
        val events = mutableListOf<String>()
        val storage = EventStorage(events)
        val cleanup = RecordingCleanup(events)
        val engine = ClipEngine(
            frameExtractor = SingleFrameExtractor(),
            classifier = AlwaysPlayClassifier,
            cacheStorage = storage,
            cleanup = cleanup,
        )

        engine.run("/videos/a.mp4", 121.0)

        assertThat(cleanup.discardedChunks).containsExactly(0, 1).inOrder()
        assertThat(events).containsExactly("save", "chunk:0", "save", "chunk:1").inOrder()
    }

    @Test
    fun `cancel discards all frames but keeps predictions`() = runTest {
        val events = mutableListOf<String>()
        val storage = EventStorage(events)
        storage.preload("/videos/a.mp4", "V1\nC=0\nP=PLAY_BALL|0.000000\n")
        events.clear()
        val cleanup = RecordingCleanup(events)
        lateinit var engine: ClipEngine
        engine = ClipEngine(
            frameExtractor = SingleFrameExtractor { chunk ->
                if (chunk.index == 1) engine.cancel()
            },
            classifier = AlwaysPlayClassifier,
            cacheStorage = storage,
            cleanup = cleanup,
        )

        engine.run("/videos/a.mp4", 300.0)

        assertThat(events).contains("allFrames")
        assertThat(events).doesNotContain("delete:/videos/a.mp4")
        assertThat(storage.read("/videos/a.mp4")).isNotNull()
    }
}

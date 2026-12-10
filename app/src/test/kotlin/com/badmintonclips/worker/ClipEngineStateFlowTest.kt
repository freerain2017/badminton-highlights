package com.badmintonclips.worker

import app.cash.turbine.test
import com.badmintonclips.domain.ActionType
import com.badmintonclips.domain.CacheStorage
import com.badmintonclips.domain.CachedPredictions
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.FrameExtractor
import com.badmintonclips.domain.PredictedFrameInfo
import com.badmintonclips.domain.PredictionClassifier
import com.badmintonclips.domain.VideoChunk
import com.badmintonclips.domain.ExtractedFrame
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClipEngineStateFlowTest {

    @Test
    fun `given fresh video when run then progress flows from extracting to done`() = runTest {
        val engine = testEngine(cached = null, testScheduler)
        engine.progress.test {
            val predictions = engine.run(videoPath = "/videos/a.mp4", durationSeconds = 121.0)
            assertThat(predictions).isNotEmpty()

            val emitted = mutableListOf<ClipProgress>()
            for (i in 0 until 10) {
                val item = awaitItem()
                emitted.add(item)
                if (item is ClipProgress.Done) break
            }
            assertThat(emitted.any { it is ClipProgress.Extracting }).isTrue()
            assertThat(emitted.any { it is ClipProgress.Inferencing }).isTrue()
            assertThat(emitted.any { it is ClipProgress.Done }).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `given cached first chunk when run then only remaining chunk extracted`() = runTest {
        val extractor = RecordingFrameExtractor()
        val storage = InMemoryStorage()
        val cached = CachedPredictions(
            predictions = listOf(PredictedFrameInfo(ActionType.PLAY_BALL, 0.0)),
            completedChunkIndices = setOf(0),
        )
        storage.write("/videos/a.mp4", serialize(cached))
        val engine = ClipEngine(
            frameExtractor = extractor,
            classifier = FakeClassifier(),
            cacheStorage = storage,
            extractionDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        engine.run(videoPath = "/videos/a.mp4", durationSeconds = 121.0)

        assertThat(extractor.extractedChunks).containsExactly(VideoChunk(1, 120.0, 121.0))
    }

    @Test
    fun `given extracting when run then reported frames are global and contiguous`() = runTest {
        val storage = InMemoryStorage()
        val extractor = FakeFrameExtractor()
        val engine = ClipEngine(
            frameExtractor = extractor,
            classifier = FakeClassifier(),
            cacheStorage = storage,
            extractionDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        // 121s → 2 块，每块 2 帧（Fake），共 4 帧；已完成帧数应从 1 连续到 4。
        engine.progress.test {
            engine.run(videoPath = "/videos/a.mp4", durationSeconds = 121.0)

            val extractingFrames = mutableListOf<Int>()
            val inferencingFrames = mutableListOf<Int>()
            for (i in 0 until 30) {
                val item = awaitItem()
                if (item is ClipProgress.Extracting) extractingFrames.add(item.currentFrame)
                if (item is ClipProgress.Inferencing) inferencingFrames.add(item.currentFrame)
                if (item is ClipProgress.Done) break
            }
            // StateFlow 会合并高频更新，观察端不保证逐帧可见；锁定“全局帧号只增不回退、终值为总帧数”。
            assertThat(extractingFrames).isNotEmpty()
            assertThat(extractingFrames.last()).isEqualTo(4)
            assertThat(extractingFrames.zipWithNext().all { (previous, next) -> next > previous }).isTrue()
            assertThat(inferencingFrames).isNotEmpty()
            assertThat(inferencingFrames.first()).isEqualTo(0)
            assertThat(inferencingFrames.last()).isEqualTo(3)
            assertThat(inferencingFrames.zipWithNext().all { (previous, next) -> next > previous }).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `given cancelled when run then state is canceled`() = runTest {
        val engine = testEngine(cached = null, testScheduler)
        engine.cancel()
        engine.progress.test {
            val item = expectMostRecentItem()
            assertThat(item).isEqualTo(ClipProgress.Canceled)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun testEngine(cached: CachedPredictions?, scheduler: TestCoroutineScheduler): ClipEngine {
        val storage = InMemoryStorage()
        if (cached != null) storage.write("/videos/a.mp4", serialize(cached))
        return ClipEngine(
            frameExtractor = RecordingFrameExtractor(),
            classifier = FakeClassifier(),
            cacheStorage = storage,
            extractionDispatcher = UnconfinedTestDispatcher(scheduler),
        )
    }

    private fun serialize(cached: CachedPredictions): String = buildString {
        append("V1\n")
        append("C=").append(cached.completedChunkIndices.sorted().joinToString(",")).append('\n')
        cached.predictions.forEach {
            append("P=").append(it.actionType.name).append('|')
                .append(String.format(java.util.Locale.ROOT, "%.6f", it.seconds)).append('\n')
        }
    }
}

class RecordingFrameExtractor : FrameExtractor {
    val extractedChunks = mutableListOf<VideoChunk>()
    override fun extract(
        chunk: VideoChunk,
        fps: Int,
        onFrame: (ExtractedFrame) -> Unit,
    ): List<ExtractedFrame> {
        extractedChunks.add(chunk)
        val frames = listOf(ExtractedFrame(0, chunk.startSeconds, "/tmp/f.jpg"))
        frames.forEach(onFrame)
        return frames
    }
}

/** 每块产出 2 帧并逐帧回调，用于验证全局帧号累计。 */
class FakeFrameExtractor : FrameExtractor {
    override fun extract(
        chunk: VideoChunk,
        fps: Int,
        onFrame: (ExtractedFrame) -> Unit,
    ): List<ExtractedFrame> {
        val frames = (0 until 2).map {
            ExtractedFrame(it, chunk.startSeconds + it, "/tmp/f$it.jpg")
        }
        frames.forEach(onFrame)
        return frames
    }
}

class FakeClassifier : PredictionClassifier {
    override fun classify(imagePath: String): ActionType = ActionType.PLAY_BALL
}

class InMemoryStorage : CacheStorage {
    private val map = mutableMapOf<String, String>()
    override fun read(key: String) = map[key]
    override fun write(key: String, content: String) { map[key] = content }
    override fun delete(key: String) { map.remove(key) }
}

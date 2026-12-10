package com.badmintonclips.worker

import com.badmintonclips.domain.ActionType
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.ExtractedFrame
import com.badmintonclips.domain.FrameExtractor
import com.badmintonclips.domain.PredictionClassifier
import com.badmintonclips.domain.VideoChunk
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** 抽帧与推理的跨阶段重叠：下一块抽帧必须发生在当前块推理结束之前。 */
class ClipEngineOverlapTest {

    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()

    @AfterEach
    fun tearDown() {
        dispatcher.close()
    }

    @Test
    fun `next chunk extraction overlaps current chunk inference`() = runBlocking {
        val chunk1Started = CountDownLatch(1)
        val overlapObserved = AtomicBoolean(false)
        val extractor = object : FrameExtractor {
            override fun extract(
                chunk: VideoChunk,
                fps: Int,
                onFrame: (ExtractedFrame) -> Unit,
            ): List<ExtractedFrame> {
                if (chunk.index == 1) chunk1Started.countDown()
                return (0 until 2).map { i ->
                    ExtractedFrame(
                        index = i,
                        timestampSeconds = chunk.startSeconds + i * 0.5,
                        filePath = "/tmp/chunk${chunk.index}_$i.jpg",
                    )
                }.also { frames -> frames.forEach(onFrame) }
            }
        }
        val classifier = object : PredictionClassifier {
            override fun classify(imagePath: String): ActionType {
                if (imagePath == "/tmp/chunk0_0.jpg") {
                    // 推理第 0 块首帧时，第 1 块抽帧应已在另一线程启动。
                    overlapObserved.set(chunk1Started.await(2, TimeUnit.SECONDS))
                }
                return ActionType.PLAY_BALL
            }
        }
        val engine = ClipEngine(
            frameExtractor = extractor,
            classifier = classifier,
            cacheStorage = InMemoryStorage(),
            extractionDispatcher = dispatcher,
        )

        val predictions = engine.run(videoPath = "/videos/a.mp4", durationSeconds = 121.0)

        assertThat(overlapObserved.get()).isTrue()
        assertThat(predictions).hasSize(4)
        assertThat(predictions.map { it.seconds }).isInOrder()
    }

    @Test
    fun `cancel during prefetch exits canceled and discards frames once`() = runBlocking {
        val events = mutableListOf<String>()
        lateinit var engine: ClipEngine
        val extractor = object : FrameExtractor {
            override fun extract(
                chunk: VideoChunk,
                fps: Int,
                onFrame: (ExtractedFrame) -> Unit,
            ): List<ExtractedFrame> {
                if (chunk.index == 1) engine.cancel()
                return listOf(
                    ExtractedFrame(0, chunk.startSeconds, "/tmp/chunk${chunk.index}.jpg")
                ).also { frames -> frames.forEach(onFrame) }
            }
        }
        engine = ClipEngine(
            frameExtractor = extractor,
            classifier = AlwaysPlayClassifier,
            cacheStorage = InMemoryStorage(),
            cleanup = RecordingCleanup(events),
            extractionDispatcher = dispatcher,
        )

        engine.run(videoPath = "/videos/a.mp4", durationSeconds = 300.0)

        assertThat(engine.progress.value).isEqualTo(ClipProgress.Canceled)
        assertThat(events.count { it == "allFrames" }).isEqualTo(1)
    }

    @Test
    fun `prefetch failure surfaces at its chunk and keeps current chunk cached`() = runBlocking {
        val storage = InMemoryStorage()
        val extractor = object : FrameExtractor {
            override fun extract(
                chunk: VideoChunk,
                fps: Int,
                onFrame: (ExtractedFrame) -> Unit,
            ): List<ExtractedFrame> {
                if (chunk.index == 1) throw IllegalStateException("decode failed")
                return listOf(ExtractedFrame(0, chunk.startSeconds, "/tmp/chunk${chunk.index}.jpg"))
                    .also { frames -> frames.forEach(onFrame) }
            }
        }
        val engine = ClipEngine(
            frameExtractor = extractor,
            classifier = AlwaysPlayClassifier,
            cacheStorage = storage,
            extractionDispatcher = dispatcher,
        )

        val failure = runCatching { engine.run(videoPath = "/videos/a.mp4", durationSeconds = 300.0) }

        assertThat(failure.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
        // 第 0 块在第 1 块预取失败前已完成推理并落缓存，重跑可断点续跑。
        assertThat(storage.read("/videos/a.mp4")).contains("C=0")
    }
}

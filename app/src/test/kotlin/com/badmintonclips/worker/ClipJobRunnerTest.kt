package com.badmintonclips.worker

import com.badmintonclips.domain.ActionType
import com.badmintonclips.domain.CacheStorage
import com.badmintonclips.domain.ClipConfig
import com.badmintonclips.domain.ClipSegmentBuilder
import com.badmintonclips.domain.ExportPlan
import com.badmintonclips.domain.ExportPlanner
import com.badmintonclips.domain.ExtractedFrame
import com.badmintonclips.domain.FrameExtractor
import com.badmintonclips.domain.MatchType
import com.badmintonclips.domain.PredictedFrameInfo
import com.badmintonclips.domain.PredictionClassifier
import com.badmintonclips.domain.SegmentInfo
import com.badmintonclips.domain.VideoChunk
import com.badmintonclips.domain.VideoDurationReader
import com.badmintonclips.ui.UiState
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClipJobRunnerTest {

    @Test
    fun `given fakes when run then state reaches result`() = runTest {
        val runner = testRunner()

        runner.run("/videos/a.mp4", matchType = MatchType.SINGLES)

        assertThat(runner.state.value).isInstanceOf(UiState.Result::class.java)
    }

    @Test
    fun `given exporter returns output uri when run then result carries it`() = runTest {
        val runner = ClipJobRunner(
            engine = ClipEngine(fakeExtractor { }, fakeClassifier(), memoryStorage()),
            segmentDetector = { listOf(SegmentInfo(ActionType.PLAY_BALL, 1.0, 15.0)) },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { ExportResult(true, outputUri = "content://media/external/video/media/42") },
            durationReader = VideoDurationReader { 20.0 },
        )

        runner.run("/videos/a.mp4", matchType = MatchType.SINGLES)

        val result = runner.state.value as UiState.Result
        assertThat(result.outputUri).isEqualTo("content://media/external/video/media/42")
    }

    @Test
    fun `given no segments when run then result has no output uri`() = runTest {
        val runner = ClipJobRunner(
            engine = ClipEngine(fakeExtractor { }, fakeClassifier(), memoryStorage()),
            segmentDetector = { emptyList() },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { ExportResult(true, outputUri = "content://should/not/be/used") },
            durationReader = VideoDurationReader { 20.0 },
        )

        runner.run("/videos/a.mp4", matchType = MatchType.SINGLES)

        assertThat((runner.state.value as UiState.Result).outputUri).isNull()
    }

    @Test
    fun `given reader duration when run then engine chunks match duration`() = runTest {
        // 123 秒 → 2 个 chunk（0-120, 120-123），用 extractor 记录 chunk 数验证
        var chunkCount = 0
        val runner = ClipJobRunner(
            engine = ClipEngine(
                frameExtractor = fakeExtractor { chunkCount++ },
                classifier = fakeClassifier(),
                cacheStorage = memoryStorage(),
            ),
            segmentDetector = { emptyList() },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { ExportResult(true) },
            durationReader = VideoDurationReader { 123.0 },
        )

        runner.run(videoPath = "/videos/a.mp4", matchType = MatchType.SINGLES)

        assertThat(chunkCount).isEqualTo(2)
    }

    @Test
    fun `given no segments when run then exporter is skipped`() = runTest {
        var exportCalls = 0
        val runner = ClipJobRunner(
            engine = ClipEngine(fakeExtractor { }, fakeClassifier(), memoryStorage()),
            segmentDetector = { emptyList() },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { exportCalls++; ExportResult(true) },
            durationReader = VideoDurationReader { 20.0 },
        )

        runner.run("/videos/a.mp4", matchType = MatchType.SINGLES)

        assertThat(exportCalls).isEqualTo(0)
        assertThat((runner.state.value as UiState.Result).intervals).isEmpty()
    }

    @Test
    fun `given cancel when run then state idle`() = runTest {
        val runner = testRunner()
        runner.cancel()
        assertThat(runner.state.value).isEqualTo(UiState.Idle)
    }

    private fun testRunner() = ClipJobRunner(
        engine = ClipEngine(fakeExtractor { }, fakeClassifier(), memoryStorage()),
        segmentDetector = { points ->
            if (points.any { it.actionType == ActionType.PLAY_BALL }) {
                listOf(SegmentInfo(ActionType.PLAY_BALL, 1.0, 15.0))
            } else emptyList()
        },
        segmentBuilder = ClipSegmentBuilder(),
        exportPlanner = ExportPlanner,
        exporter = { ExportResult(true) },
        durationReader = VideoDurationReader { 20.0 },
    )

    private fun fakeExtractor(onExtract: () -> Unit) = object : FrameExtractor {
        override fun extract(
            chunk: VideoChunk,
            fps: Int,
            onFrame: (ExtractedFrame) -> Unit,
        ): List<ExtractedFrame> {
            onExtract()
            return (0 until 20).map { ExtractedFrame(it, chunk.startSeconds + it, "/tmp/f.jpg") }
                .also { it.forEach(onFrame) }
        }
    }

    private fun fakeClassifier() = object : PredictionClassifier {
        override fun classify(imagePath: String) = ActionType.PLAY_BALL
    }
}

private fun memoryStorage() = object : CacheStorage {
    private val map = mutableMapOf<String, String>()
    override fun read(key: String) = map[key]
    override fun write(key: String, content: String) { map[key] = content }
    override fun delete(key: String) { map.remove(key) }
}

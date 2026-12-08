package com.badmintonclips.worker

import com.badmintonclips.domain.ActionType
import com.badmintonclips.domain.ClipSegmentBuilder
import com.badmintonclips.domain.ExportPlanner
import com.badmintonclips.domain.MatchType
import com.badmintonclips.domain.SegmentInfo
import com.badmintonclips.domain.VideoDurationReader
import com.badmintonclips.ui.UiState
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClipJobRunnerCleanupTest {

    @Test
    fun `success clears frames export input and predictions`() = runTest {
        val events = mutableListOf<String>()
        val storage = EventStorage(events)
        val cleanup = RecordingCleanup(events)
        val runner = ClipJobRunner(
            engine = ClipEngine(SingleFrameExtractor(), AlwaysPlayClassifier, storage, cleanup),
            segmentDetector = { listOf(SegmentInfo(ActionType.PLAY_BALL, 1.0, 15.0)) },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { ExportResult(true) },
            durationReader = VideoDurationReader { 20.0 },
            cleanup = cleanup,
        )

        runner.run("/videos/a.mp4", MatchType.SINGLES)

        assertThat(runner.state.value).isInstanceOf(UiState.Result::class.java)
        assertThat(events).contains("allFrames")
        assertThat(events).contains("export")
        assertThat(events).contains("input:/videos/a.mp4")
        assertThat(events).contains("delete:/videos/a.mp4")
    }

    @Test
    fun `export failure keeps input and predictions for retry`() = runTest {
        val events = mutableListOf<String>()
        val storage = EventStorage(events)
        val cleanup = RecordingCleanup(events)
        val runner = ClipJobRunner(
            engine = ClipEngine(SingleFrameExtractor(), AlwaysPlayClassifier, storage, cleanup),
            segmentDetector = { listOf(SegmentInfo(ActionType.PLAY_BALL, 1.0, 15.0)) },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { ExportResult(false) },
            durationReader = VideoDurationReader { 20.0 },
            cleanup = cleanup,
        )

        val failure = runCatching { runner.run("/videos/a.mp4", MatchType.SINGLES) }

        assertThat(failure.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
        assertThat(events).doesNotContain("input:/videos/a.mp4")
        assertThat(events).doesNotContain("delete:/videos/a.mp4")
        assertThat(storage.read("/videos/a.mp4")).isNotNull()
    }

    @Test
    fun `match type switch clears previous video predictions`() = runTest {
        val events = mutableListOf<String>()
        val storage = EventStorage(events)
        val cleanup = RecordingCleanup(events)
        val runner = ClipJobRunner(
            engine = ClipEngine(SingleFrameExtractor(), AlwaysPlayClassifier, storage, cleanup),
            segmentDetector = { listOf(SegmentInfo(ActionType.PLAY_BALL, 1.0, 15.0)) },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { ExportResult(false) },
            durationReader = VideoDurationReader { 20.0 },
            cleanup = cleanup,
        )

        runCatching { runner.run("/videos/a.mp4", MatchType.SINGLES) }
        assertThat(storage.read("/videos/a.mp4")).isNotNull()

        runner.setMatchType(MatchType.DOUBLES)

        assertThat(storage.read("/videos/a.mp4")).isNull()
    }

    @Test
    fun `cancel skips detection and export and keeps predictions`() = runTest {
        val events = mutableListOf<String>()
        val storage = EventStorage(events)
        val cleanup = RecordingCleanup(events)
        var detectorCalls = 0
        var exporterCalls = 0
        lateinit var runner: ClipJobRunner
        runner = ClipJobRunner(
            engine = ClipEngine(
                frameExtractor = SingleFrameExtractor { chunk ->
                    if (chunk.index == 1) runner.cancel()
                },
                classifier = AlwaysPlayClassifier,
                cacheStorage = storage,
                cleanup = cleanup,
            ),
            segmentDetector = { detectorCalls++; emptyList() },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { exporterCalls++; ExportResult(true) },
            durationReader = VideoDurationReader { 300.0 },
            cleanup = cleanup,
        )

        runner.run("/videos/a.mp4", MatchType.SINGLES)

        assertThat(detectorCalls).isEqualTo(0)
        assertThat(exporterCalls).isEqualTo(0)
        assertThat(runner.state.value).isEqualTo(UiState.Idle)
        assertThat(events).contains("allFrames")
        assertThat(events).contains("export")
        assertThat(events).doesNotContain("input:/videos/a.mp4")
        assertThat(events).doesNotContain("delete:/videos/a.mp4")
    }
}

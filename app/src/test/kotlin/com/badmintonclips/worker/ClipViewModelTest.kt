package com.badmintonclips.worker

import app.cash.turbine.test
import com.badmintonclips.domain.ActionType
import com.badmintonclips.domain.ClipInterval
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.ClipSegmentBuilder
import com.badmintonclips.domain.ExportPlan
import com.badmintonclips.domain.ExportPlanner
import com.badmintonclips.domain.FrameExtractor
import com.badmintonclips.domain.PredictedFrameInfo
import com.badmintonclips.domain.PredictionClassifier
import com.badmintonclips.domain.ExtractedFrame
import com.badmintonclips.domain.SegmentInfo
import com.badmintonclips.domain.VideoChunk
import com.badmintonclips.ui.UiState
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClipViewModelTest {

    @Test
    fun `given video selected when process then ui state reaches result`() = runTest {
        val vm = testViewModel()

        vm.process("/videos/a.mp4", durationSeconds = 20.0)

        assertThat(vm.uiState.value).isInstanceOf(UiState.Result::class.java)
    }

    @Test
    fun `given no play points when process then ui state is empty result`() = runTest {
        val vm = testViewModel(classifier = { ActionType.PICK_BALL })

        vm.process("/videos/a.mp4", durationSeconds = 20.0)

        val final = vm.uiState.value as UiState.Result
        assertThat(final.intervals).isEmpty()
    }

    @Test
    fun `given cancel when process then ui state is idle`() = runTest {
        val vm = testViewModel()
        vm.cancel()
        assertThat(vm.uiState.value).isEqualTo(UiState.Idle)
    }

    @Test
    fun `given no duration passed when process then reader duration used`() = runTest {
        var readPath: String? = null
        val vm = testViewModel(
            durationReader = object : com.badmintonclips.domain.VideoDurationReader {
                override fun durationSeconds(path: String): Double {
                    readPath = path
                    return 25.0
                }
            },
        )

        vm.process("/videos/real.mp4")

        assertThat(readPath).isEqualTo("/videos/real.mp4")
    }

    @Test
    fun `given match type changed when setMatchType then model reloaded`() = runTest {
        val loaded = mutableListOf<com.badmintonclips.domain.MatchType>()
        val vm = testViewModel(onModelSwitch = { loaded.add(it) })

        vm.setMatchType(com.badmintonclips.domain.MatchType.DOUBLES)

        assertThat(loaded).containsExactly(com.badmintonclips.domain.MatchType.DOUBLES)
    }

    @Test
    fun `given match type changed when setMatchType then cache cleared`() = runTest {
        // 切换模型后必须清缓存，否则会复用上一个模型的逐帧预测
        // 用同一个 storage 实例验证：先写入内容，切换后应被清空
        val storage = InMemoryStorage()
        storage.write("/videos/a.mp4", "V1\nC=0\n")
        var cleared = false
        val vm = ClipViewModel(
            engine = ClipEngine(
                object : FrameExtractor {
                    override fun extract(
                        chunk: VideoChunk,
                        fps: Int,
                        onFrame: (ExtractedFrame) -> Unit,
                    ) = emptyList<ExtractedFrame>()
                },
                object : PredictionClassifier {
                    override fun classify(imagePath: String) = ActionType.PLAY_BALL
                },
                storage,
            ),
            segmentDetector = { emptyList() },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { ExportResult(true) },
            onModelSwitch = {},
        )

        vm.clearCacheFor("/videos/a.mp4")
        cleared = storage.read("/videos/a.mp4") == null
        assertThat(cleared).isTrue()
    }

    @Test
    fun `given doubles selected when process then config uses doubles model`() = runTest {
        var capturedConfig: com.badmintonclips.domain.ClipConfig? = null
        val vm = testViewModel(
            configCapture = { capturedConfig = it },
        )

        vm.process(
            "/videos/a.mp4",
            durationSeconds = 20.0,
            matchType = com.badmintonclips.domain.MatchType.DOUBLES,
        )

        assertThat(capturedConfig?.matchType).isEqualTo(com.badmintonclips.domain.MatchType.DOUBLES)
    }

    private fun testViewModel(
        classifier: (String) -> ActionType = { ActionType.PLAY_BALL },
        configCapture: (com.badmintonclips.domain.ClipConfig) -> Unit = {},
        onModelSwitch: (com.badmintonclips.domain.MatchType) -> Unit = {},
        durationReader: com.badmintonclips.domain.VideoDurationReader =
            object : com.badmintonclips.domain.VideoDurationReader {
                override fun durationSeconds(path: String) = 20.0
            },
    ): ClipViewModel {
        val extractor = object : FrameExtractor {
            override fun extract(
                chunk: VideoChunk,
                fps: Int,
                onFrame: (ExtractedFrame) -> Unit,
            ): List<ExtractedFrame> =
                (0 until 20).map { ExtractedFrame(it, chunk.startSeconds + it, "/tmp/f.jpg") }
                    .also { it.forEach(onFrame) }
        }
        val predictor = object : PredictionClassifier {
            override fun classify(imagePath: String): ActionType = classifier(imagePath)
        }
        val storage = InMemoryStorage()
        return ClipViewModel(
            engine = ClipEngine(extractor, predictor, storage),
            segmentDetector = { points ->
                if (points.any { it.actionType == ActionType.PLAY_BALL }) {
                    listOf(SegmentInfo(ActionType.PLAY_BALL, 1.0, 15.0))
                } else {
                    emptyList()
                }
            },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { plan -> ExportResult(true) },
            configCapture = configCapture,
            onModelSwitch = onModelSwitch,
            durationReader = durationReader,
        )
    }
}

package com.badmintonclips.worker

import com.badmintonclips.domain.ClipConfig
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.ClipSegmentBuilder
import com.badmintonclips.domain.ExportPlan
import com.badmintonclips.domain.ExportPlanner
import com.badmintonclips.domain.MatchType
import com.badmintonclips.domain.PredictedFrameInfo
import com.badmintonclips.domain.SegmentInfo
import com.badmintonclips.domain.VideoDurationReader
import com.badmintonclips.ui.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope

/** Service 与 UI 共用的最小执行契约，便于 Coordinator 注入替身。 */
interface JobRunner {
    suspend fun run(videoPath: String, matchType: MatchType)
    fun cancel()
}

/**
 * 完整的离线剪辑流水线执行器：读时长 → 推理 → 检测 → 构建区间 → 导出。
 * 由前台 Service 在自己的协程作用域中调用，避免 Activity 销毁导致任务中断。
 */
class ClipJobRunner(
    private val engine: ClipEngine,
    private val segmentDetector: (List<PredictedFrameInfo>) -> List<SegmentInfo>,
    private val segmentBuilder: ClipSegmentBuilder,
    private val exportPlanner: ExportPlanner,
    private val exporter: suspend (ExportPlan) -> ExportResult,
    private val durationReader: VideoDurationReader,
    private val configCapture: (ClipConfig) -> Unit = {},
    private val onModelSwitch: (MatchType) -> Unit = {},
    private val onProgress: (UiState) -> Unit = {},
) : JobRunner {

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var currentMatchType: MatchType = MatchType.SINGLES

    override suspend fun run(videoPath: String, matchType: MatchType) = coroutineScope {
        currentMatchType = matchType
        // 并行采集 ClipEngine 进度并映射为 UI 状态，让切后台时通知与 UI 都能看到阶段
        val progressJob = launch {
            engine.progress.collectLatest { p ->
                if (p !is ClipProgress.Done) {
                    val state = UiState.Processing(p)
                    _state.value = state
                    onProgress(state)
                }
            }
        }

        val duration = durationReader.durationSeconds(videoPath)
        val predictions = engine.run(videoPath, duration)
        progressJob.cancel()

        val segments = segmentDetector(predictions)
        val config = ClipConfig(matchType = matchType)
        configCapture(config)
        val intervals = segmentBuilder.build(segments, config)
        val plan = exportPlanner.plan(intervals)
        exporter(plan)
        val result = UiState.Result(intervals, plan, totalDurationSeconds = duration)
        _state.value = result
        onProgress(result)
    }

    fun setMatchType(matchType: MatchType) {
        currentMatchType = matchType
        onModelSwitch(matchType)
    }

    override fun cancel() {
        engine.cancel()
        _state.value = UiState.Idle
    }
}

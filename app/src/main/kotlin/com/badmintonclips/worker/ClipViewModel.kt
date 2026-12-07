package com.badmintonclips.worker

import com.badmintonclips.domain.ClipConfig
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

/**
 * UI 状态机：把 ClipEngine 的逐帧预测经滑窗检测、区间构建、导出规划串成完整流程。
 * 依赖以函数/接口注入，JVM 测试可用 Fake 驱动（§9.5）。
 */
class ClipViewModel(
    private val engine: ClipEngine,
    private val segmentDetector: (List<PredictedFrameInfo>) -> List<SegmentInfo>,
    private val segmentBuilder: ClipSegmentBuilder,
    private val exportPlanner: ExportPlanner,
    private val exporter: suspend (ExportPlan) -> ExportResult,
    private val configCapture: (ClipConfig) -> Unit = {},
    private val onModelSwitch: (MatchType) -> Unit = {},
    private val durationReader: VideoDurationReader = VideoDurationReader { 0.0 },
) {
    private var currentMatchType: MatchType = MatchType.SINGLES
    private var lastVideoPath: String? = null

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    suspend fun process(
        videoPath: String,
        durationSeconds: Double? = null,
        matchType: MatchType = currentMatchType,
    ) {
        lastVideoPath = videoPath
        val actualDuration = durationSeconds ?: durationReader.durationSeconds(videoPath)
        engine.run(videoPath, actualDuration).let { predictions ->
            val segments = segmentDetector(predictions)
            val config = ClipConfig(matchType = matchType)
            configCapture(config)
            val intervals = segmentBuilder.build(segments, config)
            val plan = exportPlanner.plan(intervals)
            exporter(plan)
            _uiState.value = UiState.Result(intervals, plan)
        }
    }

    /** 切换单/双打模型；同时让后续处理的 ClipConfig 使用新类型。 */
    fun setMatchType(matchType: MatchType) {
        if (currentMatchType != matchType) {
            lastVideoPath?.let { engine.clearCache(it) }
        }
        currentMatchType = matchType
        onModelSwitch(matchType)
    }

    /** 清除指定视频的预测缓存（切换模型后避免复用错误模型的推理结果）。 */
    fun clearCacheFor(videoPath: String) = engine.clearCache(videoPath)

    fun cancel() {
        engine.cancel()
        _uiState.value = UiState.Idle
    }
}

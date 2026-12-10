package com.badmintonclips.worker

import com.badmintonclips.domain.ClipConfig
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.ClipSegmentBuilder
import com.badmintonclips.domain.FrameBudget
import com.badmintonclips.domain.ExportPlan
import com.badmintonclips.domain.ExportPlanner
import com.badmintonclips.domain.MatchType
import com.badmintonclips.domain.NoOpPipelineCleanup
import com.badmintonclips.domain.PipelineCleanup
import com.badmintonclips.domain.PredictedFrameInfo
import com.badmintonclips.domain.SegmentInfo
import com.badmintonclips.domain.VideoDurationReader
import com.badmintonclips.ui.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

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
    private val cleanup: PipelineCleanup = NoOpPipelineCleanup,
    initialMatchType: MatchType = MatchType.DOUBLES,
) : JobRunner {

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state.asStateFlow()

    @Volatile
    private var currentMatchType: MatchType = initialMatchType

    @Volatile
    private var lastVideoPath: String? = null

    @Volatile
    private var job: Job? = null

    /** 导出阶段的进度上报槽位，由宿主在构造 exporter lambda 时注册。 */
    @Volatile
    private var exportProgressSink: ((Int) -> Unit)? = null

    /** 宿主在 Media3 进度回调中调用，把百分比换算成导出步骤的帧进度。 */
    fun reportExportProgress(percent: Int) {
        exportProgressSink?.invoke(percent)
    }

    override suspend fun run(videoPath: String, matchType: MatchType) {
        // 同一 runner 不并发跑两条流水线：重复的 ACTION_START 会共享 chunk 目录与缓存。
        if (job?.isActive == true) return
        lastVideoPath = videoPath
        // 用独立 Job 包住本次任务：cancel() 只中止当前流水线，不影响 Service 的外层作用域。
        val runJob = Job(coroutineContext[Job])
        job = runJob
        var succeeded = false
        try {
            withContext(runJob) {
                currentMatchType = matchType
                // 并行采集 ClipEngine 的抽帧/识别进度并映射为 UI 状态。
                // Done 由本层统一收敛，Canceled/Failed 也不覆盖，避免与后续阶段上报竞争。
                val progressJob = launch {
                    engine.progress.collectLatest { p ->
                        if (p !is ClipProgress.Done &&
                            p !is ClipProgress.Canceled &&
                            p !is ClipProgress.Failed &&
                            p !is ClipProgress.Exporting
                        ) {
                            publishProgress(p)
                        }
                    }
                }

                val duration = durationReader.durationSeconds(videoPath)
                val predictions = engine.run(videoPath, duration)
                progressJob.cancelAndJoin()
                // engine 可能在检查到 canceled 后正常返回，这里显式转为取消终态。
                runJob.ensureActive()

                // 检测回合：输入是每帧一个预测点，totalFrames 即预测点数，纯函数瞬时完成。
                publishProgress(ClipProgress.Detecting(totalFrames = predictions.size))
                val segments = segmentDetector(predictions)
                val config = ClipConfig(matchType = matchType)
                configCapture(config)
                val intervals = segmentBuilder.build(segments, config)
                val plan = exportPlanner.plan(intervals)
                val exportFrames = FrameBudget.exportFrames(plan, config.fps)
                // 导出进度：host 通过 reportExportProgress 注入百分比，本层换算成帧进度。
                // 注册 sink 必须在 exporter 调用前，确保 Media3 的首帧回调不丢。
                exportProgressSink = { percent ->
                    publishProgress(
                        ClipProgress.Exporting(
                            currentFrame = (exportFrames * percent / 100.0).toInt().coerceIn(0, exportFrames),
                            totalFrames = exportFrames,
                        )
                    )
                }
                publishProgress(ClipProgress.Exporting(currentFrame = 0, totalFrames = exportFrames))
                // 未检测到回合时计划为空，Media3 Transformer 不接受空 sequence，直接展示空结果
                val export = if (plan.clips.isNotEmpty()) {
                    exporter(plan)
                } else {
                    // 空计划直接跳过导出，但仍上报 100% 让步骤列表收敛。
                    exportProgressSink?.invoke(100)
                    ExportResult(success = true)
                }
                if (!export.success) {
                    // 导出失败不能进入成功清理，否则输入副本与预测缓存会被误删、无法续跑。
                    throw IllegalStateException(export.error ?: "导出失败")
                }
                val result = UiState.Result(
                    intervals = intervals,
                    exportPlan = plan,
                    totalDurationSeconds = duration,
                    outputUri = export.outputUri,
                )
                _state.value = result
                onProgress(result)
                succeeded = true
            }
        } catch (e: CancellationException) {
            _state.value = UiState.Idle
            onProgress(UiState.Idle)
        } finally {
            // 帧与导出文件是任务级临时数据，任何终态都不保留；
            // 输入副本与预测缓存仅在成功闭环后清理，失败/取消要留给断点续跑。
            cleanup.discardAllFrames()
            cleanup.discardExport()
            if (succeeded) {
                cleanup.discardInput(videoPath)
                engine.clearCache(videoPath)
            }
            job = null
            // 独立 Job 不会随 withContext 自动结束，显式关闭避免外层作用域残留活跃子任务。
            runJob.cancel()
        }
    }

    private fun publishProgress(progress: ClipProgress) {
        val state = UiState.Processing(progress)
        _state.value = state
        onProgress(state)
    }

    fun setMatchType(matchType: MatchType) {
        if (currentMatchType != matchType) {
            // 缓存 key 只含视频路径；切换模型后不复用另一模型的预测，避免错误剪辑。
            lastVideoPath?.let { engine.clearCache(it) }
        }
        currentMatchType = matchType
        onModelSwitch(matchType)
    }

    override fun cancel() {
        job?.cancel()
        engine.cancel()
        _state.value = UiState.Idle
    }
}

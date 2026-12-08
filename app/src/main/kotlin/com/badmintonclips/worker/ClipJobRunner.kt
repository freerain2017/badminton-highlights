package com.badmintonclips.worker

import com.badmintonclips.domain.ClipConfig
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.ClipSegmentBuilder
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
) : JobRunner {

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state.asStateFlow()

    @Volatile
    private var currentMatchType: MatchType = MatchType.SINGLES

    @Volatile
    private var lastVideoPath: String? = null

    @Volatile
    private var job: Job? = null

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
                progressJob.cancelAndJoin()
                // engine 可能在检查到 canceled 后正常返回，这里显式转为取消终态。
                runJob.ensureActive()

                val segments = segmentDetector(predictions)
                val config = ClipConfig(matchType = matchType)
                configCapture(config)
                val intervals = segmentBuilder.build(segments, config)
                val plan = exportPlanner.plan(intervals)
                // 未检测到回合时计划为空，Media3 Transformer 不接受空 sequence，直接展示空结果
                val export = if (plan.clips.isNotEmpty()) exporter(plan) else ExportResult(success = true)
                if (!export.success) {
                    // 导出失败不能进入成功清理，否则输入副本与预测缓存会被误删、无法续跑。
                    throw IllegalStateException(export.error ?: "导出失败")
                }
                val result = UiState.Result(intervals, plan, totalDurationSeconds = duration)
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

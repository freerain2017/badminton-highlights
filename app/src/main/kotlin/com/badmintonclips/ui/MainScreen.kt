package com.badmintonclips.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.MatchType

/** UI 层的比赛类型，与 domain.MatchType 一一对应。 */
enum class MatchTypeUi {
    SINGLES, DOUBLES;

    fun toDomain(): MatchType = when (this) {
        SINGLES -> MatchType.SINGLES
        DOUBLES -> MatchType.DOUBLES
    }

    companion object {
        fun from(m: MatchType): MatchTypeUi = when (m) {
            MatchType.SINGLES -> SINGLES
            MatchType.DOUBLES -> DOUBLES
        }
    }
}

@Composable
fun MainScreen(
    state: UiState,
    /**
     * 步骤条累计进度。由 Coordinator 进程级持有：进入历史记录再返回、
     * Activity 重建后仍能续上，不会把抽帧数显示回 0。
     */
    stepMemory: StepMemory = StepMemory(),
    videoSelected: Boolean = false,
    videoPreview: VideoPreview? = null,
    preparing: Boolean = false,
    matchType: MatchTypeUi = MatchTypeUi.DOUBLES,
    onMatchTypeChange: (MatchTypeUi) -> Unit = {},
    onSelectVideo: () -> Unit,
    onProcess: () -> Unit,
    onCancel: () -> Unit,
    /** 点击视频卡片封面调用系统播放器播放该 URI。 */
    onPlayVideo: (String) -> Unit = {},
    /** 结果态下进入独立结果页。 */
    onViewResult: () -> Unit = {},
    /** 进入历史记录列表。 */
    onOpenHistory: () -> Unit = {},
) {
    MaterialTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 封面卡片加入后内容可能超过一屏，必须可滚动，否则小屏底部按钮点不到。
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("羽毛球视频自动剪辑", style = MaterialTheme.typography.headlineMedium)

            TextButton(
                onClick = onOpenHistory,
                modifier = Modifier.testTag("openHistory"),
            ) { Text("历史记录") }

            // 选中视频后，封面与基本信息在所有状态下常驻（含处理中），便于对照原片。
            videoPreview?.let { VideoInfoCard(it, onPlay = onPlayVideo) }

            // 处理中/准备中锁定比赛模式：切换会替换推理模型并清缓存，污染正在跑的任务。
            MatchTypeSelector(
                current = matchType,
                onChange = onMatchTypeChange,
                enabled = state !is UiState.Processing && !preparing,
            )

            when (state) {
                UiState.Idle -> Unit
                is UiState.Processing -> when (val progress = state.progress) {
                    // 失败/取消必须显式提示原因：步骤条在终态会全部变绿，不能只靠步骤表达结果。
                    is ClipProgress.Failed -> Text(
                        text = "失败：${progress.reason}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    is ClipProgress.Canceled -> Text(
                        text = "已取消",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> ProcessingStepsView(progress, stepMemory)
                }
                // 结果内容在独立结果页展示，这里只保留返回结果页的入口。
                is UiState.Result -> Button(
                    onClick = onViewResult,
                    modifier = Modifier.testTag("viewResult"),
                ) { Text("查看结果") }
            }

            // 任一状态只有一个主操作：避免原实现里「选择视频 / 开始处理」双按钮并存造成的选择负担。
            PrimaryActionRow(state, videoSelected, preparing, onSelectVideo, onProcess, onCancel)
        }
    }
}

@Composable
private fun PrimaryActionRow(
    state: UiState,
    videoSelected: Boolean,
    preparing: Boolean,
    onSelectVideo: () -> Unit,
    onProcess: () -> Unit,
    onCancel: () -> Unit,
) {
    when (state) {
        is UiState.Processing -> Button(
            onClick = onCancel,
            modifier = Modifier.testTag("primaryAction"),
        ) { Text("取消") }

        UiState.Idle, is UiState.Result -> {
            if (videoSelected) {
                Button(
                    onClick = onProcess,
                    enabled = !preparing,
                    modifier = Modifier.testTag("primaryAction"),
                ) { Text(if (preparing) "准备中…" else "开始处理") }
                TextButton(onClick = onSelectVideo, enabled = !preparing) { Text("更换视频") }
            } else {
                Button(
                    onClick = onSelectVideo,
                    enabled = !preparing,
                    modifier = Modifier.testTag("primaryAction"),
                ) { Text("选择视频") }
            }
        }
    }
}

@Composable
private fun MatchTypeSelector(
    current: MatchTypeUi,
    onChange: (MatchTypeUi) -> Unit,
    enabled: Boolean = true,
) {
    val options = listOf(MatchTypeUi.SINGLES to "单打", MatchTypeUi.DOUBLES to "双打")
    Text("比赛模式", style = MaterialTheme.typography.labelLarge)
    SingleChoiceSegmentedButtonRow {
        options.forEachIndexed { index, (type, label) ->
            val isSelected = type == current
            SegmentedButton(
                selected = isSelected,
                onClick = { onChange(type) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                // 显式写入 selected 语义，保证仪表化测试与无障碍读屏都能识别当前选项。
                modifier = Modifier.semantics { selected = isSelected },
            ) { Text(label) }
        }
    }
}

/** 步骤显示状态：done 用满格进度条，active 用实时帧进度，pending 灰显。 */
internal enum class StepVisual { DONE, ACTIVE, PENDING }

internal data class StepUi(
    val key: String,
    val label: String,
    val current: Int,
    val total: Int,
    val visual: StepVisual,
    val isDetect: Boolean = false,
)

/**
 * 跨进度上报的累计记忆。分块流水线会交替上报 Extracting/Inferencing，
 * UI 需要记住累计抽帧数与最近的推理进度，保证步骤条只前进、不回退。
 * 由 ClipJobCoordinator 持有，生命周期与进程一致，不随页面切换丢失。
 */
data class StepMemory(
    val extractedFrames: Int = 0,
    val inferredFrames: Int = 0,
    val inferenceStarted: Boolean = false,
    /** 全片应抽帧总数，步骤完成后沿用，避免帧数显示被清成 0。 */
    val totalFrames: Int = 0,
    /** 回合检测的预测点数。 */
    val detectPoints: Int = 0,
    /** 导出折算帧数。 */
    val exportFrames: Int = 0,
) {
    fun observe(progress: ClipProgress): StepMemory = when (progress) {
        is ClipProgress.Extracting -> copy(
            extractedFrames = maxOf(extractedFrames, progress.currentFrame),
            totalFrames = maxOf(totalFrames, progress.totalFrames),
        )
        is ClipProgress.Inferencing -> copy(
            inferredFrames = maxOf(inferredFrames, progress.currentFrame),
            inferenceStarted = true,
            totalFrames = maxOf(totalFrames, progress.totalFrames),
        )
        is ClipProgress.Detecting -> copy(detectPoints = maxOf(detectPoints, progress.totalFrames))
        is ClipProgress.Exporting -> copy(exportFrames = maxOf(exportFrames, progress.totalFrames))
        else -> this
    }
}

/**
 * 把 ClipProgress 投影为四步清单。纯函数，便于 JVM 单测。
 * memory 为空时等价于单条进度的瞬时投影；带上历史后阶段只前进不回退。
 */
internal fun stepsFrom(progress: ClipProgress, memory: StepMemory = StepMemory()): List<StepUi> {
    val extract = StepUi("extract", "抽帧", 0, 0, StepVisual.PENDING)
    val recognize = StepUi("recognize", "动作识别", 0, 0, StepVisual.PENDING)
    val detect = StepUi("detect", "检测回合", 0, 0, StepVisual.PENDING, isDetect = true)
    val export = StepUi("export", "导出成片", 0, 0, StepVisual.PENDING)
    fun done(step: StepUi, current: Int, total: Int) = step.copy(current = current, total = total, visual = StepVisual.DONE)
    fun active(step: StepUi, current: Int, total: Int) = step.copy(current = current, total = total, visual = StepVisual.ACTIVE)

    return when (progress) {
        is ClipProgress.Idle -> listOf(extract, recognize, detect, export)
        is ClipProgress.Extracting -> listOf(
            active(extract, progress.currentFrame, progress.totalFrames),
            // 后续分块抽帧时动作识别保持进行中，不退回「等待中」。
            if (memory.inferenceStarted) active(recognize, memory.inferredFrames, progress.totalFrames) else recognize,
            detect, export,
        )
        is ClipProgress.Inferencing -> listOf(
            // 抽帧按累计帧数继续走；只有最后一个分块开始识别时抽帧才真正完成。
            if (progress.chunk >= progress.total - 1) {
                done(extract, progress.totalFrames, progress.totalFrames)
            } else {
                active(extract, memory.extractedFrames, progress.totalFrames)
            },
            active(recognize, progress.currentFrame, progress.totalFrames), detect, export,
        )
        is ClipProgress.Detecting -> listOf(
            done(extract, memory.totalFrames, memory.totalFrames),
            done(recognize, memory.totalFrames, memory.totalFrames),
            done(detect, progress.totalFrames, progress.totalFrames), export,
        )
        is ClipProgress.Exporting -> listOf(
            done(extract, memory.totalFrames, memory.totalFrames),
            done(recognize, memory.totalFrames, memory.totalFrames),
            done(detect, memory.detectPoints, memory.detectPoints),
            active(export, progress.currentFrame, progress.totalFrames),
        )
        is ClipProgress.Done, is ClipProgress.Failed, is ClipProgress.Canceled ->
            listOf(
                done(extract, memory.totalFrames, memory.totalFrames),
                done(recognize, memory.totalFrames, memory.totalFrames),
                done(detect, memory.detectPoints, memory.detectPoints),
                done(export, memory.exportFrames, memory.exportFrames),
            )
    }
}

@Composable
private fun ProcessingStepsView(progress: ClipProgress, memory: StepMemory) {
    // 累计值来自 Coordinator：页面切换（如历史记录往返）不会重置；
    // 新任务开始时由前台 Service 清空，避免带入上一趟的帧数。
    val steps = stepsFrom(progress, memory)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        steps.forEachIndexed { index, step ->
            val numberColor = if (step.visual == StepVisual.PENDING) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.primary
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = numberColor,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = step.label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = step.frameText(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { step.fraction() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .testTag("stepProgress_${step.key}"),
                    )
                }
            }
        }
    }
}

internal fun StepUi.frameText(): String = when {
    visual == StepVisual.PENDING -> "等待中"
    isDetect -> "$total 帧预测点"
    else -> "$current / $total 帧"
}

internal fun StepUi.fraction(): Float = when (visual) {
    StepVisual.PENDING -> 0f
    StepVisual.DONE -> 1f
    StepVisual.ACTIVE -> if (total > 0) (current.toFloat() / total).coerceIn(0f, 1f) else 0f
}

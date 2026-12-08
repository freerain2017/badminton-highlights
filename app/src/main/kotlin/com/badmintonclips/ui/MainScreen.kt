package com.badmintonclips.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
    videoSelected: Boolean = false,
    preparing: Boolean = false,
    matchType: MatchTypeUi = MatchTypeUi.SINGLES,
    onMatchTypeChange: (MatchTypeUi) -> Unit = {},
    onSelectVideo: () -> Unit,
    onProcess: () -> Unit,
    onCancel: () -> Unit,
) {
    MaterialTheme {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("羽毛球视频自动剪辑", style = MaterialTheme.typography.headlineMedium)

            MatchTypeSelector(matchType, onMatchTypeChange)

            when (state) {
                UiState.Idle -> {
                    Button(onClick = onSelectVideo, enabled = !preparing) { Text("选择视频") }
                    if (videoSelected) {
                        ProcessButton(preparing, onProcess)
                    }
                }
                is UiState.Processing -> {
                    CircularProgressIndicator()
                    Text(progressText(state.progress))
                    Button(onClick = onCancel) { Text("取消") }
                }
                is UiState.Result -> {
                    val greatCount = state.intervals.count { it.isGreatBall }
                    Text("时间轴")
                    TimelineView(state.intervals, state.totalDurationSeconds)
                    Text("共 ${state.intervals.size} 个片段")
                    Text(TimelineMath.formatTime(state.totalDurationSeconds))
                    val clipped = TimelineMath.totalClippedSeconds(state.intervals).toInt()
                    Text("保留 $clipped 秒")
                    if (greatCount > 0) Text("其中 $greatCount 个精彩球")
                    Button(onClick = onSelectVideo, enabled = !preparing) { Text("选择视频") }
                    if (videoSelected) {
                        ProcessButton(preparing, onProcess)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProcessButton(preparing: Boolean, onProcess: () -> Unit) {
    Button(onClick = onProcess, enabled = !preparing) {
        Text(if (preparing) "准备中…" else "开始处理")
    }
}

@Composable
private fun TimelineView(intervals: List<com.badmintonclips.domain.ClipInterval>, totalSeconds: Double) {
    val segments = TimelineMath.normalizeAll(intervals, totalSeconds)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val clipColor = MaterialTheme.colorScheme.primary
    val greatColor = MaterialTheme.colorScheme.tertiary

    Box(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .drawBehind {
                drawRect(trackColor, size = Size(size.width, size.height))
                segments.forEach { seg ->
                    val x = seg.startFraction * size.width
                    val w = (seg.endFraction - seg.startFraction) * size.width
                    drawRect(
                        color = if (seg.isGreatBall) greatColor else clipColor,
                        topLeft = Offset(x, 0f),
                        size = Size(w, size.height),
                    )
                }
            }
    )
}

@Composable
private fun MatchTypeSelector(
    selected: MatchTypeUi,
    onChange: (MatchTypeUi) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(MatchTypeUi.SINGLES to "单打", MatchTypeUi.DOUBLES to "双打").forEach { (type, label) ->
            Button(
                onClick = { onChange(type) },
                colors = if (type == selected) {
                    ButtonDefaults.buttonColors()
                } else {
                    ButtonDefaults.outlinedButtonColors()
                },
            ) { Text(label) }
        }
    }
}

private fun progressText(progress: ClipProgress): String = when (progress) {
    is ClipProgress.Idle -> "准备中"
    is ClipProgress.Extracting -> "抽帧 ${progress.chunk + 1}/${progress.total}"
    is ClipProgress.Inferencing -> "分析 ${progress.chunk + 1}/${progress.total} · 帧 ${progress.frame}"
    is ClipProgress.Detecting -> "检测回合"
    is ClipProgress.Done -> "完成"
    is ClipProgress.Failed -> "失败：${progress.reason}"
    is ClipProgress.Canceled -> "已取消"
}

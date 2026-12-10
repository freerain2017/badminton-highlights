package com.badmintonclips.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.badmintonclips.domain.ClipInterval

/**
 * 裁剪完成后的独立结果页，四段式布局：
 * 成片 Hero 卡 → 统计摘要卡 → 时间轴分布 → 操作区。
 */
@Composable
fun ResultScreen(
    result: UiState.Result,
    outputPreview: VideoPreview?,
    onPlayVideo: (String) -> Unit = {},
    onNewClip: () -> Unit,
    onShare: () -> Unit,
    /** 为 null 时不显示「重新处理」（历史回看时源视频已清理，无法重跑）。 */
    onReprocess: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    MaterialTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("剪辑完成", style = MaterialTheme.typography.headlineMedium)

            // 成片 Hero 卡：第一视觉焦点，点击封面调系统播放器；保存失败时降级为提示文案。
            if (outputPreview != null) {
                Text("生成视频", style = MaterialTheme.typography.titleMedium)
                VideoInfoCard(outputPreview, coverTag = "outputVideoCover", coverLabel = "成片", onPlay = onPlayVideo)
            } else {
                // outputUri 存在说明成片已保存，此时只是元数据/封面还在读取，不能误报为保存失败。
                Text(
                    text = if (result.outputUri != null) "成片加载中…" else "成片未生成或保存失败",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            StatsCard(result)
            TimelineSection(result)
            ResultActions(
                canShare = result.outputUri != null,
                onNewClip = onNewClip,
                onShare = onShare,
                onReprocess = onReprocess,
                onBack = onBack,
            )
        }
    }
}

private data class StatUi(val key: String, val label: String, val value: String)

/** 统计摘要卡：片段数 / 保留时长 / 保留比例 / 精彩球，四格等宽一排。 */
@Composable
private fun StatsCard(result: UiState.Result) {
    val greatCount = result.intervals.count { it.isGreatBall }
    val clipped = TimelineMath.totalClippedSeconds(result.intervals)
    val stats = listOf(
        StatUi("resultStat_clips", "片段数", "${result.intervals.size} 段"),
        StatUi("resultStat_kept", "保留时长", TimelineMath.formatTime(clipped)),
        StatUi("resultStat_ratio", "保留比例", "${TimelineMath.keepPercent(clipped, result.totalDurationSeconds)}%"),
        StatUi("resultStat_great", "精彩球", if (greatCount > 0) "$greatCount 个" else "—"),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        stats.forEach { stat -> StatCell(stat, Modifier.weight(1f)) }
    }
}

@Composable
private fun StatCell(stat: StatUi, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.testTag(stat.key),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = stat.label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stat.value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 时间轴区：标题 + 总时长 + 分布条 + 颜色图例。 */
@Composable
private fun TimelineSection(result: UiState.Result) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "时间轴",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = TimelineMath.formatTime(result.totalDurationSeconds),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TimelineView(result.intervals, result.totalDurationSeconds)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendItem(MaterialTheme.colorScheme.primary, "保留片段")
            LegendItem(MaterialTheme.colorScheme.tertiary, "精彩球")
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 操作区：主按钮「再剪一个」，次级「分享成片 / 重新处理」，文本「返回主页」。 */
@Composable
private fun ResultActions(
    canShare: Boolean,
    onNewClip: () -> Unit,
    onShare: () -> Unit,
    onReprocess: (() -> Unit)?,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = onNewClip,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("resultPrimaryAction"),
        ) { Text("再剪一个") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onShare, enabled = canShare) { Text("分享成片") }
            if (onReprocess != null) {
                TextButton(onClick = onReprocess) { Text("重新处理") }
            }
        }
        TextButton(onClick = onBack) { Text("返回主页") }
    }
}

@Composable
private fun TimelineView(intervals: List<ClipInterval>, totalSeconds: Double) {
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

package com.badmintonclips.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.badmintonclips.domain.HistoryEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 历史记录列表页：展示每次处理结果的摘要，点击条目复用 ResultScreen 回看。
 */
@Composable
fun HistoryScreen(
    entries: List<HistoryEntry>,
    onOpenEntry: (HistoryEntry) -> Unit,
    onBack: () -> Unit,
) {
    MaterialTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("历史记录", style = MaterialTheme.typography.headlineMedium)

            if (entries.isEmpty()) {
                Text(
                    text = "暂无历史记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(entries) { entry ->
                        HistoryItemCard(entry, onClick = { onOpenEntry(entry) })
                    }
                }
            }

            TextButton(onClick = onBack) { Text("返回主页") }
        }
    }
}

@Composable
private fun HistoryItemCard(entry: HistoryEntry, onClick: () -> Unit) {
    val greatCount = entry.intervals.count { it.isGreatBall }
    val clipped = TimelineMath.totalClippedSeconds(entry.intervals)
    val timeText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(entry.createdAtMs))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("historyItem")
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = entry.sourceName.ifEmpty { "未命名视频" },
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
        )
        Text(
            text = timeText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("片段 ${entry.intervals.size} 段", style = MaterialTheme.typography.bodySmall)
            Text("保留 ${TimelineMath.formatTime(clipped)}", style = MaterialTheme.typography.bodySmall)
            if (greatCount > 0) {
                Text("精彩球 $greatCount 个", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (entry.outputUri == null) {
            Text(
                text = "成片未保存",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

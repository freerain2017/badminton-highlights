package com.badmintonclips.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawBehind
import com.badmintonclips.domain.VideoInfo

/**
 * 选中视频后的信息卡片：封面 + 文件名 + 基本信息（时长/分辨率/帧率/码率/大小）。
 *
 * 无障碍：封面带 contentDescription；信息项为「标签 + 值」成对文本，读屏按顺序朗读。
 * 对比度：标签用 onSurfaceVariant、值用 onSurface，均取自 Material3 语义色（浅色/深色自动适配）。
 */
@Composable
fun VideoInfoCard(
    preview: VideoPreview,
    modifier: Modifier = Modifier,
    /** 封面测试标签：原视频与成片卡片同屏时需要区分。 */
    coverTag: String = "videoCover",
    /** 封面左上角角标：原片/成片，帮助区分同屏的两张卡片。 */
    coverLabel: String = "原片",
    /** 点击封面播放；null 时不显示播放入口。 */
    onPlay: ((String) -> Unit)? = null,
) {
    val info = preview.info
    val playUri = preview.uri
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CoverImage(
            preview = preview,
            coverTag = coverTag,
            coverLabel = coverLabel,
            onPlay = if (playUri != null) onPlay else null,
        )
        Text(
            text = info.displayName,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        InfoGrid(info)
    }
}

@Composable
private fun CoverImage(
    preview: VideoPreview,
    coverTag: String,
    coverLabel: String,
    onPlay: ((String) -> Unit)?,
) {
    val info = preview.info
    val shape = RoundedCornerShape(12.dp)
    val playUri = preview.uri
    val clickable = onPlay != null && playUri != null
    val coverDescription = if (clickable) "播放${coverLabel}：${info.displayName}" else "视频封面：${info.displayName}"
    val playIconColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(COVER_HEIGHT.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .testTag(coverTag)
            .then(if (clickable) Modifier.clickable { onPlay!!(playUri!!) } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val cover = preview.cover
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = coverDescription,
                modifier = Modifier.fillMaxWidth().height(COVER_HEIGHT.dp),
                // 横屏用 Crop 铺满卡片（避免左右留白）；竖屏用 Fit 保留完整画面，不裁掉上下部分。
                contentScale = if (info.isPortrait) ContentScale.Fit else ContentScale.Crop,
            )
        } else {
            Text(
                text = "封面加载中…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (clickable) {
            // 左上角角标区分原片/成片。
            Text(
                text = coverLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
            // 中央播放按钮：半透明圆形 + 三角形，纯绘制无图标库依赖。
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                    .testTag("playButton_$coverTag")
                    .semantics { contentDescription = "播放" }
                    .drawBehind {
                        val triSize = size.minDimension * 0.42f
                        val left = (size.width - triSize) / 2f + triSize * 0.1f
                        val top = (size.height - triSize) / 2f
                        drawPath(
                            path = androidx.compose.ui.graphics.Path().apply {
                                moveTo(left, top)
                                lineTo(left + triSize, top + triSize / 2f)
                                lineTo(left, top + triSize)
                                close()
                            },
                            color = playIconColor,
                        )
                    },
            )
        }
    }
}

@Composable
private fun InfoGrid(info: VideoInfo) {
    // key 用于语义 tag，同时供仪表化测试断言三列排布。
    val items = listOf(
        InfoItem("duration", "时长", VideoInfoFormat.duration(info.durationSeconds)),
        InfoItem("resolution", "分辨率", VideoInfoFormat.resolution(info)),
        InfoItem("frameRate", "帧率", VideoInfoFormat.frameRate(info.frameRate)),
        InfoItem("bitrate", "码率", VideoInfoFormat.bitrate(info.bitrate)),
        InfoItem("size", "大小", VideoInfoFormat.size(info.sizeBytes)),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { item ->
                    InfoCell(item, Modifier.weight(1f))
                }
                // 末行不足 3 项时补齐占位，保持三列等宽对齐。
                repeat(3 - rowItems.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

private data class InfoItem(val key: String, val label: String, val value: String)

@Composable
private fun InfoCell(item: InfoItem, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.testTag("infoCell_${item.key}"),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = item.value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 封面固定高度，避免竖屏/横屏视频导致主页布局跳动。 */
private const val COVER_HEIGHT = 140

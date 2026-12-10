package com.badmintonclips.ui

import androidx.compose.ui.graphics.ImageBitmap
import com.badmintonclips.domain.VideoInfo

/** 主页展示用的视频预览：基本信息 + 封面帧（封面可能尚未加载完成）。 */
data class VideoPreview(
    val info: VideoInfo,
    val cover: ImageBitmap?,
    /** 可播放的视频 URI（输入为 SAF content://，输出为 MediaStore URI）；null 表示不可播放。 */
    val uri: String? = null,
)

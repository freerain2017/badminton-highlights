package com.badmintonclips.data

import com.badmintonclips.domain.ExtractedFrame
import com.badmintonclips.domain.VideoChunk
import java.io.File

/**
 * data 层抽帧接口：需要真实文件路径与输出目录。
 * domain.FrameExtractor 是纯逻辑契约，两者通过适配器衔接。
 */
interface FrameExtractorAdapter {
    fun extract(
        sourcePath: String,
        chunk: VideoChunk,
        fps: Int,
        outputDir: File,
        onFrame: (ExtractedFrame) -> Unit = {},
    ): List<ExtractedFrame>
}

package com.badmintonclips.data

import com.badmintonclips.domain.ExtractedFrame
import com.badmintonclips.domain.FrameExtractor
import com.badmintonclips.domain.VideoChunk
import java.io.File

/** 把 domain.FrameExtractor 契约桥接到需要真实路径的 MediaCodec 实现。 */
class FrameExtractorBridge(
    private val adapter: FrameExtractorAdapter,
    private val workDir: File,
) : FrameExtractor {
    var sourcePath: String = ""

    override fun extract(
        chunk: VideoChunk,
        fps: Int,
        onFrame: (ExtractedFrame) -> Unit,
    ): List<ExtractedFrame> {
        val outputDir = File(workDir, "chunk_${chunk.index}")
        return adapter.extract(sourcePath, chunk, fps, outputDir, onFrame)
    }
}

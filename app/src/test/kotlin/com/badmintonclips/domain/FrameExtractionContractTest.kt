package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * FrameExtractor 的接口契约：抽取的帧数量与时间戳必须与 FrameTimeline 一致。
 * 用 Fake 驱动，确保领域逻辑不依赖具体抽帧实现。
 */
class FrameExtractionContractTest {

    @Test
    fun `given 120s chunk at 6fps when fake extracts then 720 frames with matching timestamps`() {
        val chunk = VideoChunkPlanner.plan(120.0).single()
        val extractor = FakeFrameExtractor()
        val frames = extractor.extract(chunk, fps = 6)

        val expected = FrameTimeline.timestamps(chunk, 6)
        assertThat(frames).hasSize(expected.size)
        assertThat(frames.map { it.timestampSeconds }).isEqualTo(expected)
        assertThat(extractor.calls).containsExactly(chunk)
    }

    @Test
    fun `given partial tail chunk when fake extracts then frame count is ceil`() {
        val chunk = VideoChunkPlanner.plan(121.0)[1]
        val frames = FakeFrameExtractor().extract(chunk, fps = 6)

        assertThat(frames).hasSize(6)
        assertThat(frames.first().timestampSeconds).isEqualTo(120.0)
        assertThat(frames.last().timestampSeconds).isWithin(1e-9).of(120.0 + 5.0 / 6.0)
    }
}

class FakeFrameExtractor : FrameExtractor {
    val calls = mutableListOf<VideoChunk>()

    override fun extract(
        chunk: VideoChunk,
        fps: Int,
        onFrame: (ExtractedFrame) -> Unit,
    ): List<ExtractedFrame> {
        calls.add(chunk)
        return FrameTimeline.timestamps(chunk, fps).mapIndexed { index, seconds ->
            ExtractedFrame(index = index, timestampSeconds = seconds, filePath = "/tmp/f_$index.jpg")
        }.also { it.forEach(onFrame) }
    }
}

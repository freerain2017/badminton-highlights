package com.badmintonclips.data

import com.badmintonclips.domain.ExtractedFrame
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** 并行编码完成回收：乱序完成也必须按帧序号连续吐出。 */
class OrderedFrameCompletionTest {

    @Test
    fun `given out-of-order completion when drain then emits contiguous frames in order`() {
        val completion = OrderedFrameCompletion()
        completion.addCompleted(frame(1))
        completion.addCompleted(frame(2))

        assertThat(completion.drainReady()).isEmpty()

        completion.addCompleted(frame(0))

        assertThat(completion.drainReady().map { it.index }).containsExactly(0, 1, 2).inOrder()
    }

    @Test
    fun `given drained completion when drain again then nothing is emitted`() {
        val completion = OrderedFrameCompletion()
        completion.addCompleted(frame(0))

        assertThat(completion.drainReady()).hasSize(1)
        assertThat(completion.drainReady()).isEmpty()
    }

    private fun frame(index: Int) = ExtractedFrame(
        index = index,
        timestampSeconds = index.toDouble(),
        filePath = "/tmp/frame_$index.jpg",
    )
}

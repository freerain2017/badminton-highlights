package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 移植 auto_clipper.py: predict_video_action_points_internal_v2 的 120s 分块循环：
 *   current_time = 0; while current_time < duration: next = min(current+120, duration)
 */
class VideoChunkPlannerTest {

    @Test
    fun `given zero duration when plan then no chunks`() {
        assertThat(VideoChunkPlanner.plan(0.0)).isEmpty()
    }

    @Test
    fun `given 60 seconds when plan then one partial chunk`() {
        val chunks = VideoChunkPlanner.plan(60.0)

        assertThat(chunks).hasSize(1)
        assertThat(chunks[0].index).isEqualTo(0)
        assertThat(chunks[0].startSeconds).isEqualTo(0.0)
        assertThat(chunks[0].endSeconds).isEqualTo(60.0)
    }

    @Test
    fun `given exact 120 seconds when plan then one full chunk`() {
        val chunks = VideoChunkPlanner.plan(120.0)

        assertThat(chunks).hasSize(1)
        assertThat(chunks[0].startSeconds).isEqualTo(0.0)
        assertThat(chunks[0].endSeconds).isEqualTo(120.0)
    }

    @Test
    fun `given 121 seconds when plan then two chunks with partial tail`() {
        val chunks = VideoChunkPlanner.plan(121.0)

        assertThat(chunks).hasSize(2)
        assertThat(chunks[0].startSeconds).isEqualTo(0.0)
        assertThat(chunks[0].endSeconds).isEqualTo(120.0)
        assertThat(chunks[1].index).isEqualTo(1)
        assertThat(chunks[1].startSeconds).isEqualTo(120.0)
        assertThat(chunks[1].endSeconds).isEqualTo(121.0)
    }

    @Test
    fun `given 240 seconds when plan then two full chunks`() {
        val chunks = VideoChunkPlanner.plan(240.0)

        assertThat(chunks).hasSize(2)
        assertThat(chunks[1].endSeconds).isEqualTo(240.0)
    }

    @Test
    fun `given custom chunk size when plan then respect it`() {
        val chunks = VideoChunkPlanner.plan(50.0, chunkSeconds = 20.0)

        assertThat(chunks).hasSize(3)
        assertThat(chunks.map { it.endSeconds }).containsExactly(20.0, 40.0, 50.0).inOrder()
    }

    @Test
    fun `given 120 second chunk at 6fps when timestamps then 720 frames`() {
        val chunk = VideoChunkPlanner.plan(120.0).single()

        val timestamps = FrameTimeline.timestamps(chunk, fps = 6)

        assertThat(timestamps).hasSize(720)
        assertThat(timestamps.first()).isEqualTo(0.0)
        assertThat(timestamps.last()).isWithin(1e-9).of(719.0 / 6.0)
    }

    @Test
    fun `given second chunk at 6fps when timestamps then offset by 120 seconds`() {
        val chunk = VideoChunkPlanner.plan(121.0)[1]

        val timestamps = FrameTimeline.timestamps(chunk, fps = 6)

        assertThat(timestamps).hasSize(6)
        assertThat(timestamps.first()).isEqualTo(120.0)
        assertThat(timestamps[1]).isWithin(1e-9).of(120.0 + 1.0 / 6.0)
    }
}

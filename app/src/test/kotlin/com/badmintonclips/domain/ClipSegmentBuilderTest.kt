package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 移植 auto_clipper.py:_clip_videos_to_dir_without_fire_ball 的区间构建规则：
 *   start = max(max(playStart - header, 0), lastEnd)
 *   if start - lastEnd < 0.5: start += 0.5
 *   end = playEnd + tail
 *   if end < lastEnd: skip
 *   if end - start >= minDuration: 保留
 */
class ClipSegmentBuilderTest {

    private val builder = ClipSegmentBuilder()
    private fun config(
        header: Double = 1.0,
        tail: Double = 1.0,
        minDuration: Double = 2.0,
        greatMinDuration: Double = 10.0,
        greatEnabled: Boolean = false,
    ) = ClipConfig(
        reserveHeaderSeconds = header,
        reserveTailSeconds = tail,
        minimumDurationSingleRound = minDuration,
        minimumDurationGreatBall = greatMinDuration,
        greatBallEditing = greatEnabled,
    )

    private fun round(start: Double, end: Double) =
        SegmentInfo(ActionType.PLAY_BALL, start, end)

    @Test
    fun `given single round when build then header and tail reserved`() {
        val intervals = builder.build(listOf(round(10.0, 12.0)), config(header = 1.0, tail = 2.0))

        assertThat(intervals).hasSize(1)
        assertThat(intervals[0].startSeconds).isEqualTo(9.0)
        assertThat(intervals[0].endSeconds).isEqualTo(14.0)
    }

    @Test
    fun `given round near zero when build then start clamped but keeps 0_5 gap`() {
        // start = max(max(0.2 - 1.0, 0), 0) = 0；0 - 0 < 0.5 → start = 0.5
        val intervals = builder.build(listOf(round(0.2, 3.0)), config(header = 1.0, tail = 0.0))

        assertThat(intervals).hasSize(1)
        assertThat(intervals[0].startSeconds).isEqualTo(0.5)
        assertThat(intervals[0].endSeconds).isEqualTo(3.0)
    }

    @Test
    fun `given adjacent rounds when build then second start pushed 0_5 past first end`() {
        val intervals = builder.build(
            listOf(round(10.0, 12.0), round(12.5, 15.0)),
            config(header = 0.0, tail = 1.0),
        )

        assertThat(intervals).hasSize(2)
        // 第一段: start=10, end=13
        assertThat(intervals[0].startSeconds).isEqualTo(10.0)
        assertThat(intervals[0].endSeconds).isEqualTo(13.0)
        // 第二段: start=max(max(12.5,0),13)=13；13-13<0.5 → 13.5；end=16
        assertThat(intervals[1].startSeconds).isEqualTo(13.5)
        assertThat(intervals[1].endSeconds).isEqualTo(16.0)
    }

    @Test
    fun `given round fully covered by previous when build then skipped`() {
        val intervals = builder.build(
            listOf(round(10.0, 20.0), round(12.0, 14.0)),
            config(header = 1.0, tail = 2.0),
        )

        // 第一段 end=22；第二段 end=16 < lastEnd=22 → 跳过
        assertThat(intervals).hasSize(1)
        assertThat(intervals[0].endSeconds).isEqualTo(22.0)
    }

    @Test
    fun `given round shorter than minimum when build then excluded`() {
        val intervals = builder.build(
            listOf(round(10.0, 10.5)),
            config(header = 0.0, tail = 0.0, minDuration = 2.0),
        )

        assertThat(intervals).isEmpty()
    }

    @Test
    fun `given great editing enabled when build then long rounds flagged`() {
        val intervals = builder.build(
            listOf(round(10.0, 30.0), round(50.0, 55.0)),
            config(header = 0.0, tail = 0.0, minDuration = 2.0, greatMinDuration = 10.0, greatEnabled = true),
        )

        assertThat(intervals).hasSize(2)
        assertThat(intervals[0].isGreatBall).isTrue()
        assertThat(intervals[1].isGreatBall).isFalse()
    }

    @Test
    fun `given great editing disabled when build then no great flags`() {
        val intervals = builder.build(
            listOf(round(10.0, 30.0)),
            config(header = 0.0, tail = 0.0, greatMinDuration = 10.0, greatEnabled = false),
        )

        assertThat(intervals.single().isGreatBall).isFalse()
    }

    @Test
    fun `given empty rounds when build then empty`() {
        assertThat(builder.build(emptyList(), config())).isEmpty()
    }
}

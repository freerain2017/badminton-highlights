package com.badmintonclips.ui

import com.badmintonclips.domain.ClipInterval
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** 时间轴绘制的纯逻辑：区间归一化到 0..1，时间标签格式化。 */
class TimelineMathTest {

    @Test
    fun `given interval when normalize then fraction of total duration`() {
        val interval = ClipInterval(30.0, 60.0, false)

        val segment = TimelineMath.normalize(interval, totalSeconds = 120.0)

        assertThat(segment.startFraction).isWithin(1e-6f).of(0.25f)
        assertThat(segment.endFraction).isWithin(1e-6f).of(0.5f)
    }

    @Test
    fun `given intervals when normalize then all fractions in range`() {
        val intervals = listOf(
            ClipInterval(0.0, 10.0, false),
            ClipInterval(110.0, 120.0, true),
        )

        val segments = TimelineMath.normalizeAll(intervals, totalSeconds = 120.0)

        assertThat(segments).hasSize(2)
        segments.forEach {
            assertThat(it.startFraction.toDouble()).isAtLeast(0.0)
            assertThat(it.endFraction.toDouble()).isAtMost(1.0)
        }
    }

    @Test
    fun `given zero total when normalize then empty`() {
        assertThat(TimelineMath.normalizeAll(listOf(ClipInterval(0.0, 1.0, false)), 0.0)).isEmpty()
    }

    @Test
    fun `given seconds when format then mm colon ss`() {
        assertThat(TimelineMath.formatTime(0.0)).isEqualTo("00:00")
        assertThat(TimelineMath.formatTime(65.5)).isEqualTo("01:05")
        assertThat(TimelineMath.formatTime(3661.0)).isEqualTo("61:01")
    }

    @Test
    fun `given intervals when summary then total clipped seconds`() {
        val intervals = listOf(
            ClipInterval(0.0, 10.0, false),
            ClipInterval(20.0, 35.0, true),
        )

        assertThat(TimelineMath.totalClippedSeconds(intervals)).isEqualTo(25.0)
    }

    @Test
    fun `given clipped and total when keep percent then rounded ratio`() {
        assertThat(TimelineMath.keepPercent(25.0, 60.0)).isEqualTo(42)
        assertThat(TimelineMath.keepPercent(30.0, 60.0)).isEqualTo(50)
        assertThat(TimelineMath.keepPercent(1.0, 3.0)).isEqualTo(33)
    }

    @Test
    fun `given invalid total when keep percent then zero`() {
        assertThat(TimelineMath.keepPercent(10.0, 0.0)).isEqualTo(0)
        assertThat(TimelineMath.keepPercent(10.0, -5.0)).isEqualTo(0)
    }

    @Test
    fun `given out of range ratio when keep percent then clamped`() {
        assertThat(TimelineMath.keepPercent(70.0, 60.0)).isEqualTo(100)
        assertThat(TimelineMath.keepPercent(-1.0, 60.0)).isEqualTo(0)
    }
}

package com.badmintonclips.ui

import com.badmintonclips.domain.ClipInterval

data class TimelineSegment(
    val startFraction: Float,
    val endFraction: Float,
    val isGreatBall: Boolean,
)

/** 时间轴绘制的纯逻辑，可在 JVM 上测试。 */
object TimelineMath {
    fun normalize(interval: ClipInterval, totalSeconds: Double): TimelineSegment {
        if (totalSeconds <= 0.0) return TimelineSegment(0f, 0f, interval.isGreatBall)
        return TimelineSegment(
            startFraction = (interval.startSeconds / totalSeconds).coerceIn(0.0, 1.0).toFloat(),
            endFraction = (interval.endSeconds / totalSeconds).coerceIn(0.0, 1.0).toFloat(),
            isGreatBall = interval.isGreatBall,
        )
    }

    fun normalizeAll(intervals: List<ClipInterval>, totalSeconds: Double): List<TimelineSegment> =
        if (totalSeconds <= 0.0) emptyList() else intervals.map { normalize(it, totalSeconds) }

    fun formatTime(seconds: Double): String {
        val total = seconds.toInt().coerceAtLeast(0)
        val minutes = total / 60
        val secs = total % 60
        return "%02d:%02d".format(minutes, secs)
    }

    fun totalClippedSeconds(intervals: List<ClipInterval>): Double =
        intervals.sumOf { it.durationSeconds }
}

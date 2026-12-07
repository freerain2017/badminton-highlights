package com.badmintonclips.domain

data class ClipInterval(
    val startSeconds: Double,
    val endSeconds: Double,
    val isGreatBall: Boolean,
) {
    val durationSeconds: Double get() = endSeconds - startSeconds
}

/**
 * 把检测到的回合片段转为最终剪辑区间，逐行移植
 * auto_clipper.py:_clip_videos_to_dir_without_fire_ball 的区间规则。
 */
class ClipSegmentBuilder {
    fun build(segments: List<SegmentInfo>, config: ClipConfig): List<ClipInterval> {
        val intervals = mutableListOf<ClipInterval>()
        var lastEnd = 0.0

        segments.forEach { segment ->
            var start = maxOf(maxOf(segment.startSeconds - config.reserveHeaderSeconds, 0.0), lastEnd)
            if (start - lastEnd < 0.5) start += 0.5

            val end = segment.endSeconds + config.reserveTailSeconds
            if (end < lastEnd) return@forEach

            val duration = end - start
            if (duration >= config.minimumDurationSingleRound) {
                val isGreat = config.greatBallEditing && duration >= config.minimumDurationGreatBall
                intervals.add(ClipInterval(start, end, isGreat))
            }
            lastEnd = end
        }

        return intervals
    }
}

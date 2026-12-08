package com.badmintonclips.domain

/**
 * 移植自 action_segment_detector.py:_detect_continuous_classifier。
 * 在 2 秒滑窗内累计 >= 6 个 PLAY_BALL 点即判为一个回合。
 * 对齐 huji-algorithm BadmintonActionSegmentDetector 的 SegmentDetectorConfig(2.0, 6)。
 */
class BadmintonSegmentDetector(
    private val intervalSeconds: Double = 2.0,
    private val windowCount: Int = 6,
) {
    fun detect(points: List<PredictedFrameInfo>): List<SegmentInfo> {
        val playPoints = points
            .filter { it.actionType == ActionType.PLAY_BALL }
            .sortedBy { it.seconds }

        val segments = mutableListOf<SegmentInfo>()
        var start = 0

        while (start < playPoints.size) {
            var end = start
            while (
                end < playPoints.size &&
                playPoints[end].seconds - playPoints[start].seconds <= intervalSeconds
            ) {
                end++
            }

            val count = end - start
            if (count >= windowCount) {
                segments.add(
                    SegmentInfo(
                        actionType = ActionType.PLAY_BALL,
                        startSeconds = playPoints[start].seconds,
                        endSeconds = playPoints[end - 1].seconds,
                    )
                )
                start = end
            } else {
                start++
            }
        }

        return segments
    }
}

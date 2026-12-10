// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android/Kotlin。见根目录 NOTICE。
package com.badmintonclips.domain

/**
 * 移植自 action_segment_detector.py:_detect_continuous_classifier。
 * 在 2 秒滑动窗口内累计 >= 6 个 PLAY_BALL 点即判为一个回合；窗口随时间向前滑动，
 * 因此单个回合可以长于 2 秒，而不是被锚在起点、每段最长 2 秒。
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
        val window = ArrayDeque<PredictedFrameInfo>()
        var start = 0
        var end = 0

        while (end < playPoints.size) {
            window.addLast(playPoints[end])
            while (window.isNotEmpty() && window.last().seconds - window.first().seconds > intervalSeconds) {
                window.removeFirst()
                start++
            }

            if (window.size >= windowCount) {
                var maxEnd = end
                while (maxEnd + 1 < playPoints.size) {
                    window.addLast(playPoints[maxEnd + 1])
                    while (window.isNotEmpty() && window.last().seconds - window.first().seconds > intervalSeconds) {
                        window.removeFirst()
                    }
                    if (window.size >= windowCount) {
                        maxEnd++
                    } else {
                        break
                    }
                }

                segments.add(
                    SegmentInfo(
                        actionType = ActionType.PLAY_BALL,
                        startSeconds = playPoints[start].seconds,
                        endSeconds = playPoints[maxEnd].seconds,
                    )
                )
                end = maxEnd + 1
                start = end
                window.clear()
            } else {
                end++
            }
        }

        return segments
    }
}

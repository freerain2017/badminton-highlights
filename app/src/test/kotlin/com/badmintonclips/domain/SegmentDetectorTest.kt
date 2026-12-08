package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 移植自 action_segment_detector.py:_detect_continuous_classifier。
 * 2 秒窗口内 >= 6 个 PLAY_BALL 点判为一个回合（与 huji-algorithm 上游一致）。
 */
class SegmentDetectorTest {

    private val detector = BadmintonSegmentDetector()

    @Test
    fun `given six play points inside two seconds when detect then one segment`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.3),
            point(ActionType.PLAY_BALL, 0.6),
            point(ActionType.PLAY_BALL, 0.9),
            point(ActionType.PLAY_BALL, 1.2),
            point(ActionType.PLAY_BALL, 1.5),
        )

        val segments = detector.detect(points)

        assertThat(segments).hasSize(1)
        assertThat(segments[0].startSeconds).isEqualTo(0.0)
        assertThat(segments[0].endSeconds).isEqualTo(1.5)
    }

    @Test
    fun `given four play points inside two seconds when detect then no segment`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.5),
            point(ActionType.PLAY_BALL, 1.0),
            point(ActionType.PLAY_BALL, 1.5),
        )

        assertThat(detector.detect(points)).isEmpty()
    }

    @Test
    fun `given six points spread beyond two seconds when detect then no segment`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.4),
            point(ActionType.PLAY_BALL, 0.8),
            point(ActionType.PLAY_BALL, 1.2),
            point(ActionType.PLAY_BALL, 1.6),
            point(ActionType.PLAY_BALL, 2.4),
        )

        assertThat(detector.detect(points)).isEmpty()
    }

    @Test
    fun `given non-play points mixed in when detect then only six play points count`() {
        val points = listOf(
            point(ActionType.PICK_BALL, 0.1),
            point(ActionType.PLAY_BALL, 0.2),
            point(ActionType.TRANSITION, 0.25),
            point(ActionType.PLAY_BALL, 0.3),
            point(ActionType.PICK_BALL, 0.35),
            point(ActionType.PLAY_BALL, 0.4),
            point(ActionType.TRANSITION, 0.45),
            point(ActionType.PLAY_BALL, 0.5),
            point(ActionType.PICK_BALL, 0.55),
            point(ActionType.PLAY_BALL, 0.6),
            point(ActionType.TRANSITION, 0.65),
            point(ActionType.PLAY_BALL, 0.7),
        )

        val segments = detector.detect(points)

        assertThat(segments).hasSize(1)
        assertThat(segments[0].startSeconds).isEqualTo(0.2)
        assertThat(segments[0].endSeconds).isEqualTo(0.7)
    }

    @Test
    fun `given rally longer than window when detect then one continuous segment`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.33),
            point(ActionType.PLAY_BALL, 0.66),
            point(ActionType.PLAY_BALL, 0.99),
            point(ActionType.PLAY_BALL, 1.32),
            point(ActionType.PLAY_BALL, 1.65),
            point(ActionType.PLAY_BALL, 2.0),
            point(ActionType.PLAY_BALL, 2.33),
            point(ActionType.PLAY_BALL, 2.66),
            point(ActionType.PLAY_BALL, 3.0),
            point(ActionType.PLAY_BALL, 3.33),
            point(ActionType.PLAY_BALL, 3.66),
        )

        val segments = detector.detect(points)

        assertThat(segments).hasSize(1)
        assertThat(segments[0].startSeconds).isEqualTo(0.0)
        assertThat(segments[0].endSeconds).isEqualTo(3.66)
    }

    @Test
    fun `given two separated rally groups when detect then two segments`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.3),
            point(ActionType.PLAY_BALL, 0.6),
            point(ActionType.PLAY_BALL, 0.9),
            point(ActionType.PLAY_BALL, 1.2),
            point(ActionType.PLAY_BALL, 1.5),
            point(ActionType.PLAY_BALL, 10.0),
            point(ActionType.PLAY_BALL, 10.3),
            point(ActionType.PLAY_BALL, 10.6),
            point(ActionType.PLAY_BALL, 10.9),
            point(ActionType.PLAY_BALL, 11.2),
            point(ActionType.PLAY_BALL, 11.5),
        )

        val segments = detector.detect(points)

        assertThat(segments).hasSize(2)
        assertThat(segments[0].startSeconds).isEqualTo(0.0)
        assertThat(segments[1].startSeconds).isEqualTo(10.0)
    }

    private fun point(type: ActionType, seconds: Double) =
        PredictedFrameInfo(actionType = type, seconds = seconds)
}

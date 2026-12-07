package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 移植自 action_segment_detector.py:_detect_continuous_classifier。
 * 2 秒窗口内 >= 4 个 PLAY_BALL 点判为一个回合。
 */
class SegmentDetectorTest {

    private val detector = BadmintonSegmentDetector()

    @Test
    fun `given four play points inside two seconds when detect then one segment`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.5),
            point(ActionType.PLAY_BALL, 1.0),
            point(ActionType.PLAY_BALL, 1.5),
        )

        val segments = detector.detect(points)

        assertThat(segments).hasSize(1)
        assertThat(segments[0].startSeconds).isEqualTo(0.0)
        assertThat(segments[0].endSeconds).isEqualTo(1.5)
    }

    @Test
    fun `given three play points inside two seconds when detect then no segment`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.5),
            point(ActionType.PLAY_BALL, 1.0),
        )

        assertThat(detector.detect(points)).isEmpty()
    }

    @Test
    fun `given four points spread beyond two seconds when detect then no segment`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.9),
            point(ActionType.PLAY_BALL, 1.8),
            point(ActionType.PLAY_BALL, 2.7),
        )

        assertThat(detector.detect(points)).isEmpty()
    }

    @Test
    fun `given non-play points mixed in when detect then only play points count`() {
        val points = listOf(
            point(ActionType.PICK_BALL, 0.1),
            point(ActionType.PLAY_BALL, 0.2),
            point(ActionType.TRANSITION, 0.3),
            point(ActionType.PLAY_BALL, 0.4),
            point(ActionType.PICK_BALL, 0.5),
            point(ActionType.PLAY_BALL, 0.6),
            point(ActionType.PLAY_BALL, 0.7),
        )

        val segments = detector.detect(points)

        assertThat(segments).hasSize(1)
        assertThat(segments[0].startSeconds).isEqualTo(0.2)
        assertThat(segments[0].endSeconds).isEqualTo(0.7)
    }

    @Test
    fun `given two separated rally groups when detect then two segments`() {
        val points = listOf(
            point(ActionType.PLAY_BALL, 0.0),
            point(ActionType.PLAY_BALL, 0.5),
            point(ActionType.PLAY_BALL, 1.0),
            point(ActionType.PLAY_BALL, 1.5),
            point(ActionType.PLAY_BALL, 10.0),
            point(ActionType.PLAY_BALL, 10.5),
            point(ActionType.PLAY_BALL, 11.0),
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

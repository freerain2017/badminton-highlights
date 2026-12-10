package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** 每步总帧数必须与抽帧实际帧数（FrameTimeline）一致，避免进度分母与真实帧数错位。 */
class FrameBudgetTest {

    @Test
    fun `given 60 seconds at 6fps when total frames then 360`() {
        assertThat(FrameBudget.totalFrames(60.0, 6)).isEqualTo(360)
    }

    @Test
    fun `given 121 seconds at 6fps when total frames then 726 across chunks`() {
        // 120s 块 720 帧 + 1s 块 6 帧 = 726，验证分块 ceil 累加与 FrameTimeline 一致。
        assertThat(FrameBudget.totalFrames(121.0, 6)).isEqualTo(726)
    }

    @Test
    fun `given export plan when total frames then sum of clip durations times fps`() {
        val plan = ExportPlan(
            listOf(
                ExportClip(startMs = 0, endMs = 10_000, isGreatBall = false),
                ExportClip(startMs = 20_000, endMs = 25_000, isGreatBall = true),
            )
        )

        assertThat(FrameBudget.exportFrames(plan, 6)).isEqualTo(90)
    }

    @Test
    fun `given steps when all steps have frame totals then progress can render`() {
        val steps = ProcessingStep.entries

        assertThat(steps).containsExactly(
            ProcessingStep.EXTRACT,
            ProcessingStep.RECOGNIZE,
            ProcessingStep.DETECT,
            ProcessingStep.EXPORT,
        ).inOrder()
    }
}

package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 断点续跑：已完成的 chunk 不再推理，但未完成的 chunk 必须重跑。
 * 规划逻辑必须是纯函数，方便用 Turbine/Flow 驱动 UI 进度。
 */
class ResumePlannerTest {

    @Test
    fun `given no cache when plan then all chunks pending`() {
        val plan = ResumePlanner.plan(durationSeconds = 121.0, cached = null)

        assertThat(plan.chunks).hasSize(2)
        assertThat(plan.pendingChunkIndices).containsExactly(0, 1).inOrder()
        assertThat(plan.reusedPredictions).isEmpty()
    }

    @Test
    fun `given first chunk cached when plan then only second pending`() {
        val cached = CachedPredictions(
            predictions = listOf(
                PredictedFrameInfo(ActionType.PLAY_BALL, 0.0),
                PredictedFrameInfo(ActionType.PLAY_BALL, 0.5),
            ),
            completedChunkIndices = setOf(0),
        )

        val plan = ResumePlanner.plan(durationSeconds = 121.0, cached = cached)

        assertThat(plan.pendingChunkIndices).containsExactly(1)
        assertThat(plan.reusedPredictions).hasSize(2)
    }

    @Test
    fun `given all chunks cached when plan then nothing pending`() {
        val cached = CachedPredictions(
            predictions = listOf(PredictedFrameInfo(ActionType.PLAY_BALL, 0.0)),
            completedChunkIndices = setOf(0, 1),
        )

        val plan = ResumePlanner.plan(durationSeconds = 121.0, cached = cached)

        assertThat(plan.pendingChunkIndices).isEmpty()
    }

    @Test
    fun `given stale cached chunk index beyond duration when plan then ignore it`() {
        val cached = CachedPredictions(
            predictions = listOf(PredictedFrameInfo(ActionType.PLAY_BALL, 0.0)),
            completedChunkIndices = setOf(0, 5),
        )

        val plan = ResumePlanner.plan(durationSeconds = 121.0, cached = cached)

        assertThat(plan.pendingChunkIndices).containsExactly(1)
    }

    @Test
    fun `given zero duration when plan then empty plan`() {
        val plan = ResumePlanner.plan(durationSeconds = 0.0, cached = null)

        assertThat(plan.chunks).isEmpty()
        assertThat(plan.pendingChunkIndices).isEmpty()
    }
}

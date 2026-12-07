package com.badmintonclips.worker

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** Coordinator 在 Service 与 Activity 之间共享同一个 runner 与状态。 */
class ClipJobCoordinatorTest {

    @Test
    fun `given fresh coordinator when created then idle state`() {
        val coordinator = ClipJobCoordinator()

        assertThat(coordinator.state.value).isEqualTo(com.badmintonclips.ui.UiState.Idle)
    }

    @Test
    fun `given runner set when get then same instance returned`() {
        val coordinator = ClipJobCoordinator()
        val runner = object : JobRunner {
            override suspend fun run(videoPath: String, matchType: com.badmintonclips.domain.MatchType) = Unit
            override fun cancel() = Unit
        }

        coordinator.runner = runner

        assertThat(coordinator.runner).isSameInstanceAs(runner)
    }
}

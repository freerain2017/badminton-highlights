package com.badmintonclips.worker

import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.ui.UiState
import com.badmintonclips.ui.frameText
import com.badmintonclips.ui.stepsFrom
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

    @Test
    fun `given progress updates when state updated then step memory accumulates`() {
        val coordinator = ClipJobCoordinator()

        coordinator.updateState(
            UiState.Processing(
                ClipProgress.Extracting(chunk = 0, total = 2, currentFrame = 180, totalFrames = 360)
            )
        )
        coordinator.updateState(
            UiState.Processing(
                ClipProgress.Inferencing(chunk = 0, total = 2, currentFrame = 150, totalFrames = 360)
            )
        )

        // 页面不可见时进度仍持续累计：历史记录往返后抽帧不回退到 0。
        val memory = coordinator.stepMemory.value
        assertThat(memory.extractedFrames).isEqualTo(180)
        assertThat(memory.inferredFrames).isEqualTo(150)
        assertThat(memory.totalFrames).isEqualTo(360)
    }

    @Test
    fun `given detecting skipped by conflation when exporting then detect points kept`() {
        val coordinator = ClipJobCoordinator()

        // 检测回合是瞬时状态，UI 的 StateFlow 合并可能只收到 Exporting；
        // 累计逻辑在 Coordinator 内部完成，预测点数仍必须保留。
        coordinator.updateState(UiState.Processing(ClipProgress.Detecting(totalFrames = 360)))
        val exporting = ClipProgress.Exporting(currentFrame = 0, totalFrames = 90)
        coordinator.updateState(UiState.Processing(exporting))

        assertThat(coordinator.stepMemory.value.detectPoints).isEqualTo(360)
        assertThat(stepsFrom(exporting, coordinator.stepMemory.value)[2].frameText())
            .isEqualTo("360 帧预测点")
    }

    @Test
    fun `given accumulated memory when new run resets then memory cleared`() {
        val coordinator = ClipJobCoordinator()
        coordinator.updateState(
            UiState.Processing(
                ClipProgress.Extracting(chunk = 0, total = 1, currentFrame = 360, totalFrames = 360)
            )
        )

        coordinator.resetStepMemory()

        assertThat(coordinator.stepMemory.value).isEqualTo(com.badmintonclips.ui.StepMemory())
    }
}

package com.badmintonclips.ui

import com.badmintonclips.domain.ClipProgress
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** 步骤投影纯逻辑：验证四步状态随进度正确切换。 */
class ProcessingStepsTest {

    @Test
    fun `given extracting when steps then first step active and others pending`() {
        val steps = stepsFrom(
            ClipProgress.Extracting(chunk = 0, total = 1, currentFrame = 10, totalFrames = 100)
        )

        assertThat(steps).hasSize(4)
        assertThat(steps[0].visual).isEqualTo(StepVisual.ACTIVE)
        assertThat(steps[0].current).isEqualTo(10)
        assertThat(steps[0].total).isEqualTo(100)
        assertThat(steps.drop(1).map { it.visual }).containsExactly(
            StepVisual.PENDING, StepVisual.PENDING, StepVisual.PENDING
        ).inOrder()
    }

    @Test
    fun `given inferencing when steps then extract done and recognize active`() {
        val steps = stepsFrom(
            ClipProgress.Inferencing(chunk = 0, total = 1, currentFrame = 30, totalFrames = 100)
        )

        assertThat(steps[0].visual).isEqualTo(StepVisual.DONE)
        assertThat(steps[1].visual).isEqualTo(StepVisual.ACTIVE)
        assertThat(steps[1].current).isEqualTo(30)
    }

    @Test
    fun `given detecting when steps then detect done and export pending`() {
        val steps = stepsFrom(ClipProgress.Detecting(totalFrames = 100))

        assertThat(steps[2].visual).isEqualTo(StepVisual.DONE)
        assertThat(steps[2].total).isEqualTo(100)
        assertThat(steps[3].visual).isEqualTo(StepVisual.PENDING)
    }

    @Test
    fun `given exporting when steps then only export active`() {
        val steps = stepsFrom(ClipProgress.Exporting(currentFrame = 45, totalFrames = 90))

        assertThat(steps.take(3).map { it.visual }).containsExactly(
            StepVisual.DONE, StepVisual.DONE, StepVisual.DONE
        ).inOrder()
        assertThat(steps[3].visual).isEqualTo(StepVisual.ACTIVE)
        assertThat(steps[3].current).isEqualTo(45)
    }

    @Test
    fun `given second chunk extracting when steps then recognize stays active`() {
        val memory = StepMemory()
            .observe(ClipProgress.Extracting(chunk = 0, total = 2, currentFrame = 180, totalFrames = 360))
            .observe(ClipProgress.Inferencing(chunk = 0, total = 2, currentFrame = 150, totalFrames = 360))

        val steps = stepsFrom(
            ClipProgress.Extracting(chunk = 1, total = 2, currentFrame = 200, totalFrames = 360),
            memory,
        )

        assertThat(steps[0].visual).isEqualTo(StepVisual.ACTIVE)
        assertThat(steps[0].current).isEqualTo(200)
        assertThat(steps[1].visual).isEqualTo(StepVisual.ACTIVE)
        assertThat(steps[1].current).isEqualTo(150)
    }

    @Test
    fun `given mid-run inferencing when steps then extract keeps cumulative frames`() {
        val memory = StepMemory()
            .observe(ClipProgress.Extracting(chunk = 0, total = 2, currentFrame = 180, totalFrames = 360))

        val steps = stepsFrom(
            ClipProgress.Inferencing(chunk = 0, total = 2, currentFrame = 150, totalFrames = 360),
            memory,
        )

        assertThat(steps[0].visual).isEqualTo(StepVisual.ACTIVE)
        assertThat(steps[0].current).isEqualTo(180)
    }

    @Test
    fun `given detect step when frame text then shows predicted points`() {
        val steps = stepsFrom(ClipProgress.Detecting(totalFrames = 100))

        assertThat(steps[2].frameText()).isEqualTo("100 帧预测点")
    }

    @Test
    fun `given exporting when steps then completed steps keep frame totals`() {
        val memory = StepMemory()
            .observe(ClipProgress.Extracting(chunk = 0, total = 1, currentFrame = 360, totalFrames = 360))
            .observe(ClipProgress.Inferencing(chunk = 0, total = 1, currentFrame = 360, totalFrames = 360))
            .observe(ClipProgress.Detecting(totalFrames = 12))

        val steps = stepsFrom(ClipProgress.Exporting(currentFrame = 45, totalFrames = 90), memory)

        assertThat(steps[0].frameText()).isEqualTo("360 / 360 帧")
        assertThat(steps[1].frameText()).isEqualTo("360 / 360 帧")
        assertThat(steps[2].frameText()).isEqualTo("12 帧预测点")
    }

    @Test
    fun `given done when steps then all steps keep frame totals`() {
        val memory = StepMemory()
            .observe(ClipProgress.Extracting(chunk = 0, total = 1, currentFrame = 360, totalFrames = 360))
            .observe(ClipProgress.Inferencing(chunk = 0, total = 1, currentFrame = 360, totalFrames = 360))
            .observe(ClipProgress.Detecting(totalFrames = 12))
            .observe(ClipProgress.Exporting(currentFrame = 90, totalFrames = 90))

        val steps = stepsFrom(ClipProgress.Done(predictionCount = 5), memory)

        assertThat(steps[0].frameText()).isEqualTo("360 / 360 帧")
        assertThat(steps[1].frameText()).isEqualTo("360 / 360 帧")
        assertThat(steps[2].frameText()).isEqualTo("12 帧预测点")
        assertThat(steps[3].frameText()).isEqualTo("90 / 90 帧")
    }

    @Test
    fun `given active step when fraction then reflects progress`() {
        val steps = stepsFrom(
            ClipProgress.Exporting(currentFrame = 45, totalFrames = 90)
        )

        assertThat(steps[3].fraction()).isWithin(1e-6f).of(0.5f)
    }
}

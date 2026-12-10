package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** 并发预算：重叠开关决定推理与编码线程数，必须与设计文档的散热约束一致。 */
class PipelineTuningTest {

    @Test
    fun `inference threads follow overlap budget`() {
        val expected = if (PipelineTuning.OVERLAP_EXTRACTION_WITH_INFERENCE) 2 else 4
        assertThat(PipelineTuning.inferenceThreads(cores = 8)).isEqualTo(expected)
    }

    @Test
    fun `inference threads stay within ncnn bounds on low-core devices`() {
        assertThat(PipelineTuning.inferenceThreads(cores = 1)).isAtLeast(1)
        assertThat(PipelineTuning.inferenceThreads(cores = 1)).isAtMost(4)
    }

    @Test
    fun `encode threads follow overlap budget`() {
        val expected = if (PipelineTuning.OVERLAP_EXTRACTION_WITH_INFERENCE) 1 else 2
        assertThat(PipelineTuning.encodeThreads).isEqualTo(expected)
    }
}

// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android/Kotlin。见根目录 NOTICE。
package com.badmintonclips.domain

/**
 * 流水线并发预算：抽帧与推理重叠时，CPU 侧同时只有 1 个编码线程 + 2 个推理线程，
 * 对应设计文档 §8 的“避免同时打满 CPU/GPU”；关闭重叠后可放宽到 2 编码 + 2~4 推理。
 */
object PipelineTuning {
    /** 是否让下一块的抽帧与当前块的推理重叠执行（单块预取）。 */
    const val OVERLAP_EXTRACTION_WITH_INFERENCE = true

    /** ncnn intra-op 线程数：重叠开启时固定 2，关闭时按核心数取 2~4。 */
    fun inferenceThreads(
        cores: Int = Runtime.getRuntime().availableProcessors(),
    ): Int = cores.coerceIn(2, 4).let {
        if (OVERLAP_EXTRACTION_WITH_INFERENCE) minOf(it, 2) else it
    }

    /** JPEG 编码线程数：重叠开启时 1，关闭时 2。 */
    val encodeThreads: Int
        get() = if (OVERLAP_EXTRACTION_WITH_INFERENCE) 1 else 2
}

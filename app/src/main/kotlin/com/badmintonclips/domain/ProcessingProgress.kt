package com.badmintonclips.domain

import kotlin.math.ceil

/** 流水线的四个可展示阶段，顺序即 UI 步骤顺序。 */
enum class ProcessingStep {
    EXTRACT,
    RECOGNIZE,
    DETECT,
    EXPORT,
}

/** 某一阶段的帧进度：currentFrame 为全局已完成帧号（含缓存复用），totalFrames 为该阶段总帧数。 */
data class FrameProgress(
    val currentFrame: Int = 0,
    val totalFrames: Int = 0,
)

/**
 * 各阶段帧数预算。分母必须与抽帧实际帧数一致，否则进度条会错位。
 * totalFrames 按 120s 分块逐块 ceil 后累加，与 FrameTimeline.timestamps 完全对应。
 */
object FrameBudget {
    fun totalFrames(durationSeconds: Double, fps: Int, chunkSeconds: Double = 120.0): Int =
        VideoChunkPlanner.plan(durationSeconds, chunkSeconds)
            .sumOf { FrameTimeline.timestamps(it, fps).size }

    /** 导出阶段总帧数 = 各片段时长 × fps（逐片段 ceil 后累加）。 */
    fun exportFrames(plan: ExportPlan, fps: Int): Int =
        plan.clips.sumOf { ceil((it.endMs - it.startMs) / 1000.0 * fps).toInt() }
}

package com.badmintonclips.domain

data class ExportClip(
    val startMs: Long,
    val endMs: Long,
    val isGreatBall: Boolean,
)

data class ExportPlan(
    val clips: List<ExportClip>,
)

object ExportPlanner {
    fun plan(intervals: List<ClipInterval>): ExportPlan = ExportPlan(
        intervals.map {
            ExportClip(
                startMs = (it.startSeconds * 1000).toLong(),
                endMs = (it.endSeconds * 1000).toLong(),
                isGreatBall = it.isGreatBall,
            )
        }
    )
}

interface VideoExporter {
    suspend fun export(plan: ExportPlan, onProgress: (Int) -> Unit): Boolean
}

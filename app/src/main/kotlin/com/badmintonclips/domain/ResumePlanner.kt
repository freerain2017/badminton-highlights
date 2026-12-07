package com.badmintonclips.domain

data class ResumePlan(
    val chunks: List<VideoChunk>,
    val pendingChunkIndices: List<Int>,
    val reusedPredictions: List<PredictedFrameInfo>,
)

/** 断点续跑规划：已完成的 chunk 跳过，只重跑未完成部分。纯逻辑，可被 Flow 驱动。 */
object ResumePlanner {
    fun plan(durationSeconds: Double, cached: CachedPredictions?): ResumePlan {
        val chunks = VideoChunkPlanner.plan(durationSeconds)
        val validIndices = chunks.map { it.index }.toSet()
        val completed = cached?.completedChunkIndices?.intersect(validIndices) ?: emptySet()
        val pending = chunks.map { it.index }.filter { it !in completed }
        return ResumePlan(
            chunks = chunks,
            pendingChunkIndices = pending,
            reusedPredictions = cached?.predictions ?: emptyList(),
        )
    }
}

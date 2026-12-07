package com.badmintonclips.domain

import kotlin.math.ceil

data class VideoChunk(
    val index: Int,
    val startSeconds: Double,
    val endSeconds: Double,
) {
    val durationSeconds: Double get() = endSeconds - startSeconds
}

/** 120s 分块，与 Python predict_video_action_points_internal_v2 一致。 */
object VideoChunkPlanner {
    fun plan(durationSeconds: Double, chunkSeconds: Double = 120.0): List<VideoChunk> {
        if (durationSeconds <= 0.0) return emptyList()

        val chunks = mutableListOf<VideoChunk>()
        var current = 0.0
        var index = 0
        while (current < durationSeconds) {
            val next = minOf(current + chunkSeconds, durationSeconds)
            chunks.add(VideoChunk(index, current, next))
            current = next
            index++
        }
        return chunks
    }
}

/** 6fps 帧时间戳：start_time + i/fps，与 Python predict_frames 一致。 */
object FrameTimeline {
    fun timestamps(chunk: VideoChunk, fps: Int): List<Double> {
        val count = ceil(chunk.durationSeconds * fps).toInt()
        return (0 until count).map { chunk.startSeconds + it.toDouble() / fps }
    }
}

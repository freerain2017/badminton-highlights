package com.badmintonclips.worker

import com.badmintonclips.domain.CacheStorage
import com.badmintonclips.domain.CachedPredictions
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.FrameBudget
import com.badmintonclips.domain.FrameExtractor
import com.badmintonclips.domain.PredictedFrameInfo
import com.badmintonclips.domain.PredictionCache
import com.badmintonclips.domain.PredictionClassifier
import com.badmintonclips.domain.PipelineCleanup
import com.badmintonclips.domain.NoOpPipelineCleanup
import com.badmintonclips.domain.ResumePlanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.yield

/**
 * 流水线编排：分块 → 抽帧 → 推理 → 缓存，支持断点续跑与取消。
 * 所有外部依赖通过接口注入（§9.5），可用 Fake 驱动完整状态机。
 */
class ClipEngine(
    private val frameExtractor: FrameExtractor,
    private val classifier: PredictionClassifier,
    cacheStorage: CacheStorage,
    private val cleanup: PipelineCleanup = NoOpPipelineCleanup,
) {
    private val cache = PredictionCache(cacheStorage)

    fun clearCache(key: String) = cache.clear(key)
    private val _progress = MutableStateFlow<ClipProgress>(ClipProgress.Idle)
    val progress: StateFlow<ClipProgress> = _progress.asStateFlow()

    private var canceled = false

    fun cancel() {
        canceled = true
        _progress.value = ClipProgress.Canceled
    }

    suspend fun run(videoPath: String, durationSeconds: Double, fps: Int = 6): List<PredictedFrameInfo> {
        canceled = false
        val cached = cache.load(videoPath)
        val plan = ResumePlanner.plan(durationSeconds, cached)
        val result = mutableListOf<PredictedFrameInfo>()
        result.addAll(plan.reusedPredictions)
        val totalFrames = FrameBudget.totalFrames(durationSeconds, fps)
        // 全局已抽帧数：缓存复用的预测也计入，保证续跑时进度单调不回退。
        var extractedFrames = plan.reusedPredictions.size

        plan.chunks.forEach { chunk ->
            if (canceled) {
                cleanup.discardAllFrames()
                return result
            }
            if (chunk.index !in plan.pendingChunkIndices) return@forEach

            yield()
            // 抽帧进度完全由逐帧回调驱动：块起点不单独上报，避免帧号重复造成进度跳变。
            val frames = frameExtractor.extract(chunk, fps) { _ ->
                if (!canceled) {
                    // 回调发生在帧写盘之后，先自增再上报，N 帧完成时显示 N/N。
                    extractedFrames++
                    _progress.value = ClipProgress.Extracting(
                        chunk = chunk.index,
                        total = plan.chunks.size,
                        currentFrame = extractedFrames,
                        totalFrames = totalFrames,
                    )
                }
            }

            frames.forEachIndexed { index, frame ->
                if (canceled) {
                    cleanup.discardAllFrames()
                    return result
                }
                _progress.value = ClipProgress.Inferencing(
                    chunk = chunk.index,
                    total = plan.chunks.size,
                    frame = index,
                    currentFrame = result.size,
                    totalFrames = totalFrames,
                )
                yield()
                result.add(
                    PredictedFrameInfo(
                        actionType = classifier.classify(frame.filePath),
                        seconds = frame.timestampSeconds,
                    )
                )
            }

            cache.save(videoPath, result, cached.completedChunkIndicesOrEmpty() + chunk.index)
            cleanup.discardFrameChunk(chunk.index)
        }

        if (canceled) cleanup.discardAllFrames()
        _progress.value = if (canceled) {
            ClipProgress.Canceled
        } else {
            ClipProgress.Done(result.size)
        }
        return result
    }

    private fun CachedPredictions?.completedChunkIndicesOrEmpty(): Set<Int> =
        this?.completedChunkIndices ?: emptySet()
}

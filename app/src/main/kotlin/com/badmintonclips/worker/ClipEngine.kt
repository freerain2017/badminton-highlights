// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android/Kotlin。见根目录 NOTICE。
package com.badmintonclips.worker

import com.badmintonclips.domain.CacheStorage
import com.badmintonclips.domain.CachedPredictions
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.ExtractedFrame
import com.badmintonclips.domain.FrameBudget
import com.badmintonclips.domain.FrameExtractor
import com.badmintonclips.domain.NoOpPipelineCleanup
import com.badmintonclips.domain.PipelineCleanup
import com.badmintonclips.domain.PipelineTuning
import com.badmintonclips.domain.PredictedFrameInfo
import com.badmintonclips.domain.PredictionCache
import com.badmintonclips.domain.PredictionClassifier
import com.badmintonclips.domain.ResumePlanner
import com.badmintonclips.domain.VideoChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * 流水线编排：分块 → 抽帧 → 推理 → 缓存，支持断点续跑与取消。
 * 下一块的抽帧通过单块预取与当前块的推理重叠执行（受 [PipelineTuning] 控制），
 * 所有外部依赖通过接口注入（§9.5），可用 Fake 驱动完整状态机。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClipEngine(
    private val frameExtractor: FrameExtractor,
    private val classifier: PredictionClassifier,
    cacheStorage: CacheStorage,
    private val cleanup: PipelineCleanup = NoOpPipelineCleanup,
    private val extractionDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    private val cache = PredictionCache(cacheStorage)

    fun clearCache(key: String) = cache.clear(key)
    private val _progress = MutableStateFlow<ClipProgress>(ClipProgress.Idle)
    val progress: StateFlow<ClipProgress> = _progress.asStateFlow()

    // 会被抽帧线程读取（预取协程），需要跨线程可见。
    @Volatile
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
        val pendingChunks = plan.chunks.filter { it.index in plan.pendingChunkIndices }

        // 当前块与预取块共用同一回调；两者在抽帧调度器上串行执行，累计帧号无需加锁。
        fun progressCallbackFor(chunk: VideoChunk): (ExtractedFrame) -> Unit = { _ ->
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

        var aborted = false
        coroutineScope {
            // 预取异常包装成 Result：只在轮到该块时抛出，不打断正在推理的上一块。
            var prefetch: Deferred<Result<List<ExtractedFrame>>>? = null
            for ((position, chunk) in pendingChunks.withIndex()) {
                if (canceled) {
                    aborted = true
                    break
                }
                // 当前块优先复用上一轮已启动的预取结果。
                val frames = prefetch?.await()?.getOrThrow() ?: withContext(extractionDispatcher) {
                    frameExtractor.extract(chunk, fps, progressCallbackFor(chunk))
                }
                prefetch = null
                // 先启动下一块抽帧，再逐帧推理当前块：硬解/编码与推理重叠。
                if (PipelineTuning.OVERLAP_EXTRACTION_WITH_INFERENCE) {
                    pendingChunks.getOrNull(position + 1)?.takeIf { !canceled }?.let { next ->
                        prefetch = async(extractionDispatcher) {
                            try {
                                Result.success(frameExtractor.extract(next, fps, progressCallbackFor(next)))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (t: Throwable) {
                                Result.failure(t)
                            }
                        }
                    }
                }

                for ((index, frame) in frames.withIndex()) {
                    if (canceled) {
                        aborted = true
                        break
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
                // 取消时本块不落缓存，已保存的块留给断点续跑。
                if (aborted) break

                cache.save(videoPath, result, cached.completedChunkIndicesOrEmpty() + chunk.index)
                cleanup.discardFrameChunk(chunk.index)
            }
        }

        // coroutineScope 已 join 预取协程，此时清理不会与后台写盘竞争。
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

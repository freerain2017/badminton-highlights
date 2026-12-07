package com.badmintonclips.domain

import java.security.MessageDigest
import java.util.Locale

data class CachedPredictions(
    val predictions: List<PredictedFrameInfo>,
    val completedChunkIndices: Set<Int>,
    val model: String = "",
    val fps: Int = 6,
)

/**
 * 预测结果缓存，对齐 Python 的 _cache_path_for / _load_cache / _cache_predict_infos。
 * 缓存键由视频绝对路径 + 大小 + 修改时间 + 模型 + fps 共同决定，任一变化自动失效。
 * 存储通过 CacheStorage 接口注入，领域逻辑不直接碰文件系统。
 */
class PredictionCache(private val storage: CacheStorage) {

    fun keyFor(
        videoPath: String,
        sizeBytes: Long,
        lastModifiedMs: Long,
        model: String,
        fps: Int,
    ): String {
        val raw = listOf(videoPath, sizeBytes, lastModifiedMs, model, fps).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun save(key: String, predictions: List<PredictedFrameInfo>, completedChunkIndices: Set<Int>) {
        val sb = StringBuilder()
        sb.append("V1\n")
        sb.append("C=").append(completedChunkIndices.sorted().joinToString(",")).append('\n')
        predictions.forEach {
            sb.append("P=").append(it.actionType.name).append('|')
                .append(String.format(Locale.ROOT, "%.6f", it.seconds)).append('\n')
        }
        storage.write(key, sb.toString())
    }

    fun load(key: String): CachedPredictions? {
        val content = storage.read(key) ?: return null
        val predictions = mutableListOf<PredictedFrameInfo>()
        var completed = emptySet<Int>()
        content.lineSequence().forEach { line ->
            when {
                line.startsWith("C=") -> {
                    val values = line.removePrefix("C=")
                    completed = if (values.isBlank()) {
                        emptySet()
                    } else {
                        values.split(',').map { it.toInt() }.toSet()
                    }
                }
                line.startsWith("P=") -> {
                    val parts = line.removePrefix("P=").split('|')
                    predictions.add(
                        PredictedFrameInfo(
                            actionType = ActionType.valueOf(parts[0]),
                            seconds = parts[1].toDouble(),
                        )
                    )
                }
            }
        }
        return CachedPredictions(predictions, completed)
    }

    fun clear(key: String) = storage.delete(key)
}

package com.badmintonclips.domain

import java.util.Locale

/** 一次已完成处理的历史条目；exportPlan 不落盘，回看时由 ExportPlanner 从 intervals 推导。 */
data class HistoryEntry(
    val createdAtMs: Long,
    val sourceName: String,
    val intervals: List<ClipInterval>,
    val totalDurationSeconds: Double,
    val outputUri: String?,
)

/**
 * 历史处理结果仓储，沿用 PredictionCache 的范式：领域层做 V1 行式文本序列化，
 * 存储经 CacheStorage 注入。固定 key 读写整个历史文件，最新在前，最多保留 [MAX_ENTRIES] 条。
 */
class ClipHistoryRepository(private val storage: CacheStorage) {

    /** 读写串行化：add() 在后台线程执行，避免与 UI 侧 load() 交错读写同一文件。 */
    private val lock = Any()

    fun load(): List<HistoryEntry> = synchronized(lock) {
        val content = storage.read(KEY) ?: return@synchronized emptyList()
        val entries = mutableListOf<HistoryEntry>()
        var createdAtMs = 0L
        var totalDurationSeconds = 0.0
        var outputUri: String? = null
        var sourceName = ""
        var intervals: List<ClipInterval>? = null

        fun flush() {
            if (intervals != null) {
                entries.add(
                    HistoryEntry(createdAtMs, sourceName, intervals!!, totalDurationSeconds, outputUri)
                )
            }
        }

        content.lineSequence().forEach { line ->
            try {
                when {
                    line.startsWith("R=") -> {
                        flush()
                        // 先作废当前记录，R= 行解析失败时避免上一条被重复 flush。
                        intervals = null
                        val parts = line.removePrefix("R=").split('|')
                        createdAtMs = parts[0].toLong()
                        totalDurationSeconds = parts[1].toDouble()
                        outputUri = parts[2].ifEmpty { null }
                        sourceName = ""
                        intervals = mutableListOf()
                    }
                    line.startsWith("N=") -> sourceName = line.removePrefix("N=")
                    line.startsWith("I=") -> {
                        val parts = line.removePrefix("I=").split('|')
                        (intervals as MutableList<ClipInterval>?)?.add(
                            ClipInterval(
                                startSeconds = parts[0].toDouble(),
                                endSeconds = parts[1].toDouble(),
                                isGreatBall = parts[2] == "1",
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                // 损坏行跳过，不因单条脏数据丢弃整个历史。
            }
        }
        flush()
        return entries.sortedByDescending { it.createdAtMs }
    }

    fun add(entry: HistoryEntry) = synchronized(lock) {
        val entries = (listOf(entry) + load())
            .sortedByDescending { it.createdAtMs }
            .take(MAX_ENTRIES)
        val sb = StringBuilder()
        sb.append("V1\n")
        entries.forEach { e ->
            sb.append("R=").append(e.createdAtMs).append('|')
                .append(String.format(Locale.ROOT, "%.6f", e.totalDurationSeconds)).append('|')
                .append(e.outputUri.orEmpty()).append('\n')
            // sourceName 可能含分隔符或换行，写入前替换为安全字符。
            sb.append("N=").append(e.sourceName.replace('|', '_').replace('\n', ' ').replace('\r', ' '))
                .append('\n')
            e.intervals.forEach {
                sb.append("I=").append(String.format(Locale.ROOT, "%.6f", it.startSeconds)).append('|')
                    .append(String.format(Locale.ROOT, "%.6f", it.endSeconds)).append('|')
                    .append(if (it.isGreatBall) "1" else "0").append('\n')
            }
        }
        storage.write(KEY, sb.toString())
    }

    companion object {
        private const val KEY = "history"
        private const val MAX_ENTRIES = 50
    }
}

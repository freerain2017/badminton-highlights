package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ClipHistoryRepositoryTest {

    private class MemoryStorage : CacheStorage {
        val data = mutableMapOf<String, String>()
        override fun read(key: String): String? = data[key]
        override fun write(key: String, content: String) {
            data[key] = content
        }
        override fun delete(key: String) {
            data.remove(key)
        }
    }

    private val storage = MemoryStorage()
    private val repository = ClipHistoryRepository(storage)

    private fun entry(
        createdAtMs: Long,
        sourceName: String = "比赛.mp4",
        intervals: List<ClipInterval> = listOf(ClipInterval(1.0, 3.0, isGreatBall = true)),
        totalDurationSeconds: Double = 60.0,
        outputUri: String? = "content://media/external/video/media/42",
    ) = HistoryEntry(createdAtMs, sourceName, intervals, totalDurationSeconds, outputUri)

    @Test
    fun `given empty storage when load then empty list`() {
        assertThat(repository.load()).isEmpty()
    }

    @Test
    fun `given entries added when load then round trip consistent and newest first`() {
        val old = entry(createdAtMs = 1000L, outputUri = null, intervals = emptyList())
        val new = entry(createdAtMs = 2000L)

        repository.add(old)
        repository.add(new)

        val loaded = repository.load()
        assertThat(loaded).hasSize(2)
        assertThat(loaded[0].createdAtMs).isEqualTo(2000L)
        assertThat(loaded[1].createdAtMs).isEqualTo(1000L)
        assertThat(loaded[0].intervals).isEqualTo(new.intervals)
        assertThat(loaded[0].intervals[0].isGreatBall).isTrue()
        assertThat(loaded[0].outputUri).isEqualTo("content://media/external/video/media/42")
        assertThat(loaded[0].totalDurationSeconds).isWithin(1e-6).of(60.0)
        // outputUri 为 null 与空 intervals 的条目也能完整往返。
        assertThat(loaded[1].outputUri).isNull()
        assertThat(loaded[1].intervals).isEmpty()
    }

    @Test
    fun `given more than 50 entries when add then oldest dropped`() {
        repeat(55) { i -> repository.add(entry(createdAtMs = i.toLong())) }

        val loaded = repository.load()
        assertThat(loaded).hasSize(50)
        assertThat(loaded.first().createdAtMs).isEqualTo(54L)
        assertThat(loaded.last().createdAtMs).isEqualTo(5L)
    }

    @Test
    fun `given source name with separator when add then load not corrupted`() {
        repository.add(entry(createdAtMs = 1L, sourceName = "a|b\nc"))

        val loaded = repository.load()
        assertThat(loaded).hasSize(1)
        assertThat(loaded[0].sourceName).isEqualTo("a_b c")
    }

    @Test
    fun `given corrupted lines when load then bad lines skipped`() {
        storage.write(
            "history",
            """
            V1
            R=1000|60.0|content://media/1
            N=ok.mp4
            I=1.0|3.0|1
            R=bad|data
            I=not|valid|line
            R=2000|30.5|
            N=second.mp4
            """.trimIndent()
        )

        val loaded = repository.load()
        assertThat(loaded).hasSize(2)
        assertThat(loaded[0].sourceName).isEqualTo("second.mp4")
        assertThat(loaded[1].sourceName).isEqualTo("ok.mp4")
        assertThat(loaded[1].intervals).hasSize(1)
    }
}

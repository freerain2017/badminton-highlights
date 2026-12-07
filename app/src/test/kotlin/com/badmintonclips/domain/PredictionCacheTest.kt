package com.badmintonclips.domain

import com.badmintonclips.data.FileCacheStorage
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * 移植 auto_clipper.py 的 _cache_path_for / _load_cache / _cache_predict_infos：
 * 按视频绝对路径哈希做键，命中则跳过推理。
 */
class PredictionCacheTest {

    @TempDir
    lateinit var tempDir: File

    private fun cache() = PredictionCache(FileCacheStorage(tempDir))

    @Test
    fun `given video identity when keyFor then stable and distinct`() {
        val c = cache()
        val key1 = c.keyFor("/videos/a.mp4", 1000L, 2000L, "badminton_singles", 6)
        val key2 = c.keyFor("/videos/a.mp4", 1000L, 2000L, "badminton_singles", 6)
        val key3 = c.keyFor("/videos/a.mp4", 1001L, 2000L, "badminton_singles", 6)
        val key4 = c.keyFor("/videos/a.mp4", 1000L, 2000L, "badminton_doubles", 6)

        assertThat(key1).isEqualTo(key2)
        assertThat(key1).isNotEqualTo(key3)
        assertThat(key1).isNotEqualTo(key4)
    }

    @Test
    fun `given same path different files when keyFor then distinct by size and mtime`() {
        val c = cache()
        val a = c.keyFor("/dir1/test.mp4", 100L, 1L, "m", 6)
        val b = c.keyFor("/dir2/test.mp4", 100L, 1L, "m", 6)

        assertThat(a).isNotEqualTo(b)
    }

    @Test
    fun `given no cached entry when load then null`() {
        val c = cache()
        val key = c.keyFor("/videos/a.mp4", 1000L, 2000L, "m", 6)

        assertThat(c.load(key)).isNull()
    }

    @Test
    fun `given saved predictions when load then round trip preserved`() {
        val c = cache()
        val key = c.keyFor("/videos/a.mp4", 1000L, 2000L, "m", 6)
        val predictions = listOf(
            PredictedFrameInfo(ActionType.PICK_BALL, 0.0),
            PredictedFrameInfo(ActionType.PLAY_BALL, 1.5),
            PredictedFrameInfo(ActionType.TRANSITION, 2.25),
        )

        c.save(key, predictions, completedChunkIndices = setOf(0))

        val loaded = c.load(key)
        assertThat(loaded).isNotNull()
        assertThat(loaded!!.predictions).isEqualTo(predictions)
        assertThat(loaded.completedChunkIndices).containsExactly(0)
    }

    @Test
    fun `given two saves to same key when load then latest replaces`() {
        val c = cache()
        val key = c.keyFor("/videos/a.mp4", 1000L, 2000L, "m", 6)

        c.save(key, listOf(PredictedFrameInfo(ActionType.PLAY_BALL, 0.0)), setOf(0))
        c.save(
            key,
            listOf(
                PredictedFrameInfo(ActionType.PLAY_BALL, 0.0),
                PredictedFrameInfo(ActionType.TRANSITION, 1.0),
            ),
            setOf(0, 1),
        )

        val loaded = c.load(key)!!
        assertThat(loaded.predictions).hasSize(2)
        assertThat(loaded.completedChunkIndices).containsExactly(0, 1).inOrder()
    }

    @Test
    fun `given cleared key when load then null`() {
        val c = cache()
        val key = c.keyFor("/videos/a.mp4", 1000L, 2000L, "m", 6)
        c.save(key, listOf(PredictedFrameInfo(ActionType.PLAY_BALL, 0.0)), setOf(0))

        c.clear(key)

        assertThat(c.load(key)).isNull()
    }
}

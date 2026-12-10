package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 单双打模型选择：与 application.yml 的 singles/doubles 模型路径对应。
 * 模型路径映射为纯逻辑，可在 JVM 上测试；缓存键必须包含模型名，避免跨模型误用。
 */
class ModelSelectionTest {

    @Test
    fun `given singles when asset path then points to singles model`() {
        val path = BadmintonModel.assetPath(MatchType.SINGLES, "model.ncnn.bin")

        assertThat(path).isEqualTo("ncnn/badminton/singles/model.ncnn.bin")
    }

    @Test
    fun `given doubles when asset path then points to doubles model`() {
        val path = BadmintonModel.assetPath(MatchType.DOUBLES, "model.ncnn.bin")

        assertThat(path).isEqualTo("ncnn/badminton/doubles/model.ncnn.bin")
    }

    @Test
    fun `given singles and doubles when model names then distinct`() {
        assertThat(BadmintonModel.nameFor(MatchType.SINGLES))
            .isNotEqualTo(BadmintonModel.nameFor(MatchType.DOUBLES))
    }

    @Test
    fun `given different match types when cache key then keys differ`() {
        val cache = PredictionCache(InMemoryTestStorage())
        val singles = cache.keyFor("/videos/a.mp4", 1000L, 2000L, BadmintonModel.nameFor(MatchType.SINGLES), 6)
        val doubles = cache.keyFor("/videos/a.mp4", 1000L, 2000L, BadmintonModel.nameFor(MatchType.DOUBLES), 6)

        assertThat(singles).isNotEqualTo(doubles)
    }

    @Test
    fun `given clip config with double match type then stores match type`() {
        val config = ClipConfig(matchType = MatchType.DOUBLES)

        assertThat(config.matchType).isEqualTo(MatchType.DOUBLES)
    }

    @Test
    fun `given default clip config then match type is doubles`() {
        assertThat(ClipConfig().matchType).isEqualTo(MatchType.DOUBLES)
    }
}

class InMemoryTestStorage : CacheStorage {
    private val map = mutableMapOf<String, String>()
    override fun read(key: String) = map[key]
    override fun write(key: String, content: String) { map[key] = content }
    override fun delete(key: String) { map.remove(key) }
}

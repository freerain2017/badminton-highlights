package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 复刻 large_model_service.py: preprocess_image 的 Resize(短边=640, 长边 int 截断) + CenterCrop。
 * 这是 parity 最容易翻车的地方：必须用 int 截断而非四舍五入。
 */
class PreprocessGeometryTest {

    @Test
    fun `given landscape 1920x1080 when compute then short side is 640 and long side truncated`() {
        val geometry = PreprocessGeometry.compute(width = 1920, height = 1080, size = 640)

        // 640 * 1920 / 1080 = 1137.777... → int 截断为 1137
        assertThat(geometry.resizedWidth).isEqualTo(1137)
        assertThat(geometry.resizedHeight).isEqualTo(640)
    }

    @Test
    fun `given portrait 1080x1920 when compute then width is 640 and height truncated`() {
        val geometry = PreprocessGeometry.compute(width = 1080, height = 1920, size = 640)

        assertThat(geometry.resizedWidth).isEqualTo(640)
        assertThat(geometry.resizedHeight).isEqualTo(1137)
    }

    @Test
    fun `given landscape 1920x1080 when compute crop then x offset is centered`() {
        val geometry = PreprocessGeometry.compute(width = 1920, height = 1080, size = 640)

        assertThat(geometry.cropX).isEqualTo((1137 - 640) / 2)
        assertThat(geometry.cropY).isEqualTo(0)
    }

    @Test
    fun `given square 640x640 when compute then no resize and no crop`() {
        val geometry = PreprocessGeometry.compute(width = 640, height = 640, size = 640)

        assertThat(geometry.resizedWidth).isEqualTo(640)
        assertThat(geometry.resizedHeight).isEqualTo(640)
        assertThat(geometry.cropX).isEqualTo(0)
        assertThat(geometry.cropY).isEqualTo(0)
    }

    @Test
    fun `given tiny 320x240 when upscale then short side becomes 640`() {
        val geometry = PreprocessGeometry.compute(width = 320, height = 240, size = 640)

        // 640 * 320 / 240 = 853.33... → int 截断 853
        assertThat(geometry.resizedWidth).isEqualTo(853)
        assertThat(geometry.resizedHeight).isEqualTo(640)
        assertThat(geometry.cropX).isEqualTo((853 - 640) / 2)
    }
}

package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** 视频基本信息的纯逻辑：旋转角决定展示用的宽高。 */
class VideoInfoTest {

    private fun info(width: Int, height: Int, rotation: Int = 0) = VideoInfo(
        displayName = "clip.mp4",
        durationSeconds = 10.0,
        width = width,
        height = height,
        rotationDegrees = rotation,
    )

    @Test
    fun `given landscape video without rotation when display size then same as stored`() {
        val video = info(1920, 1080)

        assertThat(video.displayWidth).isEqualTo(1920)
        assertThat(video.displayHeight).isEqualTo(1080)
        assertThat(video.isPortrait).isFalse()
    }

    @Test
    fun `given rotation 90 when display size then width and height swapped`() {
        val video = info(1920, 1080, rotation = 90)

        assertThat(video.displayWidth).isEqualTo(1080)
        assertThat(video.displayHeight).isEqualTo(1920)
        assertThat(video.isPortrait).isTrue()
    }

    @Test
    fun `given rotation 270 when display size then width and height swapped`() {
        val video = info(1920, 1080, rotation = 270)

        assertThat(video.displayWidth).isEqualTo(1080)
        assertThat(video.displayHeight).isEqualTo(1920)
    }

    @Test
    fun `given rotation 180 when display size then not swapped`() {
        val video = info(1920, 1080, rotation = 180)

        assertThat(video.displayWidth).isEqualTo(1920)
        assertThat(video.displayHeight).isEqualTo(1080)
    }

    @Test
    fun `given rotation 360 when display size then not swapped`() {
        val video = info(1920, 1080, rotation = 360)

        assertThat(video.displayWidth).isEqualTo(1920)
        assertThat(video.displayHeight).isEqualTo(1080)
    }

    @Test
    fun `given optional fields absent when reading then they stay null`() {
        val video = info(320, 240)

        assertThat(video.frameRate).isNull()
        assertThat(video.bitrate).isNull()
        assertThat(video.sizeBytes).isNull()
    }
}

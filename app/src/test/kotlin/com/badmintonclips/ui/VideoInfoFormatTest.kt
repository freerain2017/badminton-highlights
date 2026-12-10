package com.badmintonclips.ui

import com.badmintonclips.domain.VideoInfo
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** 视频信息卡片的格式化纯逻辑：时长、分辨率、帧率、码率、文件大小。 */
class VideoInfoFormatTest {

    private fun info(
        durationSeconds: Double = 23.39,
        width: Int = 1920,
        height: Int = 1080,
        rotationDegrees: Int = 0,
        frameRate: Double? = 29.97,
        bitrate: Long? = 1_075_231L,
        sizeBytes: Long? = 3_153_159L,
    ) = VideoInfo(
        displayName = "badminton_test.mp4",
        durationSeconds = durationSeconds,
        width = width,
        height = height,
        rotationDegrees = rotationDegrees,
        frameRate = frameRate,
        bitrate = bitrate,
        sizeBytes = sizeBytes,
    )

    @Test
    fun `given seconds under one minute when format duration then mm ss`() {
        assertThat(VideoInfoFormat.duration(3.0)).isEqualTo("00:03")
    }

    @Test
    fun `given seconds over one minute when format duration then mm ss`() {
        assertThat(VideoInfoFormat.duration(83.9)).isEqualTo("01:23")
    }

    @Test
    fun `given seconds over one hour when format duration then h mm ss`() {
        assertThat(VideoInfoFormat.duration(3725.0)).isEqualTo("1:02:05")
    }

    @Test
    fun `given negative seconds when format duration then clamp to zero`() {
        assertThat(VideoInfoFormat.duration(-5.0)).isEqualTo("00:00")
    }

    @Test
    fun `given landscape video when format resolution then width by height`() {
        assertThat(VideoInfoFormat.resolution(info())).isEqualTo("1920×1080")
    }

    @Test
    fun `given rotated video when format resolution then use display size`() {
        assertThat(VideoInfoFormat.resolution(info(rotationDegrees = 90))).isEqualTo("1080×1920")
    }

    @Test
    fun `given frame rate when format then rounded fps with unit`() {
        assertThat(VideoInfoFormat.frameRate(29.97)).isEqualTo("30 fps")
    }

    @Test
    fun `given bitrate when format then mbps with one decimal`() {
        assertThat(VideoInfoFormat.bitrate(1_075_231L)).isEqualTo("1.1 Mbps")
    }

    @Test
    fun `given bytes when format size then human readable unit`() {
        assertThat(VideoInfoFormat.size(17_578L)).isEqualTo("17.2 KB")
        assertThat(VideoInfoFormat.size(3_153_159L)).isEqualTo("3.0 MB")
        assertThat(VideoInfoFormat.size(1_073_741_824L)).isEqualTo("1.0 GB")
    }

    @Test
    fun `given unknown optional fields when format then placeholder dash`() {
        assertThat(VideoInfoFormat.frameRate(null)).isEqualTo("—")
        assertThat(VideoInfoFormat.bitrate(null)).isEqualTo("—")
        assertThat(VideoInfoFormat.size(null)).isEqualTo("—")
    }

    @Test
    fun `given zero size when format then placeholder dash`() {
        assertThat(VideoInfoFormat.size(0L)).isEqualTo("—")
    }
}

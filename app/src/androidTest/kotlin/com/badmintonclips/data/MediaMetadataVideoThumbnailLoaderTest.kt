package com.badmintonclips.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 真实 MediaMetadataRetriever 取封面帧：必须非空、可解码、非纯色，且按请求宽度缩放。
 * 不可用 Fake 替代（§9.6 真实依赖）。
 */
@RunWith(AndroidJUnit4::class)
class MediaMetadataVideoThumbnailLoaderTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun givenVideoWhenLoadThumbnailThenBitmapIsDecodableAndNotUniform() {
        val video = copyAsset("test/video/sample_16x9_3s.mp4")

        val bitmap = MediaMetadataVideoThumbnailLoader(context).load(video.absolutePath, maxWidth = 320)

        assertThat(bitmap).isNotNull()
        assertThat(bitmap!!.width).isGreaterThan(0)
        assertThat(bitmap.height).isGreaterThan(0)
        val colors = mutableSetOf<Int>()
        for (x in 0 until bitmap.width step 8) {
            for (y in 0 until bitmap.height step 8) {
                colors.add(bitmap.getPixel(x, y))
            }
        }
        assertThat(colors.size).isGreaterThan(1)
    }

    @Test
    fun givenWideVideoWhenLoadThumbnailThenWidthIsScaledDown() {
        val video = copyAsset("test/video/sample_16x9_3s.mp4")

        val bitmap = MediaMetadataVideoThumbnailLoader(context).load(video.absolutePath, maxWidth = 320)

        assertThat(bitmap).isNotNull()
        assertThat(bitmap!!.width).isAtMost(320)
        // 16:9 缩放后高度应同步缩小，保持宽高比。
        assertThat(bitmap.height).isAtMost(180)
    }

    @Test
    fun givenSmallVideoWhenLoadThumbnailThenOriginalSizeKept() {
        val video = copyAsset("test/video/sample_3s.mp4")

        val bitmap = MediaMetadataVideoThumbnailLoader(context).load(video.absolutePath, maxWidth = 640)

        assertThat(bitmap).isNotNull()
        assertThat(bitmap!!.width).isEqualTo(320)
        assertThat(bitmap.height).isEqualTo(240)
    }

    private fun copyAsset(path: String): File {
        val out = File(context.cacheDir, path.replace('/', '_'))
        context.assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }
}

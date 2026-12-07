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
 * 真实 MediaMetadataRetriever 读取视频时长，不可用 Fake 替代（§9.6 真实依赖）。
 */
@RunWith(AndroidJUnit4::class)
class MediaMetadataVideoDurationReaderTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun givenThreeSecondVideoWhenReadThenDurationIsThreeSeconds() {
        val video = copyAsset("test/video/sample_3s.mp4")
        val reader = MediaMetadataVideoDurationReader()

        val duration = reader.durationSeconds(video.absolutePath)

        assertThat(duration).isWithin(0.1).of(3.0)
    }

    private fun copyAsset(path: String): File {
        val out = File(context.cacheDir, path.replace('/', '_'))
        context.assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }
}

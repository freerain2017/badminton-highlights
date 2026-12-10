package com.badmintonclips.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 真实 MediaMetadataRetriever 读取视频基本信息（时长/分辨率/旋转/帧率/码率/大小）。
 * 不可用 Fake 替代（§9.6 真实依赖）。
 */
@RunWith(AndroidJUnit4::class)
class MediaMetadataVideoInfoReaderTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun givenSampleVideoWhenReadThenDurationAndResolutionMatch() {
        val video = copyAsset("test/video/sample_3s.mp4")

        val info = MediaMetadataVideoInfoReader(context).read(video.absolutePath)

        assertThat(info.durationSeconds).isWithin(0.1).of(3.0)
        assertThat(info.width).isEqualTo(320)
        assertThat(info.height).isEqualTo(240)
        // copyAsset 会把路径里的 '/' 换成 '_'，文件名以实际落盘文件为准。
        assertThat(info.displayName).isEqualTo(video.name)
    }

    @Test
    fun givenLandscapeVideoWhenReadThenResolutionIsFullHd() {
        val video = copyAsset("test/video/badminton_test.mp4")

        val info = MediaMetadataVideoInfoReader(context).read(video.absolutePath)

        assertThat(info.width).isEqualTo(1920)
        assertThat(info.height).isEqualTo(1080)
        assertThat(info.rotationDegrees).isEqualTo(0)
        assertThat(info.durationSeconds).isWithin(0.2).of(23.39)
    }

    @Test
    fun givenLocalFileWhenReadThenSizeMatchesFileLength() {
        val video = copyAsset("test/video/sample_3s.mp4")

        val info = MediaMetadataVideoInfoReader(context).read(video.absolutePath)

        assertThat(info.sizeBytes).isEqualTo(video.length())
    }

    @Test
    fun givenFileUriWhenReadThenMetadataIsResolved() {
        val video = copyAsset("test/video/sample_3s.mp4")

        val info = MediaMetadataVideoInfoReader(context).read(Uri.fromFile(video).toString())

        assertThat(info.durationSeconds).isWithin(0.1).of(3.0)
        assertThat(info.width).isEqualTo(320)
        assertThat(info.sizeBytes).isEqualTo(video.length())
    }

    @Test
    fun givenMediaStoreContentUriWhenReadThenDisplayNameAndSizeComeFromResolver() {
        val video = copyAsset("test/video/sample_3s.mp4")
        val uri = publishToMediaStore(video)
        try {
            val info = MediaMetadataVideoInfoReader(context).read(uri.toString())

            assertThat(info.durationSeconds).isWithin(0.1).of(3.0)
            assertThat(info.width).isEqualTo(320)
            assertThat(info.height).isEqualTo(240)
            assertThat(info.displayName).isEqualTo(video.name)
            assertThat(info.sizeBytes).isEqualTo(video.length())
        } finally {
            context.contentResolver.delete(uri, null, null)
        }
    }

    private fun publishToMediaStore(video: File): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, video.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            values,
        ) ?: error("MediaStore insert failed")
        context.contentResolver.openOutputStream(uri)!!.use { out ->
            video.inputStream().use { it.copyTo(out) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                null,
                null,
            )
        }
        return uri
    }

    private fun copyAsset(path: String): File {
        val out = File(context.cacheDir, path.replace('/', '_'))
        context.assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }
}

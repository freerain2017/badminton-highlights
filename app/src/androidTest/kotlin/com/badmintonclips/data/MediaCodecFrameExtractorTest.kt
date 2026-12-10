package com.badmintonclips.data

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.badmintonclips.domain.VideoChunk
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 真实 MediaCodec 抽帧集成测试：用 3 秒测试视频验证能产出 JPEG 帧。
 * 不可用 Fake 替代（§9.6 导出/集成类）。
 */
@RunWith(AndroidJUnit4::class)
class MediaCodecFrameExtractorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun mediaCodecExtractsJpegFramesFromRealVideo() {
        val videoFile = copyAsset("test/video/sample_3s.mp4")
        val outputDir = File(context.cacheDir, "frames_test")
        outputDir.deleteRecursively()
        val extractor = MediaCodecFrameExtractor()

        val frames = extractor.extract(
            sourcePath = videoFile.absolutePath,
            chunk = VideoChunk(0, 0.0, 3.0),
            fps = 6,
            outputDir = outputDir,
        )

        assertThat(frames).isNotEmpty()
        frames.forEach { assertThat(File(it.filePath).exists()).isTrue() }
    }

    @Test
    fun mediaCodecExtractsDecodableNonUniformFrames() {
        val videoFile = copyAsset("test/video/sample_3s.mp4")
        val outputDir = File(context.cacheDir, "frames_decodable_test")
        outputDir.deleteRecursively()

        val frames = MediaCodecFrameExtractor().extract(
            sourcePath = videoFile.absolutePath,
            chunk = VideoChunk(0, 0.0, 3.0),
            fps = 6,
            outputDir = outputDir,
        )

        assertThat(frames).isNotEmpty()
        val bitmap = BitmapFactory.decodeFile(frames.first().filePath)
        assertThat(bitmap).isNotNull()
        val colors = mutableSetOf<Int>()
        for (x in 0 until bitmap!!.width step 8) {
            for (y in 0 until bitmap.height step 8) {
                colors.add(bitmap.getPixel(x, y))
            }
        }
        assertThat(colors.size).isGreaterThan(1)
    }

    /** 并行 JPEG 编码下，返回列表与逐帧回调都必须按帧序号递增且时间戳有序。 */
    @Test
    fun mediaCodecKeepsFramesAndCallbacksOrderedWithParallelEncoding() {
        val videoFile = copyAsset("test/video/sample_3s.mp4")
        val outputDir = File(context.cacheDir, "frames_ordered_test")
        outputDir.deleteRecursively()
        val callbackIndices = mutableListOf<Int>()

        val frames = MediaCodecFrameExtractor().extract(
            sourcePath = videoFile.absolutePath,
            chunk = VideoChunk(0, 0.0, 3.0),
            fps = 6,
            outputDir = outputDir,
            onFrame = { callbackIndices.add(it.index) },
        )

        assertThat(frames).isNotEmpty()
        assertThat(frames.map { it.index }).isEqualTo(frames.indices.toList())
        assertThat(callbackIndices).isEqualTo(frames.indices.toList())
        assertThat(frames.map { it.timestampSeconds }).isInOrder()
        frames.forEach { assertThat(File(it.filePath).exists()).isTrue() }
    }

    private fun copyAsset(path: String): File {
        val out = File(context.cacheDir, path.replace('/', '_'))
        context.assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }
}

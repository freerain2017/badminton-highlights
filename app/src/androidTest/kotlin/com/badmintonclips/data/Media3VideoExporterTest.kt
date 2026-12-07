package com.badmintonclips.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.badmintonclips.domain.ExportClip
import com.badmintonclips.domain.ExportPlan
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 真实 Media3 Transformer 导出集成测试：用 3 秒测试视频裁出一段并验证输出文件存在。
 * 不可用 Fake 替代（§9.6 导出集成类）。
 */
@RunWith(AndroidJUnit4::class)
class Media3VideoExporterTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun media3ExportsClipToOutputFile() = runBlocking {
        val videoFile = copyAsset("test/video/sample_3s.mp4")
        val output = File(context.cacheDir, "exported.mp4")
        output.delete()
        val exporter = Media3VideoExporter(context)

        val success = exporter.export(
            sourcePath = videoFile.absolutePath,
            plan = ExportPlan(listOf(ExportClip(0L, 2_000L, false))),
            outputPath = output.absolutePath,
            onProgress = { },
        )

        assertThat(success).isTrue()
        assertThat(output.exists()).isTrue()
        assertThat(output.length()).isGreaterThan(0L)
    }

    private fun copyAsset(path: String): File {
        val out = File(context.cacheDir, path.replace('/', '_'))
        context.assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }
}

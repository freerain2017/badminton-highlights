package com.badmintonclips.ui

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 首次启动必须能把 assets 里的模型复制到 filesDir 并正常进入主界面。
 * 该路径只能用真实 Activity + 真实文件系统验证，不能用 Fake 替代。
 */
@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "ncnn").deleteRecursively()
    }

    @Test
    fun firstLaunchCopiesModelAssetsAndReachesMainScreen() {
        ActivityScenario.launch(MainActivity::class.java).use {
            listOf("singles", "doubles").forEach { variant ->
                val dir = File(context.filesDir, "ncnn/badminton/$variant")
                listOf("model.ncnn.param", "model.ncnn.bin", "metadata.yaml").forEach { name ->
                    assertThat(File(dir, name).exists()).isTrue()
                }
            }
        }
    }

    @Test
    fun stalePipelineFilesAreRemovedOnLaunch() {
        val pipeline = File(context.cacheDir, "pipeline")
        val chunk = File(pipeline, "chunk_0").apply {
            mkdirs()
            File(this, "frame_0.jpg").writeText("jpeg")
        }
        val export = File(pipeline, "export.mp4").apply { writeText("video") }
        val cache = File(File(pipeline, "cache"), "abc.cache").apply {
            parentFile?.mkdirs()
            writeText("V1\n")
        }

        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertThat(chunk.exists()).isFalse()
                assertThat(export.exists()).isFalse()
                assertThat(cache.exists()).isTrue()
            }
        } finally {
            chunk.deleteRecursively()
            export.delete()
            cache.delete()
            cache.parentFile?.delete()
        }
    }
}

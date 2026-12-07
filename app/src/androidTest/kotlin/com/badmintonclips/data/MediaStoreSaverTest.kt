package com.badmintonclips.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MediaStoreSaverTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun saveVideoToMediaStoreReturnsUri() {
        val source = File(context.cacheDir, "ms_source.mp4")
        context.assets.open("test/video/sample_3s.mp4").use { input ->
            source.outputStream().use { input.copyTo(it) }
        }
        val saver = MediaStoreSaver(context)

        val uri = saver.save("badminton_test_${System.currentTimeMillis()}.mp4", source.absolutePath)

        assertThat(uri).isNotNull()
    }
}

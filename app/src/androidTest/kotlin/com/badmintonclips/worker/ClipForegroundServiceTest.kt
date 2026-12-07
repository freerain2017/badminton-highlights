package com.badmintonclips.worker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.badmintonclips.domain.MatchType
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClipForegroundServiceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun startIntentCarriesVideoPathAndMatchType() {
        val intent = ClipForegroundService.startIntent(
            context,
            videoPath = "/sdcard/video.mp4",
            matchType = MatchType.DOUBLES,
        )

        assertThat(intent.action).isEqualTo(ClipForegroundService.ACTION_START)
        assertThat(intent.getStringExtra(ClipForegroundService.EXTRA_VIDEO_PATH))
            .isEqualTo("/sdcard/video.mp4")
        assertThat(intent.getStringExtra(ClipForegroundService.EXTRA_MATCH_TYPE))
            .isEqualTo("DOUBLES")
    }
}

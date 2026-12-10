package com.badmintonclips.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.badmintonclips.domain.ClipInterval
import com.badmintonclips.domain.ExportPlan
import com.badmintonclips.domain.VideoInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

/** 处理完成后结果页必须展示「生成视频」的封面与基本信息。 */
class OutputVideoInfoCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun outputPreview(uri: String = "content://media/external/video/media/42"): VideoPreview = VideoPreview(
        info = VideoInfo(
            displayName = "badminton_highlights.mp4",
            durationSeconds = 26.842,
            width = 1920,
            height = 1080,
            rotationDegrees = 0,
            frameRate = 30.0,
            bitrate = 6_200_000L,
            sizeBytes = 20_971_520L,
        ),
        cover = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).asImageBitmap(),
        uri = uri,
    )

    private fun result(outputUri: String? = "content://media/external/video/media/42") = UiState.Result(
        intervals = listOf(ClipInterval(0.0, 3.0, false)),
        exportPlan = ExportPlan(emptyList()),
        totalDurationSeconds = 60.0,
        outputUri = outputUri,
    )

    @Test
    fun resultScreenShowsOutputVideoCover() {
        composeRule.setContent {
            ResultScreen(
                result = result(),
                outputPreview = outputPreview(),
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithTag("outputVideoCover").assertIsDisplayed()
    }

    @Test
    fun resultScreenShowsOutputVideoTitleAndFileName() {
        composeRule.setContent {
            ResultScreen(
                result = result(),
                outputPreview = outputPreview(),
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithText("生成视频").assertIsDisplayed()
        composeRule.onNodeWithText("badminton_highlights.mp4").assertIsDisplayed()
    }

    @Test
    fun outputCoverHasPlayButtonAndShowsChengpianBadge() {
        composeRule.setContent {
            ResultScreen(
                result = result(),
                outputPreview = outputPreview(),
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithTag("playButton_outputVideoCover", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("成片").assertIsDisplayed()
    }

    @Test
    fun clickingOutputCoverInvokesPlayWithOutputUri() {
        var playedUri: String? = null
        composeRule.setContent {
            ResultScreen(
                result = result(),
                outputPreview = outputPreview(uri = "content://test/output"),
                onPlayVideo = { playedUri = it },
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithTag("outputVideoCover").performClick()

        assertThat(playedUri).isEqualTo("content://test/output")
    }

    @Test
    fun resultScreenShowsOutputVideoDurationAndResolution() {
        composeRule.setContent {
            ResultScreen(
                result = result(),
                outputPreview = outputPreview(),
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithText("00:26").assertIsDisplayed()
        composeRule.onNodeWithText("1920×1080").assertIsDisplayed()
    }

    @Test
    fun resultScreenShowsOutputVideoBitrateAndSize() {
        composeRule.setContent {
            ResultScreen(
                result = result(),
                outputPreview = outputPreview(),
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithText("6.2 Mbps").assertIsDisplayed()
        composeRule.onNodeWithText("20.0 MB").assertIsDisplayed()
    }

    @Test
    fun resultScreenWithoutOutputPreviewShowsNoOutputCover() {
        composeRule.setContent {
            ResultScreen(
                result = result(outputUri = null),
                outputPreview = null,
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithTag("outputVideoCover").assertDoesNotExist()
        composeRule.onNodeWithText("生成视频").assertDoesNotExist()
    }
}

package com.badmintonclips.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.VideoInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

/** 主页选中视频后必须展示封面与基本信息（时长/分辨率/帧率/码率/大小）。 */
class VideoInfoCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun preview(
        rotationDegrees: Int = 0,
        uri: String? = "content://media/external/video/media/1",
    ): VideoPreview = VideoPreview(
        info = VideoInfo(
            displayName = "badminton_test.mp4",
            durationSeconds = 83.0,
            width = 1920,
            height = 1080,
            rotationDegrees = rotationDegrees,
            frameRate = 29.97,
            bitrate = 1_075_231L,
            sizeBytes = 3_153_159L,
        ),
        cover = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).asImageBitmap(),
        uri = uri,
    )

    @Test
    fun selectedVideoShowsCover() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithTag("videoCover").assertIsDisplayed()
    }

    @Test
    fun selectedVideoShowsFileName() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("badminton_test.mp4").assertIsDisplayed()
    }

    @Test
    fun selectedVideoShowsDuration() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("时长").assertIsDisplayed()
        composeRule.onNodeWithText("01:23").assertIsDisplayed()
    }

    @Test
    fun selectedVideoShowsResolution() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("分辨率").assertIsDisplayed()
        composeRule.onNodeWithText("1920×1080").assertIsDisplayed()
    }

    @Test
    fun selectedVideoShowsFrameRateBitrateAndSize() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("帧率").assertIsDisplayed()
        composeRule.onNodeWithText("30 fps").assertIsDisplayed()
        composeRule.onNodeWithText("码率").assertIsDisplayed()
        composeRule.onNodeWithText("1.1 Mbps").assertIsDisplayed()
        composeRule.onNodeWithText("大小").assertIsDisplayed()
        composeRule.onNodeWithText("3.0 MB").assertIsDisplayed()
    }

    @Test
    fun videoCoverHasPlayButton() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        // 封面是可点击容器，会合并子语义节点；播放按钮需从未合并树查找。
        composeRule.onNodeWithTag("playButton_videoCover", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("原片").assertIsDisplayed()
    }

    @Test
    fun clickingCoverInvokesPlayWithUri() {
        var playedUri: String? = null
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(uri = "content://test/input"),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
                onPlayVideo = { playedUri = it },
            )
        }

        composeRule.onNodeWithTag("videoCover").performClick()

        assertThat(playedUri).isEqualTo("content://test/input")
    }

    @Test
    fun coverWithoutUriHasNoPlayButton() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(uri = null),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithTag("playButton_videoCover", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun infoItemsAreArrangedInThreeColumns() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        val duration = composeRule.onNodeWithTag("infoCell_duration").fetchSemanticsNode().boundsInRoot
        val resolution = composeRule.onNodeWithTag("infoCell_resolution").fetchSemanticsNode().boundsInRoot
        val frameRate = composeRule.onNodeWithTag("infoCell_frameRate").fetchSemanticsNode().boundsInRoot
        val bitrate = composeRule.onNodeWithTag("infoCell_bitrate").fetchSemanticsNode().boundsInRoot
        val size = composeRule.onNodeWithTag("infoCell_size").fetchSemanticsNode().boundsInRoot

        // 第一行：时长 / 分辨率 / 帧率 同一行且从左到右排列。
        assertThat(duration.top).isWithin(4f).of(resolution.top)
        assertThat(resolution.top).isWithin(4f).of(frameRate.top)
        assertThat(duration.left).isLessThan(resolution.left)
        assertThat(resolution.left).isLessThan(frameRate.left)
        // 第二行：码率 / 大小 位于第一行下方且同一行。
        assertThat(bitrate.top).isGreaterThan(duration.bottom)
        assertThat(bitrate.top).isWithin(4f).of(size.top)
        assertThat(bitrate.left).isLessThan(size.left)
    }

    @Test
    fun rotatedVideoShowsSwappedResolution() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                videoPreview = preview(rotationDegrees = 90),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("1080×1920").assertIsDisplayed()
    }

    @Test
    fun noVideoSelectedShowsNoInfoCard() {
        composeRule.setContent {
            MainScreen(state = UiState.Idle, onSelectVideo = {}, onProcess = {}, onCancel = {})
        }

        composeRule.onNodeWithTag("videoCover").assertDoesNotExist()
    }

    @Test
    fun previewRemainsVisibleWhileProcessing() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(ClipProgress.Extracting(chunk = 0, total = 3)),
                videoSelected = true,
                videoPreview = preview(),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithTag("videoCover").assertIsDisplayed()
        composeRule.onNodeWithText("1920×1080").assertIsDisplayed()
    }
}

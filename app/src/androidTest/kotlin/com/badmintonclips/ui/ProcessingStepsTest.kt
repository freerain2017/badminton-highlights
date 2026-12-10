package com.badmintonclips.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.badmintonclips.domain.ClipProgress
import org.junit.Rule
import org.junit.Test

/** 处理中步骤列表：四步常驻、当前步高亮、每步显示总帧数与实时帧数。 */
class ProcessingStepsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun processingShowsAllFourSteps() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(ClipProgress.Extracting(chunk = 0, total = 1, currentFrame = 128, totalFrames = 360)),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("抽帧").assertIsDisplayed()
        composeRule.onNodeWithText("动作识别").assertIsDisplayed()
        composeRule.onNodeWithText("检测回合").assertIsDisplayed()
        composeRule.onNodeWithText("导出成片").assertIsDisplayed()
    }

    @Test
    fun extractingStepShowsCurrentAndTotalFrames() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(ClipProgress.Extracting(chunk = 0, total = 1, currentFrame = 128, totalFrames = 360)),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("128 / 360 帧").assertIsDisplayed()
    }

    @Test
    fun recognizingStepShowsFrameProgress() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(ClipProgress.Inferencing(chunk = 0, total = 1, currentFrame = 200, totalFrames = 360)),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("200 / 360 帧").assertIsDisplayed()
    }

    @Test
    fun detectingStepShowsPredictedPoints() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(ClipProgress.Detecting(totalFrames = 360)),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("360 帧预测点").assertIsDisplayed()
    }

    @Test
    fun exportingStepShowsFrameProgress() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(ClipProgress.Exporting(currentFrame = 45, totalFrames = 90)),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("45 / 90 帧").assertIsDisplayed()
    }

    @Test
    fun processingShowsFourProgressBars() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(ClipProgress.Extracting(chunk = 0, total = 1, currentFrame = 128, totalFrames = 360)),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithTag("stepProgress_extract").assertIsDisplayed()
        composeRule.onNodeWithTag("stepProgress_recognize").assertIsDisplayed()
        composeRule.onNodeWithTag("stepProgress_detect").assertIsDisplayed()
        composeRule.onNodeWithTag("stepProgress_export").assertIsDisplayed()
    }

    @Test
    fun recognizeDoesNotFallBackToPendingWhenNextChunkExtracts() {
        val progress = mutableStateOf<ClipProgress>(
            ClipProgress.Extracting(chunk = 0, total = 2, currentFrame = 180, totalFrames = 360),
        )
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(progress.value),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        progress.value = ClipProgress.Inferencing(chunk = 0, total = 2, currentFrame = 150, totalFrames = 360)
        composeRule.waitForIdle()
        // 第二个分块开始抽帧：动作识别保持进行中，不退回「等待中」
        progress.value = ClipProgress.Extracting(chunk = 1, total = 2, currentFrame = 200, totalFrames = 360)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("200 / 360 帧").assertIsDisplayed()
        composeRule.onNodeWithText("150 / 360 帧").assertIsDisplayed()
        // 仅检测回合与导出成片仍为等待中
        composeRule.onAllNodesWithText("等待中").assertCountEquals(2)
    }

    @Test
    fun extractKeepsCumulativeFramesWhileRecognizing() {
        val progress = mutableStateOf<ClipProgress>(
            ClipProgress.Extracting(chunk = 0, total = 2, currentFrame = 180, totalFrames = 360),
        )
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(progress.value),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        progress.value = ClipProgress.Inferencing(chunk = 0, total = 2, currentFrame = 150, totalFrames = 360)
        composeRule.waitForIdle()

        // 抽帧按累计帧数继续显示，不提前跳满再回退
        composeRule.onNodeWithText("180 / 360 帧").assertIsDisplayed()
        composeRule.onAllNodesWithText("360 / 360 帧").assertCountEquals(0)
    }
}

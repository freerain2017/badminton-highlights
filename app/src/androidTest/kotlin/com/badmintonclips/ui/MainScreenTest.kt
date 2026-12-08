package com.badmintonclips.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.badmintonclips.domain.ClipInterval
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.ExportPlan
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

class MainScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun screenShowsUpdatedTitle() {
        composeRule.setContent {
            MainScreen(state = UiState.Idle, onSelectVideo = {}, onProcess = {}, onCancel = {})
        }

        composeRule.onNodeWithText("羽毛球视频自动剪辑").assertIsDisplayed()
    }

    @Test
    fun idleScreenShowsSelectVideoButton() {
        composeRule.setContent {
            MainScreen(state = UiState.Idle, onSelectVideo = {}, onProcess = {}, onCancel = {})
        }

        composeRule.onNodeWithText("选择视频").assertIsDisplayed()
    }

    @Test
    fun clickingSelectVideoInvokesCallback() {
        var clicked = false
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                onSelectVideo = { clicked = true },
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("选择视频").performClick()

        assertThat(clicked).isTrue()
    }

    @Test
    fun selectedVideoShowsProcessButtonAndClickInvokesCallback() {
        var processed = false
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                onSelectVideo = {},
                onProcess = { processed = true },
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("开始处理").assertIsDisplayed()
        composeRule.onNodeWithText("开始处理").performClick()

        assertThat(processed).isTrue()
    }

    @Test
    fun preparingDisablesProcessButton() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                videoSelected = true,
                preparing = true,
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("准备中…").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun idleScreenWithoutVideoDoesNotShowProcessButton() {
        composeRule.setContent {
            MainScreen(state = UiState.Idle, onSelectVideo = {}, onProcess = {}, onCancel = {})
        }

        composeRule.onAllNodesWithText("开始处理").assertCountEquals(0)
    }

    @Test
    fun processingScreenShowsProgressAndCancel() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Processing(ClipProgress.Done(10)),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("取消").assertIsDisplayed()
    }

    @Test
    fun resultScreenWithSelectedVideoShowsProcessButton() {
        var processed = false
        composeRule.setContent {
            MainScreen(
                state = UiState.Result(
                    intervals = listOf(ClipInterval(0.0, 3.0, false)),
                    exportPlan = ExportPlan(emptyList()),
                    totalDurationSeconds = 60.0,
                ),
                videoSelected = true,
                onSelectVideo = {},
                onProcess = { processed = true },
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("开始处理").assertIsDisplayed().performClick()

        assertThat(processed).isTrue()
    }

    @Test
    fun resultScreenShowsSegmentCount() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Result(
                    intervals = listOf(
                        ClipInterval(0.0, 3.0, false),
                        ClipInterval(10.0, 12.0, false),
                    ),
                    exportPlan = ExportPlan(emptyList()),
                ),
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("共 2 个片段").assertIsDisplayed()
    }
}

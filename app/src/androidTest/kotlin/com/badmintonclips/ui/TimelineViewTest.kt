package com.badmintonclips.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.badmintonclips.domain.ClipInterval
import com.badmintonclips.domain.ExportPlan
import org.junit.Rule
import org.junit.Test

class TimelineViewTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun resultScreenShowsTimelineSummary() {
        composeRule.setContent {
            ResultScreen(
                result = UiState.Result(
                    intervals = listOf(
                        ClipInterval(10.0, 20.0, false),
                        ClipInterval(30.0, 40.0, true),
                    ),
                    exportPlan = ExportPlan(emptyList()),
                    totalDurationSeconds = 60.0,
                ),
                outputPreview = null,
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithText("时间轴").assertIsDisplayed()
        composeRule.onNodeWithText("2 段").assertIsDisplayed()
        composeRule.onNodeWithText("01:00").assertIsDisplayed()
    }

    @Test
    fun resultScreenShowsClippedDuration() {
        composeRule.setContent {
            ResultScreen(
                result = UiState.Result(
                    intervals = listOf(
                        ClipInterval(0.0, 10.0, false),
                        ClipInterval(20.0, 35.0, true),
                    ),
                    exportPlan = ExportPlan(emptyList()),
                    totalDurationSeconds = 60.0,
                ),
                outputPreview = null,
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithText("00:25").assertIsDisplayed()
        composeRule.onNodeWithText("42%").assertIsDisplayed()
    }

    @Test
    fun resultScreenShowsGreatBallCount() {
        composeRule.setContent {
            ResultScreen(
                result = UiState.Result(
                    intervals = listOf(
                        ClipInterval(10.0, 20.0, true),
                        ClipInterval(30.0, 40.0, true),
                    ),
                    exportPlan = ExportPlan(emptyList()),
                    totalDurationSeconds = 60.0,
                ),
                outputPreview = null,
                onNewClip = {},
                onShare = {},
                onReprocess = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithText("2 个").assertIsDisplayed()
    }
}

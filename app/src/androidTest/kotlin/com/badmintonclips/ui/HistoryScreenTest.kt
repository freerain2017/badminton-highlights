package com.badmintonclips.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.badmintonclips.domain.ClipInterval
import com.badmintonclips.domain.HistoryEntry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

class HistoryScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val entry = HistoryEntry(
        createdAtMs = 1_700_000_000_000L,
        sourceName = "比赛A.mp4",
        intervals = listOf(
            ClipInterval(1.0, 3.0, isGreatBall = true),
            ClipInterval(10.0, 12.5, isGreatBall = false),
        ),
        totalDurationSeconds = 60.0,
        outputUri = "content://media/external/video/media/42",
    )

    @Test
    fun givenEntriesWhenShownThenSummaryDisplayed() {
        composeRule.setContent {
            HistoryScreen(entries = listOf(entry), onOpenEntry = {}, onBack = {})
        }

        composeRule.onNodeWithText("比赛A.mp4").assertIsDisplayed()
        composeRule.onNodeWithText("片段 2 段").assertIsDisplayed()
        composeRule.onNodeWithText("精彩球 1 个").assertIsDisplayed()
    }

    @Test
    fun clickingItemOpensEntry() {
        var opened: HistoryEntry? = null
        composeRule.setContent {
            HistoryScreen(entries = listOf(entry), onOpenEntry = { opened = it }, onBack = {})
        }

        composeRule.onAllNodesWithTag("historyItem").assertCountEquals(1)
        composeRule.onNodeWithText("比赛A.mp4").performClick()

        assertThat(opened).isEqualTo(entry)
    }

    @Test
    fun givenNoOutputUriWhenShownThenNotSavedLabelDisplayed() {
        composeRule.setContent {
            HistoryScreen(
                entries = listOf(entry.copy(outputUri = null)),
                onOpenEntry = {},
                onBack = {},
            )
        }

        composeRule.onNodeWithText("成片未保存").assertIsDisplayed()
    }

    @Test
    fun givenEmptyWhenShownThenEmptyHintDisplayed() {
        composeRule.setContent {
            HistoryScreen(entries = emptyList(), onOpenEntry = {}, onBack = {})
        }

        composeRule.onNodeWithText("暂无历史记录").assertIsDisplayed()
        composeRule.onAllNodesWithTag("historyItem").assertCountEquals(0)
    }
}

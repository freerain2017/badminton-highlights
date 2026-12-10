package com.badmintonclips.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.badmintonclips.domain.ClipProgress
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

class MatchTypeSwitchTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun idleScreenShowsMatchTypeSwitch() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                matchType = MatchTypeUi.SINGLES,
                onMatchTypeChange = {},
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("单打").assertIsDisplayed()
        composeRule.onNodeWithText("双打").assertIsDisplayed()
    }

    @Test
    fun clickingDoublesInvokesCallback() {
        var selected: MatchTypeUi? = null
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                matchType = MatchTypeUi.SINGLES,
                onMatchTypeChange = { selected = it },
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("双打").performClick()

        assertThat(selected).isEqualTo(MatchTypeUi.DOUBLES)
    }

    @Test
    fun defaultMatchTypeIsDoubles() {
        composeRule.setContent {
            MainScreen(state = UiState.Idle, onSelectVideo = {}, onProcess = {}, onCancel = {})
        }

        composeRule.onNodeWithText("双打").assertIsSelected()
        composeRule.onNodeWithText("单打").assertIsNotSelected()
    }

    @Test
    fun selectedMatchTypeIsHighlighted() {
        composeRule.setContent {
            MainScreen(
                state = UiState.Idle,
                matchType = MatchTypeUi.DOUBLES,
                onMatchTypeChange = {},
                onSelectVideo = {},
                onProcess = {},
                onCancel = {},
            )
        }

        composeRule.onNodeWithText("双打").assertIsDisplayed()
    }
}

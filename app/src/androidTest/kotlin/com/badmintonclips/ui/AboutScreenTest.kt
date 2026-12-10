package com.badmintonclips.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

class AboutScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun showsRequiredLegalNotices() {
        composeRule.setContent {
            AboutScreen(versionName = "0.1.1", onBack = {})
        }

        composeRule.onNodeWithTag("aboutScreen").assertIsDisplayed()
        composeRule.onNodeWithTag("aboutVersion").assertTextContains("0.1.1")
        composeRule.onNodeWithTag("licenseName").assertTextContains("AGPL-3.0")
        composeRule.onNodeWithTag("modificationNotice").assertIsDisplayed()
        composeRule.onNodeWithTag("warrantyNotice").assertIsDisplayed()
        composeRule.onNodeWithTag("openSource").assertIsDisplayed()
        composeRule.onNodeWithTag("showAgpl").assertIsDisplayed()
        composeRule.onNodeWithTag("showThirdParty").assertIsDisplayed()
    }

    @Test
    fun backButtonInvokesCallback() {
        var back = false
        composeRule.setContent {
            AboutScreen(versionName = "0.1.1", onBack = { back = true })
        }

        composeRule.onNodeWithTag("backFromAbout").performClick()

        assertThat(back).isTrue()
    }

    @Test
    fun agplEntryShowsFullLicenseText() {
        composeRule.setContent {
            AboutScreen(versionName = "0.1.1", onBack = {})
        }

        composeRule.onNodeWithTag("showAgpl").performClick()
        composeRule.onNodeWithTag("licenseText").assertIsDisplayed()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("GNU AFFERO GENERAL PUBLIC LICENSE", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun thirdPartyEntryShowsNotices() {
        composeRule.setContent {
            AboutScreen(versionName = "0.1.1", onBack = {})
        }

        composeRule.onNodeWithTag("showThirdParty").performClick()
        composeRule.onNodeWithTag("licenseText").assertIsDisplayed()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("ncnn", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }
}

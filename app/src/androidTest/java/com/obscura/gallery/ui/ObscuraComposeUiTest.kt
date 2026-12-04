package com.obscura.gallery.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.obscura.gallery.ui.components.ObscuraNavigationRail
import com.obscura.gallery.ui.designsystem.ObscuraTheme
import com.obscura.gallery.ui.designsystem.ThemeMode
import com.obscura.gallery.ui.screens.settings.SettingsPageId
import com.obscura.gallery.ui.screens.settings.SettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ObscuraComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsHomeRendersGroupedSectionsAndAccessibilityLabels() {
        var openedSection: String? = null
        var backPressed = false

        composeRule.setContent {
            ObscuraTheme(themeMode = ThemeMode.TRUE_DARK, dynamicColor = false) {
                SettingsScreen(
                    onBack = { backPressed = true },
                    onLockRequested = {},
                    onOpenSection = { openedSection = it }
                )
            }
        }

        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Protected vault active").assertIsDisplayed()
        composeRule.onNodeWithText(SettingsPageId.SECURITY.title).assertIsDisplayed().performClick()
        assertEquals(SettingsPageId.SECURITY.id, openedSection)

        composeRule.onNodeWithText(SettingsPageId.APPEARANCE.title).assertIsDisplayed()
        composeRule.onNodeWithText("Lock vault").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        assertTrue(backPressed)
    }

    @Test
    fun navigationRailSwitchesTabsAndShowsQuickAddForTabletLayouts() {
        var selectedTab = 0
        composeRule.setContent {
            ObscuraTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                ObscuraNavigationRail(
                    selectedIndex = selectedTab,
                    onSelect = { selectedTab = it },
                    onLaunchCamera = {},
                    onLaunchPicker = {},
                    onLaunchDocPicker = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription("Add or capture").assertIsDisplayed()
        composeRule.onNodeWithText("Albums").assertIsDisplayed().performClick()
        assertEquals(1, selectedTab)
    }
}

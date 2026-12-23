// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * FixupXer - URL Enhancer
 * Copyright (C) 2020-2025  NeatCode Labs
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */


package com.fixupxer

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fixupxer.MainActivity
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.not
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before
import org.junit.After
import com.fixupxer.backup.SettingsSnapshot
import com.fixupxer.utils.BrowserModeUtils
import com.fixupxer.utils.ProxyRoster
import org.junit.runner.RunWith
import androidx.test.espresso.matcher.ViewMatchers.hasSibling
import com.fixupxer.ui.BrowserSettingsActivity
import com.fixupxer.ui.SettingsActivity
import com.fixupxer.utils.AlternativeFrontendCatalog
import com.fixupxer.utils.Constants
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.processing.BrowserConversionMode
import android.view.View
import androidx.test.espresso.matcher.RootMatchers.isDialog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import androidx.test.espresso.matcher.ViewMatchers.isNotChecked
import androidx.recyclerview.widget.RecyclerView
import androidx.test.espresso.contrib.RecyclerViewActions
/**
 * Settings related UI tests
 */
@RunWith(AndroidJUnit4::class)
class SettingsTest {
    private lateinit var originalSettings: SettingsSnapshot
    private var originalAliasEnabled = false
    private val activeScenarios = mutableListOf<ActivityScenario<*>>()

    @Before
    fun isolateSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        originalSettings = PreferencesManager(context).exportSettingsSnapshot()
        originalAliasEnabled = BrowserModeUtils.isBrowserAliasEnabled(context)
        context.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE).edit().clear().commit()
        ProxyRoster.reset()
        PreferencesManager(context) // Initialize all migration keys before launching injected consumers.
        BrowserModeUtils.setBrowserAliasEnabled(context, false)
    }

    @After
    fun restoreSettings() {
        activeScenarios.forEach { runCatching { it.close() } }
        activeScenarios.clear()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(PreferencesManager(context).replaceSettingsSnapshot(originalSettings))
        BrowserModeUtils.setBrowserAliasEnabled(context, originalAliasEnabled)
    }

    private fun launchMainActivity(): ActivityScenario<MainActivity> =
        ActivityScenario.launch(MainActivity::class.java).also { activeScenarios.add(it) }

    @Test
    fun testDominantHandSelectorsMatchScreenSides() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val leftHand = activity.findViewById<View>(R.id.buttonHandLeft)
                val rightHand = activity.findViewById<View>(R.id.buttonHandRight)
                assertTrue(leftHand.left < rightHand.left)
            }
        }
    }
    
    @Test
    fun testAboutDialog() {
        launchMainActivity()
        
        // Open overflow menu
        onView(withContentDescription("More options")).perform(click())
        
        // Wait for menu to appear
        awaitAssertion {
            onView(withText("About")).check(matches(isDisplayed()))
        }
        
        // Click About menu item
        onView(withText("About")).perform(click())
        
        // Wait for dialog
        awaitAssertion {
            // Verify About dialog is shown by checking the title
            onView(withText("About FixupXer"))
                .inRoot(isDialog())
                .check(matches(isDisplayed()))
        }
        
        // Verify version info is displayed
        onView(withText(containsString("Version")))
            .inRoot(isDialog())
            .check(matches(isDisplayed()))
    }
    
    @Test
    fun testHistoryToggleInSettings() {
        launchMainActivity()
        
        // Open history dialog first to access settings
        onView(withId(R.id.buttonHistory))
            .perform(click())
        
        // Wait for dialog
        onView(isRoot()).perform(waitFor(1000))
        
        // Toggle history off
        onView(withId(R.id.switchHistoryEnabled))
            .inRoot(isDialog())
            .perform(click())
        
        // Wait a bit
        onView(isRoot()).perform(waitFor(500))
        
        // Toggle history back on
        onView(withId(R.id.switchHistoryEnabled))
            .inRoot(isDialog())
            .perform(click())
        
        // Verify it's checked
        onView(withId(R.id.switchHistoryEnabled))
            .inRoot(isDialog())
            .check(matches(isChecked()))
    }
    
    @Test
    fun testMaxHistoryEntriesSetting() {
        launchMainActivity()
        
        // First open history dialog
        onView(withId(R.id.buttonHistory))
            .perform(click())
        
        // Wait for history dialog
        onView(isRoot()).perform(waitFor(1000))
        
        // Click max entries button in history dialog
        onView(withId(R.id.btnMaxEntries))
            .inRoot(isDialog())
            .perform(click())
        
        // Wait for dialog
        awaitAssertion {
            // Verify dialog is shown
            onView(withText("Select max entries"))
                .inRoot(isDialog())
                .check(matches(isDisplayed()))
        }
        
        // Verify input field exists
        onView(withId(R.id.editTextMaxEntries))
            .inRoot(isDialog())
            .check(matches(isDisplayed()))
    }
    
    @Test
    fun testBackNavigation() {
        launchMainActivity()
        
        // Open history dialog
        onView(withId(R.id.buttonHistory))
            .perform(click())
        
        // Wait for dialog
        onView(isRoot()).perform(waitFor(1000))
        
        // Click close button
        onView(withId(R.id.btnClose))
            .inRoot(isDialog())
            .perform(click())
        
        // Wait out the bottom sheet settle exit animation, which ignores
        // the animator duration scale, before asserting the activity root.
        awaitAssertion {
            // Verify we're back to main activity
            onView(withId(R.id.buttonProcess))
                .check(matches(isDisplayed()))
        }
    }
    
    @Test
    fun testMaxEntriesValidation() {
        launchMainActivity()
        
        // Open history dialog
        onView(withId(R.id.buttonHistory))
            .perform(click())
        
        awaitAssertion {
            onView(withId(R.id.btnMaxEntries))
                .inRoot(isDialog())
                .check(matches(isDisplayed()))
        }
        
        // Click max entries button
        onView(withId(R.id.btnMaxEntries))
            .inRoot(isDialog())
            .perform(click())
        
        awaitAssertion {
            onView(withId(R.id.editTextMaxEntries))
                .inRoot(isDialog())
                .check(matches(isDisplayed()))
        }
        
        // Clear and enter invalid value (too low); close the keyboard so the
        // IME can't steal window focus when the dialog later dismisses.
        onView(withId(R.id.editTextMaxEntries))
            .inRoot(isDialog())
            .perform(clearText(), typeText("0"), closeSoftKeyboard())
        
        // Try to confirm
        onView(withId(R.id.buttonOk))
            .inRoot(isDialog())
            .perform(click())
        
        // Wait a bit
        awaitAssertion {
            // Dialog should still be open due to validation
            onView(withId(R.id.editTextMaxEntries))
                .inRoot(isDialog())
                .check(matches(isDisplayed()))
        }
        
        // Enter valid value
        onView(withId(R.id.editTextMaxEntries))
            .inRoot(isDialog())
            .perform(clearText(), typeText("50"), closeSoftKeyboard())
        
        // Confirm
        onView(withId(R.id.buttonOk))
            .inRoot(isDialog())
            .perform(click())
        
        // Wait for max-entries sub-dialog to close before reopening the setting
        awaitAssertion {
            onView(withId(R.id.btnMaxEntries))
                .inRoot(isDialog())
                .check(matches(allOf(isDisplayed(), isEnabled())))
        }
        
        // Reopen the compact setting and verify the saved value
        onView(withId(R.id.btnMaxEntries))
            .inRoot(isDialog())
            .perform(click())
        onView(withId(R.id.editTextMaxEntries))
            .inRoot(isDialog())
            .check(matches(withText("50")))
    }
    
    @Test
    fun testHistoryDisabledStopsRecording() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val prefs = context.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE)
            
            // Ensure history is disabled
            prefs.edit().putBoolean("history_enabled", false).commit()
            
            // Launch main activity
            launchMainActivity()
            
            // Process a URL
            onView(withId(R.id.editTextUrl))
                .perform(replaceText("https://www.instagram.com/p/test123/"))
            onView(withId(R.id.buttonProcess)).perform(click())
            
            // Wait for processing
            onView(isRoot()).perform(waitFor(1000))
            
            // Open history dialog
            onView(withId(R.id.buttonHistory))
                .perform(click())
            
            // Verify retained-history recording status when history is disabled
            onView(withText(R.string.history_recording_off_banner))
                .inRoot(isDialog())
                .check(matches(isDisplayed()))
        }
    }
    
    @Test
    fun testConversionDefaultsDialog() {
        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())

            awaitAssertion {
                onView(withText(R.string.conversion_defaults_title))
                    .inRoot(isDialog())
                    .check(matches(isDisplayed()))
            }

            // Every supported row shows a target line; anchor on the X row to avoid ambiguity.
            onView(
                allOf(
                    withId(R.id.textViewPrivacyTargetStatus),
                    hasSibling(withText(R.string.convert_twitter_browser)),
                )
            )
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(allOf(isDisplayed(), withText(R.string.browser_frontend_clean_only))))

            // All seven platforms with Browser conversions are represented.
            onView(withId(R.id.switchBrowserTwitter))
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(isDisplayed()))

            onView(withId(R.id.switchBrowserBluesky))
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(isDisplayed()))

            onView(withId(R.id.switchBrowserReddit))
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(isDisplayed()))

            onView(withId(R.id.switchBrowserPinterest))
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(isDisplayed()))
            onView(withId(R.id.switchBrowserInstagram)).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.switchBrowserTikTok)).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.switchBrowserFacebook)).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }

    @Test
    fun testBrowserControlsRemainAvailableWhenBrowserModeOff() {
        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            onView(withId(R.id.switchBrowserMode))
                .check(matches(isNotChecked()))

            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo())
                .check(matches(allOf(isDisplayed(), isClickable())))

            onView(withId(R.id.textBrowserStatus))
                .perform(nestedScrollTo())
                .check(matches(isDisplayed()))
        }
    }

    @Test
    fun testConfigurationStatusDialog() {
        ActivityScenario.launch(SettingsActivity::class.java).use {
            onView(withId(R.id.configurationStatusNavigation))
                .perform(nestedScrollTo(), click())

            awaitAssertion {
                onView(withText(R.string.configuration_status_title))
                    .inRoot(isDialog())
                    .check(matches(isDisplayed()))
                onView(withText(R.string.configuration_status_detail_browser_off))
                    .inRoot(isDialog())
                    .check(matches(isDisplayed()))
            }
        }
    }

    @Test
    fun testConversionDefaultsRestoreReaderFlow() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE)
                .edit()
                .clear()
                .putBoolean("browser_convert_twitter", true)
                .commit()
            delay(100)
            AlternativeFrontendCatalog.builtInReaders(ProxyPlatform.X).forEach { reader ->
                PreferencesManager(context).disableBuiltIn(ProxyPlatform.X, reader.id)
            }
            delay(100)
        }

        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())

            onView(isRoot()).perform(waitFor(1000))

            onView(
                allOf(
                    withId(R.id.textViewChangePrivacyTarget),
                    hasSibling(withText(R.string.convert_twitter_browser)),
                )
            )
                .inRoot(isDialog())
                .perform(click())

            onView(isRoot()).perform(waitFor(500))

            onView(allOf(withText(R.string.browser_frontend_restore_readers), isDisplayed()))
                .perform(click())

            onView(isRoot()).perform(waitFor(500))

            onView(allOf(withText(containsString(Constants.NITTER_NET_DOMAIN)), isDisplayed()))
                .perform(click())

            onView(isRoot()).perform(waitFor(500))

            onView(withId(R.id.btnSave))
                .inRoot(isDialog())
                .perform(click())

            onView(isRoot()).perform(waitFor(300))

            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val saved = PreferencesManager(context).getBrowserFrontendPreferences().getValue(ProxyPlatform.X)
            assertEquals("x_nitter_net", saved.targetId)
            assertEquals(BrowserConversionMode.READER, saved.mode)
        }
    }

    @Test
    fun testConversionDefaultsRestoreCancelRollsBackRoster() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE)
                .edit()
                .clear()
                .putBoolean("browser_convert_twitter", true)
                .commit()
            delay(100)
            AlternativeFrontendCatalog.builtInReaders(ProxyPlatform.X).forEach { reader ->
                PreferencesManager(context).disableBuiltIn(ProxyPlatform.X, reader.id)
            }
            delay(100)
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val initialDisabled = PreferencesManager(context).getDisabledBuiltIns(ProxyPlatform.X)

        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())

            onView(isRoot()).perform(waitFor(1000))

            onView(
                allOf(
                    withId(R.id.textViewChangePrivacyTarget),
                    hasSibling(withText(R.string.convert_twitter_browser)),
                )
            )
                .inRoot(isDialog())
                .perform(click())

            onView(isRoot()).perform(waitFor(500))

            onView(allOf(withText(R.string.browser_frontend_restore_readers), isDisplayed()))
                .perform(click())

            onView(isRoot()).perform(waitFor(500))

            // Close the picker without choosing a reader, then wait for its
            // dismissal animation before targeting the parent dialog.
            pressBack()
            Thread.sleep(700)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()

            onView(withId(R.id.btnCancel))
                .inRoot(isDialog())
                .perform(click())

            onView(isRoot()).perform(waitFor(300))

            assertEquals(
                initialDisabled,
                PreferencesManager(context).getDisabledBuiltIns(ProxyPlatform.X),
            )
        }
    }

    @Test
    fun testConversionDefaultsPrivacyTargetPickerSave() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE)
                .edit()
                .clear()
                .putBoolean("browser_convert_twitter", true)
                .commit()
            PreferencesManager(context)
            delay(100)
        }

        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())

            onView(isRoot()).perform(waitFor(1000))

            onView(
                allOf(
                    withId(R.id.textViewChangePrivacyTarget),
                    hasSibling(withText(R.string.convert_twitter_browser)),
                )
            )
                .inRoot(isDialog())
                .perform(click())

            // Anchor on a reader target being rendered first: the checks below would
            // pass trivially against the previous dialog if they ran before the picker appeared.
            awaitAssertion {
                onView(allOf(withText(containsString(Constants.NITTER_NET_DOMAIN)), isDisplayed()))
                    .check(matches(isDisplayed()))
            }

            // Browser picker includes eligible embed/readers and shared-roster actions.
            // Experimental automatic targets remain excluded.
            onView(withId(R.id.recyclerViewProxyPicker)).perform(
                RecyclerViewActions.scrollTo<RecyclerView.ViewHolder>(
                    hasDescendant(withText(containsString(Constants.FIXUPX_DOMAIN)))
                )
            )
            onView(withText(containsString(Constants.FIXUPX_DOMAIN))).check(matches(isDisplayed()))
            onView(withText(containsString(Constants.TWIIIT_DOMAIN))).check(doesNotExist())
            onView(withText(R.string.browser_frontend_group_embeds)).check(matches(isDisplayed()))
            onView(withText(R.string.browser_frontend_group_readers)).check(matches(isDisplayed()))
            onView(withId(R.id.buttonEmptyAddCustom)).check(matches(not(isDisplayed())))
            listOf(R.string.proxy_action_add_custom, R.string.proxy_action_edit).forEach { label ->
                onView(withId(R.id.recyclerViewProxyPicker)).perform(
                    RecyclerViewActions.scrollTo<RecyclerView.ViewHolder>(
                        allOf(withId(R.id.buttonProxyAction), withText(label)),
                    )
                )
                onView(allOf(withId(R.id.buttonProxyAction), withText(label), isDisplayed()))
                    .check(matches(isDisplayed()))
            }

            onView(withId(R.id.recyclerViewProxyPicker)).perform(
                RecyclerViewActions.scrollTo<RecyclerView.ViewHolder>(
                    hasDescendant(withText(containsString(Constants.NITTER_NET_DOMAIN))),
                )
            )
            onView(allOf(withText(containsString(Constants.NITTER_NET_DOMAIN)), isDisplayed()))
                .perform(click())

            // The picker dismisses back to the defaults dialog; a fixed wait on isRoot() throws
            // RootViewWithoutFocusException while that transition is in flight.
            awaitAssertion {
                onView(withId(R.id.btnSave))
                    .inRoot(isDialog())
                    .check(matches(isDisplayed()))
            }

            onView(withId(R.id.btnSave))
                .inRoot(isDialog())
                .perform(click())

            val context = InstrumentationRegistry.getInstrumentation().targetContext
            awaitAssertion {
                assertEquals(
                    "x_nitter_net",
                    PreferencesManager(context).getBrowserFrontendPreferences()[ProxyPlatform.X]?.targetId,
                )
            }
        }
    }

    @Test
    fun testPrivacyPickerDragHandleAndBackDismiss() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.targetContext.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putBoolean("browser_convert_twitter", true)
            .commit()
        PreferencesManager(instrumentation.targetContext)

        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())
            instrumentation.waitForIdleSync()

            onView(
                allOf(
                    withId(R.id.textViewChangePrivacyTarget),
                    hasSibling(withText(R.string.convert_twitter_browser)),
                )
            )
                .inRoot(isDialog())
                .perform(click())
            instrumentation.waitForIdleSync()

            onView(withId(R.id.proxyPickerDragHandle)).check(matches(isDisplayed()))
            onView(withId(R.id.recyclerViewProxyPicker)).check(matches(isDisplayed()))

            pressBack()

            // BottomSheetDialog posts its hide animation asynchronously.
            Thread.sleep(500)
            instrumentation.waitForIdleSync()

            onView(withId(R.id.proxyPickerDragHandle)).check(doesNotExist())
            onView(withId(R.id.btnSave))
                .inRoot(isDialog())
                .check(matches(isDisplayed()))
        }
    }
    
    @Test
    fun testConversionDefaultsToggleSaving() {
        runBlocking {
            // Set initial states
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val manager = PreferencesManager(context)
            manager.setBrowserConvertTwitterEnabled(true)
            manager.setBrowserConvertBlueskyEnabled(true)
            manager.setBrowserConvertRedditEnabled(true)
            manager.setBrowserConvertPinterestEnabled(true)
            
            delay(100)
        }
        
        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            // Open conversion defaults dialog
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())

            // Wait for dialog
            onView(isRoot()).perform(waitFor(1000))

            // Toggle Twitter conversion off
            onView(withId(R.id.switchBrowserTwitter))
                .inRoot(isDialog())
                .perform(scrollTo(), click())

            onView(withId(R.id.switchBrowserBluesky))
                .inRoot(isDialog())
                .perform(scrollTo(), click())

            onView(withId(R.id.switchBrowserReddit))
                .inRoot(isDialog())
                .perform(scrollTo(), click())

            // Save
            onView(withId(R.id.btnSave))
                .inRoot(isDialog())
                .perform(click())

            // Verify dialog is dismissed
            onView(withId(R.id.btnSave))
                .check(doesNotExist())

            // Reopen dialog to verify changes were saved
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())

            // Verify toggles are still off
            onView(withId(R.id.switchBrowserTwitter))
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(isNotChecked()))

            onView(withId(R.id.switchBrowserBluesky))
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(isNotChecked()))

            onView(withId(R.id.switchBrowserReddit))
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(isNotChecked()))
        }
    }

    @Test
    fun testConversionDefaultsCancel() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val manager = PreferencesManager(context)
            manager.setBrowserConvertTwitterEnabled(true)
            manager.setBrowserConvertBlueskyEnabled(true)
            manager.setBrowserConvertRedditEnabled(true)
            manager.setBrowserConvertPinterestEnabled(true)

            delay(100)
        }

        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            // Open conversion defaults dialog
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())

            awaitAssertion {
                onView(withText(R.string.conversion_defaults_title))
                    .inRoot(isDialog())
                    .check(matches(isDisplayed()))
            }

            onView(withId(R.id.switchBrowserPinterest))
                .inRoot(isDialog())
                .perform(scrollTo(), click())

            // Cancel
            onView(withId(R.id.btnCancel))
                .inRoot(isDialog())
                .perform(click())

            // Verify dialog is dismissed
            onView(withId(R.id.btnSave))
                .check(doesNotExist())

            // Reopen dialog
            onView(withId(R.id.buttonConversionDefaults))
                .perform(nestedScrollTo(), click())

            onView(withId(R.id.switchBrowserPinterest))
                .inRoot(isDialog())
                .perform(scrollTo())
                .check(matches(isChecked()))
        }
    }
    
    @Test
    fun testBackupAndSavedAppChoicesSectionsVisible() {
        ActivityScenario.launch(SettingsActivity::class.java).use {
            onView(withId(R.id.buttonBackupSettings))
                .perform(nestedScrollTo())
                .check(matches(isDisplayed()))
            onView(withId(R.id.buttonRestoreSettings))
                .check(matches(isDisplayed()))
        }
        ActivityScenario.launch(BrowserSettingsActivity::class.java).use {
            onView(withId(R.id.buttonSavedAppChoices))
                .perform(nestedScrollTo())
                .check(matches(isDisplayed()))
        }
    }
}

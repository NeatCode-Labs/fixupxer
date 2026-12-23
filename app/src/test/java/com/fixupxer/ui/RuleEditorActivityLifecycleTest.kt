// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * FixupXer - URL Enhancer
 * Copyright (C) 2020-2026  NeatCode Labs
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

package com.fixupxer.ui

import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import com.fixupxer.FixupXerApplication
import com.fixupxer.R
import com.fixupxer.backup.LocalBackupManager
import com.fixupxer.presentation.rules.RuleEditorLoadState
import com.fixupxer.presentation.rules.RuleEditorViewModel
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.HostMatchMode
import com.fixupxer.rules.HostScopeEntry
import com.fixupxer.rules.RedirectDecodeMode
import com.fixupxer.rules.RuleAction
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleScope
import com.fixupxer.rules.RuleTestVector
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowAlertDialog
import androidx.appcompat.app.AlertDialog
import com.fixupxer.data.database.CustomRuleDao
import com.fixupxer.data.database.CustomRuleEntity
import com.fixupxer.data.database.FixupXerDatabase
import kotlinx.coroutines.CompletableDeferred
import timber.log.Timber
import java.util.UUID

/**
 * Real Activity lifecycle tests for [RuleEditorActivity], exercising Android's
 * view hierarchy state restoration (`onRestoreInstanceState`), rotation (`recreate()`),
 * and simulated process death (`Bundle` + fresh Activity/ViewModelStore + Room reload).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = FixupXerApplication::class)
@LooperMode(LooperMode.Mode.PAUSED)
class RuleEditorActivityLifecycleTest {

    private lateinit var app: FixupXerApplication
    private lateinit var repository: CustomRuleRepository
    private lateinit var database: FixupXerDatabase

    @Before
    fun setUp() {
        Timber.uprootAll()
        app = RuntimeEnvironment.getApplication() as FixupXerApplication
        val repoField = LocalBackupManager::class.java.getDeclaredField("customRuleRepository").apply {
            isAccessible = true
        }
        repository = repoField.get(app.localBackupManager) as CustomRuleRepository
        val dbField = CustomRuleRepository::class.java.getDeclaredField("database").apply {
            isAccessible = true
        }
        database = dbField.get(repository) as FixupXerDatabase
        runBlocking { repository.clear() }
    }

    @After
    fun tearDown() {
        try {
            shadowOf(Looper.getMainLooper()).idle()
            database.close()
            app.deleteDatabase("fixupxer_database")
        } finally {
            Timber.uprootAll()
        }
    }

    private fun importedRichRule(action: RuleAction): CustomUrlRule = CustomUrlRule(
        id = UUID.randomUUID().toString(),
        name = "Imported Original",
        enabled = true,
        sortOrder = 0,
        phase = RulePhase.POST_CLEAN,
        contexts = setOf(ProcessingProfile.MAIN, ProcessingProfile.BROWSER),
        includeScope = RuleScope.UrlRegex("https://example\\.com/track", ignoreCase = true),
        excludeScopes = listOf(
            RuleScope.UrlRegex("keep-ci", ignoreCase = true),
            RuleScope.UrlRegex("keep-cs", ignoreCase = false),
            RuleScope.AllUrls,
            RuleScope.HostList(
                listOf(
                    HostScopeEntry("exact.example", HostMatchMode.EXACT),
                    HostScopeEntry("sub.example", HostMatchMode.DOMAIN_AND_SUBDOMAINS),
                )
            ),
        ),
        action = action,
        stopAfterMatch = true,
        testVectors = listOf(
            RuleTestVector(
                "https://example.com/track?ok=1",
                "https://example.com/track?ok=1",
            )
        ),
    )

    private fun readViewModel(activity: RuleEditorActivity): RuleEditorViewModel {
        val delegateField = RuleEditorActivity::class.java.getDeclaredField("viewModel\$delegate").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        return (delegateField.get(activity) as Lazy<RuleEditorViewModel>).value
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(10)
        }
        fail("Condition not met within ${timeoutMs}ms")
    }

    @Test
    fun `new rule survives rotation and process death with decodeMode, vectors, invalid draft, and dirty flag`() {
        val controller = Robolectric.buildActivity(RuleEditorActivity::class.java).setup()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()

        // Populate a new ExtractRedirect rule with non-NONE decodeMode, a test vector, and a temporary invalid value
        activity.findViewById<EditText>(R.id.editName).setText("My New Redirect")
        val spinnerAction = activity.findViewById<MaterialAutoCompleteTextView>(R.id.spinnerAction)
        val redirectLabel = activity.getString(R.string.custom_rule_action_redirect)
        spinnerAction.setText(redirectLabel, false)
        spinnerAction.onItemClickListener?.onItemClick(null, null, 4, 4L)

        val spinnerDecode = activity.findViewById<MaterialAutoCompleteTextView>(R.id.spinnerDecodeMode)
        val formOnceLabel = activity.getString(R.string.custom_rule_decode_form_once)
        spinnerDecode.setText(formOnceLabel, false)
        spinnerDecode.onItemClickListener?.onItemClick(null, null, RedirectDecodeMode.FORM_ONCE.ordinal, 0L)

        // Temporarily invalid empty actionValue + non-empty test vector via real Add Test Vector dialog
        activity.findViewById<EditText>(R.id.editActionValue).setText("")
        activity.findViewById<CheckBox>(R.id.checkIgnoreCase).isChecked = true

        val vector = RuleTestVector("https://redir.example/?u=https%3A%2F%2Fdest.example%2F", "https://dest.example/")
        activity.findViewById<View>(R.id.buttonAddTestVector).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowAlertDialog.getLatestDialog() as AlertDialog
        dialog.findViewById<EditText>(R.id.editVectorInput)!!.setText(vector.input)
        dialog.findViewById<EditText>(R.id.editVectorExpected)!!.setText(vector.expected)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        awaitCondition { activity.findViewById<LinearLayout>(R.id.vectorList).childCount == 1 }

        // 1. Rotation (recreate) — runs onSaveInstanceState -> onCreate -> onStart -> onRestoreInstanceState -> onPostCreate
        controller.recreate()
        val rotated = controller.get()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("My New Redirect", rotated.findViewById<EditText>(R.id.editName).text.toString())
        assertEquals(formOnceLabel, rotated.findViewById<MaterialAutoCompleteTextView>(R.id.spinnerDecodeMode).text.toString())
        assertEquals("", rotated.findViewById<EditText>(R.id.editActionValue).text.toString())
        assertTrue(rotated.findViewById<CheckBox>(R.id.checkIgnoreCase).isChecked)
        assertEquals(1, rotated.findViewById<LinearLayout>(R.id.vectorList).childCount)
        assertEquals(listOf(vector), readViewModel(rotated).currentDraft().testVectors)
        assertTrue(readViewModel(rotated).hasUnsavedChanges(readViewModel(rotated).currentDraft()))

        // 2. Process death (save Bundle, destroy, create brand new Activity with fresh ViewModelStore)
        val savedState = Bundle()
        controller.saveInstanceState(savedState)
        controller.pause().stop().destroy()

        val rebornController = Robolectric.buildActivity(RuleEditorActivity::class.java)
            .create(savedState)
            .start()
            .restoreInstanceState(savedState)
            .postCreate(savedState)
            .resume()
            .visible()
        val reborn = rebornController.get()
        shadowOf(Looper.getMainLooper()).idle()

        try {
            assertEquals("My New Redirect", reborn.findViewById<EditText>(R.id.editName).text.toString())
            assertEquals(formOnceLabel, reborn.findViewById<MaterialAutoCompleteTextView>(R.id.spinnerDecodeMode).text.toString())
            assertEquals("", reborn.findViewById<EditText>(R.id.editActionValue).text.toString())
            assertTrue(reborn.findViewById<CheckBox>(R.id.checkIgnoreCase).isChecked)
            assertEquals(1, reborn.findViewById<LinearLayout>(R.id.vectorList).childCount)
            val rebornVm = readViewModel(reborn)
            assertEquals(listOf(vector), rebornVm.currentDraft().testVectors)
            assertTrue(rebornVm.hasUnsavedChanges(rebornVm.currentDraft()))
        } finally {
            rebornController.pause().stop().destroy()
        }
    }

    @Test
    fun `existing imported rule with comma param survives rotation, process death, rename, and save losslessly`() {
        val imported = importedRichRule(
            action = RuleAction.RemoveParams(listOf("a,b", " spaced "), ignoreCase = false),
        )
        runBlocking { repository.save(imported) }

        val intent = Intent(app, RuleEditorActivity::class.java).apply {
            putExtra(RuleEditorActivity.EXTRA_RULE_ID, imported.id)
        }
        val controller = Robolectric.buildActivity(RuleEditorActivity::class.java, intent).setup()
        val activity = controller.get()
        val vm1 = readViewModel(activity)
        awaitCondition { vm1.loadState.value is RuleEditorLoadState.LoadedExisting }
        shadowOf(Looper.getMainLooper()).idle()

        // Untouched imported rule must report clean dirty state & show its vector
        assertFalse(vm1.hasUnsavedChanges(vm1.currentDraft()))
        assertEquals(1, activity.findViewById<LinearLayout>(R.id.vectorList).childCount)

        // Process death BEFORE any user edit: onRestoreInstanceState must NOT mark dirty or clobber vectors/ignoreCase/excludes
        val untouchedState = Bundle()
        controller.saveInstanceState(untouchedState)
        controller.pause().stop().destroy()

        val rebornUntouchedController = Robolectric.buildActivity(RuleEditorActivity::class.java, intent)
            .create(untouchedState)
            .start()
            .restoreInstanceState(untouchedState)
            .postCreate(untouchedState)
            .resume()
            .visible()
        val rebornUntouched = rebornUntouchedController.get()
        val rebornUntouchedVm = readViewModel(rebornUntouched)
        awaitCondition { rebornUntouchedVm.loadState.value is RuleEditorLoadState.LoadedExisting }
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Untouched process-death restore must remain clean", rebornUntouchedVm.hasUnsavedChanges(rebornUntouchedVm.currentDraft()))
        assertFalse("Untouched process-death restore must not set user draft", rebornUntouchedVm.hasRestoredOrUserDraft)
        assertEquals(1, rebornUntouched.findViewById<LinearLayout>(R.id.vectorList).childCount)
        assertEquals(true, rebornUntouchedVm.currentDraft().preservedIncludeRegexIgnoreCase)

        // Now rename ONLY the rule name, rotate, survive another process death, then Save!
        rebornUntouched.findViewById<EditText>(R.id.editName).setText("Renamed Comma Rule")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(rebornUntouchedVm.hasUnsavedChanges(rebornUntouchedVm.currentDraft()))

        rebornUntouchedController.recreate()
        val rotated = rebornUntouchedController.get()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Renamed Comma Rule", rotated.findViewById<EditText>(R.id.editName).text.toString())
        assertEquals(1, rotated.findViewById<LinearLayout>(R.id.vectorList).childCount)

        val editedState = Bundle()
        rebornUntouchedController.saveInstanceState(editedState)
        rebornUntouchedController.pause().stop().destroy()

        val finalController = Robolectric.buildActivity(RuleEditorActivity::class.java, intent)
            .create(editedState)
            .start()
            .restoreInstanceState(editedState)
            .postCreate(editedState)
            .resume()
            .visible()
        val finalActivity = finalController.get()
        val finalVm = readViewModel(finalActivity)
        awaitCondition { finalVm.loadState.value is RuleEditorLoadState.LoadedExisting }
        shadowOf(Looper.getMainLooper()).idle()

        try {
            assertEquals("Renamed Comma Rule", finalActivity.findViewById<EditText>(R.id.editName).text.toString())
            assertTrue(finalActivity.findViewById<View>(R.id.buttonSave).isEnabled)
            assertEquals(1, finalActivity.findViewById<LinearLayout>(R.id.vectorList).childCount)

            finalActivity.findViewById<View>(R.id.buttonSave).performClick()
            awaitCondition { finalActivity.isFinishing }
            shadowOf(Looper.getMainLooper()).idle()

            val persisted = runBlocking { repository.getRule(imported.id) }
            assertNotNull(persisted)
            requireNotNull(persisted)
            assertEquals(imported.id, persisted.id)
            assertEquals("Renamed Comma Rule", persisted.name)
            assertEquals(imported.enabled, persisted.enabled)
            assertEquals(imported.sortOrder, persisted.sortOrder)
            assertEquals(imported.phase, persisted.phase)
            assertEquals(imported.contexts, persisted.contexts)
            assertEquals(imported.includeScope, persisted.includeScope)
            assertEquals(imported.excludeScopes, persisted.excludeScopes)
            assertEquals(
                "RemoveParams with comma/spaces must stay lossless after rename & save",
                imported.action,
                persisted.action,
            )
            assertEquals(imported.stopAfterMatch, persisted.stopAfterMatch)
            assertEquals(imported.testVectors, persisted.testVectors)
        } finally {
            finalController.pause().stop().destroy()
        }
    }

    @Test
    fun `existing ExtractRedirect with non-NONE decodeMode and spaces survives process death rename and save`() {
        val imported = importedRichRule(
            action = RuleAction.ExtractRedirect(
                parameterName = " target ",
                ignoreCase = false,
                decodeMode = RedirectDecodeMode.PERCENT_ONCE,
            ),
        ).copy(
            testVectors = listOf(
                RuleTestVector(
                    "https://example.com/track?%20target%20=https%3A%2F%2Fdest.example%2Fa",
                    "https://dest.example/a",
                )
            ),
            enabled = false,
        )
        runBlocking { repository.save(imported) }

        val intent = Intent(app, RuleEditorActivity::class.java).apply {
            putExtra(RuleEditorActivity.EXTRA_RULE_ID, imported.id)
        }
        val controller = Robolectric.buildActivity(RuleEditorActivity::class.java, intent).setup()
        val activity = controller.get()
        val vm = readViewModel(activity)
        awaitCondition { vm.loadState.value is RuleEditorLoadState.LoadedExisting }
        shadowOf(Looper.getMainLooper()).idle()

        activity.findViewById<EditText>(R.id.editName).setText("Renamed Redirect Rule")
        shadowOf(Looper.getMainLooper()).idle()

        val savedState = Bundle()
        controller.saveInstanceState(savedState)
        controller.pause().stop().destroy()

        val rebornController = Robolectric.buildActivity(RuleEditorActivity::class.java, intent)
            .create(savedState)
            .start()
            .restoreInstanceState(savedState)
            .postCreate(savedState)
            .resume()
            .visible()
        val reborn = rebornController.get()
        val rebornVm = readViewModel(reborn)
        awaitCondition { rebornVm.loadState.value is RuleEditorLoadState.LoadedExisting }
        shadowOf(Looper.getMainLooper()).idle()

        try {
            val expectedDecodeLabel = reborn.getString(R.string.custom_rule_decode_percent_once)
            assertEquals(
                expectedDecodeLabel,
                reborn.findViewById<MaterialAutoCompleteTextView>(R.id.spinnerDecodeMode).text.toString(),
            )
            reborn.findViewById<View>(R.id.buttonSave).performClick()
            awaitCondition { reborn.isFinishing }
            shadowOf(Looper.getMainLooper()).idle()
            val persisted = requireNotNull(runBlocking { repository.getRule(imported.id) })
            assertEquals(imported.action, persisted.action)
            assertEquals(imported.includeScope, persisted.includeScope)
            assertEquals(imported.excludeScopes, persisted.excludeScopes)
            assertEquals(imported.testVectors, persisted.testVectors)
        } finally {
            rebornController.pause().stop().destroy()
        }
    }

    @Test
    fun `vector buttons and form inputs stay disabled while existing rule is still loading from Room`() {
        val imported = importedRichRule(
            action = RuleAction.RemoveParams(listOf("utm_source"), ignoreCase = false),
        )
        runBlocking { repository.save(imported) }

        val ruleDaoField = CustomRuleRepository::class.java.getDeclaredField("ruleDao").apply {
            isAccessible = true
        }
        val originalDao = ruleDaoField.get(repository) as CustomRuleDao
        val queryEntered = CompletableDeferred<Unit>()
        val allowLoad = CompletableDeferred<Unit>()
        ruleDaoField.set(
            repository,
            object : CustomRuleDao by originalDao {
                override suspend fun getById(id: String): CustomRuleEntity? {
                    queryEntered.complete(Unit)
                    allowLoad.await()
                    return originalDao.getById(id)
                }
            },
        )

        val intent = Intent(app, RuleEditorActivity::class.java).apply {
            putExtra(RuleEditorActivity.EXTRA_RULE_ID, imported.id)
        }
        val controller = Robolectric.buildActivity(RuleEditorActivity::class.java, intent)
            .create()
            .start()
            .postCreate(null)
            .resume()
            .visible()
        val activity = controller.get()
        val vm = readViewModel(activity)

        try {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Room getById should be in flight", queryEntered.isCompleted)
            assertEquals(RuleEditorLoadState.LoadingExisting, vm.loadState.value)
            assertFalse(activity.findViewById<View>(R.id.editName).isEnabled)
            assertFalse(activity.findViewById<View>(R.id.buttonSave).isEnabled)
            assertFalse(
                "Add test vector button must stay disabled while LoadingExisting",
                activity.findViewById<View>(R.id.buttonAddTestVector).isEnabled,
            )
            assertFalse(
                "Run all vectors button must stay disabled while LoadingExisting",
                activity.findViewById<View>(R.id.buttonRunAllTestVectors).isEnabled,
            )
            assertFalse(
                "Test Lab run button must stay disabled while LoadingExisting",
                activity.findViewById<View>(R.id.buttonRunTest).isEnabled,
            )

            // Attempting to click Add vector during LoadingExisting must not open a dialog.
            ShadowAlertDialog.reset()
            activity.findViewById<View>(R.id.buttonAddTestVector).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(null, ShadowAlertDialog.getLatestDialog())

            // Release the suspended Room load and verify hydration enables all controls.
            allowLoad.complete(Unit)
            awaitCondition { vm.loadState.value is RuleEditorLoadState.LoadedExisting }
            shadowOf(Looper.getMainLooper()).idle()

            assertTrue(activity.findViewById<View>(R.id.editName).isEnabled)
            assertTrue(activity.findViewById<View>(R.id.buttonSave).isEnabled)
            assertTrue(activity.findViewById<View>(R.id.buttonAddTestVector).isEnabled)
            assertTrue(activity.findViewById<View>(R.id.buttonRunAllTestVectors).isEnabled)
            assertTrue(activity.findViewById<View>(R.id.buttonRunTest).isEnabled)
            assertEquals(imported.name, activity.findViewById<EditText>(R.id.editName).text.toString())
            val vectorList = activity.findViewById<LinearLayout>(R.id.vectorList)
            assertEquals(1, vectorList.childCount)
            assertTrue(vectorList.getChildAt(0).findViewById<View>(R.id.buttonDeleteTestVector).isEnabled)
        } finally {
            allowLoad.complete(Unit)
            ruleDaoField.set(repository, originalDao)
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `RemoveParams and KeepOnlyParams with internal newlines survive process death rename and save losslessly`() {
        val cases = listOf(
            RuleAction.RemoveParams(listOf("a\nb", "c\r\nd"), ignoreCase = false),
            RuleAction.KeepOnlyParams(listOf("keep\nme", "keep,two"), ignoreCase = true),
        )
        cases.forEachIndexed { idx, action ->
            val imported = importedRichRule(action = action).copy(name = "Newline Rule $idx")
            runBlocking { repository.save(imported) }

            val intent = Intent(app, RuleEditorActivity::class.java).apply {
                putExtra(RuleEditorActivity.EXTRA_RULE_ID, imported.id)
            }
            val controller = Robolectric.buildActivity(RuleEditorActivity::class.java, intent).setup()
            val activity = controller.get()
            val vm = readViewModel(activity)
            awaitCondition { vm.loadState.value is RuleEditorLoadState.LoadedExisting }
            shadowOf(Looper.getMainLooper()).idle()

            activity.findViewById<EditText>(R.id.editName).setText("Renamed Newline Rule $idx")
            shadowOf(Looper.getMainLooper()).idle()

            val savedState = Bundle()
            controller.saveInstanceState(savedState)
            controller.pause().stop().destroy()

            val rebornController = Robolectric.buildActivity(RuleEditorActivity::class.java, intent)
                .create(savedState)
                .start()
                .restoreInstanceState(savedState)
                .postCreate(savedState)
                .resume()
                .visible()
            val reborn = rebornController.get()
            val rebornVm = readViewModel(reborn)
            awaitCondition { rebornVm.loadState.value is RuleEditorLoadState.LoadedExisting }
            shadowOf(Looper.getMainLooper()).idle()

            try {
                reborn.findViewById<View>(R.id.buttonSave).performClick()
                awaitCondition { reborn.isFinishing }
                shadowOf(Looper.getMainLooper()).idle()

                val persisted = requireNotNull(runBlocking { repository.getRule(imported.id) })
                assertEquals("Renamed Newline Rule $idx", persisted.name)
                assertEquals("Action must preserve internal newlines verbatim", imported.action, persisted.action)
                assertEquals(imported.includeScope, persisted.includeScope)
                assertEquals(imported.excludeScopes, persisted.excludeScopes)
                assertEquals(imported.testVectors, persisted.testVectors)
            } finally {
                rebornController.pause().stop().destroy()
            }
        }
    }

    @Test
    fun `saving locks teach-infer controls, keeps inputs locked across stop-start, and preserves concurrent draft edits in ViewModel`() {
        val ruleDaoField = CustomRuleRepository::class.java.getDeclaredField("ruleDao").apply {
            isAccessible = true
        }
        val originalDao = ruleDaoField.get(repository) as CustomRuleDao
        val upsertEntered = CompletableDeferred<Unit>()
        val allowUpsertFinish = CompletableDeferred<Unit>()
        ruleDaoField.set(
            repository,
            object : CustomRuleDao by originalDao {
                override suspend fun upsert(rule: CustomRuleEntity) {
                    upsertEntered.complete(Unit)
                    allowUpsertFinish.await()
                    originalDao.upsert(rule)
                }
            },
        )

        val controller = Robolectric.buildActivity(RuleEditorActivity::class.java).setup()
        val activity = controller.get()
        val vm = readViewModel(activity)
        try {
            shadowOf(Looper.getMainLooper()).idle()
            activity.findViewById<EditText>(R.id.editName).setText("Locked During Save")
            shadowOf(Looper.getMainLooper()).idle()

            activity.findViewById<View>(R.id.buttonSave).performClick()
            awaitCondition { upsertEntered.isCompleted }
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse("buttonSave must be disabled during save", activity.findViewById<View>(R.id.buttonSave).isEnabled)
            assertFalse("editName must be disabled during save", activity.findViewById<View>(R.id.editName).isEnabled)
            assertFalse("buttonInferExample must be disabled during save", activity.findViewById<View>(R.id.buttonInferExample).isEnabled)
            assertFalse("buttonTeachToggle must be disabled during save", activity.findViewById<View>(R.id.buttonTeachToggle).isEnabled)

            // Returning to STARTED while save is still in flight must NOT re-enable form controls
            controller.pause().stop().start().resume()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse("editName must remain disabled after stop-start during save", activity.findViewById<View>(R.id.editName).isEnabled)
            assertFalse("buttonSave must remain disabled after stop-start during save", activity.findViewById<View>(R.id.buttonSave).isEnabled)
            assertFalse("buttonInferExample must remain disabled after stop-start during save", activity.findViewById<View>(R.id.buttonInferExample).isEnabled)

            // Simulate a concurrent ViewModel draft mutation before save returns: ViewModel must NOT wipe it
            val newerDraft = vm.currentDraft().copy(name = "Newer Concurrent Draft")
            vm.updateDraft(newerDraft, markUserEdited = true)

            allowUpsertFinish.complete(Unit)
            awaitCondition {
                vm.loadState.value is RuleEditorLoadState.LoadedExisting &&
                    !vm.isSaveInProgress
            }
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse("Activity must stay open when a concurrent draft mutation happened during save", activity.isFinishing)
            assertEquals("Newer Concurrent Draft", vm.currentDraft().name)
            assertEquals("Newer Concurrent Draft", activity.findViewById<EditText>(R.id.editName).text.toString())
            assertTrue("Concurrent draft must remain marked edited", vm.hasRestoredOrUserDraft)
            assertTrue("Controls must re-enable after save returns without finishing", activity.findViewById<View>(R.id.editName).isEnabled)
            assertTrue("Save button must re-enable after save returns without finishing", activity.findViewById<View>(R.id.buttonSave).isEnabled)

            // Saving the new rule a SECOND time must update the same rule ID instead of creating a duplicate
            ruleDaoField.set(repository, originalDao)
            activity.findViewById<View>(R.id.buttonSave).performClick()
            awaitCondition { activity.isFinishing }
            shadowOf(Looper.getMainLooper()).idle()

            val allRules = runBlocking { repository.getRules() }
            assertEquals("Second save of new rule must NOT create a duplicate", 1, allRules.size)
            assertEquals("Newer Concurrent Draft", allRules.single().name)
        } finally {
            allowUpsertFinish.complete(Unit)
            ruleDaoField.set(repository, originalDao)
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `recreate during in-flight save preserves vectors and finishes or unlocks cleanly for new and existing rules`() {
        val ruleDaoField = CustomRuleRepository::class.java.getDeclaredField("ruleDao").apply {
            isAccessible = true
        }
        val originalDao = ruleDaoField.get(repository) as CustomRuleDao

        // --- Case 1: New rule with 1 test vector rotated while upsert is blocked ---
        run {
            val upsertEntered = CompletableDeferred<Unit>()
            val allowUpsert = CompletableDeferred<Unit>()
            ruleDaoField.set(
                repository,
                object : CustomRuleDao by originalDao {
                    override suspend fun upsert(rule: CustomRuleEntity) {
                        upsertEntered.complete(Unit)
                        allowUpsert.await()
                        originalDao.upsert(rule)
                    }
                },
            )
            val controller = Robolectric.buildActivity(RuleEditorActivity::class.java).setup()
            try {
                val activity = controller.get()
                shadowOf(Looper.getMainLooper()).idle()
                activity.findViewById<EditText>(R.id.editName).setText("Rotate New Rule")
                val vector = RuleTestVector("https://example.com/?a=1", "https://example.com/")
                activity.findViewById<View>(R.id.buttonAddTestVector).performClick()
                shadowOf(Looper.getMainLooper()).idle()
                val dialog = ShadowAlertDialog.getLatestDialog() as AlertDialog
                dialog.findViewById<EditText>(R.id.editVectorInput)!!.setText(vector.input)
                dialog.findViewById<EditText>(R.id.editVectorExpected)!!.setText(vector.expected)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                awaitCondition { activity.findViewById<LinearLayout>(R.id.vectorList).childCount == 1 }

                // onSaveInstanceState without edits must not bump draftRevision or cause a spurious duplicate
                val vmBefore = readViewModel(activity)
                val revBeforeSaveState = vmBefore.draftRevision
                controller.saveInstanceState(Bundle())
                assertEquals("Unchanged saveInstanceState must not bump draftRevision", revBeforeSaveState, vmBefore.draftRevision)

                activity.findViewById<View>(R.id.buttonSave).performClick()
                awaitCondition { upsertEntered.isCompleted }
                shadowOf(Looper.getMainLooper()).idle()

                // Rotate while save is in flight
                controller.recreate()
                val rotated = controller.get()
                shadowOf(Looper.getMainLooper()).idle()

                assertEquals(
                    "Rotated activity during save must still apply draft vectors",
                    1,
                    rotated.findViewById<LinearLayout>(R.id.vectorList).childCount,
                )
                assertFalse("Save must stay locked after recreate while still saving", rotated.findViewById<View>(R.id.buttonSave).isEnabled)

                allowUpsert.complete(Unit)
                awaitCondition { rotated.isFinishing }
                shadowOf(Looper.getMainLooper()).idle()

                val persisted = runBlocking { repository.getRules() }
                assertEquals(1, persisted.size)
                assertEquals("Rotate New Rule", persisted.single().name)
                assertEquals(listOf(vector), persisted.single().testVectors)
            } finally {
                allowUpsert.complete(Unit)
                ruleDaoField.set(repository, originalDao)
                controller.pause().stop().destroy()
            }
        }

        // --- Case 2: Existing rule with 1 test vector rotated while upsert is blocked + concurrent edit ---
        run {
            runBlocking { repository.clear() }
            val existing = importedRichRule(
                action = RuleAction.RemoveParams(listOf("a,b"), ignoreCase = false),
            )
            runBlocking { repository.save(existing) }

            val upsertEntered = CompletableDeferred<Unit>()
            val allowUpsert = CompletableDeferred<Unit>()
            ruleDaoField.set(
                repository,
                object : CustomRuleDao by originalDao {
                    override suspend fun upsert(rule: CustomRuleEntity) {
                        upsertEntered.complete(Unit)
                        allowUpsert.await()
                        originalDao.upsert(rule)
                    }
                },
            )
            val intent = Intent(app, RuleEditorActivity::class.java).apply {
                putExtra(RuleEditorActivity.EXTRA_RULE_ID, existing.id)
            }
            val controller = Robolectric.buildActivity(RuleEditorActivity::class.java, intent).setup()
            try {
                val activity = controller.get()
                val vm = readViewModel(activity)
                awaitCondition { vm.loadState.value is RuleEditorLoadState.LoadedExisting }
                shadowOf(Looper.getMainLooper()).idle()

                activity.findViewById<EditText>(R.id.editName).setText("Rotate Existing First")
                shadowOf(Looper.getMainLooper()).idle()

                activity.findViewById<View>(R.id.buttonSave).performClick()
                awaitCondition { upsertEntered.isCompleted }
                shadowOf(Looper.getMainLooper()).idle()

                controller.recreate()
                val rotated = controller.get()
                val rotatedVm = readViewModel(rotated)
                shadowOf(Looper.getMainLooper()).idle()

                assertEquals(1, rotated.findViewById<LinearLayout>(R.id.vectorList).childCount)
                assertFalse(rotated.findViewById<View>(R.id.buttonSave).isEnabled)

                // Inject newer draft in VM while rotated save is still running -> rotated activity must stay open & unlock!
                rotatedVm.updateDraft(rotatedVm.currentDraft().copy(name = "Rotate Existing Second"), markUserEdited = true)
                allowUpsert.complete(Unit)
                awaitCondition { !rotatedVm.isSaveInProgress && rotated.findViewById<View>(R.id.buttonSave).isEnabled }
                shadowOf(Looper.getMainLooper()).idle()

                assertFalse("Rotated activity must stay open on newer concurrent draft", rotated.isFinishing)
                assertEquals("Rotate Existing Second", rotated.findViewById<EditText>(R.id.editName).text.toString())
                assertEquals(1, rotated.findViewById<LinearLayout>(R.id.vectorList).childCount)

                // Re-saving after rotation must preserve lossless action & vectors without duplicates
                ruleDaoField.set(repository, originalDao)
                rotated.findViewById<View>(R.id.buttonSave).performClick()
                awaitCondition { rotated.isFinishing }
                shadowOf(Looper.getMainLooper()).idle()

                val all = runBlocking { repository.getRules() }
                assertEquals(1, all.size)
                assertEquals(existing.id, all.single().id)
                assertEquals("Rotate Existing Second", all.single().name)
                assertEquals(existing.action, all.single().action)
                assertEquals(existing.testVectors, all.single().testVectors)
            } finally {
                allowUpsert.complete(Unit)
                ruleDaoField.set(repository, originalDao)
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun `delayed inferRuleFromExample discards stale result when user edits rule during redundancy check`() {
        val ruleDaoField = CustomRuleRepository::class.java.getDeclaredField("ruleDao").apply {
            isAccessible = true
        }
        val originalDao = ruleDaoField.get(repository) as CustomRuleDao
        val getAllEntered = CompletableDeferred<Unit>()
        val allowGetAllFinish = CompletableDeferred<Unit>()
        val interceptEnabled = java.util.concurrent.atomic.AtomicBoolean(false)
        ruleDaoField.set(
            repository,
            object : CustomRuleDao by originalDao {
                override suspend fun getAll(): List<CustomRuleEntity> {
                    if (interceptEnabled.get()) {
                        getAllEntered.complete(Unit)
                        allowGetAllFinish.await()
                    }
                    return originalDao.getAll()
                }
            },
        )

        val controller = Robolectric.buildActivity(RuleEditorActivity::class.java).setup()
        val activity = controller.get()
        val vm = readViewModel(activity)
        try {
            shadowOf(Looper.getMainLooper()).idle()
            // Enable custom rules so isExampleRedundant calls repository.awaitSnapshot() -> ruleDao.getAll()
            repository.setEnabled(true)
            val initializedField = CustomRuleRepository::class.java.getDeclaredField("initialized").apply {
                isAccessible = true
            }
            initializedField.setBoolean(repository, false)
            interceptEnabled.set(true)

            activity.findViewById<View>(R.id.buttonTeachToggle).performClick()
            activity.findViewById<EditText>(R.id.editExampleBefore)
                .setText("https://example.com/article?id=42&track_me=1")
            activity.findViewById<EditText>(R.id.editExampleDesired)
                .setText("https://example.com/article?id=42")
            shadowOf(Looper.getMainLooper()).idle()

            activity.findViewById<View>(R.id.buttonInferExample).performClick()
            awaitCondition { getAllEntered.isCompleted }

            // User edits rule name while isExampleRedundant() is still suspended
            activity.findViewById<EditText>(R.id.editName).setText("User Edited While Inferring")
            shadowOf(Looper.getMainLooper()).idle()

            interceptEnabled.set(false)
            allowGetAllFinish.complete(Unit)
            Thread.sleep(100)
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(
                "Delayed infer must not overwrite newer user edit",
                "User Edited While Inferring",
                activity.findViewById<EditText>(R.id.editName).text.toString(),
            )
            assertEquals("User Edited While Inferring", vm.currentDraft().name)
        } finally {
            interceptEnabled.set(false)
            allowGetAllFinish.complete(Unit)
            repository.setEnabled(false)
            ruleDaoField.set(repository, originalDao)
            controller.pause().stop().destroy()
        }
    }
}

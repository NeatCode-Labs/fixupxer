// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * FixupXer - URL Enhancer
 * Copyright (C) 2020-2026  NeatCode Labs
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.fixupxer.presentation.rules

import androidx.lifecycle.SavedStateHandle
import com.fixupxer.PreferencesManager
import com.fixupxer.domain.repository.UrlRepository
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.processing.UrlProcessingOrchestrator
import com.fixupxer.rules.CustomRuleEngine
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.HostMatchMode
import com.fixupxer.rules.HostScopeEntry
import com.fixupxer.rules.RedirectDecodeMode
import com.fixupxer.rules.RuleAction
import com.fixupxer.rules.RuleActionExecutor
import com.fixupxer.rules.RuleBundleCodec
import com.fixupxer.rules.RuleCompiler
import com.fixupxer.rules.RuleExampleInference
import com.fixupxer.rules.RuleMatcher
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleScope
import com.fixupxer.rules.RuleTestVector
import com.fixupxer.rules.RuleVectorRunner
import com.fixupxer.ui.RuleEditorActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RuleEditorLifecycleAndLosslessTest {
    private val testDispatcher = StandardTestDispatcher()
    private val bundleCodec = RuleBundleCodec()
    private val compiler = RuleCompiler()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun richImportedRule(): CustomUrlRule = CustomUrlRule(
        id = UUID.randomUUID().toString(),
        name = "Imported Rich Rule",
        enabled = true,
        sortOrder = 7,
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
            RuleScope.ExactHost("pin.example"),
            RuleScope.DomainAndSubdomains("wild.example"),
        ),
        action = RuleAction.RemoveParams(listOf("utm_source", "ref"), ignoreCase = false),
        stopAfterMatch = true,
        testVectors = listOf(
            RuleTestVector(
                "https://example.com/track?utm_source=1&keep=2",
                "https://example.com/track?keep=2"
            )
        ),
        createdAt = 123456789L,
        updatedAt = 987654321L,
    )

    private fun createViewModel(
        handle: SavedStateHandle,
        repository: CustomRuleRepository,
    ): RuleEditorViewModel {
        val normalizer = UrlNormalizer()
        val engine = CustomRuleEngine(RuleMatcher(normalizer), RuleActionExecutor(normalizer))
        return RuleEditorViewModel(
            savedStateHandle = handle,
            repository = repository,
            compiler = compiler,
            vectorRunner = RuleVectorRunner(compiler, engine),
            exampleInference = RuleExampleInference(normalizer),
            orchestrator = mock<UrlProcessingOrchestrator>(),
            preferences = mock<PreferencesManager>(),
            urlRepository = mock<UrlRepository>(),
        )
    }

    @Test
    fun `lossless round-trip across process death rename preserves all imported semantics`() {
        val imported = richImportedRule()
        val initialDraft = RuleEditorFormCodec.fromRule(imported, bundleCodec)
        // Simulate process death serialization through SavedStateHandle JSON
        val restoredDraft = requireNotNull(
            RuleEditorFormCodec.decodeDraft(RuleEditorFormCodec.encodeDraft(initialDraft))
        )
        val renamedDraft = restoredDraft.copy(name = "Renamed Imported Rule")
        val rebuilt = RuleEditorFormCodec.toRule(renamedDraft, imported, bundleCodec)

        assertEquals(imported.id, rebuilt.id)
        assertEquals("Renamed Imported Rule", rebuilt.name)
        assertEquals(imported.enabled, rebuilt.enabled)
        assertEquals(imported.sortOrder, rebuilt.sortOrder)
        assertEquals(imported.phase, rebuilt.phase)
        assertEquals(imported.contexts, rebuilt.contexts)
        assertEquals(imported.includeScope, rebuilt.includeScope)
        assertEquals(imported.excludeScopes, rebuilt.excludeScopes)
        assertEquals(imported.action, rebuilt.action)
        assertEquals(imported.stopAfterMatch, rebuilt.stopAfterMatch)
        assertEquals(imported.testVectors, rebuilt.testVectors)
        assertEquals(imported.createdAt, rebuilt.createdAt)
    }

    @Test
    fun `lossless round-trip preserves commas, newlines, and significant spaces in RemoveParams KeepOnlyParams and ExtractRedirect`() {
        val actions = listOf(
            RuleAction.RemoveParams(listOf("a,b", " spaced ", "a\nb", "c\r\nd", "plain"), ignoreCase = true),
            RuleAction.KeepOnlyParams(listOf("k,1", " lead", "trail ", "k\n1", "k\r2"), ignoreCase = false),
            RuleAction.ExtractRedirect(
                parameterName = " redir,target ",
                ignoreCase = true,
                decodeMode = RedirectDecodeMode.FORM_ONCE,
            ),
        )
        actions.forEach { action ->
            val imported = richImportedRule().copy(action = action)
            val draft = RuleEditorFormCodec.fromRule(imported, bundleCodec)
            // Simulate process death serialization + rename only
            val restored = requireNotNull(
                RuleEditorFormCodec.decodeDraft(RuleEditorFormCodec.encodeDraft(draft))
            )
            val renamed = restored.copy(name = "Renamed Only")
            val rebuilt = RuleEditorFormCodec.toRule(renamed, imported, bundleCodec)

            assertEquals("Action must stay identical for $action", imported.action, rebuilt.action)
            assertEquals(imported.includeScope, rebuilt.includeScope)
            assertEquals(imported.excludeScopes, rebuilt.excludeScopes)
            assertEquals(imported.testVectors, rebuilt.testVectors)
            assertEquals("Renamed Only", rebuilt.name)
        }
    }

    @Test
    fun `editing excludes text still preserves per-exclude ignoreCase, AllUrls, and HostList EXACT`() {
        val imported = richImportedRule()
        val draft = RuleEditorFormCodec.fromRule(imported, bundleCodec)
        val editedDraft = draft.copy(
            excludesText = draft.excludesText + "\n=added.example"
        )
        val rebuilt = RuleEditorFormCodec.toRule(editedDraft, imported, bundleCodec)

        assertEquals(
            imported.excludeScopes + RuleScope.ExactHost("added.example"),
            rebuilt.excludeScopes
        )
    }

    @Test
    fun `late Room emit after process death sets original without overwriting restored draft`() = runTest {
        val imported = richImportedRule()
        val repo: CustomRuleRepository = mock()
        whenever(repo.getRule(imported.id)).thenReturn(imported)

        // Session 1: load rule, edit name + temporarily enter invalid scope regex + add vector
        val handle1 = SavedStateHandle(mapOf(RuleEditorViewModel.KEY_RULE_ID to imported.id))
        val vm1 = createViewModel(handle1, repo)
        advanceUntilIdle()
        assertTrue(vm1.loadState.value is RuleEditorLoadState.LoadedExisting)
        assertFalse(vm1.hasUnsavedChanges(vm1.currentDraft()))

        val editedDraft = vm1.currentDraft().copy(
            name = "Renamed After Process Death",
            actionValue = "", // temporarily invalid for RemoveParams
            testVectors = imported.testVectors + RuleTestVector("https://a.example/?x=1", "https://a.example/")
        )
        vm1.updateDraft(editedDraft, markUserEdited = true)
        assertTrue(vm1.hasUnsavedChanges(editedDraft))

        // Session 2 (after process death): copy persisted keys into fresh SavedStateHandle.
        // With StandardTestDispatcher, Room getRule() does not emit until advanceUntilIdle(),
        // verifying Save is blocked while loading AND late emit does not clobber restored draft.
        val repo2: CustomRuleRepository = mock()
        whenever(repo2.getRule(imported.id)).thenReturn(imported)
        val persistedState = handle1.keys().associateWith { key -> handle1.get<Any?>(key) }
        val handle2 = SavedStateHandle(persistedState)
        val vm2 = createViewModel(handle2, repo2)

        assertEquals(RuleEditorLoadState.LoadingExisting, vm2.loadState.value)
        assertTrue(vm2.hasRestoredOrUserDraft)
        assertEquals("Renamed After Process Death", vm2.currentDraft().name)
        assertEquals("", vm2.currentDraft().actionValue)
        assertTrue(vm2.hasUnsavedChanges(vm2.currentDraft()))
        // Cannot build/save while existing rule is still loading (prevents duplicate UUID!)
        assertTrue(runCatching { vm2.buildRule(vm2.currentDraft()) }.isFailure)

        // Now deliver late Room emit
        advanceUntilIdle()

        assertEquals(RuleEditorLoadState.LoadedExisting(imported), vm2.loadState.value)
        // Restored draft must NOT be overwritten by late Room emit!
        assertEquals("Renamed After Process Death", vm2.currentDraft().name)
        assertEquals("", vm2.currentDraft().actionValue)
        assertEquals(2, vm2.currentDraft().testVectors.size)
        assertTrue(vm2.hasUnsavedChanges(vm2.currentDraft()))

        // Fix actionValue back and verify lossless rebuild keeps imported ID & excludes
        val fixedDraft = vm2.currentDraft().copy(actionValue = "utm_source\nref")
        val rebuilt = vm2.buildRule(fixedDraft)
        assertEquals(imported.id, rebuilt.id)
        assertEquals(imported.includeScope, rebuilt.includeScope)
        assertEquals(imported.excludeScopes, rebuilt.excludeScopes)
        assertEquals(imported.action, rebuilt.action)
    }

    @Test
    fun `missing existing rule transitions to MissingExisting instead of staying frozen`() = runTest {
        val missingId = UUID.randomUUID().toString()
        val repo: CustomRuleRepository = mock()
        whenever(repo.getRule(missingId)).thenReturn(null)

        val handle = SavedStateHandle(mapOf(RuleEditorViewModel.KEY_RULE_ID to missingId))
        val vm = createViewModel(handle, repo)
        assertEquals(RuleEditorLoadState.LoadingExisting, vm.loadState.value)

        advanceUntilIdle()
        assertEquals(RuleEditorLoadState.MissingExisting, vm.loadState.value)
        assertFalse(vm.hasUnsavedChanges(vm.currentDraft()))
        assertTrue(runCatching { vm.buildRule(vm.currentDraft()) }.isFailure)
    }

    @Test
    fun `hasUnsavedChanges detects edits on new unnamed rules while ignoring teachExpanded`() {
        val repo: CustomRuleRepository = mock()
        val vm = createViewModel(SavedStateHandle(), repo)
        assertEquals(RuleEditorLoadState.CreatingNew, vm.loadState.value)

        // Untouched new rule -> no unsaved changes
        assertFalse(vm.hasUnsavedChanges(RuleEditorDraft.EMPTY_NEW_RULE))
        // Expanding teach card alone -> still no unsaved changes
        assertFalse(vm.hasUnsavedChanges(RuleEditorDraft.EMPTY_NEW_RULE.copy(teachExpanded = true)))

        // Editing scope/action/contexts/excludes with blank name -> unsaved changes!
        assertTrue(vm.hasUnsavedChanges(RuleEditorDraft.EMPTY_NEW_RULE.copy(scopeValue = "example.com")))
        assertTrue(vm.hasUnsavedChanges(RuleEditorDraft.EMPTY_NEW_RULE.copy(actionIndex = 3)))
        assertTrue(vm.hasUnsavedChanges(RuleEditorDraft.EMPTY_NEW_RULE.copy(browserChecked = false)))
        assertTrue(vm.hasUnsavedChanges(RuleEditorDraft.EMPTY_NEW_RULE.copy(excludesText = "=skip.example")))
    }

    @Test
    fun `NoFilterArrayAdapter preserves all dropdown items regardless of restored text filter`() {
        val items = listOf("All URLs", "Exact host", "Domain and subdomains", "Host list", "URL regex")
        val adapter = RuleEditorActivity.NoFilterArrayAdapter(
            RuntimeEnvironment.getApplication().applicationContext,
            items
        )
        adapter.filter.filter("Exact host")
        assertEquals(items.size, adapter.count)
        for (i in items.indices) {
            assertEquals(items[i], adapter.getItem(i))
        }
    }
}

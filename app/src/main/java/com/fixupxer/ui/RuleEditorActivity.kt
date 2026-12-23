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

package com.fixupxer.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.widget.ArrayAdapter
import android.widget.Filter
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fixupxer.R
import com.fixupxer.databinding.ActivityRuleEditorBinding
import com.fixupxer.databinding.DialogRuleTestVectorBinding
import com.fixupxer.databinding.ItemRuleTestVectorBinding
import com.fixupxer.presentation.rules.RuleEditorDraft
import com.fixupxer.presentation.rules.RuleEditorLoadState
import com.fixupxer.presentation.rules.RuleEditorSaveState
import com.fixupxer.presentation.rules.RuleEditorViewModel
import com.fixupxer.presentation.rules.RuleStillLoadingException
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.rules.CustomRuleStorageLimitException
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.RedirectDecodeMode
import com.fixupxer.rules.RuleExampleInferenceRejectionReason
import com.fixupxer.rules.RuleExampleInferenceResult
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleRedirectCodec
import com.fixupxer.rules.RuleScope
import com.fixupxer.rules.RuleTestVector
import com.fixupxer.rules.RuleTraceStatus
import com.fixupxer.rules.RuleVectorRunResult
import com.fixupxer.ui.helpers.HelpLinkHelper
import com.fixupxer.utils.Constants
import com.fixupxer.utils.HelpTopic
import com.fixupxer.utils.InputValidator
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@AndroidEntryPoint
class RuleEditorActivity : BaseActivity() {
    companion object {
        const val EXTRA_RULE_ID = "ruleId"
    }

    private lateinit var binding: ActivityRuleEditorBinding
    private val viewModel: RuleEditorViewModel by viewModels()
    private var original: CustomUrlRule? = null
    private var saved = false
    private var vectorRunGeneration = 0L
    private var inferGeneration = 0L
    // Stay suppressed through onCreate/onStart/onRestoreInstanceState until onPostCreate
    // (or LoadedExisting hydration) applies the authoritative draft from ViewModel/SavedStateHandle.
    private var suppressDraftSync = true
    private var postCreateCompleted = false
    private var formInputsEnabled = false
    private var hydratedInitialRule = false
    private var preservedIncludeRegexIgnoreCase: Boolean? = null
    private var originalExcludeScopesJson: String? = null
    private var originalActionJson: String? = null
    private lateinit var phaseLabels: List<String>
    private lateinit var scopeLabels: List<String>
    private lateinit var actionLabels: List<String>
    private lateinit var decodeModeLabels: List<String>
    private lateinit var profileLabels: List<String>
    private val testVectors = mutableListOf<RuleTestVector>()
    private var vectorRunResult: RuleVectorRunResult? = null

    private val isCreatingRule: Boolean
        get() = !viewModel.isEditingExisting

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRuleEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setTitle(
            if (isCreatingRule) {
                R.string.custom_rule_create_title
            } else {
                R.string.custom_rule_editor_title
            }
        )

        HelpLinkHelper.bind(binding.customRulesHelp.root, this, R.string.custom_rules_guide, HelpTopic.CUSTOM_RULES)
        HelpLinkHelper.bind(binding.testLabHelp.root, this, R.string.help_test_lab, HelpTopic.TEST_LAB)
        HelpLinkHelper.bind(binding.teachExampleHelp.root, this, R.string.help_teach_example, HelpTopic.TEACH_FROM_EXAMPLE)
        setupSpinners()
        setupChangeListeners()
        setupActions()
        binding.cardTeachExample.isVisible = isCreatingRule
        // Disable Save (and form editing when no restored user draft exists) until Room loads.
        updateControlAvailability()
        observeRule()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = confirmDiscard()
        })
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        postCreateCompleted = true
        // Re-apply non-filtering dropdown adapters and ViewModel/SavedStateHandle draft
        // AFTER Android's view hierarchy state restoration so rotated/process-death state
        // never gets clobbered or leaves AutoCompleteTextView filtered to a single option.
        rebindNonFilteringAdapters()
        val loadState = viewModel.loadState.value
        val shouldApplyDraft =
            !viewModel.isEditingExisting ||
                viewModel.hasRestoredOrUserDraft ||
                loadState is RuleEditorLoadState.LoadedExisting
        if (shouldApplyDraft) {
            applyDraftToViews(viewModel.currentDraft())
            if (loadState is RuleEditorLoadState.LoadedExisting && !viewModel.hasRestoredOrUserDraft) {
                hydratedInitialRule = true
            }
        } else {
            // Existing rule is still loading from Room and no user draft exists yet:
            // keep draft sync suppressed until LoadedExisting hydrates the form.
            suppressDraftSync = true
            updateConditionalFields()
            renderVectors()
        }
        updateControlAvailability()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        val shouldPersistDraft =
            !suppressDraftSync &&
                !viewModel.isSaveInProgress &&
                (!viewModel.isEditingExisting ||
                    viewModel.hasRestoredOrUserDraft ||
                    viewModel.loadState.value is RuleEditorLoadState.LoadedExisting)
        if (shouldPersistDraft && ::binding.isInitialized) {
            viewModel.updateDraft(
                updated = captureDraftFromViews(),
                markUserEdited = viewModel.hasRestoredOrUserDraft
            )
        }
        super.onSaveInstanceState(outState)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            confirmDiscard()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun setupSpinners() {
        phaseLabels = labels(
            R.string.custom_rule_phase_pre,
            R.string.custom_rule_phase_post,
            R.string.custom_rule_phase_final
        )
        scopeLabels = labels(
            R.string.custom_rule_scope_all,
            R.string.custom_rule_scope_exact,
            R.string.custom_rule_scope_domain,
            R.string.custom_rule_scope_list,
            R.string.custom_rule_scope_regex
        )
        actionLabels = labels(
            R.string.custom_rule_action_remove_all,
            R.string.custom_rule_action_remove_named,
            R.string.custom_rule_action_keep,
            R.string.custom_rule_action_regex,
            R.string.custom_rule_action_redirect,
            R.string.custom_rule_action_template
        )
        decodeModeLabels = RedirectDecodeMode.entries.map { mode ->
            getString(
                when (mode) {
                    RedirectDecodeMode.NONE -> R.string.custom_rule_decode_none
                    RedirectDecodeMode.PERCENT_ONCE -> R.string.custom_rule_decode_percent_once
                    RedirectDecodeMode.FORM_ONCE -> R.string.custom_rule_decode_form_once
                    RedirectDecodeMode.BASE64URL -> R.string.custom_rule_decode_base64url
                }
            )
        }
        profileLabels = ProcessingProfile.entries.map { profile ->
            getString(
                when (profile) {
                    ProcessingProfile.MAIN -> R.string.custom_rule_context_main
                    ProcessingProfile.SHARE -> R.string.custom_rule_context_share
                    ProcessingProfile.BROWSER -> R.string.custom_rule_context_browser
                }
            )
        }

        setupDropdown(binding.spinnerPhase, phaseLabels) {
            if (!suppressDraftSync) {
                invalidateVectorResults()
                syncDraftToViewModel()
            }
        }
        setupDropdown(binding.spinnerScope, scopeLabels) {
            if (!suppressDraftSync) {
                updateConditionalFields()
                invalidateVectorResults()
                syncDraftToViewModel()
            }
        }
        setupDropdown(binding.spinnerAction, actionLabels) {
            if (!suppressDraftSync) {
                updateConditionalFields()
                invalidateVectorResults()
                syncDraftToViewModel()
            }
        }
        setupDropdown(binding.spinnerDecodeMode, decodeModeLabels) {
            if (!suppressDraftSync) {
                invalidateVectorResults()
                syncDraftToViewModel()
            }
        }
        setupDropdown(binding.spinnerTestProfile, profileLabels)
        updateConditionalFields()
    }

    private fun rebindNonFilteringAdapters() {
        binding.spinnerPhase.setAdapter(NoFilterArrayAdapter(this, phaseLabels))
        binding.spinnerScope.setAdapter(NoFilterArrayAdapter(this, scopeLabels))
        binding.spinnerAction.setAdapter(NoFilterArrayAdapter(this, actionLabels))
        binding.spinnerDecodeMode.setAdapter(NoFilterArrayAdapter(this, decodeModeLabels))
        binding.spinnerTestProfile.setAdapter(NoFilterArrayAdapter(this, profileLabels))
    }

    private fun setupChangeListeners() {
        binding.editName.doAfterTextChanged { syncDraftToViewModel() }
        binding.switchEnabled.setOnCheckedChangeListener { _, _ -> syncDraftToViewModel() }

        // Rule-definition edits make a previous Run-all verdict stale.
        listOf(
            binding.editScopeValue,
            binding.editExcludes,
            binding.editActionValue,
            binding.editReplacement
        ).forEach { field ->
            field.doAfterTextChanged {
                if (!suppressDraftSync) {
                    invalidateVectorResults()
                    syncDraftToViewModel()
                }
            }
        }
        binding.checkIgnoreCase.setOnCheckedChangeListener { _, _ ->
            if (!suppressDraftSync) {
                // Explicit user toggle overrides imported include-regex ignoreCase preservation.
                preservedIncludeRegexIgnoreCase = null
                invalidateVectorResults()
                syncDraftToViewModel()
            }
        }
        listOf(
            binding.checkMain,
            binding.checkShare,
            binding.checkBrowser,
            binding.checkReplaceAll,
            binding.checkStop
        ).forEach { box ->
            box.setOnCheckedChangeListener { _, _ ->
                if (!suppressDraftSync) {
                    invalidateVectorResults()
                    syncDraftToViewModel()
                }
            }
        }
    }

    private fun syncDraftToViewModel(markUserEdited: Boolean = true) {
        if (suppressDraftSync) return
        viewModel.updateDraft(captureDraftFromViews(), markUserEdited = markUserEdited)
    }

    private fun captureDraftFromViews(): RuleEditorDraft = RuleEditorDraft(
        name = binding.editName.text?.toString().orEmpty(),
        enabled = binding.switchEnabled.isChecked,
        phaseIndex = selectedIndex(binding.spinnerPhase, phaseLabels),
        mainChecked = binding.checkMain.isChecked,
        shareChecked = binding.checkShare.isChecked,
        browserChecked = binding.checkBrowser.isChecked,
        scopeIndex = selectedIndex(binding.spinnerScope, scopeLabels),
        scopeValue = binding.editScopeValue.text?.toString().orEmpty(),
        excludesText = binding.editExcludes.text?.toString().orEmpty(),
        actionIndex = selectedIndex(binding.spinnerAction, actionLabels),
        actionValue = binding.editActionValue.text?.toString().orEmpty(),
        replacement = binding.editReplacement.text?.toString().orEmpty(),
        decodeModeIndex = selectedIndex(binding.spinnerDecodeMode, decodeModeLabels),
        ignoreCase = binding.checkIgnoreCase.isChecked,
        replaceAll = binding.checkReplaceAll.isChecked,
        stopAfterMatch = binding.checkStop.isChecked,
        testVectors = testVectors.toList(),
        teachExpanded = binding.teachExampleFields.isVisible,
        preservedIncludeRegexIgnoreCase = preservedIncludeRegexIgnoreCase,
        originalExcludeScopesJson = originalExcludeScopesJson,
        originalActionJson = originalActionJson,
    )

    private fun applyDraftToViews(draft: RuleEditorDraft) {
        val unlockAfterApply = postCreateCompleted
        suppressDraftSync = true
        try {
            preservedIncludeRegexIgnoreCase = draft.preservedIncludeRegexIgnoreCase
            originalExcludeScopesJson = draft.originalExcludeScopesJson
            originalActionJson = draft.originalActionJson

            binding.editName.setText(draft.name)
            binding.switchEnabled.isChecked = draft.enabled
            setDropdownSelection(binding.spinnerPhase, phaseLabels, draft.phaseIndex)
            binding.checkMain.isChecked = draft.mainChecked
            binding.checkShare.isChecked = draft.shareChecked
            binding.checkBrowser.isChecked = draft.browserChecked
            setDropdownSelection(binding.spinnerScope, scopeLabels, draft.scopeIndex)
            binding.editScopeValue.setText(draft.scopeValue)
            binding.editExcludes.setText(draft.excludesText)
            setDropdownSelection(binding.spinnerAction, actionLabels, draft.actionIndex)
            binding.editActionValue.setText(draft.actionValue)
            binding.editReplacement.setText(draft.replacement)
            setDropdownSelection(binding.spinnerDecodeMode, decodeModeLabels, draft.decodeModeIndex)
            binding.checkIgnoreCase.isChecked = draft.ignoreCase
            binding.checkReplaceAll.isChecked = draft.replaceAll
            binding.checkStop.isChecked = draft.stopAfterMatch
            binding.teachExampleFields.isVisible = isCreatingRule && draft.teachExpanded

            testVectors.clear()
            testVectors.addAll(draft.testVectors)
        } finally {
            suppressDraftSync = !unlockAfterApply
        }
        updateConditionalFields()
        renderVectors()
    }

    private fun updateControlAvailability() {
        val saving = viewModel.saveState.value is RuleEditorSaveState.Saving
        val loadState = viewModel.loadState.value
        val canSave = !saved && !saving &&
            (loadState is RuleEditorLoadState.CreatingNew || loadState is RuleEditorLoadState.LoadedExisting)
        val canEdit = !saved && !saving &&
            (loadState is RuleEditorLoadState.CreatingNew ||
                loadState is RuleEditorLoadState.LoadedExisting ||
                (loadState is RuleEditorLoadState.LoadingExisting && viewModel.hasRestoredOrUserDraft))
        setFormInputsEnabled(canEdit)
        binding.buttonSave.isEnabled = canSave
    }

    private fun setFormInputsEnabled(enabled: Boolean) {
        formInputsEnabled = enabled
        binding.editName.isEnabled = enabled
        binding.switchEnabled.isEnabled = enabled
        binding.spinnerPhase.isEnabled = enabled
        binding.checkMain.isEnabled = enabled
        binding.checkShare.isEnabled = enabled
        binding.checkBrowser.isEnabled = enabled
        binding.spinnerScope.isEnabled = enabled
        binding.editScopeValue.isEnabled = enabled
        binding.editExcludes.isEnabled = enabled
        binding.spinnerAction.isEnabled = enabled
        binding.editActionValue.isEnabled = enabled
        binding.editReplacement.isEnabled = enabled
        binding.spinnerDecodeMode.isEnabled = enabled
        binding.checkIgnoreCase.isEnabled = enabled
        binding.checkReplaceAll.isEnabled = enabled
        binding.checkStop.isEnabled = enabled
        binding.buttonTeachToggle.isEnabled = enabled
        binding.buttonInferExample.isEnabled = enabled
        binding.editExampleBefore.isEnabled = enabled
        binding.editExampleDesired.isEnabled = enabled
        binding.editTestUrl.isEnabled = enabled
        binding.spinnerTestProfile.isEnabled = enabled
        binding.buttonDelete.isEnabled = enabled
        binding.buttonDuplicate.isEnabled = enabled
        binding.buttonAddTestVector.isEnabled = enabled && testVectors.size < Constants.MAX_TEST_VECTORS_PER_RULE
        binding.buttonRunAllTestVectors.isEnabled = enabled && testVectors.isNotEmpty()
        binding.buttonRunTest.isEnabled = enabled
        for (i in 0 until binding.vectorList.childCount) {
            binding.vectorList.getChildAt(i)
                .findViewById<android.view.View>(R.id.buttonDeleteTestVector)
                ?.isEnabled = enabled
        }
    }

    private fun invalidateVectorResults() {
        vectorRunGeneration++
        viewModel.bumpDraftRevision()
        if (vectorRunResult != null) {
            vectorRunResult = null
            renderVectors()
        }
    }

    private suspend inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private fun setupActions() {
        binding.buttonTeachToggle.setOnClickListener {
            if (!formInputsEnabled || viewModel.isSaveInProgress) return@setOnClickListener
            binding.teachExampleFields.isVisible = !binding.teachExampleFields.isVisible
            syncDraftToViewModel(markUserEdited = viewModel.hasRestoredOrUserDraft)
        }
        binding.buttonInferExample.setOnClickListener {
            if (!formInputsEnabled || viewModel.isSaveInProgress) return@setOnClickListener
            inferRuleFromExample()
        }
        binding.buttonSave.setOnClickListener {
            if (!binding.buttonSave.isEnabled || viewModel.isSaveInProgress) return@setOnClickListener
            val draft = runCatching(::buildRule).getOrElse {
                showValidationError(it)
                return@setOnClickListener
            }
            val saveRevision = viewModel.draftRevision
            inferGeneration++
            vectorRunGeneration++
            viewModel.startSave(draft, saveRevision, runVectorCheck = true)
            updateControlAvailability()
        }
        binding.buttonAddTestVector.setOnClickListener {
            if (!formInputsEnabled) return@setOnClickListener
            showAddVectorDialog()
        }
        binding.buttonRunAllTestVectors.setOnClickListener {
            if (!formInputsEnabled) return@setOnClickListener
            val draft = runCatching(::buildRule).getOrElse {
                showValidationError(it)
                return@setOnClickListener
            }
            val runGeneration = ++vectorRunGeneration
            lifecycleScope.launch {
                runSuspendCatching { viewModel.runVectors(draft) }
                    .onSuccess {
                        if (runGeneration == vectorRunGeneration && !isFinishing && !isDestroyed) {
                            vectorRunResult = it
                            renderVectors()
                        }
                    }
                    .onFailure(::showValidationError)
            }
        }
        binding.buttonRunTest.setOnClickListener {
            if (!formInputsEnabled) return@setOnClickListener
            val url = binding.editTestUrl.text?.toString().orEmpty()
            val draft = runCatching(::buildRule).getOrElse {
                showValidationError(it)
                return@setOnClickListener
            }
            lifecycleScope.launch {
                runSuspendCatching {
                    viewModel.preview(
                        draft,
                        url,
                        ProcessingProfile.entries[
                            selectedIndex(binding.spinnerTestProfile, profileLabels)
                        ]
                    )
                }.onSuccess { result ->
                    val trace = result.trace.joinToString("\n") {
                        getString(
                            R.string.custom_rule_trace_line,
                            localizedPhaseLabel(it.phase),
                            it.ruleName,
                            localizedTraceStatusLabel(it.status),
                        )
                    }
                    binding.textTestResult.text = buildString {
                        append(getString(R.string.custom_rule_test_result, result.url))
                        append("\n\n")
                        append(getString(com.fixupxer.ui.helpers.PipelineStatusTextHelper.messageRes(result.status)))
                        append("\n\n")
                        append(getString(R.string.custom_rule_test_trace, trace))
                    }
                    binding.textTestResult.isVisible = true
                }.onFailure(::showValidationError)
            }
        }
        binding.buttonDelete.setOnClickListener {
            if (!formInputsEnabled || viewModel.isSaveInProgress) return@setOnClickListener
            val rule = original ?: return@setOnClickListener
            MaterialAlertDialogBuilder(this)
                .setMessage(getString(R.string.custom_rule_delete_confirm, rule.name))
                .setPositiveButton(R.string.custom_rule_delete) { _, _ ->
                    lifecycleScope.launch {
                        runSuspendCatching { viewModel.delete(rule.id) }
                            .onSuccess {
                                saved = true
                                finish()
                            }
                            .onFailure(::showActionError)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        binding.buttonDuplicate.setOnClickListener {
            if (!formInputsEnabled || viewModel.isSaveInProgress) return@setOnClickListener
            val rule = original ?: return@setOnClickListener
            lifecycleScope.launch {
                runSuspendCatching { viewModel.duplicate(rule.id) }
                    .onSuccess { duplicate ->
                        saved = true
                        startActivity(Intent(this@RuleEditorActivity, RuleEditorActivity::class.java).apply {
                            putExtra(EXTRA_RULE_ID, duplicate.id)
                        })
                        finish()
                    }
                    .onFailure(::showActionError)
            }
        }
    }

    private fun inferRuleFromExample() {
        if (!formInputsEnabled || viewModel.isSaveInProgress) return
        val myInferGen = ++inferGeneration
        val startRevision = viewModel.draftRevision
        val startBeforeRaw = binding.editExampleBefore.text?.toString().orEmpty()
        val startDesiredRaw = binding.editExampleDesired.text?.toString().orEmpty()

        fun isInferStale(): Boolean =
            !formInputsEnabled ||
                viewModel.isSaveInProgress ||
                myInferGen != inferGeneration ||
                startRevision != viewModel.draftRevision ||
                binding.editExampleBefore.text?.toString().orEmpty() != startBeforeRaw ||
                binding.editExampleDesired.text?.toString().orEmpty() != startDesiredRaw ||
                isFinishing ||
                isDestroyed

        lifecycleScope.launch {
            if (isInferStale()) return@launch
            binding.layoutExampleBefore.error = null
            binding.layoutExampleDesired.error = null
            val before = InputValidator.validateAndSanitizeInput(startBeforeRaw)
            val desired = InputValidator.validateAndSanitizeInput(startDesiredRaw)
            if (isInferStale()) return@launch
            var valid = true
            if (before == null) {
                binding.layoutExampleBefore.error =
                    getString(R.string.custom_rule_example_invalid_before)
                valid = false
            }
            if (desired == null) {
                binding.layoutExampleDesired.error =
                    getString(R.string.custom_rule_example_invalid_desired)
                valid = false
            }
            if (!valid) return@launch

            when (val result = viewModel.inferExample(requireNotNull(before), requireNotNull(desired))) {
                is RuleExampleInferenceResult.Inferred -> {
                    if (isInferStale()) return@launch
                    val inferred = result.draft.copy(
                        name = RuleRedirectCodec.truncateRuleName(
                            getString(
                                R.string.custom_rule_example_name,
                                (result.draft.includeScope as RuleScope.ExactHost).host
                            )
                        )
                    )
                    if (testVectors.size >= Constants.MAX_TEST_VECTORS_PER_RULE &&
                        inferred.testVectors.single() !in testVectors
                    ) {
                        Snackbar.make(
                            binding.root,
                            R.string.custom_rule_vector_limit_reached,
                            Snackbar.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                    val redundant = runSuspendCatching {
                        viewModel.isExampleRedundant(requireNotNull(before), requireNotNull(desired))
                    }.getOrElse {
                        if (!isInferStale()) {
                            showValidationError(it)
                        }
                        return@launch
                    }
                    if (isInferStale()) return@launch
                    if (testVectors.size >= Constants.MAX_TEST_VECTORS_PER_RULE &&
                        inferred.testVectors.single() !in testVectors
                    ) {
                        Snackbar.make(
                            binding.root,
                            R.string.custom_rule_vector_limit_reached,
                            Snackbar.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                    if (redundant) {
                        Snackbar.make(
                            binding.root,
                            R.string.custom_rule_example_redundant,
                            Snackbar.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                    populateInferredDraft(inferred)
                    Snackbar.make(
                        binding.root,
                        R.string.custom_rule_example_inferred,
                        Snackbar.LENGTH_LONG
                    ).show()
                }
                is RuleExampleInferenceResult.Rejected -> {
                    if (isInferStale()) return@launch
                    Snackbar.make(
                        binding.root,
                        exampleRejectionMessage(result.reason),
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun populateInferredDraft(rule: CustomUrlRule) {
        val mergedVectors = testVectors.toMutableList()
        rule.testVectors.forEach { vector ->
            if (vector !in mergedVectors) mergedVectors += vector
        }
        val inferredDraft = viewModel.draftFromRule(rule).copy(
            testVectors = mergedVectors,
            teachExpanded = binding.teachExampleFields.isVisible
        )
        vectorRunGeneration++
        vectorRunResult = null
        applyDraftToViews(inferredDraft)
        viewModel.updateDraft(inferredDraft, markUserEdited = true)
    }

    private fun showActivationBlocked(draft: CustomUrlRule, failingCount: Int, expectedRevision: Long) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.custom_rule_activation_blocked_title)
            .setMessage(getString(R.string.custom_rule_activation_blocked_message, failingCount))
            .setPositiveButton(R.string.custom_rule_save_disabled_draft) { _, _ ->
                if (expectedRevision == viewModel.draftRevision) {
                    inferGeneration++
                    viewModel.startSave(draft.copy(enabled = false), expectedRevision, runVectorCheck = false)
                    updateControlAvailability()
                }
            }
            .setNegativeButton(R.string.custom_rule_fix_now, null)
            .show()
    }

    private fun showAddVectorDialog() {
        val dialogBinding = DialogRuleTestVectorBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.custom_rule_vector_add)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.add, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                lifecycleScope.launch {
                    dialogBinding.layoutVectorInput.error = null
                    dialogBinding.layoutVectorExpected.error = null
                    val input = InputValidator.validateAndSanitizeInput(
                        dialogBinding.editVectorInput.text?.toString().orEmpty()
                    )
                    val expected = InputValidator.validateAndSanitizeInput(
                        dialogBinding.editVectorExpected.text?.toString().orEmpty()
                    )
                    var valid = true
                    if (input == null) {
                        dialogBinding.layoutVectorInput.error =
                            getString(R.string.custom_rule_vector_invalid_input)
                        valid = false
                    }
                    if (expected == null) {
                        dialogBinding.layoutVectorExpected.error =
                            getString(R.string.custom_rule_vector_invalid_expected)
                        valid = false
                    }
                    if (valid) {
                        testVectors += RuleTestVector(requireNotNull(input), requireNotNull(expected))
                        vectorRunGeneration++
                        vectorRunResult = null
                        renderVectors()
                        syncDraftToViewModel()
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun renderVectors() {
        binding.vectorList.removeAllViews()
        testVectors.forEachIndexed { index, vector ->
            val row = ItemRuleTestVectorBinding.inflate(layoutInflater, binding.vectorList, false)
            val result = vectorRunResult?.results?.getOrNull(index)
            row.textVectorPair.text = getString(
                R.string.custom_rule_vector_pair,
                vector.input,
                vector.expected
            )
            row.imageVectorStatus.isVisible = result != null
            if (result != null) {
                row.imageVectorStatus.setImageResource(
                    if (result.passed) R.drawable.ic_check else R.drawable.ic_error
                )
            }
            row.buttonDeleteTestVector.isEnabled = formInputsEnabled
            row.buttonDeleteTestVector.setOnClickListener {
                if (!formInputsEnabled) return@setOnClickListener
                testVectors.removeAt(index)
                vectorRunGeneration++
                vectorRunResult = null
                renderVectors()
                syncDraftToViewModel()
            }
            binding.vectorList.addView(row.root)
        }

        val vectorCount = testVectors.size
        val limitReached = vectorCount >= Constants.MAX_TEST_VECTORS_PER_RULE
        binding.buttonAddTestVector.isEnabled = formInputsEnabled && !limitReached
        binding.buttonRunAllTestVectors.isEnabled = formInputsEnabled && vectorCount > 0
        binding.textVectorLimit.text = if (limitReached) {
            getString(R.string.custom_rule_vector_limit_reached)
        } else {
            getString(
                R.string.custom_rule_vector_count,
                vectorCount,
                Constants.MAX_TEST_VECTORS_PER_RULE
            )
        }
        binding.textVectorSummary.isVisible = vectorRunResult != null
        vectorRunResult?.let {
            binding.textVectorSummary.text = getString(
                R.string.custom_rule_vector_summary,
                it.passedCount,
                it.results.size
            )
        }
    }

    private fun observeRule() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.loadState.collect { state ->
                        when (state) {
                            RuleEditorLoadState.CreatingNew -> {
                                updateControlAvailability()
                            }
                            RuleEditorLoadState.LoadingExisting -> {
                                updateControlAvailability()
                            }
                            RuleEditorLoadState.MissingExisting -> {
                                updateControlAvailability()
                                if (!isFinishing && !isDestroyed) {
                                    saved = true
                                    Toast.makeText(
                                        this@RuleEditorActivity,
                                        R.string.custom_rule_not_found,
                                        Toast.LENGTH_LONG
                                    ).show()
                                    finish()
                                }
                            }
                            is RuleEditorLoadState.LoadedExisting -> {
                                original = state.original
                                updateControlAvailability()
                                binding.buttonDelete.isVisible = true
                                binding.buttonDuplicate.isVisible = true
                                if (!hydratedInitialRule) {
                                    hydratedInitialRule = true
                                    if (!viewModel.hasRestoredOrUserDraft && !viewModel.isSaveInProgress) {
                                        applyDraftToViews(viewModel.currentDraft())
                                        val runGeneration = ++vectorRunGeneration
                                        lifecycleScope.launch {
                                            val result = runSuspendCatching {
                                                viewModel.runVectors(state.original)
                                            }.getOrNull()
                                            if (runGeneration == vectorRunGeneration && !isFinishing && !isDestroyed) {
                                                vectorRunResult = result
                                                renderVectors()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                launch {
                    viewModel.saveState.collect { saveState ->
                        when (saveState) {
                            RuleEditorSaveState.Idle,
                            RuleEditorSaveState.Saving -> {
                                updateControlAvailability()
                            }
                            RuleEditorSaveState.SavedCleanly -> {
                                if (!isFinishing && !isDestroyed) {
                                    saved = true
                                    updateControlAvailability()
                                    Snackbar.make(binding.root, R.string.custom_rule_saved, Snackbar.LENGTH_SHORT).show()
                                    finish()
                                }
                            }
                            is RuleEditorSaveState.SavedWithNewerDraft -> {
                                viewModel.consumeSaveEvent(saveState.eventId)
                                if (!isFinishing && !isDestroyed) {
                                    applyDraftToViews(viewModel.currentDraft())
                                    updateControlAvailability()
                                }
                            }
                            is RuleEditorSaveState.ActivationBlocked -> {
                                viewModel.consumeSaveEvent(saveState.eventId)
                                if (!isFinishing && !isDestroyed) {
                                    saveState.vectorResult?.let { result ->
                                        vectorRunResult = result
                                        renderVectors()
                                    }
                                    updateControlAvailability()
                                    showActivationBlocked(
                                        saveState.draft,
                                        saveState.failingCount,
                                        saveState.expectedRevision,
                                    )
                                }
                            }
                            is RuleEditorSaveState.Failed -> {
                                viewModel.consumeSaveEvent(saveState.eventId)
                                if (!isFinishing && !isDestroyed) {
                                    updateControlAvailability()
                                    showValidationError(saveState.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun buildRule(): CustomUrlRule = viewModel.buildRule(captureDraftFromViews())

    private fun updateConditionalFields() {
        val scope = selectedIndex(binding.spinnerScope, scopeLabels)
        binding.layoutScopeValue.isVisible = scope != 0
        binding.layoutScopeValue.hint = getString(
            when (scope) {
                1, 2 -> R.string.custom_rule_scope_host_value
                3 -> R.string.custom_rule_scope_hosts_value
                else -> R.string.custom_rule_scope_regex_value
            }
        )
        val action = selectedIndex(binding.spinnerAction, actionLabels)
        binding.layoutActionValue.isVisible = action != 0
        binding.layoutActionValue.hint = getString(
            when (action) {
                1, 2 -> R.string.custom_rule_action_parameters_value
                3 -> R.string.custom_rule_action_regex_value
                4 -> R.string.custom_rule_action_redirect_value
                else -> R.string.custom_rule_action_template_value
            }
        )
        binding.layoutReplacement.isVisible = action == 3
        binding.checkReplaceAll.isVisible = action == 3
        binding.layoutDecodeMode.isVisible = action == 4
        binding.checkIgnoreCase.isVisible = action in 1..4 || scope == 4
    }

    private fun confirmDiscard() {
        if (saved || !hasUnsavedChanges()) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.custom_rule_unsaved_changes)
            .setPositiveButton(R.string.discard) { _, _ -> finish() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun hasUnsavedChanges(): Boolean = viewModel.hasUnsavedChanges(captureDraftFromViews())

    private fun localizedPhaseLabel(phase: RulePhase): String = when (phase) {
        RulePhase.PRE_CLEAN -> getString(R.string.custom_rule_phase_pre)
        RulePhase.POST_CLEAN -> getString(R.string.custom_rule_phase_post)
        RulePhase.POST_CONVERSION -> getString(R.string.custom_rule_phase_final)
    }

    private fun localizedTraceStatusLabel(status: RuleTraceStatus): String = when (status) {
        RuleTraceStatus.DISABLED -> getString(R.string.custom_rule_trace_status_disabled)
        RuleTraceStatus.CONTEXT_MISS -> getString(R.string.custom_rule_trace_status_context_miss)
        RuleTraceStatus.SCOPE_MISS -> getString(R.string.custom_rule_trace_status_scope_miss)
        RuleTraceStatus.EXCLUDED -> getString(R.string.custom_rule_trace_status_excluded)
        RuleTraceStatus.NO_OP -> getString(R.string.custom_rule_trace_status_no_op)
        RuleTraceStatus.APPLIED -> getString(R.string.custom_rule_trace_status_applied)
        RuleTraceStatus.INVALID_OUTPUT -> getString(R.string.custom_rule_trace_status_invalid_output)
        RuleTraceStatus.INVALID_RULE -> getString(R.string.custom_rule_trace_status_invalid_rule)
        RuleTraceStatus.CYCLE -> getString(R.string.custom_rule_trace_status_cycle)
        RuleTraceStatus.HOP_LIMIT -> getString(R.string.custom_rule_trace_status_hop_limit)
    }

    private fun formatRuleError(error: Throwable): String = when (error) {
        is RuleStillLoadingException -> getString(R.string.custom_rule_still_loading)
        is CustomRuleStorageLimitException -> when (error.kind) {
            CustomRuleStorageLimitException.Kind.TEST_VECTOR_TOO_LONG ->
                getString(R.string.error_rule_vector_too_long)
            CustomRuleStorageLimitException.Kind.RULE_ROW_TOO_LARGE ->
                getString(R.string.error_rule_row_too_large)
            CustomRuleStorageLimitException.Kind.RECOVERY_BUNDLE_TOO_LARGE ->
                getString(R.string.error_rule_file_too_large)
            CustomRuleStorageLimitException.Kind.TOO_MANY_RECOVERY_FILES ->
                getString(R.string.error_rule_too_many_recovery_files)
            CustomRuleStorageLimitException.Kind.EMPTY_RECOVERY_SELECTION ->
                getString(R.string.error_rule_backup_open_failed)
        }
        else -> error.message?.takeIf { it.isNotBlank() } ?: getString(R.string.error_rule_unexpected)
    }

    private fun showValidationError(error: Throwable) {
        Snackbar.make(
            binding.root,
            getString(R.string.custom_rule_validation_error, formatRuleError(error)),
            Snackbar.LENGTH_LONG
        ).show()
    }

    private fun showActionError(error: Throwable) {
        Snackbar.make(
            binding.root,
            getString(R.string.error_rule_action, formatRuleError(error)),
            Snackbar.LENGTH_LONG
        ).show()
    }

    private fun exampleRejectionMessage(reason: RuleExampleInferenceRejectionReason): Int = when (reason) {
        RuleExampleInferenceRejectionReason.INVALID_URL ->
            R.string.custom_rule_example_reject_invalid_url
        RuleExampleInferenceRejectionReason.IDENTICAL_URLS ->
            R.string.custom_rule_example_reject_identical
        RuleExampleInferenceRejectionReason.DIFFERENT_SCHEME ->
            R.string.custom_rule_example_reject_different_scheme
        RuleExampleInferenceRejectionReason.DIFFERENT_HOST ->
            R.string.custom_rule_example_reject_different_host
        RuleExampleInferenceRejectionReason.DIFFERENT_PORT ->
            R.string.custom_rule_example_reject_different_port
        RuleExampleInferenceRejectionReason.DIFFERENT_PATH ->
            R.string.custom_rule_example_reject_different_path
        RuleExampleInferenceRejectionReason.DIFFERENT_FRAGMENT ->
            R.string.custom_rule_example_reject_different_fragment
        RuleExampleInferenceRejectionReason.AMBIGUOUS_DUPLICATES ->
            R.string.custom_rule_example_reject_ambiguous_duplicates
        RuleExampleInferenceRejectionReason.CHANGED_VALUES ->
            R.string.custom_rule_example_reject_changed_values
        RuleExampleInferenceRejectionReason.REORDERED_TOKENS ->
            R.string.custom_rule_example_reject_reordered
        RuleExampleInferenceRejectionReason.MULTIPLE_REDIRECT_CANDIDATES ->
            R.string.custom_rule_example_reject_multiple_redirects
        RuleExampleInferenceRejectionReason.INVALID_REDIRECT_OUTPUT ->
            R.string.custom_rule_example_reject_invalid_redirect
        RuleExampleInferenceRejectionReason.NO_SAFE_INFERENCE ->
            R.string.custom_rule_example_reject_no_safe
    }

    private fun labels(vararg ids: Int): List<String> = ids.map(::getString)

    private fun setupDropdown(
        dropdown: MaterialAutoCompleteTextView,
        values: List<String>,
        selectedIndex: Int = 0,
        onSelected: (() -> Unit)? = null
    ) {
        dropdown.setAdapter(NoFilterArrayAdapter(this, values))
        setDropdownSelection(dropdown, values, selectedIndex)
        dropdown.setOnItemClickListener { _, _, _, _ -> onSelected?.invoke() }
    }

    private fun selectedIndex(
        dropdown: MaterialAutoCompleteTextView,
        values: List<String>
    ): Int = values.indexOf(dropdown.text.toString()).coerceAtLeast(0)

    private fun setDropdownSelection(
        dropdown: MaterialAutoCompleteTextView,
        values: List<String>,
        index: Int
    ) {
        val safeIndex = index.coerceIn(0, values.lastIndex)
        dropdown.setText(values[safeIndex], false)
    }

    /**
     * ArrayAdapter that never filters its options when restored text is placed into a
     * MaterialAutoCompleteTextView across rotation or process death.
     */
    internal class NoFilterArrayAdapter(
        context: Context,
        private val items: List<String>
    ) : ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, items) {
        private val noOpFilter = object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults =
                FilterResults().apply {
                    values = items
                    count = items.size
                }

            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                notifyDataSetChanged()
            }
        }

        override fun getFilter(): Filter = noOpFilter
    }
}

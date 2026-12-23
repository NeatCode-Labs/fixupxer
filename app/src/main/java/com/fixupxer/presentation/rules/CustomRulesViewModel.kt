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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fixupxer.PreferencesManager
import com.fixupxer.data.repository.readMainPlatformConversionToggles
import com.fixupxer.domain.repository.UrlRepository
import com.fixupxer.processing.ProcessingOptions
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.processing.ProxySelections
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.processing.UrlProcessingOrchestrator
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.ImportMode
import com.fixupxer.rules.ImportResult
import com.fixupxer.rules.RecoveryRestorePreview
import com.fixupxer.rules.RecoveryRestoreResult
import com.fixupxer.rules.RuleActivationBlockedException
import com.fixupxer.rules.RuleBundleCodec
import com.fixupxer.rules.RuleCompiler
import com.fixupxer.rules.RuleExampleInference
import com.fixupxer.rules.RuleExampleInferenceResult
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleSnapshot
import com.fixupxer.rules.RuleVectorRunResult
import com.fixupxer.rules.RuleVectorRunner
import com.fixupxer.utils.Constants
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject

class RuleStillLoadingException : IllegalStateException()

class ExportRulesChangedException : IllegalStateException()

enum class PendingExportKind {
    SINGLE_PRETTY,
    SINGLE_COMPACT,
    CHUNKED,
}

data class ExportPreparation(
    val digest: String,
    val revision: Long,
    val needsRecoveryExport: Boolean,
    val singleRecoveryAllowed: Boolean,
    val singleCompact: Boolean,
)

@HiltViewModel
class CustomRulesViewModel @Inject constructor(
    private val repository: CustomRuleRepository
) : ViewModel() {
    val rules: StateFlow<List<CustomUrlRule>> = repository.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val enabled: StateFlow<Boolean> = repository.enabledFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repository.isEnabled())
    val revision: StateFlow<Long>
        get() = repository.revision

    private val mutationQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        viewModelScope.launch(Dispatchers.Default) {
            for (task in mutationQueue) {
                task()
            }
        }
    }

    /**
     * Enqueues a rule mutation synchronously on the caller's thread (Main) so rapid
     * user toggles/reorders execute in exact FIFO order on [Dispatchers.Default].
     */
    private suspend fun <T> enqueueMutation(block: suspend () -> T): T {
        val deferred = CompletableDeferred<T>()
        val result = mutationQueue.trySend {
            try {
                deferred.complete(block())
            } catch (t: Throwable) {
                deferred.completeExceptionally(t)
            }
        }
        check(result.isSuccess) { "Rule mutation queue is closed" }
        return deferred.await()
    }

    fun setEnabled(enabled: Boolean) = repository.setEnabled(enabled)

    suspend fun getRulesSnapshot(): List<CustomUrlRule> = repository.getRules()

    suspend fun setRuleEnabled(ruleId: String, enabled: Boolean): CustomUrlRule? =
        enqueueMutation { repository.setRuleEnabled(ruleId, enabled) }

    suspend fun setRuleEnabled(rule: CustomUrlRule, enabled: Boolean): CustomUrlRule? =
        setRuleEnabled(rule.id, enabled)

    suspend fun reorder(phase: RulePhase, ids: List<String>) =
        enqueueMutation { repository.reorder(phase, ids) }
    suspend fun delete(id: String) =
        enqueueMutation { repository.delete(id) }
    suspend fun clear() =
        enqueueMutation { repository.clear() }
    suspend fun duplicate(id: String): CustomUrlRule =
        enqueueMutation { repository.duplicate(id) }

    suspend fun prepareExport(): ExportPreparation = withContext(Dispatchers.Default) {
        val currentRules = repository.getRules()
        val currentRevision = repository.revision.value
        val compact = repository.exportRulesCompact(currentRules)
        val digest = sha256Hex(compact)
        val singleCompact = currentRules.size > Constants.MAX_CUSTOM_RULES
        val singleJson = if (singleCompact) compact else repository.exportRules(currentRules)
        val bytes = singleJson.toByteArray(StandardCharsets.UTF_8).size
        val needsRecoveryExport =
            currentRules.size > Constants.MAX_CUSTOM_RULES ||
                bytes > Constants.MAX_RULE_BUNDLE_BYTES
        ExportPreparation(
            digest = digest,
            revision = currentRevision,
            needsRecoveryExport = needsRecoveryExport,
            singleRecoveryAllowed = bytes <= Constants.MAX_RECOVERY_SINGLE_FILE_BYTES,
            singleCompact = singleCompact,
        )
    }

    suspend fun materializeSingleExport(
        expectedDigest: String,
        compact: Boolean,
        expectedRevision: Long? = null,
    ): String =
        withContext(Dispatchers.Default) {
            if (expectedRevision != null && repository.revision.value != expectedRevision) {
                throw ExportRulesChangedException()
            }
            val currentRules = repository.getRules()
            val compactJson = repository.exportRulesCompact(currentRules)
            if (sha256Hex(compactJson) != expectedDigest) {
                throw ExportRulesChangedException()
            }
            if (compact) compactJson else repository.exportRules(currentRules)
        }

    suspend fun materializeChunkedExport(
        expectedDigest: String,
        expectedRevision: Long? = null,
    ): List<String> =
        withContext(Dispatchers.Default) {
            if (expectedRevision != null && repository.revision.value != expectedRevision) {
                throw ExportRulesChangedException()
            }
            val currentRules = repository.getRules()
            val compactJson = repository.exportRulesCompact(currentRules)
            if (sha256Hex(compactJson) != expectedDigest) {
                throw ExportRulesChangedException()
            }
            repository.exportRulesAsBoundedChunks(currentRules)
        }

    suspend fun exportJson(): String = withContext(Dispatchers.Default) {
        repository.exportRules(repository.getRules())
    }
    suspend fun exportCompactJson(): String = withContext(Dispatchers.Default) {
        repository.exportRulesCompact(repository.getRules())
    }
    suspend fun exportBoundedChunks(): List<String> = withContext(Dispatchers.Default) {
        repository.exportRulesAsBoundedChunks(repository.getRules())
    }
    suspend fun importJson(json: String, mode: ImportMode): ImportResult =
        enqueueMutation { repository.importBundle(json, mode) }
    suspend fun previewImport(json: String, mode: ImportMode): ImportResult =
        withContext(Dispatchers.Default) { repository.previewImport(json, mode) }
    fun decodeRecoveryChunk(json: String): List<CustomUrlRule> =
        repository.decodeRecoveryChunk(json)
    suspend fun previewRecoveryRestore(jsons: List<String>): RecoveryRestorePreview =
        withContext(Dispatchers.Default) { repository.previewRecoveryRestoreBundles(jsons) }
    suspend fun previewRecoveryRules(rules: List<CustomUrlRule>): RecoveryRestorePreview =
        withContext(Dispatchers.Default) { repository.previewRecoveryRules(rules) }
    suspend fun restoreRecoveryJson(jsons: List<String>): RecoveryRestoreResult =
        enqueueMutation { repository.restoreRecoveryBundles(jsons) }
    suspend fun restoreRecoveryRules(rules: List<CustomUrlRule>): RecoveryRestoreResult =
        enqueueMutation { repository.restoreRecoveryRules(rules) }
    suspend fun rollback(): Boolean =
        enqueueMutation { repository.rollbackLatest() }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(StandardCharsets.UTF_8))
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val unsigned = byte.toInt() and 0xFF
                append(HEX_CHARS[unsigned ushr 4])
                append(HEX_CHARS[unsigned and 0x0F])
            }
        }
    }

    private companion object {
        const val HEX_CHARS = "0123456789abcdef"
    }
}

sealed interface RuleEditorLoadState {
    data object CreatingNew : RuleEditorLoadState
    data object LoadingExisting : RuleEditorLoadState
    data class LoadedExisting(val original: CustomUrlRule) : RuleEditorLoadState
    data object MissingExisting : RuleEditorLoadState
}

sealed interface RuleEditorSaveState {
    data object Idle : RuleEditorSaveState
    data object Saving : RuleEditorSaveState
    data object SavedCleanly : RuleEditorSaveState
    data class SavedWithNewerDraft(val eventId: Long) : RuleEditorSaveState
    data class ActivationBlocked(
        val eventId: Long,
        val draft: CustomUrlRule,
        val failingCount: Int,
        val expectedRevision: Long,
        val vectorResult: RuleVectorRunResult?,
    ) : RuleEditorSaveState
    data class Failed(val eventId: Long, val error: Throwable) : RuleEditorSaveState
}

@HiltViewModel
class RuleEditorViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val repository: CustomRuleRepository,
    private val compiler: RuleCompiler,
    private val vectorRunner: RuleVectorRunner,
    private val exampleInference: RuleExampleInference,
    private val orchestrator: UrlProcessingOrchestrator,
    private val preferences: PreferencesManager,
    private val urlRepository: UrlRepository
) : ViewModel() {
    companion object {
        internal const val KEY_RULE_ID = "ruleId"
        internal const val KEY_DRAFT_RULE_ID = "rule_editor_draft_rule_id"
        internal const val KEY_DRAFT_JSON = "rule_editor_draft_json"
        internal const val KEY_HAS_USER_DRAFT = "rule_editor_has_user_draft"
    }

    private val bundleCodec = RuleBundleCodec()
    private val editingRuleId: String? =
        savedStateHandle.get<String>(KEY_RULE_ID)?.takeIf { it.isNotBlank() }

    private val stableRuleId: String = editingRuleId
        ?: savedStateHandle.get<String>(KEY_DRAFT_RULE_ID)?.takeIf { it.isNotBlank() }
        ?: UUID.randomUUID().toString().also { savedStateHandle[KEY_DRAFT_RULE_ID] = it }

    val isEditingExisting: Boolean
        get() = editingRuleId != null

    private val _rule = MutableStateFlow<CustomUrlRule?>(null)
    val rule: StateFlow<CustomUrlRule?> = _rule.asStateFlow()

    private val _loadState = MutableStateFlow<RuleEditorLoadState>(
        if (editingRuleId == null) {
            RuleEditorLoadState.CreatingNew
        } else {
            RuleEditorLoadState.LoadingExisting
        }
    )
    val loadState: StateFlow<RuleEditorLoadState> = _loadState.asStateFlow()

    private val _saveState = MutableStateFlow<RuleEditorSaveState>(RuleEditorSaveState.Idle)
    val saveState: StateFlow<RuleEditorSaveState> = _saveState.asStateFlow()

    private var nextSaveEventId: Long = 0L

    private var baselineDraft: RuleEditorDraft = RuleEditorDraft.EMPTY_NEW_RULE
    private var draft: RuleEditorDraft =
        savedStateHandle.get<String>(KEY_DRAFT_JSON)?.let(RuleEditorFormCodec::decodeDraft)
            ?: RuleEditorDraft.EMPTY_NEW_RULE

    var hasRestoredOrUserDraft: Boolean = savedStateHandle.get<Boolean>(KEY_HAS_USER_DRAFT) == true
        private set

    var draftRevision: Long = 0L
        private set

    val isSaveInProgress: Boolean
        get() = _saveState.value is RuleEditorSaveState.Saving

    fun bumpDraftRevision(): Long = ++draftRevision

    fun consumeSaveEvent(eventId: Long) {
        val current = _saveState.value
        val matches = when (current) {
            is RuleEditorSaveState.SavedWithNewerDraft -> current.eventId == eventId
            is RuleEditorSaveState.ActivationBlocked -> current.eventId == eventId
            is RuleEditorSaveState.Failed -> current.eventId == eventId
            RuleEditorSaveState.Idle,
            RuleEditorSaveState.Saving,
            RuleEditorSaveState.SavedCleanly -> false
        }
        if (matches) {
            _saveState.value = RuleEditorSaveState.Idle
        }
    }

    fun startSave(rule: CustomUrlRule, expectedRevision: Long, runVectorCheck: Boolean) {
        if (isSaveInProgress || expectedRevision != draftRevision) return
        _saveState.value = RuleEditorSaveState.Saving
        viewModelScope.launch {
            try {
                if (runVectorCheck) {
                    val vectorResult = try {
                        runVectors(rule)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        _saveState.value = RuleEditorSaveState.Failed(++nextSaveEventId, t)
                        return@launch
                    }
                    if (expectedRevision != draftRevision) {
                        _saveState.value = RuleEditorSaveState.Idle
                        return@launch
                    }
                    if (rule.enabled && !vectorResult.allPassed) {
                        _saveState.value = RuleEditorSaveState.ActivationBlocked(
                            eventId = ++nextSaveEventId,
                            draft = rule,
                            failingCount = vectorResult.failingCount,
                            expectedRevision = expectedRevision,
                            vectorResult = vectorResult,
                        )
                        return@launch
                    }
                }
                val clean = save(rule, expectedRevision)
                _saveState.value = if (clean) {
                    RuleEditorSaveState.SavedCleanly
                } else {
                    RuleEditorSaveState.SavedWithNewerDraft(++nextSaveEventId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuleActivationBlockedException) {
                _saveState.value = RuleEditorSaveState.ActivationBlocked(
                    eventId = ++nextSaveEventId,
                    draft = rule,
                    failingCount = e.failingVectorCount,
                    expectedRevision = expectedRevision,
                    vectorResult = null,
                )
            } catch (t: Throwable) {
                _saveState.value = RuleEditorSaveState.Failed(++nextSaveEventId, t)
            }
        }
    }

    init {
        if (editingRuleId != null) {
            viewModelScope.launch {
                val loaded = repository.getRule(editingRuleId)
                if (loaded == null) {
                    _rule.value = null
                    _loadState.value = RuleEditorLoadState.MissingExisting
                } else {
                    baselineDraft = RuleEditorFormCodec.fromRule(loaded, bundleCodec)
                    if (!hasRestoredOrUserDraft) {
                        draft = baselineDraft
                        savedStateHandle[KEY_DRAFT_JSON] = RuleEditorFormCodec.encodeDraft(draft)
                    }
                    _rule.value = loaded
                    _loadState.value = RuleEditorLoadState.LoadedExisting(loaded)
                }
            }
        }
    }

    fun currentDraft(): RuleEditorDraft = draft

    fun draftFromRule(rule: CustomUrlRule): RuleEditorDraft =
        RuleEditorFormCodec.fromRule(rule, bundleCodec)

    fun updateDraft(updated: RuleEditorDraft, markUserEdited: Boolean = true) {
        if (
            editingRuleId != null &&
            !hasRestoredOrUserDraft &&
            _loadState.value !is RuleEditorLoadState.LoadedExisting
        ) {
            return
        }
        val changed = updated != draft
        if (!changed && (!markUserEdited || hasRestoredOrUserDraft)) {
            return
        }
        draft = updated
        savedStateHandle[KEY_DRAFT_JSON] = RuleEditorFormCodec.encodeDraft(updated)
        if (markUserEdited) {
            if (changed) {
                draftRevision++
            }
            hasRestoredOrUserDraft = true
            savedStateHandle[KEY_HAS_USER_DRAFT] = true
        }
    }

    fun buildRule(current: RuleEditorDraft): CustomUrlRule {
        val loadedOriginal = (_loadState.value as? RuleEditorLoadState.LoadedExisting)?.original
            ?: if (editingRuleId != null) {
                throw RuleStillLoadingException()
            } else {
                null
            }
        return RuleEditorFormCodec.toRule(
            draft = current,
            original = loadedOriginal,
            codec = bundleCodec,
            fallbackId = stableRuleId,
        )
    }

    fun hasUnsavedChanges(current: RuleEditorDraft): Boolean = when (_loadState.value) {
        RuleEditorLoadState.CreatingNew -> !current.semanticEquals(RuleEditorDraft.EMPTY_NEW_RULE)
        RuleEditorLoadState.MissingExisting -> false
        RuleEditorLoadState.LoadingExisting -> hasRestoredOrUserDraft
        is RuleEditorLoadState.LoadedExisting -> !current.semanticEquals(baselineDraft)
    }

    suspend fun save(rule: CustomUrlRule, expectedRevision: Long = draftRevision): Boolean {
        if (draftRevision != expectedRevision) return false
        withContext(Dispatchers.Default) {
            compiler.compile(rule)
            repository.save(rule)
        }
        val savedDraft = RuleEditorFormCodec.fromRule(rule, bundleCodec)
        baselineDraft = savedDraft
        val clean = draftRevision == expectedRevision
        if (clean) {
            draft = savedDraft
            hasRestoredOrUserDraft = false
            savedStateHandle[KEY_HAS_USER_DRAFT] = false
            savedStateHandle[KEY_DRAFT_JSON] = RuleEditorFormCodec.encodeDraft(draft)
        }
        _rule.value = rule
        _loadState.value = RuleEditorLoadState.LoadedExisting(rule)
        return clean
    }

    suspend fun duplicate(id: String): CustomUrlRule =
        withContext(Dispatchers.Default) { repository.duplicate(id) }
    suspend fun delete(id: String) =
        withContext(Dispatchers.Default) { repository.delete(id) }
    suspend fun runVectors(rule: CustomUrlRule): RuleVectorRunResult =
        withContext(Dispatchers.Default) { vectorRunner.run(rule) }
    suspend fun inferExample(before: String, desired: String): RuleExampleInferenceResult =
        withContext(Dispatchers.Default) { exampleInference.infer(before, desired) }

    suspend fun isExampleRedundant(before: String, desired: String): Boolean =
        withContext(Dispatchers.Default) {
            processExistingRules(before).url == desired
        }

    suspend fun preview(rule: CustomUrlRule, url: String, profile: ProcessingProfile) =
        withContext(Dispatchers.Default) {
            val stored = repository.getRules()
            val previewRules = if (stored.any { it.id == rule.id }) {
                stored.map { if (it.id == rule.id) rule else it }
            } else {
                stored + rule.copy(
                    sortOrder = stored.filter { it.phase == rule.phase }
                        .maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
                )
            }
            val snapshot = RuleSnapshot(compiler.compileAll(previewRules), repository.revision.value)
            // Test Lab intentionally ignores the master toggle: the user is
            // inspecting a draft and expects it to run.
            processWithSnapshot(url, profile, snapshot, customRulesEnabled = true)
        }

    private suspend fun processExistingRules(url: String) =
        preferences.areCustomRulesEnabled().let { rulesEnabled ->
            val snapshot = if (rulesEnabled) {
                repository.awaitSnapshot()
            } else {
                null
            }
            // Redundancy check must mirror the real MAIN pipeline, including
            // the custom-rules master toggle and degraded over-limit mode.
            processWithSnapshot(
                url,
                ProcessingProfile.MAIN,
                snapshot,
                customRulesEnabled = rulesEnabled
            )
        }

    private suspend fun processWithSnapshot(
        url: String,
        profile: ProcessingProfile,
        snapshot: RuleSnapshot?,
        customRulesEnabled: Boolean
    ) = orchestrator.process(
        rawInput = url,
        options = ProcessingOptions(
            profile = profile,
            cleanTracking = urlRepository.isInstagramUrl(url) || preferences.isCleanTrackingEnabled(),
            convertDomains = false,
            proxySelections = when (profile) {
                ProcessingProfile.BROWSER ->
                    ProxySelections(preferences.resolveBrowserPrivacySelections())
                ProcessingProfile.MAIN, ProcessingProfile.SHARE ->
                    ProxySelections(
                        ProxyPlatform.entries.associateWith { preferences.getSelectedProxyDomain(it) },
                    )
            },
            customRulesEnabled = customRulesEnabled,
            persistHistory = false,
            useCache = false,
            traceEnabled = true,
            browserFrontends = if (profile == ProcessingProfile.BROWSER) {
                com.fixupxer.processing.BrowserFrontendSnapshot(preferences.getBrowserFrontendPreferences())
            } else null,
            platformConversionToggles = if (profile == ProcessingProfile.BROWSER) {
                null
            } else {
                preferences.readMainPlatformConversionToggles()
            },
        ),
        snapshotOverride = if (customRulesEnabled) snapshot else null
    )
}

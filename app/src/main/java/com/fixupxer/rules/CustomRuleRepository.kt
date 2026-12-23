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

package com.fixupxer.rules

import androidx.room.withTransaction
import com.fixupxer.PreferencesManager
import com.fixupxer.data.database.CustomRuleDao
import com.fixupxer.data.database.FixupXerDatabase
import com.fixupxer.data.database.RuleSnapshotDao
import com.fixupxer.data.database.RuleSnapshotEntity
import com.fixupxer.utils.Constants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class ImportMode {
    ADD_NEW,
    UPDATE_MATCHING,
    REPLACE_ALL
}

data class ImportResult(
    val added: Int,
    val updated: Int,
    val skipped: Int,
    val vectorFailures: List<ImportVectorFailure> = emptyList()
) {
    val failingRuleCount: Int
        get() = vectorFailures.size
}

data class ImportVectorFailure(
    val ruleId: String,
    val ruleName: String,
    val failingVectorCount: Int
)

data class RecoveryRestorePreview(
    val ruleCount: Int,
    val exceedsActiveLimit: Boolean,
    val vectorFailures: List<ImportVectorFailure> = emptyList(),
)

data class RecoveryRestoreResult(
    val restoredCount: Int,
    val degradedMode: Boolean,
    val vectorFailures: List<ImportVectorFailure> = emptyList(),
)

class CustomRuleStorageLimitException(
    val kind: Kind
) : IllegalArgumentException(kind.diagnosticMessage) {
    enum class Kind(val diagnosticMessage: String) {
        TEST_VECTOR_TOO_LONG("Test vector URL exceeds maximum length"),
        RULE_ROW_TOO_LARGE("Rule exceeds maximum storage size"),
        RECOVERY_BUNDLE_TOO_LARGE("Recovery rule bundle exceeds total size limit"),
        TOO_MANY_RECOVERY_FILES("Too many recovery backup files selected"),
        EMPTY_RECOVERY_SELECTION("Select at least one rule backup file"),
    }
}

@Singleton
class CustomRuleRepository @Inject constructor(
    private val database: FixupXerDatabase,
    private val ruleDao: CustomRuleDao,
    private val snapshotDao: RuleSnapshotDao,
    private val codec: RuleBundleCodec,
    private val compiler: RuleCompiler,
    private val vectorRunner: RuleVectorRunner,
    private val preferences: PreferencesManager
) {
    companion object {
        // 250k SQLite characters <= 1 MiB even for 4-byte UTF-8, staying safely below
        // Android's 2 MiB CursorWindow row limit on multi-megabyte rollback snapshots.
        internal const val SNAPSHOT_READ_CHUNK_CHARS = 250_000
    }
    private val mutex = Mutex()
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision

    private val _overRuleLimitCount = MutableStateFlow<Int?>(null)
    val overRuleLimitCount: StateFlow<Int?> = _overRuleLimitCount.asStateFlow()

    @Volatile
    private var initialized = false

    @Volatile
    private var snapshotDirty = true

    @Volatile
    private var runtimeSnapshot = RuleSnapshot.EMPTY

    private data class PlannedImport(
        val normalizedOutput: List<CustomUrlRule>,
        val added: Int,
        val updated: Int,
        val skipped: Int,
        val affectedRules: List<CustomUrlRule>
    )

    fun observeRules(): Flow<List<CustomUrlRule>> =
        ruleDao.observeAll().map { entities -> entities.map(codec::fromEntity) }

    fun observeEnabledCount(): Flow<Int> = ruleDao.observeEnabledCount()

    fun enabledFlow(): Flow<Boolean> = preferences.customRulesEnabledFlow()

    fun isEnabled(): Boolean = preferences.areCustomRulesEnabled()

    fun setEnabled(enabled: Boolean) = preferences.setCustomRulesEnabled(enabled)

    suspend fun awaitSnapshot(): RuleSnapshot {
        if (initialized && !snapshotDirty) return runtimeSnapshot
        return mutex.withLock {
            if (!initialized || snapshotDirty) refreshSnapshotNonCancellableLocked()
            runtimeSnapshot
        }
    }

    suspend fun getRules(): List<CustomUrlRule> =
        ruleDao.getAll().map(codec::fromEntity)

    suspend fun getRule(id: String): CustomUrlRule? =
        ruleDao.getById(id)?.let(codec::fromEntity)

    suspend fun save(rule: CustomUrlRule) = mutex.withLock {
        val current = ruleDao.getAll().map(codec::fromEntity)
        val existing = current.firstOrNull { it.id == rule.id }
        val projectedSize = if (existing == null) current.size + 1 else current.size
        require(projectedSize <= Constants.MAX_CUSTOM_RULES) { "Too many custom rules" }
        val moveToEnd = existing == null || existing.phase != rule.phase
        val targetOrder = if (moveToEnd) {
            current.filter { it.phase == rule.phase && it.id != rule.id }
                .maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
        } else {
            requireNotNull(existing).sortOrder
        }
        val normalized = rule.copy(
            name = rule.name.trim(),
            sortOrder = targetOrder,
            updatedAt = System.currentTimeMillis()
        )
        compiler.compile(normalized)
        validateNewRuleWriteBounds(listOf(normalized))
        validateActivation(normalized)
        database.withTransaction {
            ruleDao.upsert(codec.toEntity(normalized))
            val updated = ruleDao.getAll().map(codec::fromEntity)
            reindexLocked(updated)
            verifyPersistedRulesReadableLocked(updated.size)
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
    }

    /**
     * Atomically updates only the [enabled] state of an existing rule identified by [id].
     * Returns `null` without resurrecting the rule if it was deleted before this call ran.
     */
    suspend fun setRuleEnabled(id: String, enabled: Boolean): CustomUrlRule? = mutex.withLock {
        val current = ruleDao.getAll().map(codec::fromEntity)
        val existing = current.firstOrNull { it.id == id } ?: return@withLock null
        if (existing.enabled == enabled) {
            if (!initialized || snapshotDirty) {
                refreshSnapshotNonCancellableLocked()
            }
            return@withLock existing
        }
        val updatedRule = existing.copy(
            enabled = enabled,
            updatedAt = System.currentTimeMillis()
        )
        if (enabled) {
            compiler.compile(updatedRule)
            validateNewRuleWriteBounds(listOf(updatedRule))
            validateActivation(updatedRule)
        } else {
            validateRuleRowSizes(listOf(updatedRule))
        }
        database.withTransaction {
            ruleDao.upsert(codec.toEntity(updatedRule))
            verifyPersistedRulesReadableLocked(current.size)
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
        updatedRule
    }

    suspend fun duplicate(id: String): CustomUrlRule = mutex.withLock {
        val rules = ruleDao.getAll().map(codec::fromEntity)
        require(rules.size < Constants.MAX_CUSTOM_RULES) { "Too many custom rules" }
        val source = requireNotNull(rules.firstOrNull { it.id == id }) { "Rule not found" }
        val nextOrder = rules.filter { it.phase == source.phase }
            .maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = buildDuplicateName(source.name),
            sortOrder = nextOrder,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        val activationSafeCopy = if (copy.enabled && !vectorRunner.run(copy).allPassed) {
            copy.copy(enabled = false)
        } else {
            copy
        }
        compiler.compile(activationSafeCopy)
        validateNewRuleWriteBounds(listOf(activationSafeCopy))
        database.withTransaction {
            ruleDao.upsert(codec.toEntity(activationSafeCopy))
            verifyPersistedRulesReadableLocked(rules.size + 1)
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
        activationSafeCopy
    }

    suspend fun delete(id: String) = mutex.withLock {
        database.withTransaction {
            ruleDao.deleteById(id)
            reindexLocked(ruleDao.getAll().map(codec::fromEntity))
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
    }

    suspend fun clear() = mutex.withLock {
        database.withTransaction {
            ruleDao.deleteAll()
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
    }

    suspend fun reorder(phase: RulePhase, orderedIds: List<String>) = mutex.withLock {
        database.withTransaction {
            val rules = ruleDao.getAll().map(codec::fromEntity)
            val inPhase = rules.filter { it.phase == phase }
            require(inPhase.map { it.id }.toSet() == orderedIds.toSet()) {
                "Reorder list does not match the phase"
            }
            val byId = inPhase.associateBy { it.id }
            orderedIds.forEachIndexed { index, id ->
                ruleDao.upsert(codec.toEntity(requireNotNull(byId[id]).copy(sortOrder = index)))
            }
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
    }

    fun exportRules(rules: List<CustomUrlRule>): String = codec.encodeBundle(rules)

    fun exportRulesCompact(rules: List<CustomUrlRule>): String = codec.encodeBundleCompact(rules)

    /**
     * Partitions any local rule set into one or more standard JSON bundles where each
     * chunk is strictly <= [maxChunkBytes] (default 1 MiB) so arbitrarily large valid
     * rule libraries remain exportable and recoverable without hitting single-file limits.
     */
    fun exportRulesAsBoundedChunks(
        rules: List<CustomUrlRule>,
        maxChunkBytes: Int = Constants.MAX_RULE_BUNDLE_BYTES,
    ): List<String> {
        if (rules.isEmpty()) return listOf(codec.encodeBundleCompact(emptyList()))
        val emptyOverhead = codec.encodeBundleCompact(emptyList()).toByteArray(Charsets.UTF_8).size
        val chunks = mutableListOf<String>()
        val batch = mutableListOf<CustomUrlRule>()
        var batchBytes = emptyOverhead

        for (rule in rules) {
            val singleCompact = codec.encodeBundleCompact(listOf(rule))
            val singleBytes = singleCompact.toByteArray(Charsets.UTF_8).size
            require(singleBytes <= maxChunkBytes) {
                "Single rule exceeds export chunk size limit"
            }
            val ruleDelta = (singleBytes - emptyOverhead).coerceAtLeast(1) + if (batch.isEmpty()) 0 else 1
            if (batch.isNotEmpty() && batchBytes + ruleDelta > maxChunkBytes) {
                val encodedBatch = codec.encodeBundleCompact(batch)
                if (encodedBatch.toByteArray(Charsets.UTF_8).size <= maxChunkBytes) {
                    chunks += encodedBatch
                    batch.clear()
                    batchBytes = emptyOverhead
                } else {
                    // Fallback exact split if overhead estimation differed
                    flushBatchBounded(batch, maxChunkBytes, chunks)
                    batch.clear()
                    batchBytes = emptyOverhead
                }
            }
            batch += rule
            batchBytes += ruleDelta
        }
        if (batch.isNotEmpty()) {
            flushBatchBounded(batch, maxChunkBytes, chunks)
        }
        return chunks
    }

    private fun flushBatchBounded(
        rules: List<CustomUrlRule>,
        maxChunkBytes: Int,
        out: MutableList<String>,
    ) {
        val full = codec.encodeBundleCompact(rules)
        if (full.toByteArray(Charsets.UTF_8).size <= maxChunkBytes) {
            out += full
            return
        }
        val current = mutableListOf<CustomUrlRule>()
        for (rule in rules) {
            val candidate = current + rule
            if (codec.encodeBundleCompact(candidate).toByteArray(Charsets.UTF_8).size <= maxChunkBytes) {
                current += rule
            } else {
                if (current.isNotEmpty()) {
                    out += codec.encodeBundleCompact(current)
                    current.clear()
                }
                val single = codec.encodeBundleCompact(listOf(rule))
                require(single.toByteArray(Charsets.UTF_8).size <= maxChunkBytes) {
                    "Single rule exceeds export chunk size limit"
                }
                current += rule
            }
        }
        if (current.isNotEmpty()) {
            out += codec.encodeBundleCompact(current)
        }
    }

    suspend fun previewImport(json: String, mode: ImportMode): ImportResult =
        // Decode + compile + vector evaluation are CPU-bound and run for up to
        // three modes back-to-back — keep them off the main thread.
        withContext(Dispatchers.Default) {
            require(json.toByteArray(Charsets.UTF_8).size <= Constants.MAX_RULE_BUNDLE_BYTES) {
                "Rule bundle is too large"
            }
            val imported = codec.decodeBundle(json).rules
            compiler.compileAll(imported)
            validateNewRuleWriteBounds(imported)
            val current = ruleDao.getAll().map(codec::fromEntity)
            val planned = planImport(current, imported, mode)
            val vectorFailures = vectorFailures(planned.affectedRules)
            ImportResult(
                added = planned.added,
                updated = planned.updated,
                skipped = planned.skipped,
                vectorFailures = vectorFailures
            )
        }

    suspend fun importBundle(json: String, mode: ImportMode): ImportResult = mutex.withLock {
        require(json.toByteArray(Charsets.UTF_8).size <= Constants.MAX_RULE_BUNDLE_BYTES) {
            "Rule bundle is too large"
        }
        val imported = codec.decodeBundle(json).rules
        compiler.compileAll(imported)
        validateNewRuleWriteBounds(imported)
        require(imported.size <= Constants.MAX_CUSTOM_RULES) { "Too many rules" }

        val currentBeforeTx = ruleDao.getAll().map(codec::fromEntity)
        val prePlan = planImport(currentBeforeTx, imported, mode)
        val importVectorFailures = vectorFailures(prePlan.affectedRules)
        val failingRuleIds = importVectorFailures.mapTo(mutableSetOf()) { it.ruleId }
        val importedWithSafeActivation = imported.map { rule ->
            if (rule.enabled && rule.id in failingRuleIds) rule.copy(enabled = false) else rule
        }

        var resultCounts = Triple(0, 0, 0)
        database.withTransaction {
            val current = ruleDao.getAll().map(codec::fromEntity)
            val planned = planImport(current, importedWithSafeActivation, mode)
            compiler.compileAll(planned.normalizedOutput)
            // Verify and persist a recoverable rollback snapshot before mutating Room.
            createSnapshotLocked(current)
            ruleDao.deleteAll()
            ruleDao.upsertAll(planned.normalizedOutput.map(codec::toEntity))
            verifyPersistedRulesReadableLocked(planned.normalizedOutput.size)
            snapshotDao.prune(Constants.MAX_RULE_SNAPSHOTS)
            resultCounts = Triple(planned.added, planned.updated, planned.skipped)
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
        ImportResult(
            added = resultCounts.first,
            updated = resultCounts.second,
            skipped = resultCounts.third,
            vectorFailures = importVectorFailures
        )
    }

    suspend fun rollbackLatest(): Boolean = mutex.withLock {
        val latestId = snapshotDao.latestId() ?: return@withLock false
        val bundleJson = readSnapshotJsonLocked(latestId)
        val rules = codec.decodeBundle(bundleJson).rules
        compiler.validateForRecovery(rules)
        val normalized = normalizeOrders(rules)
        database.withTransaction {
            ruleDao.deleteAll()
            ruleDao.upsertAll(normalized.map(codec::toEntity))
            verifyPersistedRulesReadableLocked(normalized.size)
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
        true
    }

    /**
     * Previews one or more exported rule backups for user-initiated recovery restore.
     * Supports edge rule sets (>200 rules, <=200 rules >1 MiB, or multi-part bounded exports)
     * while leaving standard public import limits unchanged.
     */
    suspend fun previewRecoveryRestore(json: String): RecoveryRestorePreview =
        previewRecoveryRestoreBundles(listOf(json))

    suspend fun previewRecoveryRestoreBundles(jsons: List<String>): RecoveryRestorePreview =
        withContext(Dispatchers.Default) {
            val imported = decodeAndValidateRecoveryBundles(jsons)
            previewRecoveryRules(imported)
        }

    /**
     * Decodes one recovery chunk file without holding all raw JSON payloads in memory
     * at once, validating per-rule Room storage size immediately.
     */
    fun decodeRecoveryChunk(json: String): List<CustomUrlRule> {
        val chunkBytes = json.toByteArray(Charsets.UTF_8).size
        if (chunkBytes > Constants.MAX_RECOVERY_SINGLE_FILE_BYTES) {
            throw CustomRuleStorageLimitException(
                CustomRuleStorageLimitException.Kind.RECOVERY_BUNDLE_TOO_LARGE
            )
        }
        val decoded = codec.decodeBundle(json).rules
        validateRuleRowSizes(decoded)
        return decoded
    }

    suspend fun previewRecoveryRules(rules: List<CustomUrlRule>): RecoveryRestorePreview =
        withContext(Dispatchers.Default) {
            validateRecoveryRuleSet(rules)
            val failures = vectorFailures(rules)
            RecoveryRestorePreview(
                ruleCount = rules.size,
                exceedsActiveLimit = rules.size > Constants.MAX_CUSTOM_RULES,
                vectorFailures = failures,
            )
        }

    /**
     * Restores one or more exported rule backups via the explicit user recovery path.
     * Replaces current rules atomically after persisting and read-verifying both the
     * rollback snapshot and every restored Room row inside the transaction.
     */
    suspend fun restoreRecoveryBundle(json: String): RecoveryRestoreResult =
        restoreRecoveryBundles(listOf(json))

    suspend fun restoreRecoveryBundles(jsons: List<String>): RecoveryRestoreResult {
        val imported = withContext(Dispatchers.Default) {
            decodeAndValidateRecoveryBundles(jsons)
        }
        return restoreRecoveryRules(imported)
    }

    suspend fun restoreRecoveryRules(imported: List<CustomUrlRule>): RecoveryRestoreResult {
        val failures = withContext(Dispatchers.Default) {
            validateRecoveryRuleSet(imported)
            vectorFailures(imported)
        }
        val failingIds = failures.mapTo(mutableSetOf()) { it.ruleId }
        val normalized = normalizeOrders(
            imported.map { rule ->
                if (rule.enabled && rule.id in failingIds) rule.copy(enabled = false) else rule
            }
        )
        return mutex.withLock {
            database.withTransaction {
                val current = ruleDao.getAll().map(codec::fromEntity)
                createSnapshotLocked(current)
                ruleDao.deleteAll()
                ruleDao.upsertAll(normalized.map(codec::toEntity))
                verifyPersistedRulesReadableLocked(normalized.size)
                snapshotDao.prune(Constants.MAX_RULE_SNAPSHOTS)
                snapshotDirty = true
            }
            refreshSnapshotNonCancellableLocked()
            RecoveryRestoreResult(
                restoredCount = normalized.size,
                degradedMode = normalized.size > Constants.MAX_CUSTOM_RULES,
                vectorFailures = failures,
            )
        }
    }

    /**
     * Validates a recovered rule set without imposing the public 200-rule import cap.
     */
    fun validateRulesForRecovery(rules: List<CustomUrlRule>) {
        compiler.validateForRecovery(rules)
    }

    /**
     * Internal recovery entry point used by LocalBackupManager rollback/recovery paths.
     * Bypasses public 1 MiB / 200-rule import gates so pre-existing >200 or >1 MiB rule
     * sets always roll back cleanly (entering degraded recovery mode if >200).
     */
    suspend fun replaceRulesForRecovery(rules: List<CustomUrlRule>) = mutex.withLock {
        compiler.validateForRecovery(rules)
        val normalized = normalizeOrders(rules)
        database.withTransaction {
            ruleDao.deleteAll()
            ruleDao.upsertAll(normalized.map(codec::toEntity))
            verifyPersistedRulesReadableLocked(normalized.size)
            snapshotDirty = true
        }
        refreshSnapshotNonCancellableLocked()
    }

    private fun decodeAndValidateRecoveryBundles(jsons: List<String>): List<CustomUrlRule> {
        if (jsons.isEmpty()) {
            throw CustomRuleStorageLimitException(CustomRuleStorageLimitException.Kind.EMPTY_RECOVERY_SELECTION)
        }
        if (jsons.size > Constants.MAX_RECOVERY_CHUNKS) {
            throw CustomRuleStorageLimitException(CustomRuleStorageLimitException.Kind.TOO_MANY_RECOVERY_FILES)
        }
        val merged = mutableListOf<CustomUrlRule>()
        var totalBytes = 0L
        for (json in jsons) {
            val chunkBytes = json.toByteArray(Charsets.UTF_8).size.toLong()
            totalBytes += chunkBytes
            if (chunkBytes > Constants.MAX_RECOVERY_SINGLE_FILE_BYTES ||
                totalBytes > Constants.MAX_RECOVERY_RULE_BUNDLE_BYTES
            ) {
                throw CustomRuleStorageLimitException(
                    CustomRuleStorageLimitException.Kind.RECOVERY_BUNDLE_TOO_LARGE
                )
            }
            val decoded = codec.decodeBundle(json).rules
            validateRuleRowSizes(decoded)
            merged += decoded
            require(merged.size <= Constants.MAX_RECOVERY_CUSTOM_RULES) {
                "Too many rules in recovery bundle"
            }
        }
        validateRecoveryRuleSet(merged)
        return merged
    }

    private fun validateRecoveryRuleSet(rules: List<CustomUrlRule>) {
        require(rules.size <= Constants.MAX_RECOVERY_CUSTOM_RULES) {
            "Too many rules in recovery bundle"
        }
        compiler.validateForRecovery(rules)
        validateRuleRowSizes(rules)
    }

    private fun validateNewRuleWriteBounds(rules: List<CustomUrlRule>) {
        for (rule in rules) {
            if (rule.testVectors.any {
                    it.input.length > Constants.MAX_URL_LENGTH ||
                        it.expected.length > Constants.MAX_URL_LENGTH
                }
            ) {
                throw CustomRuleStorageLimitException(
                    CustomRuleStorageLimitException.Kind.TEST_VECTOR_TOO_LONG
                )
            }
        }
        validateRuleRowSizes(rules)
    }

    private fun validateRuleRowSizes(rules: List<CustomUrlRule>) {
        for (rule in rules) {
            val entity = codec.toEntity(rule)
            val approxBytes =
                entity.id.toByteArray(Charsets.UTF_8).size +
                    entity.name.toByteArray(Charsets.UTF_8).size +
                    entity.phase.toByteArray(Charsets.UTF_8).size +
                    entity.contextsJson.toByteArray(Charsets.UTF_8).size +
                    entity.includeScopeJson.toByteArray(Charsets.UTF_8).size +
                    entity.excludeScopesJson.toByteArray(Charsets.UTF_8).size +
                    entity.actionJson.toByteArray(Charsets.UTF_8).size +
                    entity.testVectorsJson.toByteArray(Charsets.UTF_8).size
            if (approxBytes > Constants.MAX_SINGLE_RULE_ROW_BYTES) {
                throw CustomRuleStorageLimitException(
                    CustomRuleStorageLimitException.Kind.RULE_ROW_TOO_LARGE
                )
            }
        }
    }

    private suspend fun verifyPersistedRulesReadableLocked(expectedCount: Int) {
        val persisted = ruleDao.getAll()
        check(persisted.size == expectedCount) {
            "Persisted custom rules readability verification failed"
        }
    }

    private fun planImport(
        current: List<CustomUrlRule>,
        imported: List<CustomUrlRule>,
        mode: ImportMode
    ): PlannedImport {
        val currentById = current.associateBy { it.id }
        var added = 0
        var updated = 0
        var skipped = 0
        val affected = mutableListOf<CustomUrlRule>()
        val output = when (mode) {
            ImportMode.ADD_NEW -> {
                val nextByPhase = RulePhase.entries.associateWith { phase ->
                    current.filter { it.phase == phase }.maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
                }.toMutableMap()
                val additions = imported.mapNotNull { rule ->
                    if (rule.id in currentById) {
                        skipped++
                        null
                    } else {
                        val order = requireNotNull(nextByPhase[rule.phase])
                        nextByPhase[rule.phase] = order + 1
                        added++
                        affected += rule
                        rule.copy(sortOrder = order)
                    }
                }
                current + additions
            }
            ImportMode.UPDATE_MATCHING -> {
                val nextByPhase = RulePhase.entries.associateWith { phase ->
                    current.filter { it.phase == phase }.maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
                }.toMutableMap()
                val replacements = imported.associateBy { it.id }
                val retainedOrUpdated = current.map { existing ->
                    val incoming = replacements[existing.id] ?: return@map existing
                    updated++
                    affected += incoming
                    if (incoming.phase == existing.phase) {
                        incoming.copy(sortOrder = existing.sortOrder)
                    } else {
                        val order = requireNotNull(nextByPhase[incoming.phase])
                        nextByPhase[incoming.phase] = order + 1
                        incoming.copy(sortOrder = order)
                    }
                }
                val additions = imported
                    .filter { it.id !in currentById }
                    .map { incoming ->
                        val order = requireNotNull(nextByPhase[incoming.phase])
                        nextByPhase[incoming.phase] = order + 1
                        added++
                        affected += incoming
                        incoming.copy(sortOrder = order)
                    }
                retainedOrUpdated + additions
            }
            ImportMode.REPLACE_ALL -> {
                added = imported.size
                affected.addAll(imported)
                imported
            }
        }
        val normalized = normalizeOrders(output)
        require(normalized.size <= Constants.MAX_CUSTOM_RULES) { "Too many rules" }
        return PlannedImport(
            normalizedOutput = normalized,
            added = added,
            updated = updated,
            skipped = skipped,
            affectedRules = affected
        )
    }

    private suspend fun refreshSnapshotNonCancellableLocked() {
        snapshotDirty = true
        withContext(NonCancellable) {
            refreshSnapshotLocked()
        }
    }

    private suspend fun refreshSnapshotLocked() {
        val rules = ruleDao.getAll().map(codec::fromEntity)
        if (rules.size > Constants.MAX_CUSTOM_RULES) {
            _overRuleLimitCount.value = rules.size
            runtimeSnapshot = RuleSnapshot(emptyList(), _revision.value + 1)
        } else {
            _overRuleLimitCount.value = null
            runtimeSnapshot = RuleSnapshot(compiler.compileAll(rules), _revision.value + 1)
        }
        _revision.value = runtimeSnapshot.revision
        initialized = true
        snapshotDirty = false
    }

    private suspend fun createSnapshotLocked(rules: List<CustomUrlRule>) {
        val json = codec.encodeBundleCompact(rules)
        val insertedId = snapshotDao.insert(
            RuleSnapshotEntity(createdAt = System.currentTimeMillis(), bundleJson = json)
        )
        // Verify readability through SQLite chunked reads inside the same transaction
        // BEFORE ruleDao.deleteAll() so an unreadable snapshot aborts atomically.
        val persistedJson = readSnapshotJsonLocked(insertedId)
        val verified = codec.decodeBundle(persistedJson).rules
        check(verified.size == rules.size) { "Pre-import rollback snapshot verification failed" }
        compiler.validateForRecovery(verified)
    }

    private suspend fun readSnapshotJsonLocked(snapshotId: Long): String {
        val totalChars = snapshotDao.snapshotLength(snapshotId)
            ?: throw IllegalStateException("Rollback snapshot not found")
        if (totalChars <= 0) return ""
        val builder = StringBuilder(totalChars + 4096)
        var offset = 1
        while (offset <= totalChars) {
            val chunk = snapshotDao.snapshotChunk(snapshotId, offset, SNAPSHOT_READ_CHUNK_CHARS)
                ?: throw IllegalStateException("Rollback snapshot chunk read failed")
            builder.append(chunk)
            if (chunk.isEmpty()) break
            offset += SNAPSHOT_READ_CHUNK_CHARS
        }
        return builder.toString()
    }

    private fun buildDuplicateName(sourceName: String): String {
        val suffix = " (copy)"
        val maxLen = 120
        val trimmed = sourceName.trim()
        val maxPrefix = (maxLen - suffix.length).coerceAtLeast(0)
        val prefix = if (trimmed.length <= maxPrefix) {
            trimmed
        } else {
            var cut = maxPrefix
            if (cut > 0 && cut < trimmed.length && Character.isHighSurrogate(trimmed[cut - 1])) {
                cut--
            }
            trimmed.substring(0, cut).trimEnd()
        }
        return if (prefix.isEmpty()) suffix.trim() else "$prefix$suffix"
    }

    private suspend fun reindexLocked(rules: List<CustomUrlRule>) {
        ruleDao.upsertAll(normalizeOrders(rules).map(codec::toEntity))
    }

    private fun normalizeOrders(rules: List<CustomUrlRule>): List<CustomUrlRule> =
        RulePhase.entries.flatMap { phase ->
            rules.filter { it.phase == phase }
                .sortedWith(compareBy<CustomUrlRule>({ it.sortOrder }, { it.id }))
                .mapIndexed { index, rule -> rule.copy(sortOrder = index) }
        }

    private fun validateActivation(rule: CustomUrlRule) {
        if (rule.enabled) {
            val result = vectorRunner.run(rule)
            if (!result.allPassed) {
                throw RuleActivationBlockedException(result.failingCount)
            }
        }
    }

    private suspend fun vectorFailures(rules: List<CustomUrlRule>): List<ImportVectorFailure> =
        withContext(Dispatchers.Default) {
            rules.mapNotNull { rule ->
                val result = vectorRunner.run(rule)
                if (result.allPassed) {
                    null
                } else {
                    ImportVectorFailure(rule.id, rule.name, result.failingCount)
                }
            }
        }
}

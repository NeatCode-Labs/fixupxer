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

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fixupxer.BuildConfig
import com.fixupxer.ui.helpers.HelpLinkHelper
import com.fixupxer.utils.HelpTopic
import com.fixupxer.R
import com.fixupxer.databinding.ActivityCustomRulesBinding
import com.fixupxer.presentation.rules.CustomRulesViewModel
import com.fixupxer.presentation.rules.ExportRulesChangedException
import com.fixupxer.presentation.rules.PendingExportKind
import com.fixupxer.rules.CustomRuleStorageLimitException
import com.fixupxer.rules.ImportMode
import com.fixupxer.rules.ImportResult
import com.fixupxer.rules.ImportVectorFailure
import com.fixupxer.rules.RuleActivationBlockedException
import com.fixupxer.ui.adapters.CustomRuleAdapter
import com.fixupxer.utils.Constants
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID

@AndroidEntryPoint
class CustomRulesActivity : BaseActivity() {
    companion object {
        private const val KEY_PENDING_EXPORT_KIND = "custom_rules_pending_export_kind"
        private const val KEY_PENDING_EXPORT_DIGEST = "custom_rules_pending_export_digest"
        private const val KEY_PENDING_EXPORT_REVISION = "custom_rules_pending_export_revision"
        private const val KEY_PENDING_EXPORT_PROCESS_TOKEN = "custom_rules_pending_export_process_token"
        private val PROCESS_INSTANCE_TOKEN = UUID.randomUUID().toString()
    }

    private lateinit var binding: ActivityCustomRulesBinding
    private val viewModel: CustomRulesViewModel by viewModels()
    private lateinit var adapter: CustomRuleAdapter
    // Lightweight SAF export identity & content fingerprint (zero JSON stored in Bundle).
    private var pendingExportKind: PendingExportKind? = null
    private var pendingExportDigest: String? = null
    private var pendingExportRevision: Long = -1L
    private var pendingExportInProcess: Boolean = false

    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        uri -> if (uri != null) importFrom(uri)
    }
    private val openRecoveryDocuments = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) restoreRecoveryFrom(uris)
    }
    private val createDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val kind = pendingExportKind
        val digest = pendingExportDigest
        val revision = if (pendingExportInProcess) pendingExportRevision else null
        clearPendingExport()
        if (uri != null && digest != null &&
            (kind == PendingExportKind.SINGLE_PRETTY || kind == PendingExportKind.SINGLE_COMPACT)
        ) {
            writeExport(
                uri = uri,
                expectedDigest = digest,
                expectedRevision = revision,
                compact = kind == PendingExportKind.SINGLE_COMPACT,
            )
        }
    }
    private val openExportTree = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        val kind = pendingExportKind
        val digest = pendingExportDigest
        val revision = if (pendingExportInProcess) pendingExportRevision else null
        clearPendingExport()
        if (treeUri != null && digest != null && kind == PendingExportKind.CHUNKED) {
            writeChunkedExport(treeUri, expectedDigest = digest, expectedRevision = revision)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            pendingExportKind = savedInstanceState.getString(KEY_PENDING_EXPORT_KIND)
                ?.let { name -> runCatching { PendingExportKind.valueOf(name) }.getOrNull() }
            pendingExportDigest = savedInstanceState.getString(KEY_PENDING_EXPORT_DIGEST)
            pendingExportRevision = savedInstanceState.getLong(KEY_PENDING_EXPORT_REVISION, -1L)
            pendingExportInProcess =
                savedInstanceState.getString(KEY_PENDING_EXPORT_PROCESS_TOKEN) == PROCESS_INSTANCE_TOKEN
        }
        binding = ActivityCustomRulesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        adapter = CustomRuleAdapter(
            onEdit = { openEditor(it.id) },
            onEnabled = { rule, enabled ->
                lifecycleScope.launch {
                    runSuspendCatching { viewModel.setRuleEnabled(rule.id, enabled) }
                        .onFailure { error ->
                            adapter.restoreEnabled(rule.id)
                            if (error is RuleActivationBlockedException) {
                                Snackbar.make(
                                    binding.root,
                                    getString(
                                        R.string.custom_rule_activation_blocked_list,
                                        error.failingVectorCount
                                    ),
                                    Snackbar.LENGTH_LONG
                                ).show()
                            } else {
                                showImportError(error)
                            }
                        }
                }
            },
            onReordered = { phase, ids ->
                lifecycleScope.launch {
                    runSuspendCatching { viewModel.reorder(phase, ids) }
                        .onFailure(::showActionError)
                }
            }
        )
        binding.recyclerRules.layoutManager = LinearLayoutManager(this)
        binding.recyclerRules.adapter = adapter
        setupDrag()
        setupActions()
        observeState()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingExportKind?.let { outState.putString(KEY_PENDING_EXPORT_KIND, it.name) }
        pendingExportDigest?.let { outState.putString(KEY_PENDING_EXPORT_DIGEST, it) }
        if (pendingExportRevision >= 0L) {
            outState.putLong(KEY_PENDING_EXPORT_REVISION, pendingExportRevision)
        }
        if (pendingExportInProcess) {
            outState.putString(KEY_PENDING_EXPORT_PROCESS_TOKEN, PROCESS_INSTANCE_TOKEN)
        }
        super.onSaveInstanceState(outState)
    }

    private fun clearPendingExport() {
        pendingExportKind = null
        pendingExportDigest = null
        pendingExportRevision = -1L
        pendingExportInProcess = false
    }

    private fun armPendingExport(kind: PendingExportKind, digest: String, revision: Long) {
        pendingExportKind = kind
        pendingExportDigest = digest
        pendingExportRevision = revision
        pendingExportInProcess = true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun setupActions() {
        HelpLinkHelper.bind(binding.customRulesHelp.root, this, R.string.custom_rules_guide, HelpTopic.CUSTOM_RULES)
        binding.buttonAddRule.setOnClickListener { openEditor(null) }
        binding.buttonImport.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.custom_rules_private_warning)
                .setPositiveButton(R.string.custom_rules_import) { _, _ ->
                    openDocument.launch(arrayOf("application/json", "text/plain"))
                }
                .setNeutralButton(R.string.custom_rules_recovery_restore) { _, _ ->
                    openRecoveryDocuments.launch(arrayOf("application/json", "text/plain"))
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        binding.buttonExport.setOnClickListener {
            lifecycleScope.launch {
                runSuspendCatching { viewModel.prepareExport() }
                    .onSuccess { prep ->
                        val singleKind = if (prep.singleCompact) {
                            PendingExportKind.SINGLE_COMPACT
                        } else {
                            PendingExportKind.SINGLE_PRETTY
                        }
                        if (!prep.needsRecoveryExport) {
                            armPendingExport(singleKind, prep.digest, prep.revision)
                            createDocument.launch("fixupxer-rules-${BuildConfig.VERSION_NAME}.json")
                        } else {
                            val builder = MaterialAlertDialogBuilder(this@CustomRulesActivity)
                                .setTitle(R.string.custom_rules_export_large_title)
                                .setMessage(R.string.custom_rules_export_large_message)
                                .setPositiveButton(R.string.custom_rules_export_split_parts) { _, _ ->
                                    armPendingExport(PendingExportKind.CHUNKED, prep.digest, prep.revision)
                                    openExportTree.launch(null)
                                }
                                .setNegativeButton(R.string.cancel, null)
                            if (prep.singleRecoveryAllowed) {
                                builder.setNeutralButton(R.string.custom_rules_export_single_recovery) { _, _ ->
                                    armPendingExport(singleKind, prep.digest, prep.revision)
                                    createDocument.launch("fixupxer-rules-${BuildConfig.VERSION_NAME}.json")
                                }
                            }
                            builder.show()
                        }
                    }
                    .onFailure(::showExportError)
            }
        }
        binding.buttonRollback.setOnClickListener {
            lifecycleScope.launch {
                runSuspendCatching { viewModel.rollback() }
                    .onSuccess { restored ->
                        val message = if (restored) {
                            R.string.custom_rules_rollback_done
                        } else {
                            R.string.custom_rules_rollback_empty
                        }
                        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
                    }
                    .onFailure(::showActionError)
            }
        }
        binding.buttonTemplates.setOnClickListener {
            val labels = arrayOf(getString(R.string.custom_rules_template_privacy))
            val files = arrayOf("privacy_basics.json")
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.custom_rules_templates)
                .setItems(labels) { _, index ->
                    lifecycleScope.launch {
                        runSuspendCatching {
                            val json = withContext(Dispatchers.IO) {
                                assets.open("rule_templates/${files[index]}")
                                    .bufferedReader()
                                    .use { it.readText() }
                            }
                            viewModel.importJson(json, ImportMode.ADD_NEW)
                        }.onSuccess {
                            Snackbar.make(
                                binding.root,
                                getString(
                                    R.string.custom_rules_imported,
                                    it.added,
                                    it.updated,
                                    it.skipped
                                ),
                                Snackbar.LENGTH_LONG
                            ).show()
                        }.onFailure(::showImportError)
                    }
                }
                .show()
        }
        binding.buttonClear.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.custom_rules_clear_confirm)
                .setPositiveButton(R.string.custom_rules_clear) { _, _ ->
                    lifecycleScope.launch {
                        runSuspendCatching { viewModel.clear() }
                            .onFailure(::showActionError)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.rules.collectLatest { rules ->
                        adapter.submitRules(rules)
                        binding.emptyState.isVisible = rules.isEmpty()
                        binding.recyclerRules.isVisible = rules.isNotEmpty()
                        val enabledCount = rules.count { it.enabled }
                        val overLimit = rules.size > Constants.MAX_CUSTOM_RULES
                        binding.cardOverRuleLimit.isVisible = overLimit
                        if (overLimit) {
                            binding.textOverRuleLimit.text = getString(
                                R.string.custom_rules_over_limit_notice,
                                rules.size,
                                Constants.MAX_CUSTOM_RULES
                            )
                        }
                        binding.textRuleCount.text = if (overLimit) {
                            getString(
                                R.string.custom_rules_status_over_limit,
                                rules.size,
                                Constants.MAX_CUSTOM_RULES
                            )
                        } else {
                            resources.getQuantityString(
                                R.plurals.custom_rules_count,
                                enabledCount,
                                enabledCount
                            )
                        }
                    }
                }
            }
        }
    }

    private fun setupDrag() {
        val helper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = adapter.move(
                viewHolder.bindingAdapterPosition,
                target.bindingAdapterPosition
            )

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit
            override fun isLongPressDragEnabled(): Boolean = false
        })
        helper.attachToRecyclerView(binding.recyclerRules)
        adapter.attachTouchHelper(helper)
    }

    private fun openEditor(id: String?) {
        startActivity(Intent(this, RuleEditorActivity::class.java).apply {
            id?.let { putExtra(RuleEditorActivity.EXTRA_RULE_ID, it) }
        })
    }

    private fun importFrom(uri: Uri) {
        lifecycleScope.launch {
            val json = runSuspendCatching {
                withContext(Dispatchers.IO) {
                    readDocumentJson(uri, Constants.MAX_RULE_BUNDLE_BYTES).first
                }
            }.getOrElse {
                showImportError(it)
                return@launch
            }
            showImportMode(json)
        }
    }

    private fun restoreRecoveryFrom(uris: List<Uri>) {
        lifecycleScope.launch {
            val mergedRules = runSuspendCatching {
                require(uris.size <= Constants.MAX_RECOVERY_CHUNKS) {
                    getString(R.string.error_rule_too_many_recovery_files)
                }
                withContext(Dispatchers.IO) {
                    var remainingBytes = Constants.MAX_RECOVERY_RULE_BUNDLE_BYTES
                    val decodedRules = mutableListOf<com.fixupxer.rules.CustomUrlRule>()
                    for (uri in uris) {
                        val fileLimit = minOf(Constants.MAX_RECOVERY_SINGLE_FILE_BYTES, remainingBytes)
                        val (text, byteCount) = readDocumentJson(uri, fileLimit)
                        remainingBytes -= byteCount
                        decodedRules += viewModel.decodeRecoveryChunk(text)
                        require(decodedRules.size <= Constants.MAX_RECOVERY_CUSTOM_RULES) {
                            getString(R.string.error_rule_file_too_large)
                        }
                    }
                    decodedRules
                }
            }.getOrElse {
                showImportError(it)
                return@launch
            }
            val preview = runSuspendCatching {
                viewModel.previewRecoveryRules(mergedRules)
            }.getOrElse {
                showImportError(it)
                return@launch
            }
            val baseMessage = if (preview.exceedsActiveLimit) {
                getString(
                    R.string.custom_rules_recovery_confirm_over_limit_message,
                    preview.ruleCount,
                    Constants.MAX_CUSTOM_RULES
                )
            } else {
                getString(
                    R.string.custom_rules_recovery_confirm_message,
                    preview.ruleCount
                )
            }
            val failureSummary = importVectorFailureSummary(preview.vectorFailures)
            val message = if (failureSummary.isEmpty()) baseMessage else "$baseMessage\n\n$failureSummary"
            MaterialAlertDialogBuilder(this@CustomRulesActivity)
                .setTitle(R.string.custom_rules_recovery_confirm_title)
                .setMessage(message)
                .setPositiveButton(R.string.custom_rules_recovery_restore) { _, _ ->
                    lifecycleScope.launch {
                        runSuspendCatching { viewModel.restoreRecoveryRules(mergedRules) }
                            .onSuccess { result ->
                                val statusText = if (result.degradedMode) {
                                    getString(
                                        R.string.custom_rules_recovery_restored_paused,
                                        result.restoredCount
                                    )
                                } else {
                                    getString(
                                        R.string.custom_rules_recovery_restored,
                                        result.restoredCount
                                    )
                                }
                                Snackbar.make(binding.root, statusText, Snackbar.LENGTH_LONG).show()
                            }
                            .onFailure(::showImportError)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun readDocumentJson(uri: Uri, maxBytes: Int): Pair<String, Int> {
        require(maxBytes >= 0) {
            getString(R.string.error_rule_file_too_large)
        }
        contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
            require(descriptor.length < 0 || descriptor.length <= maxBytes) {
                getString(R.string.error_rule_file_too_large)
            }
        }
        val bytes = contentResolver.openInputStream(uri)?.use { stream ->
            readLimited(stream, maxBytes)
        } ?: error(getString(R.string.error_rule_backup_open_failed))
        return String(bytes, StandardCharsets.UTF_8) to bytes.size
    }

    private suspend fun showImportMode(json: String) {
        val modeNames = mapOf(
            ImportMode.ADD_NEW to getString(R.string.custom_rules_import_add),
            ImportMode.UPDATE_MATCHING to getString(R.string.custom_rules_import_update),
            ImportMode.REPLACE_ALL to getString(R.string.custom_rules_import_replace)
        )
        var firstError: Throwable? = null
        val availableModes = ImportMode.entries.mapNotNull { mode ->
            runSuspendCatching { viewModel.previewImport(json, mode) }
                .onFailure { if (firstError == null) firstError = it }
                .getOrNull()
                ?.let { preview -> mode to preview }
        }
        if (availableModes.isEmpty()) {
            showImportError(
                firstError ?: IllegalStateException(getString(R.string.error_rule_import_preview_failed))
            )
            return
        }
        val labels = availableModes.map { (mode, preview) ->
            val name = modeNames.getValue(mode)
            getString(
                R.string.custom_rules_import_preview,
                name,
                preview.added,
                preview.updated,
                preview.skipped
            ).let { baseLabel ->
                val failureSummary = importVectorFailureSummary(preview)
                if (failureSummary.isEmpty()) baseLabel else "$baseLabel\n$failureSummary"
            }
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.custom_rules_import_mode)
            .setItems(labels) { _, index ->
                val mode = availableModes[index].first
                lifecycleScope.launch {
                    runSuspendCatching { viewModel.importJson(json, mode) }
                        .onSuccess {
                            Snackbar.make(
                                binding.root,
                                getString(
                                    R.string.custom_rules_imported,
                                    it.added,
                                    it.updated,
                                    it.skipped
                                ),
                                Snackbar.LENGTH_LONG
                            ).show()
                        }
                        .onFailure(::showImportError)
                }
            }
            .show()
    }

    private suspend inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private fun formatRuleError(error: Throwable): String = when (error) {
        is ExportRulesChangedException -> getString(R.string.custom_rules_export_changed)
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

    private fun showImportError(error: Throwable) {
        Snackbar.make(
            binding.root,
            getString(R.string.error_rule_import, formatRuleError(error)),
            Snackbar.LENGTH_LONG
        ).show()
    }

    private fun showExportError(error: Throwable) {
        Snackbar.make(
            binding.root,
            getString(R.string.error_rule_export, formatRuleError(error)),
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

    private fun importVectorFailureSummary(preview: ImportResult): String =
        importVectorFailureSummary(preview.vectorFailures)

    private fun importVectorFailureSummary(failures: List<ImportVectorFailure>): String {
        if (failures.isEmpty()) return ""
        val details = failures.joinToString("\n") { failure ->
            getString(
                R.string.custom_rules_import_vector_failure_rule,
                failure.ruleName,
                failure.failingVectorCount
            )
        }
        return getString(R.string.custom_rules_import_vector_failures, details)
    }

    private fun writeChunkedExport(treeUri: Uri, expectedDigest: String, expectedRevision: Long?) {
        lifecycleScope.launch {
            runSuspendCatching {
                val chunks = viewModel.materializeChunkedExport(expectedDigest, expectedRevision)
                withContext(Dispatchers.IO) {
                    val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                    val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
                    val total = chunks.size
                    chunks.forEachIndexed { index, json ->
                        val partNum = (index + 1).toString().padStart(2, '0')
                        val totalStr = total.toString().padStart(2, '0')
                        val fileName = "fixupxer-rules-${BuildConfig.VERSION_NAME}-part-${partNum}-of-${totalStr}.json"
                        val fileUri = DocumentsContract.createDocument(
                            contentResolver,
                            parentDocUri,
                            "application/json",
                            fileName,
                        ) ?: error(getString(R.string.error_rule_backup_write_failed))
                        contentResolver.openOutputStream(fileUri, "w")?.bufferedWriter()?.use { it.write(json) }
                            ?: error(getString(R.string.error_rule_backup_write_failed))
                    }
                }
                chunks.size
            }.onSuccess { chunkCount ->
                Snackbar.make(
                    binding.root,
                    getString(R.string.custom_rules_exported_parts, chunkCount),
                    Snackbar.LENGTH_LONG
                ).show()
            }.onFailure(::showExportError)
        }
    }

    private fun writeExport(uri: Uri, expectedDigest: String, expectedRevision: Long?, compact: Boolean) {
        lifecycleScope.launch {
            runSuspendCatching {
                val json = viewModel.materializeSingleExport(
                    expectedDigest = expectedDigest,
                    compact = compact,
                    expectedRevision = expectedRevision,
                )
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri, "w")?.bufferedWriter()?.use { it.write(json) }
                        ?: error(getString(R.string.error_rule_backup_write_failed))
                }
            }.onSuccess {
                Snackbar.make(binding.root, R.string.custom_rules_exported, Snackbar.LENGTH_SHORT).show()
            }.onFailure(::showExportError)
        }
    }

    private fun readLimited(stream: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
            require(output.size() <= maxBytes) {
                getString(R.string.error_rule_file_too_large)
            }
        }
        return output.toByteArray()
    }
}

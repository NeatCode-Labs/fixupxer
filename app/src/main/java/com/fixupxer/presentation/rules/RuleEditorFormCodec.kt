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

import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.HostMatchMode
import com.fixupxer.rules.HostScopeEntry
import com.fixupxer.rules.RedirectDecodeMode
import com.fixupxer.rules.ReplaceMode
import com.fixupxer.rules.RuleAction
import com.fixupxer.rules.RuleBundleCodec
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleScope
import com.fixupxer.rules.RuleTestVector
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Serializable editor form state persisted across configuration changes and process death.
 * Preserves raw (even temporarily invalid) user input alongside lossless metadata for
 * imported scopes/excludes.
 */
data class RuleEditorDraft(
    val name: String = "",
    val enabled: Boolean = true,
    val phaseIndex: Int = 0,
    val mainChecked: Boolean = true,
    val shareChecked: Boolean = true,
    val browserChecked: Boolean = true,
    val scopeIndex: Int = 0,
    val scopeValue: String = "",
    val excludesText: String = "",
    val actionIndex: Int = 0,
    val actionValue: String = "",
    val replacement: String = "",
    val decodeModeIndex: Int = 0,
    val ignoreCase: Boolean = false,
    val replaceAll: Boolean = false,
    val stopAfterMatch: Boolean = false,
    val testVectors: List<RuleTestVector> = emptyList(),
    val teachExpanded: Boolean = false,
    val preservedIncludeRegexIgnoreCase: Boolean? = null,
    val originalExcludeScopesJson: String? = null,
    val originalActionJson: String? = null,
) {
    fun semanticEquals(other: RuleEditorDraft): Boolean =
        copy(teachExpanded = false) == other.copy(teachExpanded = false)

    companion object {
        val EMPTY_NEW_RULE = RuleEditorDraft()
    }
}

/**
 * Pure lossless codec between [CustomUrlRule], [RuleEditorDraft], and JSON for SavedStateHandle.
 */
object RuleEditorFormCodec {
    private const val REGEX_IGNORE_CASE_PREFIX = "regex-i:"
    private const val REGEX_PREFIX = "regex:"
    private const val HOSTS_PREFIX = "hosts:"
    private const val ALL_URLS_TOKEN = "*"
    private const val ALL_URLS_PREFIX = "all:"

    fun fromRule(rule: CustomUrlRule, codec: RuleBundleCodec): RuleEditorDraft {
        val actionIgnoreCase = when (val action = rule.action) {
            is RuleAction.RemoveParams -> action.ignoreCase
            is RuleAction.KeepOnlyParams -> action.ignoreCase
            is RuleAction.RegexReplace -> action.ignoreCase
            is RuleAction.ExtractRedirect -> action.ignoreCase
            RuleAction.RemoveAllParams, is RuleAction.TemplateRewrite -> null
        }
        val includeRegexIgnoreCase = (rule.includeScope as? RuleScope.UrlRegex)?.ignoreCase
        val renderedExcludes = formatExcludes(rule.excludeScopes)
        return RuleEditorDraft(
            name = rule.name,
            enabled = rule.enabled,
            phaseIndex = rule.phase.ordinal,
            mainChecked = ProcessingProfile.MAIN in rule.contexts,
            shareChecked = ProcessingProfile.SHARE in rule.contexts,
            browserChecked = ProcessingProfile.BROWSER in rule.contexts,
            scopeIndex = scopeIndex(rule.includeScope),
            scopeValue = formatIncludeScopeValue(rule.includeScope),
            excludesText = renderedExcludes,
            actionIndex = actionIndex(rule.action),
            actionValue = formatActionValue(rule.action),
            replacement = (rule.action as? RuleAction.RegexReplace)?.replacement.orEmpty(),
            decodeModeIndex = (rule.action as? RuleAction.ExtractRedirect)?.decodeMode?.ordinal ?: 0,
            ignoreCase = actionIgnoreCase ?: includeRegexIgnoreCase ?: false,
            replaceAll = (rule.action as? RuleAction.RegexReplace)?.mode == ReplaceMode.ALL,
            stopAfterMatch = rule.stopAfterMatch,
            testVectors = rule.testVectors.toList(),
            teachExpanded = false,
            preservedIncludeRegexIgnoreCase = includeRegexIgnoreCase,
            originalExcludeScopesJson = if (rule.excludeScopes.isNotEmpty()) {
                codec.encodeScopes(rule.excludeScopes)
            } else {
                null
            },
            originalActionJson = if (needsLosslessActionPreservation(rule.action)) {
                codec.encodeActionJson(rule.action)
            } else {
                null
            },
        )
    }

    fun toRule(
        draft: RuleEditorDraft,
        original: CustomUrlRule?,
        codec: RuleBundleCodec,
        fallbackId: String? = null,
    ): CustomUrlRule {
        val contexts = buildSet {
            if (draft.mainChecked) add(ProcessingProfile.MAIN)
            if (draft.shareChecked) add(ProcessingProfile.SHARE)
            if (draft.browserChecked) add(ProcessingProfile.BROWSER)
        }
        val includeScope = parseIncludeScope(
            index = draft.scopeIndex,
            value = draft.scopeValue,
            ignoreCase = draft.preservedIncludeRegexIgnoreCase ?: draft.ignoreCase,
        )
        val preservedExcludes = draft.originalExcludeScopesJson?.let { json ->
            val decoded = codec.decodeScopes(json)
            if (draft.excludesText == formatExcludes(decoded)) decoded else null
        }
        val excludeScopes = preservedExcludes ?: draft.excludesText
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map(::parseExcludeLine)
            .toList()
        val action = resolveAction(draft, codec)
        val phase = RulePhase.entries.getOrElse(draft.phaseIndex) { RulePhase.PRE_CLEAN }
        return CustomUrlRule(
            id = original?.id ?: fallbackId ?: UUID.randomUUID().toString(),
            name = draft.name,
            enabled = draft.enabled,
            sortOrder = original?.sortOrder ?: Int.MAX_VALUE,
            phase = phase,
            contexts = contexts,
            includeScope = includeScope,
            excludeScopes = excludeScopes,
            action = action,
            stopAfterMatch = draft.stopAfterMatch,
            testVectors = draft.testVectors.toList(),
            createdAt = original?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
    }

    fun formatExcludes(scopes: List<RuleScope>): String =
        scopes.joinToString("\n", transform = ::formatExcludeLine)

    private fun needsLosslessActionPreservation(action: RuleAction): Boolean = when (action) {
        is RuleAction.RemoveParams -> parseLines(formatActionValue(action)) != action.names
        is RuleAction.KeepOnlyParams -> parseLines(formatActionValue(action)) != action.names
        is RuleAction.ExtractRedirect -> formatActionValue(action).trim() != action.parameterName
        RuleAction.RemoveAllParams,
        is RuleAction.RegexReplace,
        is RuleAction.TemplateRewrite -> false
    }

    private fun resolveAction(draft: RuleEditorDraft, codec: RuleBundleCodec): RuleAction {
        val preserved = draft.originalActionJson?.let(codec::decodeActionJson)
        if (
            preserved != null &&
            draft.actionIndex == actionIndex(preserved) &&
            draft.actionValue == formatActionValue(preserved)
        ) {
            return when (preserved) {
                is RuleAction.RemoveParams -> preserved.copy(ignoreCase = draft.ignoreCase)
                is RuleAction.KeepOnlyParams -> preserved.copy(ignoreCase = draft.ignoreCase)
                is RuleAction.ExtractRedirect -> preserved.copy(
                    ignoreCase = draft.ignoreCase,
                    decodeMode = RedirectDecodeMode.entries.getOrElse(draft.decodeModeIndex) {
                        RedirectDecodeMode.NONE
                    },
                )
                else -> parseAction(draft)
            }
        }
        return parseAction(draft)
    }

    fun formatExcludeLine(scope: RuleScope): String = when (scope) {
        RuleScope.AllUrls -> ALL_URLS_TOKEN
        is RuleScope.ExactHost -> "=${scope.host}"
        is RuleScope.DomainAndSubdomains -> scope.host
        is RuleScope.HostList -> HOSTS_PREFIX + scope.entries.joinToString(",") { entry ->
            if (entry.mode == HostMatchMode.EXACT) "=${entry.host}" else entry.host
        }
        is RuleScope.UrlRegex -> if (scope.ignoreCase) {
            "$REGEX_IGNORE_CASE_PREFIX${scope.pattern}"
        } else {
            "$REGEX_PREFIX${scope.pattern}"
        }
    }

    fun parseExcludeLine(line: String): RuleScope = when {
        line == ALL_URLS_TOKEN || line.equals(ALL_URLS_PREFIX, ignoreCase = true) -> RuleScope.AllUrls
        line.startsWith(REGEX_IGNORE_CASE_PREFIX, ignoreCase = true) ->
            RuleScope.UrlRegex(line.substring(REGEX_IGNORE_CASE_PREFIX.length), ignoreCase = true)
        line.startsWith(REGEX_PREFIX, ignoreCase = true) ->
            RuleScope.UrlRegex(line.substring(REGEX_PREFIX.length), ignoreCase = false)
        line.startsWith(HOSTS_PREFIX, ignoreCase = true) ->
            RuleScope.HostList(parseHostListEntries(line.substring(HOSTS_PREFIX.length)))
        line.startsWith("=") -> RuleScope.ExactHost(line.removePrefix("=").trim())
        else -> RuleScope.DomainAndSubdomains(line)
    }

    fun encodeDraft(draft: RuleEditorDraft): String = JSONObject()
        .put("name", draft.name)
        .put("enabled", draft.enabled)
        .put("phaseIndex", draft.phaseIndex)
        .put("mainChecked", draft.mainChecked)
        .put("shareChecked", draft.shareChecked)
        .put("browserChecked", draft.browserChecked)
        .put("scopeIndex", draft.scopeIndex)
        .put("scopeValue", draft.scopeValue)
        .put("excludesText", draft.excludesText)
        .put("actionIndex", draft.actionIndex)
        .put("actionValue", draft.actionValue)
        .put("replacement", draft.replacement)
        .put("decodeModeIndex", draft.decodeModeIndex)
        .put("ignoreCase", draft.ignoreCase)
        .put("replaceAll", draft.replaceAll)
        .put("stopAfterMatch", draft.stopAfterMatch)
        .put("teachExpanded", draft.teachExpanded)
        .put(
            "preservedIncludeRegexIgnoreCase",
            draft.preservedIncludeRegexIgnoreCase ?: JSONObject.NULL
        )
        .put("originalExcludeScopesJson", draft.originalExcludeScopesJson ?: JSONObject.NULL)
        .put("originalActionJson", draft.originalActionJson ?: JSONObject.NULL)
        .put(
            "testVectors",
            JSONArray().apply {
                draft.testVectors.forEach { vector ->
                    put(JSONObject().put("input", vector.input).put("expected", vector.expected))
                }
            }
        )
        .toString()

    fun decodeDraft(json: String): RuleEditorDraft? = runCatching {
        val obj = JSONObject(json)
        val vectorsJson = obj.optJSONArray("testVectors") ?: JSONArray()
        val vectors = buildList {
            for (i in 0 until vectorsJson.length()) {
                val item = vectorsJson.getJSONObject(i)
                add(RuleTestVector(item.getString("input"), item.getString("expected")))
            }
        }
        RuleEditorDraft(
            name = obj.optString("name", ""),
            enabled = obj.optBoolean("enabled", true),
            phaseIndex = obj.optInt("phaseIndex", 0),
            mainChecked = obj.optBoolean("mainChecked", true),
            shareChecked = obj.optBoolean("shareChecked", true),
            browserChecked = obj.optBoolean("browserChecked", true),
            scopeIndex = obj.optInt("scopeIndex", 0),
            scopeValue = obj.optString("scopeValue", ""),
            excludesText = obj.optString("excludesText", ""),
            actionIndex = obj.optInt("actionIndex", 0),
            actionValue = obj.optString("actionValue", ""),
            replacement = obj.optString("replacement", ""),
            decodeModeIndex = obj.optInt("decodeModeIndex", 0),
            ignoreCase = obj.optBoolean("ignoreCase", false),
            replaceAll = obj.optBoolean("replaceAll", false),
            stopAfterMatch = obj.optBoolean("stopAfterMatch", false),
            testVectors = vectors,
            teachExpanded = obj.optBoolean("teachExpanded", false),
            preservedIncludeRegexIgnoreCase = if (
                !obj.has("preservedIncludeRegexIgnoreCase") ||
                obj.isNull("preservedIncludeRegexIgnoreCase")
            ) {
                null
            } else {
                obj.getBoolean("preservedIncludeRegexIgnoreCase")
            },
            originalExcludeScopesJson = if (
                !obj.has("originalExcludeScopesJson") ||
                obj.isNull("originalExcludeScopesJson")
            ) {
                null
            } else {
                obj.getString("originalExcludeScopesJson")
            },
            originalActionJson = if (
                !obj.has("originalActionJson") ||
                obj.isNull("originalActionJson")
            ) {
                null
            } else {
                obj.getString("originalActionJson")
            },
        )
    }.getOrNull()

    fun scopeIndex(scope: RuleScope): Int = when (scope) {
        RuleScope.AllUrls -> 0
        is RuleScope.ExactHost -> 1
        is RuleScope.DomainAndSubdomains -> 2
        is RuleScope.HostList -> 3
        is RuleScope.UrlRegex -> 4
    }

    fun actionIndex(action: RuleAction): Int = when (action) {
        RuleAction.RemoveAllParams -> 0
        is RuleAction.RemoveParams -> 1
        is RuleAction.KeepOnlyParams -> 2
        is RuleAction.RegexReplace -> 3
        is RuleAction.ExtractRedirect -> 4
        is RuleAction.TemplateRewrite -> 5
    }

    private fun formatIncludeScopeValue(scope: RuleScope): String = when (scope) {
        RuleScope.AllUrls -> ""
        is RuleScope.ExactHost -> scope.host
        is RuleScope.DomainAndSubdomains -> scope.host
        is RuleScope.HostList -> scope.entries.joinToString("\n") {
            if (it.mode == HostMatchMode.EXACT) "=${it.host}" else it.host
        }
        is RuleScope.UrlRegex -> scope.pattern
    }

    private fun formatActionValue(action: RuleAction): String = when (action) {
        RuleAction.RemoveAllParams -> ""
        is RuleAction.RemoveParams -> action.names.joinToString("\n")
        is RuleAction.KeepOnlyParams -> action.names.joinToString("\n")
        is RuleAction.RegexReplace -> action.pattern
        is RuleAction.ExtractRedirect -> action.parameterName
        is RuleAction.TemplateRewrite -> action.template
    }

    private fun parseIncludeScope(index: Int, value: String, ignoreCase: Boolean): RuleScope =
        when (index) {
            0 -> RuleScope.AllUrls
            1 -> RuleScope.ExactHost(value.trim())
            2 -> RuleScope.DomainAndSubdomains(value.trim())
            3 -> RuleScope.HostList(parseHostListEntries(value))
            else -> RuleScope.UrlRegex(value, ignoreCase)
        }

    private fun parseHostListEntries(value: String): List<HostScopeEntry> =
        value.lineSequence()
            .flatMap { it.split(',').asSequence() }
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map {
                if (it.startsWith("=")) {
                    HostScopeEntry(it.removePrefix("=").trim(), HostMatchMode.EXACT)
                } else {
                    HostScopeEntry(it, HostMatchMode.DOMAIN_AND_SUBDOMAINS)
                }
            }
            .toList()

    private fun parseAction(draft: RuleEditorDraft): RuleAction {
        val value = draft.actionValue
        val ignoreCase = draft.ignoreCase
        return when (draft.actionIndex) {
            0 -> RuleAction.RemoveAllParams
            1 -> RuleAction.RemoveParams(parseLines(value), ignoreCase)
            2 -> RuleAction.KeepOnlyParams(parseLines(value), ignoreCase)
            3 -> RuleAction.RegexReplace(
                pattern = value,
                replacement = draft.replacement,
                mode = if (draft.replaceAll) ReplaceMode.ALL else ReplaceMode.FIRST,
                ignoreCase = ignoreCase,
            )
            4 -> RuleAction.ExtractRedirect(
                parameterName = value.trim(),
                ignoreCase = ignoreCase,
                decodeMode = RedirectDecodeMode.entries.getOrElse(draft.decodeModeIndex) {
                    RedirectDecodeMode.NONE
                },
            )
            else -> RuleAction.TemplateRewrite(value)
        }
    }

    private fun parseLines(value: String): List<String> =
        value.lineSequence()
            .flatMap { it.split(',').asSequence() }
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toList()
}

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

import com.fixupxer.processing.LinkLeakAnalyzer
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.processing.NormalizedUrl
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.utils.Constants
import com.google.re2j.Pattern
import javax.inject.Inject
import javax.inject.Singleton

internal data class ActionResult(
    val url: String,
    val redirectRequested: Boolean = false,
    val error: String? = null
)

@Singleton
class RuleMatcher @Inject constructor(
    private val normalizer: UrlNormalizer
) {
    fun matches(compiled: CompiledRule, scope: RuleScope, url: String, excludeIndex: Int? = null): Boolean {
        return matchesParsed(compiled, scope, url, parseUrl(url), excludeIndex)
    }

    internal fun parseUrl(url: String): NormalizedUrl? =
        runCatching { normalizer.normalize(url) }.getOrNull()

    internal fun matchesParsed(
        compiled: CompiledRule,
        scope: RuleScope,
        url: String,
        parsed: NormalizedUrl?,
        excludeIndex: Int? = null,
        regexMatches: MutableMap<Pattern, Boolean>? = null
    ): Boolean {
        if (parsed == null) return false
        return when (scope) {
            RuleScope.AllUrls -> true
            is RuleScope.ExactHost -> parsed.asciiHost == normalizeScopeHost(scope.host)
            is RuleScope.DomainAndSubdomains -> hostMatchesDomain(
                parsed.asciiHost,
                normalizeScopeHost(scope.host)
            )
            is RuleScope.HostList -> scope.entries.any {
                val host = normalizeScopeHost(it.host)
                when (it.mode) {
                    HostMatchMode.EXACT -> parsed.asciiHost == host
                    HostMatchMode.DOMAIN_AND_SUBDOMAINS ->
                        hostMatchesDomain(parsed.asciiHost, host)
                }
            }
            is RuleScope.UrlRegex -> {
                val pattern = if (excludeIndex == null) {
                    compiled.includePattern
                } else {
                    compiled.excludePatterns[excludeIndex]
                }
                if (pattern == null) false else {
                    regexMatches?.getOrPut(pattern) { pattern.matcher(url).find() }
                        ?: pattern.matcher(url).find()
                }
            }
        }
    }

    private fun normalizeScopeHost(host: String): String =
        java.net.IDN.toASCII(host.trim().removePrefix("[").removeSuffix("]").removeSuffix("."))
            .lowercase()

    private fun hostMatchesDomain(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")
}

@Singleton
class RuleActionExecutor @Inject constructor(
    private val normalizer: UrlNormalizer
) {
    internal fun execute(compiled: CompiledRule, url: String, inputValidated: Boolean = false): ActionResult {
        val action = compiled.rule.action
        val result = runCatching {
            when (action) {
                RuleAction.RemoveAllParams -> ActionResult(removeAllParams(url))
                is RuleAction.RemoveParams -> ActionResult(
                    filterParams(url, action.names, action.ignoreCase, keepMatches = false)
                )
                is RuleAction.KeepOnlyParams -> ActionResult(
                    filterParams(url, action.names, action.ignoreCase, keepMatches = true)
                )
                is RuleAction.RegexReplace -> {
                    val output = boundedRegexReplace(
                        pattern = requireNotNull(compiled.actionPattern),
                        url = url,
                        replacement = action.replacement,
                        mode = action.mode,
                    )
                    ActionResult(output)
                }
                is RuleAction.ExtractRedirect -> ActionResult(
                    extractRedirect(url, action),
                    redirectRequested = true
                )
                is RuleAction.TemplateRewrite -> ActionResult(expandTemplate(url, action.template))
            }
        }.getOrElse { return ActionResult(url, error = it.message ?: "Rule action failed") }

        if (result.url.length > Constants.MAX_URL_LENGTH ||
            (!(inputValidated && result.url == url) && !normalizer.isValidHttpUrl(result.url)) ||
            (action is RuleAction.RegexReplace ||
                action is RuleAction.TemplateRewrite ||
                action is RuleAction.ExtractRedirect) &&
            hasMalformedPercent(result.url)
        ) {
            return ActionResult(url, error = "Rule produced an invalid HTTP(S) URL")
        }
        return result
    }

    private fun removeAllParams(url: String): String {
        val queryStart = queryStartIndex(url)
        if (queryStart < 0) return url
        val fragmentStart = url.indexOf('#', queryStart)
        return url.substring(0, queryStart) +
            if (fragmentStart >= 0) url.substring(fragmentStart) else ""
    }

    private fun filterParams(
        url: String,
        names: List<String>,
        ignoreCase: Boolean,
        keepMatches: Boolean
    ): String {
        val queryStart = queryStartIndex(url)
        if (queryStart < 0) return url
        val fragmentStart = url.indexOf('#', queryStart)
        val rawQuery = url.substring(
            queryStart + 1,
            if (fragmentStart >= 0) fragmentStart else url.length
        )
        val fragment = if (fragmentStart >= 0) url.substring(fragmentStart) else ""
        val tokens = rawQuery.split('&')
        val filtered = tokens.filter { token ->
            val rawName = token.substringBefore('=')
            val decodedName = RuleRedirectCodec.strictPercentDecode(rawName)
            val matches = decodedName != null && names.any {
                it.equals(decodedName, ignoreCase = ignoreCase)
            }
            if (keepMatches) matches else !matches
        }
        return if (filtered.isEmpty()) {
            url.substring(0, queryStart) + fragment
        } else {
            url.substring(0, queryStart) + "?" + filtered.joinToString("&") + fragment
        }
    }

    private fun extractRedirect(url: String, action: RuleAction.ExtractRedirect): String {
        val queryStart = queryStartIndex(url)
        require(queryStart >= 0) { "Redirect parameter not found" }
        val fragmentStart = url.indexOf('#', queryStart)
        val query = url.substring(
            queryStart + 1,
            if (fragmentStart >= 0) fragmentStart else url.length
        )
        val token = query.split('&').firstOrNull {
            val decoded = RuleRedirectCodec.strictPercentDecode(it.substringBefore('='))
            decoded?.equals(action.parameterName, ignoreCase = action.ignoreCase) == true
        } ?: throw IllegalArgumentException("Redirect parameter not found")
        val value = token.substringAfter('=', "")
        return when (action.decodeMode) {
            RedirectDecodeMode.NONE -> value
            RedirectDecodeMode.PERCENT_ONCE ->
                RuleRedirectCodec.strictPercentDecode(value)
                    ?: throw IllegalArgumentException("Invalid encoding")
            RedirectDecodeMode.FORM_ONCE ->
                RuleRedirectCodec.strictFormDecode(value)
                    ?: throw IllegalArgumentException("Invalid form encoding")
            RedirectDecodeMode.BASE64URL ->
                RuleRedirectCodec.decodeBase64Url(value)
                    ?: throw IllegalArgumentException("Invalid Base64 URL encoding")
        }
    }

    private fun queryStartIndex(url: String): Int {
        val queryStart = url.indexOf('?')
        if (queryStart < 0) return -1
        val fragmentStart = url.indexOf('#')
        return if (fragmentStart in 0 until queryStart) -1 else queryStart
    }

    private fun boundedRegexReplace(
        pattern: Pattern,
        url: String,
        replacement: String,
        mode: ReplaceMode,
    ): String {
        val tokens = Re2jReplacementParser.parse(replacement, pattern)
        val matcher = pattern.matcher(url)
        val out = StringBuilder(minOf(url.length, Constants.MAX_URL_LENGTH))
        var lastAppendPosition = 0
        var matchCount = 0
        while (matcher.find()) {
            matchCount++
            require(matchCount <= Constants.MAX_URL_LENGTH + 2) {
                "Rule output exceeds maximum URL length"
            }
            appendBounded(out, url, lastAppendPosition, matcher.start())
            appendReplacementBounded(out, tokens, matcher)
            lastAppendPosition = matcher.end()
            if (mode == ReplaceMode.FIRST) break
        }
        appendBounded(out, url, lastAppendPosition, url.length)
        return out.toString()
    }

    private fun appendReplacementBounded(
        out: StringBuilder,
        tokens: List<Re2jReplacementToken>,
        matcher: com.google.re2j.Matcher,
    ) {
        for (token in tokens) {
            when (token) {
                is Re2jReplacementToken.Literal ->
                    appendBounded(out, token.text, 0, token.text.length)
                is Re2jReplacementToken.NumberedGroup -> {
                    val groupVal = matcher.group(token.index).orEmpty()
                    appendBounded(out, groupVal, 0, groupVal.length)
                }
                is Re2jReplacementToken.NamedGroup -> {
                    // Matches RE2J 1.8 Matcher.appendReplacementInternal: StringBuilder.append(matcher.group(name))
                    // appends literal "null" when an optional named capture group did not participate.
                    val groupVal = matcher.group(token.index) ?: "null"
                    appendBounded(out, groupVal, 0, groupVal.length)
                }
            }
        }
    }

    private fun expandTemplate(url: String, template: String): String {
        val parsed = normalizer.normalize(url)
        val placeholders = mapOf(
            "scheme" to parsed.scheme,
            "host" to parsed.asciiHost,
            "port" to (parsed.port?.let { ":$it" } ?: ""),
            "path" to parsed.rawPath,
            "query" to (parsed.rawQuery ?: ""),
            "fragment" to (parsed.rawFragment ?: ""),
        )
        val out = StringBuilder(minOf(template.length + url.length, Constants.MAX_URL_LENGTH))
        var cursor = 0
        while (cursor < template.length) {
            val open = template.indexOf('{', cursor)
            if (open < 0) {
                appendBounded(out, template, cursor, template.length)
                break
            }
            appendBounded(out, template, cursor, open)
            val close = template.indexOf('}', open + 1)
            require(close > open) { "Unclosed template placeholder" }
            val name = template.substring(open + 1, close)
            val replacement = placeholders[name]
                ?: throw IllegalArgumentException("Unknown template placeholder: $name")
            appendBounded(out, replacement, 0, replacement.length)
            cursor = close + 1
        }
        return out.toString()
    }

    private fun appendBounded(out: StringBuilder, source: String, start: Int, end: Int) {
        val delta = end - start
        if (delta <= 0) return
        require(out.length + delta <= Constants.MAX_URL_LENGTH) {
            "Rule output exceeds maximum URL length"
        }
        out.append(source, start, end)
    }

    private fun hasMalformedPercent(value: String): Boolean =
        !RuleRedirectCodec.hasValidPercentEscapes(value)
}

@Singleton
class CustomRuleEngine @Inject constructor(
    private val matcher: RuleMatcher,
    private val executor: RuleActionExecutor
) {
    fun applyPhase(
        url: String,
        phase: RulePhase,
        profile: ProcessingProfile,
        snapshot: RuleSnapshot,
        traceEnabled: Boolean
    ): RuleEngineResult {
        var current = url
        var changed = false
        var redirect = false
        var invalidOutput = false
        var touchedSensitiveData = false
        val trace = mutableListOf<RuleTraceStep>()
        // A no-op rule does not invalidate the parsed URL. Keep only the current
        // input for this phase; every changed URL is parsed before matching again.
        var parsedInput: String? = null
        var parsed: NormalizedUrl? = null
        // Regex results are likewise valid only for this exact current URL.
        val regexMatches = mutableMapOf<Pattern, Boolean>()
        fun matchesCurrent(compiled: CompiledRule, scope: RuleScope, excludeIndex: Int? = null): Boolean {
            if (parsedInput != current) {
                parsed = matcher.parseUrl(current)
                parsedInput = current
                regexMatches.clear()
            }
            return matcher.matchesParsed(compiled, scope, current, parsed, excludeIndex, regexMatches)
        }

        snapshot.rules
            .asSequence()
            .filter { it.rule.phase == phase }
            .forEach { compiled ->
                val rule = compiled.rule
                val before = current
                val status: RuleTraceStatus
                var message: String? = null

                when {
                    !rule.enabled -> status = RuleTraceStatus.DISABLED
                    profile !in rule.contexts -> status = RuleTraceStatus.CONTEXT_MISS
                    !matchesCurrent(compiled, rule.includeScope) ->
                        status = RuleTraceStatus.SCOPE_MISS
                    rule.excludeScopes.anyIndexed { index, scope ->
                        matchesCurrent(compiled, scope, index)
                    } -> status = RuleTraceStatus.EXCLUDED
                    else -> {
                        // A successful include match guarantees valid input. Reuse
                        // that validation only if the action leaves the URL intact.
                        val result = executor.execute(compiled, current, inputValidated = true)
                        if (result.error != null) {
                            invalidOutput = true
                            status = RuleTraceStatus.INVALID_OUTPUT
                            message = result.error
                        } else if (result.url == current) {
                            status = RuleTraceStatus.NO_OP
                        } else {
                            current = result.url
                            changed = true
                            redirect = redirect || result.redirectRequested
                            if (LinkLeakAnalyzer.analyze(current).isNotEmpty()) {
                                touchedSensitiveData = true
                            }
                            status = RuleTraceStatus.APPLIED
                        }
                    }
                }

                if (traceEnabled && trace.size < Constants.MAX_TRACE_STEPS) {
                    trace += RuleTraceStep(
                        rule.id,
                        rule.name,
                        phase,
                        status,
                        before,
                        current,
                        message
                    )
                }
                if (status == RuleTraceStatus.APPLIED && rule.stopAfterMatch) {
                    return RuleEngineResult(
                        current,
                        changed,
                        redirect,
                        trace,
                        invalidOutput,
                        touchedSensitiveData,
                    )
                }
            }

        return RuleEngineResult(
            current,
            changed,
            redirect,
            trace,
            invalidOutput,
            touchedSensitiveData,
        )
    }

    private inline fun <T> Iterable<T>.anyIndexed(predicate: (Int, T) -> Boolean): Boolean {
        forEachIndexed { index, item -> if (predicate(index, item)) return true }
        return false
    }
}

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

import com.fixupxer.utils.Constants
import com.google.re2j.Pattern
import java.net.IDN
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RuleCompiler @Inject constructor() {
    private val templatePlaceholders = setOf(
        "scheme", "host", "port", "path", "query", "fragment"
    )

    fun compile(rule: CustomUrlRule): CompiledRule = compile(rule, mutableMapOf())

    private fun compile(
        rule: CustomUrlRule,
        patterns: MutableMap<Pair<String, Int>, Pattern>
    ): CompiledRule {
        validateCommon(rule)
        val includePattern = validateScope(rule.includeScope, patterns)
        val excludePatterns = buildMap {
            rule.excludeScopes.forEachIndexed { index, scope ->
                validateScope(scope, patterns)?.let { put(index, it) }
            }
        }
        val actionPattern = when (val action = rule.action) {
            is RuleAction.RegexReplace -> compilePattern(action.pattern, action.ignoreCase, patterns).also {
                validateReplacement(action.replacement, it)
            }
            else -> null
        }
        validateAction(rule.action)
        return CompiledRule(rule, includePattern, excludePatterns, actionPattern)
    }

    fun compileAll(rules: List<CustomUrlRule>): List<CompiledRule> {
        require(rules.size <= Constants.MAX_CUSTOM_RULES) { "Too many custom rules" }
        return compileUnbounded(rules)
    }

    /**
     * Validates structural integrity and per-rule compilation for internal recovery/rollback
     * without rejecting pre-existing over-limit (>200) rule sets.
     */
    fun validateForRecovery(rules: List<CustomUrlRule>) {
        compileUnbounded(rules)
    }

    private fun compileUnbounded(rules: List<CustomUrlRule>): List<CompiledRule> {
        require(rules.map { it.id }.distinct().size == rules.size) { "Duplicate rule ID" }
        // Reuse validated patterns only within this bounded compilation operation.
        // Matchers remain per-use; no cache survives a rule edit or compilation call.
        val patterns = mutableMapOf<Pair<String, Int>, Pattern>()
        return rules
            .sortedWith(compareBy<CustomUrlRule>({ it.phase.ordinal }, { it.sortOrder }, { it.id }))
            .map { compile(it, patterns) }
    }

    private fun validateCommon(rule: CustomUrlRule) {
        require(runCatching { UUID.fromString(rule.id) }.isSuccess) { "Invalid rule ID" }
        require(rule.name.trim().isNotEmpty()) { "Rule name is required" }
        require(rule.name.length <= 120) { "Rule name is too long" }
        require(rule.contexts.isNotEmpty()) { "Select at least one processing context" }
        require(rule.excludeScopes.size <= Constants.MAX_EXCLUDES_PER_RULE) {
            "Too many excludes"
        }
        require(rule.testVectors.size <= Constants.MAX_TEST_VECTORS_PER_RULE) {
            "Too many test vectors"
        }
    }

    private fun validateScope(scope: RuleScope, patterns: MutableMap<Pair<String, Int>, Pattern>): Pattern? {
        when (scope) {
            RuleScope.AllUrls -> Unit
            is RuleScope.ExactHost -> normalizeHost(scope.host)
            is RuleScope.DomainAndSubdomains -> {
                val host = normalizeHost(scope.host)
                require(!isIpLiteral(host)) { "IP literals cannot have subdomains" }
            }
            is RuleScope.HostList -> {
                require(scope.entries.isNotEmpty()) { "Host list cannot be empty" }
                require(scope.entries.size <= Constants.MAX_SCOPE_ENTRIES) { "Too many hosts" }
                val normalized = scope.entries.map {
                    val host = normalizeHost(it.host)
                    if (it.mode == HostMatchMode.DOMAIN_AND_SUBDOMAINS) {
                        require(!isIpLiteral(host)) { "IP literals cannot have subdomains" }
                    }
                    it.mode to host
                }
                require(normalized.distinct().size == normalized.size) { "Duplicate host" }
            }
            is RuleScope.UrlRegex -> return compilePattern(scope.pattern, scope.ignoreCase, patterns)
        }
        return null
    }

    private fun compilePattern(
        source: String,
        ignoreCase: Boolean,
        patterns: MutableMap<Pair<String, Int>, Pattern>
    ): Pattern {
        require(source.isNotEmpty()) { "Regex is required" }
        require(source.length <= Constants.MAX_RULE_PATTERN_LENGTH) { "Regex is too long" }
        val flags = if (ignoreCase) Pattern.CASE_INSENSITIVE else 0
        return patterns.getOrPut(source to flags) {
            Pattern.compile(source, flags).also { pattern ->
                require(pattern.programSize() <= Constants.MAX_REGEX_PROGRAM_SIZE) {
                    "Regex is too complex"
                }
            }
        }
    }

    private fun validateAction(action: RuleAction) {
        when (action) {
            RuleAction.RemoveAllParams -> Unit
            is RuleAction.RemoveParams -> validateNames(action.names)
            is RuleAction.KeepOnlyParams -> validateNames(action.names, allowEmpty = true)
            is RuleAction.RegexReplace -> {
                require(action.replacement.length <= Constants.MAX_RULE_REPLACEMENT_LENGTH) {
                    "Replacement is too long"
                }
            }
            is RuleAction.ExtractRedirect -> {
                require(action.parameterName.isNotBlank()) { "Redirect parameter is required" }
                require(action.parameterName.length <= 256) { "Redirect parameter is too long" }
            }
            is RuleAction.TemplateRewrite -> validateTemplate(action.template)
        }
    }

    private fun validateNames(names: List<String>, allowEmpty: Boolean = false) {
        if (!allowEmpty) require(names.isNotEmpty()) { "At least one parameter is required" }
        require(names.size <= Constants.MAX_SCOPE_ENTRIES) { "Too many parameter names" }
        require(names.all { it.isNotBlank() && it.length <= 256 }) { "Invalid parameter name" }
        require(names.distinct().size == names.size) { "Duplicate parameter name" }
    }

    private fun validateTemplate(template: String) {
        require(template.isNotBlank()) { "Template is required" }
        require(template.length <= Constants.MAX_RULE_TEMPLATE_LENGTH) { "Template is too long" }
        var cursor = 0
        while (cursor < template.length) {
            val open = template.indexOf('{', cursor)
            if (open < 0) break
            val close = template.indexOf('}', open + 1)
            require(close > open) { "Unclosed template placeholder" }
            val name = template.substring(open + 1, close)
            require(name in templatePlaceholders) { "Unknown template placeholder: $name" }
            cursor = close + 1
        }
    }

    private fun validateReplacement(replacement: String, pattern: Pattern) {
        require(replacement.length <= Constants.MAX_RULE_REPLACEMENT_LENGTH) {
            "Replacement is too long"
        }
        Re2jReplacementParser.parse(replacement, pattern)
    }

    private fun normalizeHost(value: String): String {
        val host = value.trim().removeSuffix(".")
        require(host.isNotEmpty()) { "Host is required" }
        return if (host.startsWith("[") && host.endsWith("]")) {
            host.substring(1, host.length - 1).lowercase()
        } else {
            IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).lowercase()
        }
    }

    private fun isIpLiteral(host: String): Boolean =
        host.contains(':') || host.split('.').let { parts ->
            parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
        }
}

@Singleton
class RuleInputValidator @Inject constructor(
    private val compiler: RuleCompiler
) {
    fun validate(rule: CustomUrlRule): Result<CompiledRule> = runCatching {
        compiler.compile(rule.copy(name = rule.name.trim()))
    }
}

internal sealed interface Re2jReplacementToken {
    data class Literal(val text: String) : Re2jReplacementToken
    data class NumberedGroup(val index: Int) : Re2jReplacementToken
    data class NamedGroup(val index: Int) : Re2jReplacementToken
}

/**
 * Shared RE2J 1.8 replacement parser matching `com.google.re2j.Matcher.appendReplacementInternal`:
 * - `\` before another char escapes that char; trailing `\` or `$` is literal.
 * - `$<digits>` greedily takes the longest numeric prefix `<= pattern.groupCount()`
 *   (e.g. `$10` with 1 capture group resolves to group `1` followed by literal `'0'`).
 * - `${name}` scans up to `}` or space and validates `name` against `pattern.namedGroups()`.
 * - `$` followed by any other char is emitted as literal `$` and scanning continues at the next char.
 */
internal object Re2jReplacementParser {
    fun parse(replacement: String, pattern: Pattern): List<Re2jReplacementToken> {
        val groupCount = pattern.groupCount()
        val namedGroups = pattern.namedGroups()
        val tokens = mutableListOf<Re2jReplacementToken>()
        val literalBuffer = StringBuilder()
        val length = replacement.length

        fun flushLiteral() {
            if (literalBuffer.isNotEmpty()) {
                tokens += Re2jReplacementToken.Literal(literalBuffer.toString())
                literalBuffer.setLength(0)
            }
        }

        var index = 0
        while (index < length) {
            if (index == length - 1) {
                literalBuffer.append(replacement[index])
                index++
                continue
            }
            when (val ch = replacement[index]) {
                '\\' -> {
                    literalBuffer.append(replacement[index + 1])
                    index += 2
                }
                '$' -> {
                    val next = replacement[index + 1]
                    when {
                        next in '0'..'9' -> {
                            var group = next - '0'
                            var cursor = index + 2
                            while (cursor < length && replacement[cursor] in '0'..'9') {
                                val candidate = group.toLong() * 10L + (replacement[cursor] - '0')
                                if (candidate > groupCount.toLong()) break
                                group = candidate.toInt()
                                cursor++
                            }
                            require(group <= groupCount) {
                                "Unknown capture group: $group"
                            }
                            flushLiteral()
                            tokens += Re2jReplacementToken.NumberedGroup(group)
                            index = cursor
                        }
                        next == '{' -> {
                            var cursor = index + 2
                            while (cursor < length && replacement[cursor] != '}' && replacement[cursor] != ' ') {
                                cursor++
                            }
                            require(cursor < length && replacement[cursor] == '}') {
                                "Invalid named group reference"
                            }
                            val name = replacement.substring(index + 2, cursor)
                            val groupIndex = namedGroups[name]
                                ?: throw IllegalArgumentException("Unknown capture group: $name")
                            flushLiteral()
                            tokens += Re2jReplacementToken.NamedGroup(groupIndex)
                            index = cursor + 1
                        }
                        else -> {
                            literalBuffer.append('$')
                            index++
                        }
                    }
                }
                else -> {
                    literalBuffer.append(ch)
                    index++
                }
            }
        }
        flushLiteral()
        return tokens
    }
}

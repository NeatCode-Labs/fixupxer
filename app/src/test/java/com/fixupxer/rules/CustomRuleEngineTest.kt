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

import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.processing.UrlNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CustomRuleEngineTest {
    private lateinit var compiler: RuleCompiler
    private lateinit var engine: CustomRuleEngine

    @Before
    fun setup() {
        val normalizer = UrlNormalizer()
        compiler = RuleCompiler()
        engine = CustomRuleEngine(RuleMatcher(normalizer), RuleActionExecutor(normalizer))
    }

    @Test
    fun `remove params preserves raw tokens duplicates plus and fragment`() {
        val rule = rule(
            scope = RuleScope.DomainAndSubdomains("example.com"),
            action = RuleAction.RemoveParams(listOf("utm_source"))
        )
        val input = "https://sub.example.com/p?q=a+b&q=c%26d&utm_source=x#fragment"

        val result = apply(rule, input)

        assertEquals("https://sub.example.com/p?q=a+b&q=c%26d#fragment", result.url)
        assertTrue(result.changed)
    }

    @Test
    fun `keep only drops empty and flag tokens but keeps duplicate matches`() {
        val rule = rule(action = RuleAction.KeepOnlyParams(listOf("id")))

        val result = apply(rule, "https://example.com/p?&flag&id=1&id=2&x=3")

        assertEquals("https://example.com/p?id=1&id=2", result.url)
    }

    @Test
    fun `exclude wins over include`() {
        val rule = rule(
            scope = RuleScope.DomainAndSubdomains("example.com"),
            excludes = listOf(RuleScope.ExactHost("private.example.com")),
            action = RuleAction.RemoveAllParams
        )

        val result = apply(rule, "https://private.example.com/?x=1")

        assertFalse(result.changed)
        assertEquals(RuleTraceStatus.EXCLUDED, result.trace.single().status)
    }

    @Test
    fun `regex replace supports numbered groups`() {
        val rule = rule(
            action = RuleAction.RegexReplace(
                pattern = "https://example\\.com/u/([0-9]+)",
                replacement = "https://example.com/user/$1"
            )
        )

        val result = apply(rule, "https://example.com/u/42")

        assertEquals("https://example.com/user/42", result.url)
    }

    @Test
    fun `compiler rejects invalid replacement group`() {
        val invalid = rule(
            action = RuleAction.RegexReplace(
                pattern = "(example)",
                replacement = "$2"
            )
        )

        assertThrows(IllegalArgumentException::class.java) { compiler.compile(invalid) }
    }

    @Test
    fun `redirect extraction percent decodes once and requests reentry`() {
        val rule = rule(
            action = RuleAction.ExtractRedirect(
                "url",
                decodeMode = RedirectDecodeMode.PERCENT_ONCE
            )
        )

        val result = apply(
            rule,
            "https://redirect.example/?url=https%3A%2F%2Fexample.com%2Fp%3Fid%3D1"
        )

        assertEquals("https://example.com/p?id=1", result.url)
        assertTrue(result.redirectRequested)
    }

    @Test
    fun `template rewrite expands only URL components`() {
        val rule = rule(
            action = RuleAction.TemplateRewrite(
                "{scheme}://clean.example{path}?{query}#{fragment}"
            )
        )

        val result = apply(rule, "https://example.com/path?id=1#part")

        assertEquals("https://clean.example/path?id=1#part", result.url)
    }

    @Test
    fun `context mismatch skips rule`() {
        val rule = rule(
            contexts = setOf(ProcessingProfile.BROWSER),
            action = RuleAction.RemoveAllParams
        )
        val compiled = compiler.compile(rule)

        val result = engine.applyPhase(
            "https://example.com/?x=1",
            RulePhase.POST_CLEAN,
            ProcessingProfile.MAIN,
            RuleSnapshot(listOf(compiled), 1),
            traceEnabled = true
        )

        assertFalse(result.changed)
        assertEquals(RuleTraceStatus.CONTEXT_MISS, result.trace.single().status)
    }

    @Test
    fun `all scope types use host boundaries and regex find`() {
        val input = "https://a.example.com/path?id=1"
        val scopes = listOf(
            RuleScope.AllUrls,
            RuleScope.ExactHost("a.example.com"),
            RuleScope.DomainAndSubdomains("example.com"),
            RuleScope.HostList(
                listOf(HostScopeEntry("example.com", HostMatchMode.DOMAIN_AND_SUBDOMAINS))
            ),
            RuleScope.UrlRegex("example\\.com/path")
        )

        scopes.forEach { scope ->
            assertTrue(apply(rule(scope = scope, action = RuleAction.RemoveAllParams), input).changed)
        }
        assertFalse(
            apply(
                rule(
                    scope = RuleScope.DomainAndSubdomains("notexample.com"),
                    action = RuleAction.RemoveAllParams
                ),
                input
            ).changed
        )
    }

    @Test
    fun `invalid regex output keeps previous valid URL`() {
        val rule = rule(
            action = RuleAction.RegexReplace(
                pattern = "^https://",
                replacement = "file://"
            )
        )

        val result = apply(rule, "https://example.com/")

        assertEquals("https://example.com/", result.url)
        assertEquals(RuleTraceStatus.INVALID_OUTPUT, result.trace.single().status)
    }

    @Test
    fun `fragment before question mark is never treated as query by param or redirect actions`() {
        val url = "https://example.com/page#section?utm_source=1&url=https://other.example/a"

        assertEquals(url, apply(rule(action = RuleAction.RemoveAllParams), url).url)
        assertEquals(url, apply(rule(action = RuleAction.RemoveParams(listOf("utm_source"))), url).url)
        assertEquals(url, apply(rule(action = RuleAction.KeepOnlyParams(listOf("keep"))), url).url)

        val redirectResult = apply(
            rule(action = RuleAction.ExtractRedirect("url", decodeMode = RedirectDecodeMode.NONE)),
            url,
        )
        assertEquals(url, redirectResult.url)
        assertTrue(redirectResult.invalidOutput)
        assertEquals(RuleTraceStatus.INVALID_OUTPUT, redirectResult.trace.single().status)
    }

    @Test
    fun `expandTemplate is single-pass and caps output length during construction`() {
        // Literal "{query}" inside rawPath must NOT be re-expanded in a second pass.
        val templateRule = rule(
            action = RuleAction.TemplateRewrite("{scheme}://{host}{path}?q={query}")
        )
        val singlePass = apply(templateRule, "https://example.com/%7Bquery%7D?k=secret")
        assertEquals("https://example.com/%7Bquery%7D?q=k=secret", singlePass.url)

        val rawBraces = apply(
            rule(action = RuleAction.TemplateRewrite("{scheme}://{host}{path}/{fragment}")),
            "https://example.com/{fragment}#expanded_tail",
        )
        assertFalse(rawBraces.url.contains("expanded_tail/expanded_tail"))

        // Build-time cap: repeating {path} past MAX_URL_LENGTH triggers INVALID_OUTPUT cleanly.
        val longPath = "/" + "a".repeat(600)
        val overflowingTemplate = rule(
            action = RuleAction.TemplateRewrite("{scheme}://{host}{path}{path}{path}{path}")
        )
        val overflow = apply(overflowingTemplate, "https://example.com$longPath")
        assertTrue(overflow.invalidOutput)
        assertEquals("https://example.com$longPath", overflow.url)
        assertEquals(RuleTraceStatus.INVALID_OUTPUT, overflow.trace.single().status)
    }

    @Test
    fun `regex replace supports FIRST, ALL, numbered, named, escaped, and empty matches with build-time length cap`() {
        // Named + numbered group expansion + escaped literal $ and \
        val namedAndEscaped = rule(
            action = RuleAction.RegexReplace(
                pattern = "^https://example\\.com/(?P<section>[a-z]+)/(\\d+)$",
                replacement = "https://example.com/\${section}/item-$2/\\\$lit",
                mode = ReplaceMode.FIRST,
            )
        )
        val expanded = apply(namedAndEscaped, "https://example.com/blog/42")
        assertEquals("https://example.com/blog/item-42/\$lit", expanded.url)

        // ReplaceMode.ALL with empty-match pattern terminates cleanly at build-time cap
        val emptyMatchBounded = rule(
            action = RuleAction.RegexReplace(
                pattern = "z*",
                replacement = "x".repeat(200),
                mode = ReplaceMode.ALL,
            )
        )
        val capped = apply(emptyMatchBounded, "https://example.com/abcdefghijklmnop")
        assertTrue(capped.invalidOutput)
        assertEquals("https://example.com/abcdefghijklmnop", capped.url)
        assertEquals(RuleTraceStatus.INVALID_OUTPUT, capped.trace.single().status)

        // Small valid empty-match replacement (z* matches boundaries without infinite loop)
        val smallEmptyMatch = rule(
            action = RuleAction.RegexReplace(
                pattern = "z*",
                replacement = "",
                mode = ReplaceMode.ALL,
            )
        )
        assertEquals("https://example.com/abc", apply(smallEmptyMatch, "https://example.com/abzzc").url)

        // ReplaceMode.ALL valid bounded replacement
        val allReplace = rule(
            action = RuleAction.RegexReplace(
                pattern = "foo",
                replacement = "bar",
                mode = ReplaceMode.ALL,
            )
        )
        assertEquals("https://example.com/bar/bar", apply(allReplace, "https://example.com/foo/foo").url)
    }

    @Test
    fun `replacement parser matches RE2J 1_8 semantics for multi-digit groups, trailing escapes, and overflowing group references`() {
        // RE2J 1.8 with 1 capture group interprets $10 as group 1 + literal '0'
        val patternOneGroup = com.google.re2j.Pattern.compile("^https://example\\.com/([a-z]+)$")
        val input = "https://example.com/blog"
        val replTen = "https://example.com/$10"
        val expectedByRe2j = patternOneGroup.matcher(input).replaceFirst(replTen)
        assertEquals("https://example.com/blog0", expectedByRe2j)
        val oneGroupRule = rule(
            action = RuleAction.RegexReplace(pattern = "^https://example\\.com/([a-z]+)$", replacement = replTen)
        )
        assertEquals(expectedByRe2j, apply(oneGroupRule, input).url)

        // With 10 capture groups, $10 resolves to group 10
        val tenGroupsPattern = "^https://example\\.com/(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)$"
        val tenInput = "https://example.com/abcdefghij"
        val tenExpected = com.google.re2j.Pattern.compile(tenGroupsPattern)
            .matcher(tenInput).replaceFirst("https://example.com/$10")
        assertEquals("https://example.com/j", tenExpected)
        val tenGroupRule = rule(
            action = RuleAction.RegexReplace(pattern = tenGroupsPattern, replacement = "https://example.com/$10")
        )
        assertEquals(tenExpected, apply(tenGroupRule, tenInput).url)

        // Trailing backslash / dollar remain backward-compatible with RE2J 1.8 (saved rules do not break compileAll)
        val trailingSlashRule = rule(
            action = RuleAction.RegexReplace(pattern = "a", replacement = "b\\")
        )
        compiler.compile(trailingSlashRule)
        val trailingDollarRule = rule(
            action = RuleAction.RegexReplace(pattern = "a", replacement = "b$")
        )
        compiler.compile(trailingDollarRule)

        // Unknown / overflowing capture group still fails cleanly with IllegalArgumentException (never NumberFormatException)
        val hugeGroupNumber = runCatching {
            compiler.compile(
                rule(action = RuleAction.RegexReplace(pattern = "(a)", replacement = "$999999999999"))
            )
        }
        assertTrue(hugeGroupNumber.exceptionOrNull() is IllegalArgumentException)
        assertFalse(hugeGroupNumber.exceptionOrNull() is NumberFormatException)

        // Unmatched optional named vs numbered capture group must match RE2J 1.8 exactly
        val namedPattern = "(?P<x>a)?b$"
        val namedInput = "https://example.com/b"
        val namedRepl = "z\${x}"
        val expectedNamedByRe2j = com.google.re2j.Pattern.compile(namedPattern)
            .matcher(namedInput).replaceFirst(namedRepl)
        assertEquals("https://example.com/znull", expectedNamedByRe2j)
        val namedOptRule = rule(
            action = RuleAction.RegexReplace(pattern = namedPattern, replacement = namedRepl)
        )
        assertEquals(expectedNamedByRe2j, apply(namedOptRule, namedInput).url)

        val numberedPattern = "(a)?b$"
        val numberedRepl = "z$1"
        val expectedNumberedByRe2j = com.google.re2j.Pattern.compile(numberedPattern)
            .matcher(namedInput).replaceFirst(numberedRepl)
        assertEquals("https://example.com/z", expectedNumberedByRe2j)
        val numberedOptRule = rule(
            action = RuleAction.RegexReplace(pattern = numberedPattern, replacement = numberedRepl)
        )
        assertEquals(expectedNumberedByRe2j, apply(numberedOptRule, namedInput).url)
    }

    @Test
    fun `percent decode preserves raw surrogate-pair emoji and rejects lone surrogates and signed hex escapes`() {
        val emojiRule = rule(
            action = RuleAction.ExtractRedirect("u", decodeMode = RedirectDecodeMode.PERCENT_ONCE)
        )
        assertEquals(
            "https://destination.example/😀?a=1",
            apply(emojiRule, "https://wrap.example/?u=https%3A%2F%2Fdestination.example%2F😀%3Fa%3D1").url,
        )

        // Lone surrogate must fail closed
        assertEquals(null, RuleRedirectCodec.strictPercentDecode("https://example.com/\uD83D"))
        // Signed hex escape %+1 and non-ASCII Unicode fullwidth digits %４１ must be rejected
        assertEquals(null, RuleRedirectCodec.strictPercentDecode("https://example.com/%+1"))
        assertEquals(null, RuleRedirectCodec.strictPercentDecode("https://example.com/%\uFF14\uFF11"))
        assertFalse(RuleRedirectCodec.hasValidPercentEscapes("https://example.com/%\uFF14\uFF11"))
        val signedHexOutput = apply(
            rule(action = RuleAction.RegexReplace(pattern = "ok", replacement = "%+1")),
            "https://example.com/ok",
        )
        assertTrue(signedHexOutput.invalidOutput)
        assertEquals(RuleTraceStatus.INVALID_OUTPUT, signedHexOutput.trace.single().status)

        val unicodeHexOutput = apply(
            rule(action = RuleAction.RegexReplace(pattern = "ok", replacement = "%\uFF14\uFF11")),
            "https://example.com/ok",
        )
        assertTrue(unicodeHexOutput.invalidOutput)
        assertEquals(RuleTraceStatus.INVALID_OUTPUT, unicodeHexOutput.trace.single().status)

        // FORM_ONCE must also reject Unicode fullwidth hex (%４１) while decoding valid '+' to space
        val formRule = rule(
            action = RuleAction.ExtractRedirect("u", decodeMode = RedirectDecodeMode.FORM_ONCE)
        )
        val formUnicodeHex = apply(
            formRule,
            "https://wrap.example/?u=https%3A%2F%2Fdestination.example%2F%\uFF14\uFF11",
        )
        assertTrue(formUnicodeHex.invalidOutput)
        assertEquals(RuleTraceStatus.INVALID_OUTPUT, formUnicodeHex.trace.single().status)
        assertEquals(
            "https://destination.example/p?q=hello world",
            RuleRedirectCodec.strictFormDecode("https%3A%2F%2Fdestination.example%2Fp%3Fq%3Dhello+world"),
        )
        assertEquals(null, RuleRedirectCodec.strictFormDecode("https%3A%2F%2Fdestination.example%2F%\uFF14\uFF11"))
    }

    @Test
    fun `pure kotlin base64url redirect extraction runs cleanly on JVM and rejects invalid padding`() {
        val dest = "https://destination.example/p?id=7"
        val encoded = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(dest.toByteArray())
        val extractRule = rule(
            action = RuleAction.ExtractRedirect("u", decodeMode = RedirectDecodeMode.BASE64URL)
        )
        assertEquals(dest, apply(extractRule, "https://wrap.example/?u=$encoded").url)

        val badPadding = apply(extractRule, "https://wrap.example/?u=abc=def")
        assertTrue(badPadding.invalidOutput)
        assertEquals(RuleTraceStatus.INVALID_OUTPUT, badPadding.trace.single().status)
    }

    @Test
    fun `remove action is idempotent across generated raw query corpus`() {
        val compiled = compiler.compile(
            rule(action = RuleAction.RemoveParams(listOf("track"), ignoreCase = true))
        )
        val random = java.util.Random(1234)
        repeat(200) {
            val tokens = buildList {
                repeat(1 + random.nextInt(8)) { index ->
                    add(
                        when (random.nextInt(5)) {
                            0 -> "track=${random.nextInt()}"
                            1 -> "q=a+b"
                            2 -> "q=a%26b"
                            3 -> "flag$index"
                            else -> ""
                        }
                    )
                }
            }
            val input = "https://example.com/?" + tokens.joinToString("&") + "#raw%25"
            val first = engine.applyPhase(
                input,
                RulePhase.POST_CLEAN,
                ProcessingProfile.MAIN,
                RuleSnapshot(listOf(compiled), 1),
                false
            ).url
            val second = engine.applyPhase(
                first,
                RulePhase.POST_CLEAN,
                ProcessingProfile.MAIN,
                RuleSnapshot(listOf(compiled), 1),
                false
            ).url
            assertEquals(first, second)
        }
    }

    private fun apply(rule: CustomUrlRule, input: String): RuleEngineResult {
        val compiled = compiler.compile(rule)
        return engine.applyPhase(
            input,
            rule.phase,
            ProcessingProfile.MAIN,
            RuleSnapshot(listOf(compiled), 1),
            traceEnabled = true
        )
    }

    private fun rule(
        scope: RuleScope = RuleScope.AllUrls,
        excludes: List<RuleScope> = emptyList(),
        contexts: Set<ProcessingProfile> = ProcessingProfile.entries.toSet(),
        action: RuleAction
    ) = CustomUrlRule(
        name = "Test",
        includeScope = scope,
        excludeScopes = excludes,
        contexts = contexts,
        action = action
    )
}

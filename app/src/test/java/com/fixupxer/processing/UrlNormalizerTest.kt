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

package com.fixupxer.processing

import com.fixupxer.UrlProcessor
import com.fixupxer.cleaners.CleanerCatalog
import com.fixupxer.cleaners.CleanerRegistry
import com.fixupxer.cleaners.CleanerService
import com.fixupxer.cleaners.cache.CleanerCache
import com.fixupxer.rules.CustomRuleEngine
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.RuleActionExecutor
import com.fixupxer.rules.RuleMatcher
import com.fixupxer.utils.InputValidator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock

class UrlNormalizerTest {
    private val normalizer = UrlNormalizer()

    @Test
    fun `rejects invalid ports consistently in normalize and extractAsciiHost`() {
        val invalid = listOf(
            "https://example.com:abc/path",
            "https://example.com:80:80/path",
            "https://example.com:/path",
            "https://example.com:0/path",
            "https://example.com:99999/path",
            "https://:80/path",
            "https://example.com:\u0668\u0660/path",
            "https://[2001:db8::1]:abc/path",
            "https://[2001:db8::1]:0/path",
            "https://[2001:db8::1]:65536/path",
            "https://[2001:db8::1]:/path"
        )
        invalid.forEach { url ->
            assertFalse("Expected normalize() to reject $url", normalizer.isValidHttpUrl(url))
            assertNull("Expected extractAsciiHost() to reject $url", UrlNormalizer.extractAsciiHost(url))
        }
    }

    @Test
    fun `accepts valid ASCII ports 1 to 65535 and scheme-less authorities in extractAsciiHost`() {
        val normalized = normalizer.normalize("https://example.com:8443/path?a=1")
        assertEquals("example.com", normalized.asciiHost)
        assertEquals(8443, normalized.port)
        assertEquals("https://example.com:8443/path?a=1", normalized.cycleKey)

        assertEquals("example.com", UrlNormalizer.extractAsciiHost("example.com/path"))
        assertEquals("example.com", UrlNormalizer.extractAsciiHost("example.com:443/path"))
        assertEquals("2001:db8::1", UrlNormalizer.extractAsciiHost("[2001:db8::1]:8080/path"))
        assertNull(UrlNormalizer.extractAsciiHost("example.com:abc/path"))
        assertNull(UrlNormalizer.extractAsciiHost("javascript:alert(1)"))
        assertNull(UrlNormalizer.extractAsciiHost("ftp://example.com/file"))
    }

    @Test
    fun `validates RFC 3986 and 4291 IPv6 literals locally and brackets cycleKey`() {
        val valid = listOf(
            "https://[::1]/a" to "::1",
            "https://[2001:DB8::1]:8080/a" to "2001:db8::1",
            "https://[::ffff:192.0.2.128]/a" to "::ffff:192.0.2.128",
            "https://[2001:db8::192.0.2.128]/a" to "2001:db8::192.0.2.128",
            "https://[2001:0db8:0000:0000:0000:ff00:0042:8329]/a" to "2001:0db8:0000:0000:0000:ff00:0042:8329",
            "https://[::]/a" to "::"
        )
        valid.forEach { (url, expectedHost) ->
            val parsed = normalizer.normalize(url)
            assertEquals(expectedHost, parsed.asciiHost)
            assertEquals(expectedHost, UrlNormalizer.extractAsciiHost(url))
            assertTrue(
                "cycleKey must bracket IPv6 host: ${parsed.cycleKey}",
                parsed.cycleKey.startsWith("https://[$expectedHost]")
            )
        }
        assertEquals(
            "https://[2001:db8::1]:8080/a",
            normalizer.normalize("https://[2001:DB8::1]:8080/a").cycleKey
        )

        val invalidIpv6 = listOf(
            "https://[example.com]/a",
            "https://[bad:!]/a",
            "https://[::1::2]/a",
            "https://[1:2:3:4:5:6:7:8:9]/a",
            "https://[1:2:3:4:5:6:7]/a",
            "https://[::ffff:999.0.0.1]/a",
            "https://[::1%25eth0]/a",
            "https://[1:2:3:4:5:6:7:8::]/a",
            "https://[1.2.3.4::]/a",
            "https://[1:2.3.4.5::]/a",
            "https://[192.0.2.1::]/a",
            "https://[2001:db8:192.0.2.1::]/a",
            "https://[:1:2]/a",
            "https://[1:2:]/a",
            "https://[]/a",
            "https://2001:db8::1/a"
        )
        invalidIpv6.forEach { url ->
            assertFalse("Expected invalid IPv6 rejected: $url", normalizer.isValidHttpUrl(url))
            assertNull("Expected extractAsciiHost null for $url", UrlNormalizer.extractAsciiHost(url))
        }
    }

    @Test
    fun `rejects whitespace, C1 controls, and DEL in scheme and authority while preserving query spaces`() = runTest {
        val badAuthority = listOf(
            "https://exa mple.com/a",
            "https://example\u007F.com/a",
            "https://example\u0085.com/a",
            "https://example\u009F.com/a",
            "https://user\u0080@example.com/a",
            "ht tps://example.com/a",
            "https\u007F://example.com/a",
            "https://example.com/a\u007F",
            "https://example.com/a\u0085"
        )
        badAuthority.forEach { url ->
            assertFalse("Expected rejected: $url", normalizer.isValidHttpUrl(url))
            if (!url.contains("/a\u007F") && !url.contains("/a\u0085")) {
                assertNull("Expected extractAsciiHost null: $url", UrlNormalizer.extractAsciiHost(url))
            }
        }

        // Literal ASCII space in query remains accepted for FORM_ONCE inference
        val withQuerySpace = normalizer.normalize("https://destination.example/path?message=hello world")
        assertEquals("destination.example", withQuerySpace.asciiHost)
        assertEquals("message=hello world", withQuerySpace.rawQuery)
        assertEquals(
            "https://destination.example/path?message=hello world",
            InputValidator.validateAndSanitizeInput("https://destination.example/path?message=hello world")
        )

        // Unconditional rejection through real InputValidator + UrlProcessingOrchestrator pipeline
        // before destructive sanitization can silently rewrite forbidden raw authority/scheme characters.
        val cleanerService = CleanerService(
            CleanerRegistry().apply { registerAll(CleanerCatalog.createBuiltInCleaners()) },
            CleanerCache(),
        )
        val orchestrator = UrlProcessingOrchestrator(
            extractor = RawUrlExtractor(),
            normalizer = normalizer,
            cleanerService = cleanerService,
            domainConversionService = DomainConversionService(UrlProcessor(cleanerService)),
            ruleEngine = CustomRuleEngine(RuleMatcher(normalizer), RuleActionExecutor(normalizer)),
            customRuleRepository = mock<CustomRuleRepository>(),
        )
        val mustRejectEndToEnd = listOf(
            "https://exa\u007Fmple.com/a",
            "https://exa\u0080mple.com/a",
            "https://example\u0085.com/a",
            "https://example\u009F.com/a",
            "https://user\u0080@example.com/a",
            "https://exa\u0001mple.com/a",
            "https\u007F://example.com/a",
            "ht tps://example.com/a",
            "https://exa mple.com/a",
            "https://example.com :8080/a",
            "https://[:: 1]/a",
            "exa\u007Fmple.com/a",
            "exa\u007Fmple.www.test",
            "exa\u0080mple.www.test",
            "Check exa\u007Fmple.www.test/a",
            "https:/\u007F/example.com/a",
            "(https:/\u007F/example.com/a",
            "-https:/\u007F/example.com/a",
            "Link:https://exa\u007Fmple.com/a",
            "Link:https://exa\u0080mple.com/a",
            "Linkhttps://exa\u007Fmple.com/a",
            "ht\u200Btps://exa\u007Fmple.com/a",
            "https:\u200B//exa\u007Fmple.com/a",
            "https:/\u200B/exa\u007Fmple.com/a",
            "Open ht\u007Ftps:/\u007F/example.com/a",
            "(https://exa\u0080mple.com/a",
            "https://www.google.com/url?q=https://exa\u007Fmple.com/a",
        )
        mustRejectEndToEnd.forEach { badUrl ->
            assertNull("InputValidator must reject raw: $badUrl", InputValidator.validateAndSanitizeInput(badUrl))
            val result = runCatching {
                orchestrator.process(
                    rawInput = badUrl,
                    options = ProcessingOptions(
                        profile = ProcessingProfile.MAIN,
                        cleanTracking = true,
                        convertDomains = false,
                        proxySelections = ProxySelections.DEFAULT,
                        customRulesEnabled = false,
                        useCache = false,
                    ),
                )
            }
            assertTrue("Orchestrator must unconditionally reject: $badUrl", result.isFailure)
        }

        // Valid prose around URLs, custom schemes in prose, and nested custom schemes in query
        // with literal spaces must remain accepted.
        val validProseCases = listOf(
            Triple(
                "Open spotify://home or https://open.spotify.com/track/1?si=abc",
                "Open spotify://home or https://open.spotify.com/track/1?si=abc",
                "https://open.spotify.com/track/1?si=abc",
            ),
            Triple(
                "Check https://example.com :)",
                "Check https://example.com :)",
                "https://example.com",
            ),
            Triple(
                "Portfolio https://example.com / GitHub",
                "Portfolio https://example.com / GitHub",
                "https://example.com",
            ),
            Triple(
                "Open via HTTPS:\nhttps://example.com/a",
                "Open via HTTPS: https://example.com/a",
                "https://example.com/a",
            ),
        )
        validProseCases.forEach { (input, expectedSanitized, expectedExtracted) ->
            val validated = InputValidator.validateAndSanitizeInput(input)
            assertEquals("InputValidator must accept prose input: $input", expectedSanitized, validated)
            assertEquals(expectedExtracted, UrlProcessor.findFirstValidUrl(requireNotNull(validated)))
        }
        val nestedSchemeWithQuerySpace = "https://example.com/open?u=myapp://item 5"
        assertEquals(
            nestedSchemeWithQuerySpace,
            InputValidator.validateAndSanitizeInput(nestedSchemeWithQuerySpace),
        )
    }
}

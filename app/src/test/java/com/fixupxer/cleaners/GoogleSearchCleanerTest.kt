// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * FixupXer - URL Enhancer
 * Copyright (C) 2020-2025  NeatCode Labs
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */


package com.fixupxer.cleaners

import com.fixupxer.cleaners.impl.GoogleSearchCleaner
import org.junit.Assert.*
import org.junit.Test

class GoogleSearchCleanerTest {
    
    @Test
    fun `test Google Search cleaner matches Google URLs`() {
        // Should match redirect URLs
        assertTrue(GoogleSearchCleaner.matches("https://www.google.com/url?q=https://example.com"))
        assertTrue(GoogleSearchCleaner.matches("https://google.co.uk/url?q=test"))
        assertTrue(GoogleSearchCleaner.matches("https://google.de/url?q=test"))
        
        // Should match search URLs
        assertTrue(GoogleSearchCleaner.matches("https://www.google.com/search?q=test"))
        assertTrue(GoogleSearchCleaner.matches("https://google.com/search?q=test"))
        
        // Should not match non-search/redirect URLs
        assertFalse(GoogleSearchCleaner.matches("https://www.google.com/maps"))
        assertFalse(GoogleSearchCleaner.matches("https://mail.google.com"))
        assertFalse(GoogleSearchCleaner.matches("https://bing.com/search?q=test"))
    }
    
    @Test
    fun `test Google Search URL extraction`() {
        // Standard redirect URL
        val redirectUrl = "https://www.google.com/url?q=https%3A%2F%2Fexample.com%2Fpage%3Fid%3D123&sa=D&source=editors&ust=1234567890"
        val extracted = GoogleSearchCleaner.clean(redirectUrl)
        assertEquals("https://example.com/page?id=123", extracted)
        
        // URL with tracking parameters (GoogleSearchCleaner only extracts, doesn't clean)
        val redirectWithTracking = "https://www.google.com/url?q=https%3A%2F%2Fexample.com%3Futm_source%3Dgoogle&sa=D"
        val extractedClean = GoogleSearchCleaner.clean(redirectWithTracking)
        // GoogleSearchCleaner extracts but doesn't clean - CleanerService handles that
        assertEquals("https://example.com?utm_source=google", extractedClean)
    }
    
    @Test
    fun `test Google Search query preservation`() {
        // Search URL with various parameters
        val searchUrl = "https://www.google.com/search?q=kotlin+android&tbm=isch&safe=active&hl=en&utm_source=app"
        val cleaned = GoogleSearchCleaner.clean(searchUrl)
        
        assertTrue(cleaned.contains("q=kotlin+android"))
        assertTrue(cleaned.contains("tbm=isch")) // Image search
        assertTrue(cleaned.contains("safe=active"))
        assertTrue(cleaned.contains("hl=en"))
        assertFalse(cleaned.contains("utm_source"))
    }
    
    @Test
    fun `test Google Search handles malformed URLs`() {
        // Malformed redirect URL - when extraction fails, it cleans the Google URL but keeps 'q' param
        val malformedUrl = "https://www.google.com/url?q=not-a-url&sa=D"
        val result = GoogleSearchCleaner.clean(malformedUrl)
        // Should clean tracking params but keep 'q' since it's in preserveParams
        assertEquals("https://www.google.com/url?q=not-a-url", result)
        
        // Missing q parameter - just has tracking params
        val missingParam = "https://www.google.com/url?sa=D&source=test"
        val resultMissing = GoogleSearchCleaner.clean(missingParam)
        // Should clean all params since none are in preserveParams
        assertEquals("https://www.google.com/url", resultMissing)
    }
    
    @Test
    fun `test Google Search handles international domains`() {
        // UK domain
        val ukUrl = "https://www.google.co.uk/url?q=https%3A%2F%2Fbbc.co.uk"
        val ukExtracted = GoogleSearchCleaner.clean(ukUrl)
        assertEquals("https://bbc.co.uk", ukExtracted)
        
        // German domain
        val deUrl = "https://www.google.de/search?q=test&hl=de"
        val deCleaned = GoogleSearchCleaner.clean(deUrl)
        assertTrue(deCleaned.contains("q=test"))
        assertTrue(deCleaned.contains("hl=de"))
    }

    @Test
    fun `strict redirect extraction decodes once preserving plus and rejects lookalikes, bad ports, userinfo, and ambiguous targets`() {
        // Preserves '+' and decodes only once (including %71 key)
        val plusAndEscaped = "https://www.google.com/url?%71=https%3A%2F%2Fexample.org%2Fa%252Fb%3Fq%3Da+b%26c%3D%2523#frag"
        assertEquals(
            "https://example.org/a%2Fb?q=a+b&c=%23",
            GoogleSearchCleaner.clean(plusAndEscaped),
        )

        // Lookalike hosts, wrong paths, userinfo, non-default ports, ambiguous duplicates, and invalid targets stay wrapped
        val mustStayWrapped = listOf(
            "https://evil.google.com/url?q=https://example.org",
            "https://www.google.com.example.org/url?q=https://example.org",
            "https://user:pw@google.com/url?q=https://example.org",
            "https://www.google.com:8443/url?q=https://example.org",
            "http://www.google.com:443/url?q=https://example.org",
            "https://www.google.com/url/extra?q=https://example.org",
            "https://www.google.com/urlfoo?q=https://example.org",
            "https://www.google.com/%75rl?q=https://example.org",
            "https://www.google.com/url#?q=https://example.org",
            "https://www.google.com/url?q=https://one.example&q=https://two.example",
            "https://www.google.com/url?q=https://one.example&%71=https://two.example",
            "https://www.google.com/url?url=https://one.example&q=https://two.example",
            "https://www.google.com/url?q=&q=https://example.org",
            "https://www.google.com/url?q=https%3A%2F%2Fuser%3Apw%40example.org%2Fpath",
            "https://www.google.com/url?q=https%3A%2F%2Fexample.org%3A99999%2Fpath",
            "https://www.google.com/url?q=https%3A%2F%2Fexample.org%2F%25ZZ",
            "https://www.google.com/url?q=https%3A%2F%2Fexample.org%FF",
            "https://www.google.com/url?q=javascript%3Aalert%281%29",
        )
        mustStayWrapped.forEach { input ->
            assertEquals("Must stay wrapped: $input", input, GoogleSearchCleaner.clean(input))
        }
    }

    @Test
    fun `unwraps classic Google Search url links with empty or text q, preserves emoji and pipe, cleans trailing-slash search, and rejects Unicode userinfo`() {
        // Classic Google result redirect with empty q= and real url=
        assertEquals(
            "https://example.com/",
            GoogleSearchCleaner.clean(
                "https://www.google.com/url?sa=t&rct=j&q=&esrc=s&source=web&ved=X&url=https%3A%2F%2Fexample.com%2F&usg=Y"
            ),
        )
        // Google result redirect with plain-text q= and real url=
        assertEquals(
            "https://example.com/article",
            GoogleSearchCleaner.clean(
                "https://www.google.com/url?sa=t&q=kotlin+docs&url=https%3A%2F%2Fexample.com%2Farticle&usg=Y"
            ),
        )
        // Raw emoji surrogate pair and decoded pipe '|' preserved
        assertEquals(
            "https://example.com/😀",
            GoogleSearchCleaner.clean("https://www.google.com/url?q=https://example.com/😀"),
        )
        assertEquals(
            "https://example.com/a|b",
            GoogleSearchCleaner.clean("https://www.google.com/url?url=https%3A%2F%2Fexample.com%2Fa%7Cb&usg=Y"),
        )
        // Trailing-slash Google search URL still cleans tracking params
        assertEquals(
            "https://www.google.com/search/?q=test",
            GoogleSearchCleaner.clean("https://www.google.com/search/?q=test&ved=abc&ei=xyz"),
        )
        // Conflicting/unsafe signed wrappers stay completely untouched (signature usg= preserved)
        val signedConflict = "https://www.google.com/url?url=https://a.example&q=https://b.example&usg=Y&ved=X"
        assertEquals(signedConflict, GoogleSearchCleaner.clean(signedConflict))
        val unsafeQWithUrl = "https://www.google.com/url?q=javascript%3Aalert(1)&url=https%3A%2F%2Fexample.com%2F&usg=Y"
        assertEquals(unsafeQWithUrl, GoogleSearchCleaner.clean(unsafeQWithUrl))
        // Unicode host with userinfo must NOT unwrap
        val unicodeUserInfo = "https://www.google.com/url?url=https%3A%2F%2Fuser%3Apw%40b%C3%BCcher.example%2Fp&usg=Y"
        assertEquals(unicodeUserInfo, GoogleSearchCleaner.clean(unicodeUserInfo))
        // Lone surrogate stays wrapped
        val loneSurrogate = "https://www.google.com/url?q=https://example.com/\uD83D&usg=Y"
        assertEquals(loneSurrogate, GoogleSearchCleaner.clean(loneSurrogate))
        // Non-breaking space (%C2%A0) in decoded target stays wrapped so InputValidator cannot later reject it
        val nbspTarget = "https://www.google.com/url?q=https%3A%2F%2Fexample.com%2Fa%C2%A0b&usg=Y"
        assertEquals(nbspTarget, GoogleSearchCleaner.clean(nbspTarget))
        // Non-ASCII fullwidth hex escape (%４１) stays wrapped
        val fullwidthHex = "https://www.google.com/url?q=https%3A%2F%2Fexample.com%2F%\uFF14\uFF11&usg=Y"
        assertEquals(fullwidthHex, GoogleSearchCleaner.clean(fullwidthHex))
    }
}
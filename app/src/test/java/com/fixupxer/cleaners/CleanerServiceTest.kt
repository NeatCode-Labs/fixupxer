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

import com.fixupxer.cleaners.cache.CleanerCache
import com.fixupxer.processing.ChangeOperationType
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class CleanerServiceTest {
    
    private lateinit var registry: CleanerRegistry
    private lateinit var cache: CleanerCache
    
    private lateinit var cleanerService: CleanerService
    
    @Before
    fun setup() {
        // Use real instances for registry and cache since they're core to the functionality
        registry = CleanerRegistry()
        cache = CleanerCache()
        
        registry.registerAll(CleanerCatalog.createBuiltInCleaners())
        
        // Create the service with real registry and cache
        cleanerService = CleanerService(registry, cache)
    }
    
    @Test
    fun `test single pass cleaning`() {
        val dirtyUrl = "https://www.amazon.com/dp/B08N5WRWNW/ref=cm_sw_r_cp_api_glt_fabc_ABCD?utm_source=twitter"
        val cleaned = cleanerService.cleanUrl(dirtyUrl)
        
        // Should extract product ID
        assertEquals("https://www.amazon.com/dp/B08N5WRWNW", cleaned)
    }
    
    @Test
    fun `test iterative deep cleaning with Google redirect`() {
        // Google redirect to Amazon URL with tracking
        val googleRedirect = "https://www.google.com/url?q=https%3A%2F%2Fwww.amazon.com%2Fdp%2FB08N5WRWNW%2Fref%3Dcm_sw_r_cp_api%3Futm_source%3Dgoogle&sa=D"
        
        val result = cleanerService.deepCleanWithDetails(googleRedirect)
        
        // Should extract URL from Google redirect, then clean Amazon URL
        assertEquals("https://www.amazon.com/dp/B08N5WRWNW", result.cleanedUrl)
        println("Cleaned URL: ${result.cleanedUrl}")
        
        // Verify that the final URL is the cleaned Amazon product link
        assertEquals("https://www.amazon.com/dp/B08N5WRWNW", result.cleanedUrl)
        assertTrue(
            result.operations.any {
                it.type == ChangeOperationType.REDIRECT_EXTRACTED &&
                    it.source == "Google Search"
            }
        )
    }
    
    @Test
    fun `test deep cleaning with Twitter conversion`() {
        val twitterUrl = "https://twitter.com/user/status/123456?utm_source=share&s=20"
        val cleaned = cleanerService.deepClean(twitterUrl)
        
        // Should remove tracking parameters (cleaners don't do domain conversion)
        assertEquals("https://twitter.com/user/status/123456", cleaned)
    }
    
    @Test
    fun `test cache functionality`() {
        val url = "https://example.com?utm_source=test"
        
        // First call should process
        val result1 = cleanerService.deepClean(url)
        
        // Second call should use cache
        val result2 = cleanerService.deepClean(url)
        
        assertEquals(result1, result2)
        
        // Check cache stats
        val cacheStats = cleanerService.getCacheStats()
        assertTrue(cacheStats.size > 0)
    }
    
    @Test
    fun `test max passes limit`() {
        // Create a URL that would require many passes
        val complexUrl = "https://www.google.com/url?q=https%3A%2F%2Ftwitter.com%2Fuser%2Fstatus%2F123%3Futm_source%3Dgoogle"
        
        val result = cleanerService.deepCleanWithDetails(complexUrl, maxPasses = 2)
        
        // Should report at least one real pass and stop after 2 passes
        assertTrue(result.totalPasses in 1..2)
    }
    
    @Test
    fun `test crash safety`() {
        // Create a mock cleaner that throws exception
        val crashingCleaner = object : UrlCleaner {
            override val id = "crashing"
            override fun matches(url: String) = true
            override fun clean(url: String): String {
                throw RuntimeException("Test crash")
            }
        }
        
        registry.register(crashingCleaner)
        
        val url = "https://example.com"
        val result = cleanerService.deepClean(url)
        
        // Should return original URL despite crash
        assertEquals(url, result)
    }
    
    @Test
    fun `test processing result details`() {
        val dirtyUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=30s&utm_source=twitter&feature=share"
        val result = cleanerService.deepCleanWithDetails(dirtyUrl)
        
        // Check that we cleaned the URL
        assertTrue("URL should be modified", result.wasModified)
        
        // Either parameters were removed or domain converted; ensure URL changed
        assertTrue(result.wasModified)
        
        // Essential media parameters (v, t) must still be present in cleaned URL
        assertTrue(result.cleanedUrl.contains("v=dQw4w9WgXcQ"))
        assertTrue(result.cleanedUrl.contains("t=30s"))
        
        assertTrue(
            result.operations.any {
                it.type == ChangeOperationType.PARAMETERS_REMOVED &&
                    "utm_source" in it.parameterNames
            }
        )
    }

    @Test
    fun `unextracted signed redirect wrappers remain completely untouched across full CleanerService pass`() {
        val signedGoogleConflict =
            "https://www.google.com/url?q=https://a.example&url=https://b.example&usg=Y&utm_source=x"
        assertEquals(signedGoogleConflict, cleanerService.deepClean(signedGoogleConflict))

        val unextractedRedditOutbound =
            "https://out.reddit.com/t3_abc?url=javascript%3Aalert(1)&token=sig&utm_source=x"
        assertEquals(unextractedRedditOutbound, cleanerService.deepClean(unextractedRedditOutbound))

        // Nested outer Google wrapper -> inner unextracted signed Reddit/Google wrapper must re-dispatch
        // before GeneralTrackingCleaner so inner utm_source=x is NOT stripped!
        val googleToSignedReddit =
            "https://www.google.com/url?q=https://out.reddit.com/t3_abc?url=bad%26token=sig%26utm_source=x"
        assertEquals(
            "https://out.reddit.com/t3_abc?url=bad&token=sig&utm_source=x",
            cleanerService.deepClean(googleToSignedReddit),
        )
        val googleToSignedGoogle =
            "https://www.google.com/url?q=https://www.google.com/url?q=https://a.example%26url=https://b.example%26usg=Y%26utm_source=x"
        assertEquals(
            "https://www.google.com/url?q=https://a.example&url=https://b.example&usg=Y&utm_source=x",
            cleanerService.deepClean(googleToSignedGoogle),
        )
        val redditToSignedReddit =
            "https://out.reddit.com/t3_def?url=https://out.reddit.com/t3_abc?url=bad%26token=sig%26utm_source=x"
        assertEquals(
            "https://out.reddit.com/t3_abc?url=bad&token=sig&utm_source=x",
            cleanerService.deepClean(redditToSignedReddit),
        )
    }

    @Test
    fun `frozen CleanerRegistry rejects further mutations while preserving dispatch`() {
        val provided = com.fixupxer.di.CleanerModule.provideCleanerRegistry()
        assertTrue(provided.isFrozen)
        assertEquals(1L, provided.revision)
        val countBefore = provided.getAllCleaners().size
        assertTrue(countBefore > 0)

        val dummy = object : UrlCleaner {
            override val id = "late-cleaner"
            override fun matches(url: String) = true
            override fun clean(url: String) = url
        }

        assertThrows(IllegalStateException::class.java) {
            provided.register(dummy)
        }
        assertThrows(IllegalStateException::class.java) {
            provided.registerAll(listOf(dummy))
        }
        assertThrows(IllegalStateException::class.java) {
            provided.registerAll(emptyList())
        }
        assertEquals(countBefore, provided.getAllCleaners().size)
        assertEquals(1L, provided.revision)
        assertTrue(provided.getCleanersFor("https://www.amazon.com/dp/B08N5WRWNW").isNotEmpty())

        // Attempting to mutate the returned list must fail and leave internal state intact.
        assertThrows(UnsupportedOperationException::class.java) {
            @Suppress("UNCHECKED_CAST")
            (provided.getAllCleaners() as MutableList<UrlCleaner>).clear()
        }
        assertEquals(countBefore, provided.getAllCleaners().size)
        assertEquals(1L, provided.revision)
        assertTrue(provided.getCleanersFor("https://www.amazon.com/dp/B08N5WRWNW").isNotEmpty())
        assertTrue(provided.getCleanersFor("https://unmapped.example.org/page?utm_source=x").isNotEmpty())
    }
}
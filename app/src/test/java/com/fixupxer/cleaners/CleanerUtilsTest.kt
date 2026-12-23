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

import com.fixupxer.cleaners.utils.CleanerUtils
import org.junit.Assert.*
import org.junit.Test

class CleanerUtilsTest {
    
    @Test
    fun `test fix URL with ampersand but no question mark`() {
        // Edge case: URL has & but no ?
        val malformedUrl = "https://example.com&utm_source=test&utm_campaign=promo"
        val fixed = CleanerUtils.preprocessUrl(malformedUrl)
        assertEquals("https://example.com?utm_source=test&utm_campaign=promo", fixed)
    }
    
    @Test
    fun `test preprocess preserves non-tracking ampersand paths`() {
        listOf(
            "https://en.wikipedia.org/wiki/AT&T",
            "https://example.com/page&param1=value1&param2=value2",
            "https://example.com/catalog/a&b=c",
            "https://example.com/H&M/shirt",
            "https://example.com/R&D/page&x=1",
            "https://example.com/image.jpg&itok=abc123",
            "https://example.com/page%26utm_source=1",
            "https://example.com/a&utm_source=x#tab?view=1"
        ).forEach { url ->
            assertEquals(url, CleanerUtils.preprocessUrl(url))
        }
    }
    
    @Test
    fun `test dont fix URL with fragment containing ampersand`() {
        // Should not fix & in fragments
        val normalUrl = "https://example.com#section&subsection"
        val result = CleanerUtils.preprocessUrl(normalUrl)
        assertEquals(normalUrl, result)
    }
    
    @Test
    fun `test normal URL unchanged`() {
        val normalUrl = "https://example.com/page?param=value&other=test"
        val result = CleanerUtils.preprocessUrl(normalUrl)
        assertEquals(normalUrl, result)
    }
    
    @Test
    fun `test post process preserves valid query values, fragments, path ampersands and nested protocols`() {
        listOf(
            "https://example.com/search?q=why?",
            "https://example.com/page#section&",
            "https://en.wikipedia.org/wiki/AT&T",
            "https://example.com/search?q=c%23",
            "https://example.com/page?q=c#",
            "https://example.com/redirect?next=https://example.com/a",
            "https://web.archive.org/web/20260101000000/https://example.com/a",
            "https://example.com//path//to///resource"
        ).forEach { url ->
            assertEquals(url, CleanerUtils.postProcessUrl(url))
        }
    }
    
    @Test
    fun `test split URL with edge cases`() {
        // Normal URL
        val (base1, query1, fragment1) = CleanerUtils.splitUrl("https://example.com/page?param=value#section")
        assertEquals("https://example.com/page", base1)
        assertEquals("param=value", query1)
        assertEquals("#section", fragment1)
        
        // URL with tracking & and no ? is split conservatively
        val (base2, query2, fragment2) = CleanerUtils.splitUrl("https://example.com&utm_source=test")
        assertEquals("https://example.com", base2)
        assertEquals("utm_source=test", query2)
        assertEquals("", fragment2)

        // URL with non-tracking & in path stays intact
        val (base2b, query2b, fragment2b) = CleanerUtils.splitUrl("https://example.com&param=value")
        assertEquals("https://example.com&param=value", base2b)
        assertEquals("", query2b)
        assertEquals("", fragment2b)

        // Fragment before '?' does not treat fragment content as query
        val (base2c, query2c, fragment2c) = CleanerUtils.splitUrl("https://example.com/page#sec?q=1")
        assertEquals("https://example.com/page", base2c)
        assertEquals("", query2c)
        assertEquals("#sec?q=1", fragment2c)
        
        // URL with no params
        val (base3, query3, fragment3) = CleanerUtils.splitUrl("https://example.com")
        assertEquals("https://example.com", base3)
        assertEquals("", query3)
        assertEquals("", fragment3)
    }
    
    @Test
    fun `test rebuild URL`() {
        // With parameters
        val url1 = CleanerUtils.rebuildUrl("https://example.com", listOf("param1=value1", "param2=value2"), "")
        assertEquals("https://example.com?param1=value1&param2=value2", url1)
        
        // Without parameters
        val url2 = CleanerUtils.rebuildUrl("https://example.com", emptyList(), "#section")
        assertEquals("https://example.com#section", url2)
        
        // Empty parameters should not add ?
        val url3 = CleanerUtils.rebuildUrl("https://example.com", emptyList(), "")
        assertEquals("https://example.com", url3)
    }
    
    @Test
    fun `test end to end URL cleaning with edge case`() {
        val malformedUrl = "https://example.com/page&utm_source=test&important=keep&utm_campaign=remove"
        
        // Split (which includes preprocessing)
        val (base, query, fragment) = CleanerUtils.splitUrl(malformedUrl)
        
        // Filter parameters (simulating what a cleaner would do)
        val filtered = query.split('&').filter { !it.startsWith("utm_") }
        
        // Rebuild
        val cleaned = CleanerUtils.rebuildUrl(base, filtered, fragment)
        
        assertEquals("https://example.com/page?important=keep", cleaned)
    }
} 
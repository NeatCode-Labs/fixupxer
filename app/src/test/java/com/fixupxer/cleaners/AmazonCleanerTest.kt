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

import com.fixupxer.cleaners.impl.AmazonCleaner
import org.junit.Assert.*
import org.junit.Test

class AmazonCleanerTest {
    
    @Test
    fun `test Amazon cleaner matches Amazon URLs`() {
        // Should match
        assertTrue(AmazonCleaner.matches("https://www.amazon.com/dp/B00XXXXXX"))
        assertTrue(AmazonCleaner.matches("https://amazon.co.uk/product"))
        assertTrue(AmazonCleaner.matches("https://amzn.to/shortlink"))
        
        // Should not match
        assertFalse(AmazonCleaner.matches("https://google.com"))
        assertFalse(AmazonCleaner.matches("https://example.com"))
    }
    
    @Test
    fun `test Amazon cleaner extracts product ID and creates clean URL`() {
        // Product URL with tracking
        val dirtyUrl = "https://www.amazon.com/dp/B08N5WRWNW?utm_source=google&utm_medium=cpc&ref=ppx_yo2ov"
        val cleaned = AmazonCleaner.clean(dirtyUrl)
        assertEquals("https://www.amazon.com/dp/B08N5WRWNW", cleaned)
        
        // Different product URL format
        val gpUrl = "https://www.amazon.com/gp/product/B08N5WRWNW?ref=ox_sc_act_title_1&smid=ATVPDKIKX0DER"
        val cleanedGp = AmazonCleaner.clean(gpUrl)
        assertEquals("https://www.amazon.com/dp/B08N5WRWNW", cleanedGp)
    }
    
    @Test
    fun `test Amazon cleaner preserves unknown search parameters`() {
        // Search URL with tracking
        val searchUrl = "https://www.amazon.com/s?k=laptop&utm_source=google&ref=nav_logo"
        val cleaned = AmazonCleaner.clean(searchUrl)
        
        // The domain cleaner removes its known keys; the general cleaner removes UTM keys in production.
        assertTrue(cleaned.contains("k=laptop"))
        assertTrue(cleaned.contains("utm_source=google"))
        assertFalse(cleaned.contains("ref="))
    }
    
    @Test
    fun `test Amazon cleaner handles international domains`() {
        // UK Amazon
        val ukUrl = "https://www.amazon.co.uk/dp/B08N5WRWNW?tag=affiliate-20"
        val cleanedUk = AmazonCleaner.clean(ukUrl)
        assertEquals("https://www.amazon.co.uk/dp/B08N5WRWNW", cleanedUk)
        
        // German Amazon
        val deUrl = "https://www.amazon.de/dp/B08N5WRWNW?language=de_DE"
        val cleanedDe = AmazonCleaner.clean(deUrl)
        assertEquals("https://www.amazon.de/dp/B08N5WRWNW", cleanedDe)
    }

    @Test
    fun `preserves regional mobile m_amazon domains and narrows ASIN extraction to explicit product paths`() {
        assertEquals(
            "https://m.amazon.de/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://m.amazon.de/dp/B08N5WRWNW?tag=affiliate-20"),
        )
        assertEquals(
            "https://m.amazon.co.jp/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://m.amazon.co.jp/gp/product/B08N5WRWNW/ref=abc?tag=x"),
        )
        assertEquals(
            "https://www.amazon.com/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://www.amazon.com/exec/obidos/ASIN/B08N5WRWNW?tag=x"),
        )
        assertEquals(
            "https://www.amazon.com/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://www.amazon.com/Some-Product-Slug/dp/B08N5WRWNW/ref=sr_1_1?tag=x"),
        )
        assertEquals(
            "https://m.amazon.de/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://m.amazon.de/gp/aw/d/B08N5WRWNW?psc=1&tag=x"),
        )

        // Shorteners, wishlists, stores (including embedded /dp/), query strings, and overlong ASIN tokens must NOT be rewritten to /dp/
        assertEquals(
            "https://amzn.to/ABCDEF1234",
            AmazonCleaner.clean("https://amzn.to/ABCDEF1234?tag=x"),
        )
        assertEquals(
            "https://www.amazon.com/wishlist/ABCDEF1234?keep=1",
            AmazonCleaner.clean("https://www.amazon.com/wishlist/ABCDEF1234?tag=x&keep=1"),
        )
        assertEquals(
            "https://www.amazon.com/wishlist/dp/B08N5WRWNW?keep=1",
            AmazonCleaner.clean("https://www.amazon.com/wishlist/dp/B08N5WRWNW?tag=x&keep=1"),
        )
        assertEquals(
            "https://www.amazon.com/stores/ABCDEF1234?keep=1#section",
            AmazonCleaner.clean("https://www.amazon.com/stores/ABCDEF1234?tag=x&keep=1#section"),
        )
        assertEquals(
            "https://www.amazon.com/stores/example/dp/B08N5WRWNW?keep=1",
            AmazonCleaner.clean("https://www.amazon.com/stores/example/dp/B08N5WRWNW?tag=x&keep=1"),
        )
        assertEquals(
            "https://www.amazon.com/s?k=https://amazon.com/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://www.amazon.com/s?k=https://amazon.com/dp/B08N5WRWNW&tag=x"),
        )
        assertEquals(
            "https://www.amazon.com/dp/B08N5WRWNWextra?keep=1",
            AmazonCleaner.clean("https://www.amazon.com/dp/B08N5WRWNWextra?tag=x&keep=1"),
        )
    }

    @Test
    fun `canonicalizes locale-prefixed Amazon product paths while keeping non-product locale paths intact`() {
        assertEquals(
            "https://www.amazon.de/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://www.amazon.de/-/en/dp/B08N5WRWNW?tag=x"),
        )
        assertEquals(
            "https://www.amazon.de/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://www.amazon.de/-/en/Some-Product/dp/B08N5WRWNW/ref=sr_1_1?dib=abc&dib_tag=se&keywords=x&qid=1"),
        )
        assertEquals(
            "https://www.amazon.de/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://www.amazon.de/-/en/gp/product/B08N5WRWNW?tag=x"),
        )
        assertEquals(
            "https://m.amazon.de/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://m.amazon.de/-/de_DE/gp/aw/d/B08N5WRWNW?psc=1&tag=x"),
        )
        assertEquals(
            "https://www.amazon.de/dp/B08N5WRWNW",
            AmazonCleaner.clean("https://www.amazon.de/-/en-GB/exec/obidos/ASIN/B08N5WRWNW?tag=x"),
        )

        // Non-product paths with locale prefix must NOT be canonicalized to /dp/
        assertEquals(
            "https://www.amazon.de/-/en/stores/example/dp/B08N5WRWNW?keep=1",
            AmazonCleaner.clean("https://www.amazon.de/-/en/stores/example/dp/B08N5WRWNW?tag=x&keep=1"),
        )
        assertEquals(
            "https://www.amazon.de/-/en/wishlist/dp/B08N5WRWNW?keep=1",
            AmazonCleaner.clean("https://www.amazon.de/-/en/wishlist/dp/B08N5WRWNW?tag=x&keep=1"),
        )
    }
}
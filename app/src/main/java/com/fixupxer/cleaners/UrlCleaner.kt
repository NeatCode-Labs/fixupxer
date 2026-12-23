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

/**
 * Interface for modular URL cleaners.
 * Each cleaner handles specific domains or URL patterns.
 */
interface UrlCleaner {
    companion object {
        const val PRIORITY_EXTRACTION = 1
        const val PRIORITY_CONVERSION = 2
        const val PRIORITY_DOMAIN = 3
        const val PRIORITY_GENERAL = 4
    }

    /**
     * Unique identifier for this cleaner
     */
    val id: String

    /**
     * Execution order for the cleaner. Lower values execute first.
     */
    val priority: Int
        get() = PRIORITY_DOMAIN

    /**
     * Human-readable name used in processing details.
     */
    val displayName: String
        get() = id.replaceFirstChar { it.uppercaseChar() }
    
    /**
     * Category for grouping cleaners in UI
     */
    val category: CleanerCategory
        get() = CleanerCategory.OTHER
    
    /**
     * Check if this cleaner should process the given URL.
     * This should be a cheap operation (e.g., a host-boundary domain check).
     * 
     * @param url The URL to check
     * @return true if this cleaner can handle the URL
     */
    fun matches(url: String): Boolean
    
    /**
     * Clean the URL by removing tracking parameters or extracting the actual URL.
     * This should be a pure, stateless function.
     * 
     * @param url The URL to clean
     * @return The cleaned URL
     */
    fun clean(url: String): String

    /**
     * When true, subsequent cleaners in the same pass (such as general tracking removal)
     * must leave [url] untouched (e.g. an unextracted signed redirect wrapper whose
     * server-side query parameters must remain intact).
     */
    fun shouldPreserveUnchanged(url: String): Boolean = false

    /**
     * Returns true when [clean] transformed [originalUrl] into [cleanedUrl] by
     * unwrapping a redirect wrapper, even when the extracted destination shares
     * the same host (for example nested `out.reddit.com` links).
     */
    fun isRedirectExtraction(originalUrl: String, cleanedUrl: String): Boolean = false
}

/**
 * Categories for grouping cleaners
 */
enum class CleanerCategory(val displayName: String) {
    SOCIAL_MEDIA("Social Media"),
    E_COMMERCE("E-Commerce"),
    SEARCH_ENGINES("Search Engines"),
    VIDEO_PLATFORMS("Video Platforms"),
    NEWS_MEDIA("News & Media"),
    GENERAL("General"),
    OTHER("Other")
} 
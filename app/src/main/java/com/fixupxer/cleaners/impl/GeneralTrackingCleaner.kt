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


package com.fixupxer.cleaners.impl

import com.fixupxer.cleaners.CleanerCategory
import com.fixupxer.cleaners.GeneratedRulesCatalog
import com.fixupxer.cleaners.UrlCleaner
import javax.inject.Inject
import java.util.Locale

/**
 * General cleaner for removing tracking parameters from any URL
 * Used as a fallback when no domain-specific cleaner matches
 */
class GeneralTrackingCleaner @Inject constructor() : UrlCleaner {
    override val id = "general"
    override val displayName = "General Tracking"
    override val priority = UrlCleaner.PRIORITY_GENERAL
    override val category = CleanerCategory.GENERAL
    
    companion object {
        // Generated offline at build time from catalog/rules-catalog.json
        internal val COMMON_TRACKING_PARAMS: Set<String> = GeneratedRulesCatalog.generalTrackingParams
        internal val TRACKING_PREFIXES: List<String> = GeneratedRulesCatalog.generalTrackingPrefixes
        internal val STRIP_FRAGMENT_PREFIXES: List<String> = GeneratedRulesCatalog.generalStripFragmentPrefixes
    }
    
    override fun matches(url: String): Boolean {
        // Matches any URL
        return true
    }
    
    override fun clean(url: String): String {
        return try {
            val queryIndex = url.indexOf('?')
            val fragmentIndex = url.indexOf('#')
            val removeEchoboxFragment = fragmentIndex >= 0 &&
                STRIP_FRAGMENT_PREFIXES.any { prefix ->
                    url.substring(fragmentIndex + 1).startsWith(prefix)
                }
            if (queryIndex < 0 || (fragmentIndex >= 0 && fragmentIndex < queryIndex)) {
                return if (removeEchoboxFragment) url.substring(0, fragmentIndex) else url
            }

            val base = url.substring(0, queryIndex)
            val queryEnd = if (fragmentIndex >= 0) fragmentIndex else url.length
            val query = url.substring(queryIndex + 1, queryEnd)
            val rawFragment = if (fragmentIndex >= 0) url.substring(fragmentIndex) else ""
            val fragment = if (removeEchoboxFragment) "" else rawFragment

            // Preserve an explicit empty query byte-for-byte unless removing #Echobox=.
            if (query.isEmpty()) {
                return if (removeEchoboxFragment) "$base?" else url
            }

            var removedAny = false
            val kept = mutableListOf<String>()
            for (pair in query.split('&')) {
                if (pair.isEmpty()) {
                    kept += pair
                    continue
                }
                val eqIdx = pair.indexOf('=')
                val key = if (eqIdx == -1) pair else pair.substring(0, eqIdx)
                val lowercaseKey = key.lowercase(Locale.ROOT)
                val shouldRemove =
                    COMMON_TRACKING_PARAMS.contains(lowercaseKey) ||
                    TRACKING_PREFIXES.any { prefix -> lowercaseKey.startsWith(prefix) }
                if (shouldRemove) {
                    removedAny = true
                } else {
                    kept += pair
                }
            }

            if (!removedAny && !removeEchoboxFragment) return url

            val nonEmptyKept = kept.filter { it.isNotEmpty() }
            if (nonEmptyKept.isEmpty()) {
                base + fragment
            } else {
                "$base?${nonEmptyKept.joinToString("&")}$fragment"
            }
        } catch (_: Exception) {
            url
        }
    }
}

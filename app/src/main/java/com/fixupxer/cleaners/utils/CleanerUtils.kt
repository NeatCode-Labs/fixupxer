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


package com.fixupxer.cleaners.utils

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Utility functions for URL cleaners
 */
object CleanerUtils {

    private val STRICT_PAIR_KEY_REGEX = Regex("^[A-Za-z0-9._%\\-]+$")

    // Conservative tracking keys/prefixes used solely by preprocessUrl() to distinguish
    // malformed `&utm_source=...` suffixes from legitimate `&` in paths (e.g. /wiki/AT&T,
    // /catalog/a&b=c, /H&M/shirt, /img&itok=...). Deliberately excludes broad prefix `ito`.
    private val PREPROCESS_TRACKING_KEYS = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "utm_id", "utm_name", "utm_reader", "utm_brand", "utm_pubreferrer",
        "utm_swu", "utm_viz_id", "utm_referrer", "utm_social", "utm_social-type",
        "utm_source_platform", "utm_creative_format", "utm_marketing_tactic",
        "fbclid", "gclid", "dclid", "twclid", "msclkid", "yclid", "gbraid",
        "wbraid", "ko_click_id", "epik", "gclsrc", "gad_source", "gad_campaignid",
        "srsltid", "ttclid", "li_fat_id", "sccid", "rdt_cid", "ef_id", "s_kwcid",
        "igsh", "igshid", "stkn", "igsi", "ig_rid",
        "_ga", "_gl", "_hsenc", "_hsmi", "__hssc", "__hstc", "__hsfp",
        "mc_cid", "mc_eid", "_openstat", "vgo_ee", "hsctatracking",
        "_ke", "_kx", "rb_clickid", "irclickid", "irgwc", "sscid",
        "wickedid", "zanpid", "si", "spm", "trk", "trkinfo",
        "click_id", "clickid", "campaign_id", "soc_src", "soc_trk",
        "shared_by", "share_id", "share_token", "__twitter_impression", "fb_action_ids"
    )

    private val PREPROCESS_TRACKING_PREFIXES = listOf(
        "utm_", "wt.", "wt_", "pk_", "at_", "sc_", "itm_", "matomo_", "mtm_", "piwik_"
    )

    /**
     * Conservatively fix malformed `&tracking=value` links missing `?`.
     *
     * Rewrites the first `&` to `?` ONLY when:
     * (a) `?` is absent anywhere in the URL,
     * (b) `&` is after `://` and before `#`,
     * (c) the remaining segment up to `#` consists strictly of `key=value` pairs with no `/`, and
     * (d) at least one decoded key belongs to the conservative tracking set.
     */
    fun preprocessUrl(url: String): String {
        if ('?' in url) return url
        val fragmentIndex = url.indexOf('#')
        val beforeFrag = if (fragmentIndex >= 0) url.substring(0, fragmentIndex) else url
        if ('&' !in beforeFrag) return url

        val schemeIdx = beforeFrag.indexOf("://")
        if (schemeIdx < 0) return url
        val firstAmp = beforeFrag.indexOf('&')
        if (firstAmp <= schemeIdx + 3) return url

        val tail = beforeFrag.substring(firstAmp + 1)
        if (tail.isEmpty() || '/' in tail) return url

        var hasKnownTracking = false
        for (pair in tail.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (pair.isEmpty() || eqIdx <= 0) return url
            val rawKey = pair.substring(0, eqIdx)
            if (!STRICT_PAIR_KEY_REGEX.matches(rawKey)) return url
            val keyLower = decodeKeyOnce(rawKey).lowercase(Locale.ROOT)
            if (
                keyLower in PREPROCESS_TRACKING_KEYS ||
                PREPROCESS_TRACKING_PREFIXES.any { keyLower.startsWith(it) }
            ) {
                hasKnownTracking = true
            }
        }
        if (!hasKnownTracking) return url
        return url.substring(0, firstAmp) + '?' + url.substring(firstAmp + 1)
    }

    /**
     * Non-destructive post-processing hook.
     *
     * Preserves RFC 3986 components intact: query values ending in `?`, fragments ending in `&`,
     * empty fragments (`#`, RFC 3986 §3.5), percent-encoded `%23`, path `&`, and nested `https://`
     * in paths or query values (e.g. Wayback Machine or redirect targets).
     */
    fun postProcessUrl(url: String): String = url

    /**
     * Split URL into base, query, and fragment parts
     * Handles edge cases like missing ? before tracking parameters and `#` before `?`.
     *
     * @param url The URL to split
     * @return Triple of (base, query, fragment)
     */
    fun splitUrl(url: String): Triple<String, String, String> {
        val fixedUrl = preprocessUrl(url)

        val fragmentStart = fixedUrl.indexOf('#')
        val queryStart = fixedUrl.indexOf('?')
        if (queryStart == -1 || (fragmentStart >= 0 && fragmentStart < queryStart)) {
            return if (fragmentStart == -1) {
                Triple(fixedUrl, "", "")
            } else {
                Triple(
                    fixedUrl.substring(0, fragmentStart),
                    "",
                    fixedUrl.substring(fragmentStart)
                )
            }
        }

        val base = fixedUrl.substring(0, queryStart)
        val queryEnd = if (fragmentStart >= 0) fragmentStart else fixedUrl.length
        val query = fixedUrl.substring(queryStart + 1, queryEnd)
        val fragment = if (fragmentStart >= 0) fixedUrl.substring(fragmentStart) else ""

        return Triple(base, query, fragment)
    }

    /**
     * Rebuild URL from base, filtered parameters, and fragment without corrupting components.
     */
    fun rebuildUrl(base: String, parameters: List<String>, fragment: String): String {
        val nonEmpty = parameters.filter { it.isNotEmpty() }
        return if (nonEmpty.isEmpty()) {
            base + fragment
        } else {
            "$base?${nonEmpty.joinToString("&")}$fragment"
        }
    }

    private fun decodeKeyOnce(rawKey: String): String {
        if ('%' !in rawKey) return rawKey
        return runCatching {
            val bytes = ByteArrayOutputStream(rawKey.length)
            var i = 0
            while (i < rawKey.length) {
                if (rawKey[i] == '%' && i + 2 < rawKey.length) {
                    val b = rawKey.substring(i + 1, i + 3).toIntOrNull(16)
                        ?: return rawKey
                    bytes.write(b)
                    i += 3
                } else {
                    if (rawKey[i] == '%') return rawKey
                    bytes.write(rawKey[i].code)
                    i++
                }
            }
            bytes.toByteArray().toString(StandardCharsets.UTF_8)
        }.getOrDefault(rawKey)
    }
} 
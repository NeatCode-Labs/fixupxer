// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * FixupXer - URL Enhancer
 * Copyright (C) 2020-2026  NeatCode Labs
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

import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.rules.RuleRedirectCodec
import java.util.Locale

/**
 * Shared strict redirect wrapper validation and single-pass extraction helper used by
 * [GoogleSearchCleaner] and [RedditCleaner] (`out.reddit.com`).
 *
 * Guarantees:
 * - Wrapper must use HTTP(S), an exact allowed host (no lookalikes/subdomains),
 *   default port only, and no userinfo.
 * - Query keys and values are strictly percent-decoded ONCE without turning '+' into space,
 *   preserving full Unicode code points (including surrogate pairs) and rejecting malformed escapes.
 * - Duplicate destination keys and conflicting or unsafe URI targets remain wrapped.
 * - Extracted target must be a structurally valid HTTP(S) URL with a dotted host,
 *   no userinfo (checked structurally on [UrlNormalizer] authority), valid port,
 *   no control/whitespace/backslash chars, and valid percent escapes.
 */
internal object StrictRedirectExtractor {
    private val targetNormalizer = UrlNormalizer()
    private val competingUriPrefix = Regex("^(?:[A-Za-z][A-Za-z0-9+.-]*:|//)")

    fun isValidWrapperAuthority(url: String, allowedExactHosts: Set<String>): Boolean {
        if (hasForbiddenUrlChar(url) || !hasValidPercentEscapes(url)) return false
        val normalized = runCatching { targetNormalizer.normalize(url) }.getOrNull() ?: return false
        val defaultPort = when (normalized.scheme) {
            "http" -> 80
            "https" -> 443
            else -> return false
        }
        if (normalized.userInfo != null || '@' in normalized.rawAuthority) return false
        val host = normalized.asciiHost
        if (host !in allowedExactHosts) return false
        val port = normalized.port
        if (port != null && port != defaultPort) return false

        val rawAuthority = normalized.rawAuthority.lowercase(Locale.ROOT)
        return rawAuthority == host || rawAuthority == "$host:$defaultPort"
    }

    fun rawPath(url: String): String {
        val authorityStart = url.indexOf("://").let { if (it >= 0) it + 3 else 0 }
        val pathStart = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        if (pathStart < 0 || url[pathStart] != '/') return ""
        val pathEnd = url.indexOfAny(charArrayOf('?', '#'), pathStart)
            .let { if (it >= 0) it else url.length }
        return url.substring(pathStart, pathEnd)
    }

    fun rawQuery(url: String): String? {
        val queryStart = url.indexOf('?')
        val fragmentStart = url.indexOf('#')
        if (queryStart < 0 || (fragmentStart >= 0 && fragmentStart < queryStart)) return null
        return url.substring(queryStart + 1, if (fragmentStart >= 0) fragmentStart else url.length)
    }

    /**
     * Extracts a single unambiguous HTTP(S) redirect target from [paramNames].
     *
     * - Any duplicate occurrence of the same key in [paramNames] stays wrapped.
     * - Across distinct keys (e.g. Google's `q=&url=<target>` or `q=search+term&url=<target>`),
     *   empty values and plain non-URI search text are ignored while valid HTTP(S) targets are
     *   counted and any unsafe/malformed URI-like candidate fails closed.
     * - Only an unambiguous single valid HTTP(S) target is returned.
     */
    fun extractUnambiguousTarget(url: String, paramNames: Set<String>): String? {
        val query = rawQuery(url) ?: return null
        val seenKeys = mutableSetOf<String>()
        val validTargets = mutableListOf<String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            val rawKey = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            val decodedKey = strictPercentDecode(rawKey) ?: return null
            if (decodedKey !in paramNames) continue
            // Duplicate occurrences of the same destination key must always stay wrapped.
            if (!seenKeys.add(decodedKey)) return null
            if (eqIdx < 0) continue
            val rawValue = pair.substring(eqIdx + 1)
            if (rawValue.isEmpty()) continue
            val decodedValue = strictPercentDecode(rawValue) ?: return null
            if (isValidRedirectTarget(decodedValue)) {
                validTargets += decodedValue
            } else if (competingUriPrefix.containsMatchIn(decodedValue.trimStart())) {
                return null
            }
        }
        return validTargets.singleOrNull()
    }

    /**
     * Returns true when a `/url` wrapper carries a server-side signature (`usg`) or a
     * destination-like parameter (URI prefix, duplicate key, or malformed escape) so failed
     * extraction leaves the wrapper untouched instead of stripping its signature/parameters.
     */
    fun hasRedirectCandidateOrSignature(url: String, paramNames: Set<String>): Boolean {
        val query = rawQuery(url) ?: return false
        val seenKeys = mutableSetOf<String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            val rawKey = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            val decodedKey = strictPercentDecode(rawKey) ?: return true
            if (decodedKey == "usg") return true
            if (decodedKey !in paramNames) continue
            if (!seenKeys.add(decodedKey)) return true
            if (eqIdx < 0) continue
            val rawValue = pair.substring(eqIdx + 1)
            if (rawValue.isEmpty()) continue
            val decodedValue = strictPercentDecode(rawValue) ?: return true
            if (competingUriPrefix.containsMatchIn(decodedValue.trimStart())) return true
        }
        return false
    }

    fun isValidRedirectTarget(target: String): Boolean {
        if (target.isEmpty() || target != target.trim()) return false
        if (hasForbiddenUrlChar(target) || !hasValidPercentEscapes(target)) return false
        if (!target.startsWith("http://", ignoreCase = true) &&
            !target.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        val normalized = runCatching { targetNormalizer.normalize(target) }.getOrNull() ?: return false
        if (normalized.userInfo != null || '@' in normalized.rawAuthority) return false
        val host = normalized.asciiHost
        if (!host.contains('.')) return false
        val labels = host.split('.')
        if (labels.any { it.isEmpty() || it.startsWith('-') || it.endsWith('-') }) return false
        return true
    }

    fun strictPercentDecode(value: String): String? =
        RuleRedirectCodec.strictPercentDecode(value)

    private fun hasForbiddenUrlChar(value: String): Boolean =
        value.any { ch ->
            val code = ch.code
            code <= 0x20 ||
                code == 0x7F ||
                code in 0x80..0x9F ||
                ch == '\\' ||
                ch.isWhitespace() ||
                Character.isSpaceChar(ch)
        }

    private fun hasValidPercentEscapes(value: String): Boolean =
        RuleRedirectCodec.hasValidPercentEscapes(value)
}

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


package com.fixupxer.utils

import com.fixupxer.UrlProcessor
import com.fixupxer.processing.UrlNormalizer
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import timber.log.Timber

object InputValidator {
    
    // A single, whitespace-free http(s) URL. Redirect wrappers legitimately
    // carry a nested destination URL in their query string — Gmail/Google
    // (google.com/url?q=), Reddit (out.reddit.com/…?url=), Facebook
    // (l.facebook.com/l.php?u=), LinkedIn, YouTube, newsletters, … — so a second
    // "https://" inside the query is expected and does NOT mean the user pasted
    // multiple URLs. A per-service allow-list was the root cause of Gmail-only
    // coverage; this pattern is host-agnostic. Genuine multi-URL pastes are
    // whitespace-separated (this fails on them); glued host names still live in
    // the authority+path, which the multiple-URL check keeps probing.
    private val SINGLE_URL_TOKEN = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
    private val URL_TOKEN = Regex("(?:https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
    // Strictly anchored Wayback Machine archive prefix within a single non-whitespace token.
    private val WAYBACK_ARCHIVE_TOKEN = Regex(
        "^https?://web\\.archive\\.org/web/(?:\\d{1,14}(?:[a-z_]{1,4})?|\\*)/(https?://\\S+)$",
        RegexOption.IGNORE_CASE
    )
    private val SCHEME_PREFIX_PATTERN = Regex("^https?://", RegexOption.IGNORE_CASE)
    
    // Compile shared patterns once; validation also runs on cold, slow devices.
    private val PROTOCOL_PATTERN = Regex("https?://|ftp://|file://|mailto:", RegexOption.IGNORE_CASE)
    private val WWW_PATTERN = Regex("www\\.", RegexOption.IGNORE_CASE)
    private val DOMAIN_PATTERN = Regex("([a-z0-9]([a-z0-9\\-]*[a-z0-9])?\\.)+[a-z]{2,}", RegexOption.IGNORE_CASE)
    private val DOMAIN_WITH_PATH_PATTERN = Regex(
        "(?:^|[\\s(\\[<{\"'«“‘,:;])([a-z0-9](?:[a-z0-9\\-]*[a-z0-9])?\\.)+[a-z]{2,}(?::\\d{1,5}(?:/\\S*|\\?[^\\s)\\]}>\"'»”’?!.,;:]\\S*|#[.,;:]*[^\\s)\\]}>\"'»”’.,;:]\\S*)?|/\\S*|\\?[^\\s)\\]}>\"'»”’?!.,;:]\\S*|#[.,;:]*[^\\s)\\]}>\"'»”’.,;:]\\S*)",
        RegexOption.IGNORE_CASE,
    )
    private val TLD_GLUE_PATTERN = Regex("\\.(com|net|org|gov|edu|co|io|info)([a-z0-9-]+)\\.(com|net|org|gov|edu|co|io|info)", RegexOption.IGNORE_CASE)
    private val CONTROL_CHARS_PATTERN = Regex("[\\u0000-\\u001F]")
    private val ZERO_WIDTH_PATTERN = Regex("[\\u200B\\uFEFF\\u2060\\u200C\\u200D]")
    private val HTTP_SCHEME_SEP_PATTERN = Regex("https?://", RegexOption.IGNORE_CASE)
    private val BROKEN_HTTP_SCHEME_SEP_PATTERN =
        Regex(
            "(?i)https?:(?:/+[\\u0000-\\u001F\\u007F-\\u009F][\\u0000-\\u001F\\u007F-\\u009F/]*|[\\u0000-\\u001F\\u007F-\\u009F]+[\\u0000-\\u001F\\u007F-\\u009F/]*/+)"
        )
    private val COMBINING_MARKS_PATTERN = Regex("\\p{M}")
    private val DOT_SEGMENT_PATTERN = Regex("(?:\\.|%2e){1,2}", RegexOption.IGNORE_CASE)
    
    /** Why [validate] rejected the input — lets the UI show an accurate message. */
    enum class InvalidReason { MULTIPLE_URLS, OTHER }

    sealed class ValidationResult {
        data class Valid(val value: String) : ValidationResult()
        data class Invalid(val reason: InvalidReason) : ValidationResult()
    }

    /**
     * Comprehensive input validation and sanitization
     * @param input Raw input string
     * @return Sanitized and validated input, or null if invalid
     */
    suspend fun validateAndSanitizeInput(input: String): String? =
        (validate(input) as? ValidationResult.Valid)?.value

    /** Returns whether [value] is a single, whitespace-free HTTP(S) URL token. */
    fun isSingleUrlToken(value: String): Boolean = SINGLE_URL_TOKEN.matches(value)

    /**
     * Same checks as [validateAndSanitizeInput], but reports WHY the input was
     * rejected so callers can distinguish a genuine multi-URL paste from other
     * failures (too long, unsafe URL components, control characters, timeout).
     */
    suspend fun validate(input: String): ValidationResult {
        return try {
            // Deterministic length & linear-scan bounds replace flaky wall-clock timers.
            if (!validateInputLength(input)) {
                Timber.w("Input too long: ${input.length} characters")
                return ValidationResult.Invalid(InvalidReason.OTHER)
            }

            // Keep URL components and percent escapes intact. Decoding before
            // finding their boundaries would turn encoded data into delimiters.
            val sanitized = sanitizeInput(input)

            if (hasMultipleUrls(sanitized)) {
                Timber.w("Multiple URLs detected in input")
                return ValidationResult.Invalid(InvalidReason.MULTIPLE_URLS)
            }

            // Reject forbidden C0/DEL/C1 controls and embedded whitespace in raw
            // scheme or authority so sanitizeInput() cannot silently turn them into
            // a valid-looking single host.
            if (hasForbiddenRawSchemeOrAuthorityChars(input)) {
                Timber.w("Forbidden raw character in URL scheme or authority")
                return ValidationResult.Invalid(InvalidReason.OTHER)
            }

            if (hasUnsafeUrlComponents(sanitized)) {
                Timber.w("Unsafe or malformed URL component detected in input")
                return ValidationResult.Invalid(InvalidReason.OTHER)
            }

            ValidationResult.Valid(sanitized)
        } catch (e: Exception) {
            Timber.e("Error during input validation (${e.javaClass.simpleName})")
            ValidationResult.Invalid(InvalidReason.OTHER)
        }
    }

    private fun isForbiddenRawControl(c: Char): Boolean {
        val code = c.code
        return code in 0x00..0x1F || code == 0x7F || code in 0x80..0x9F
    }

    private fun isNonWhitespaceControl(c: Char): Boolean =
        isForbiddenRawControl(c) && c != '\t' && c != '\r' && c != '\n'

    /**
     * Rejects raw C0/DEL/C1 control characters and broken whitespace inside a URL's
     * scheme or authority before [sanitizeInput] can silently strip them into a
     * valid-looking host. Legitimate prose whitespace, query spaces, and zero-width
     * sanitization are preserved.
     */
    private fun hasForbiddenRawSchemeOrAuthorityChars(raw: String): Boolean {
        val trimmed = raw.replace(ZERO_WIDTH_PATTERN, "").trim()
        if (trimmed.isEmpty()) return false
        if (BROKEN_HTTP_SCHEME_SEP_PATTERN.containsMatchIn(trimmed)) return true
        // Stripping non-whitespace controls must never synthesize a new http(s):// separator
        // (e.g. "Open ht\u007Ftps:/\u007F/example.com/a").
        val withoutControls = trimmed.filterNot(::isNonWhitespaceControl)
        if (HTTP_SCHEME_SEP_PATTERN.findAll(withoutControls).count() >
            HTTP_SCHEME_SEP_PATTERN.findAll(trimmed).count()
        ) {
            return true
        }

        val sepIndices = buildList {
            var idx = trimmed.indexOf("://")
            while (idx >= 0) {
                add(idx)
                idx = trimmed.indexOf("://", idx + 3)
            }
        }
        if (sepIndices.isNotEmpty()) {
            var firstOuterQueryOrFrag = -1
            for (sep in sepIndices) {
                // Extract the trailing ASCII letters (plus non-whitespace controls)
                // immediately before "://" on the zero-width-stripped string, so
                // "Link:https://", "Linkhttps://", "(https://", "ht\u200Btps://",
                // "https:/\u200B/", and "?q=https://" all resolve to HTTP(S).
                var schemeStart = sep
                while (schemeStart > 0) {
                    val ch = trimmed[schemeStart - 1]
                    if (ch in 'A'..'Z' || ch in 'a'..'z' || isNonWhitespaceControl(ch)) {
                        schemeStart--
                    } else {
                        break
                    }
                }
                val rawScheme = trimmed.substring(schemeStart, sep)
                val schemeWithoutControls = rawScheme.filterNot(::isForbiddenRawControl)
                val isHttpScheme = schemeWithoutControls.endsWith("http", ignoreCase = true) ||
                    schemeWithoutControls.endsWith("https", ignoreCase = true)

                val isSplitHttpScheme = if (!isHttpScheme && schemeStart > 0 && trimmed[schemeStart - 1].isWhitespace()) {
                    var prevEnd = schemeStart - 1
                    while (prevEnd > 0 && trimmed[prevEnd - 1].isWhitespace()) prevEnd--
                    var prevStart = prevEnd
                    while (prevStart > 0 && trimmed[prevStart - 1].let { it in 'A'..'Z' || it in 'a'..'z' }) {
                        prevStart--
                    }
                    val prevToken = trimmed.substring(prevStart, prevEnd)
                    val joinedScheme = (prevToken + schemeWithoutControls).lowercase(Locale.ROOT)
                    joinedScheme == "http" || joinedScheme == "https"
                } else {
                    false
                }

                if (isSplitHttpScheme) return true
                if (!isHttpScheme) continue
                if (rawScheme.any(::isForbiddenRawControl)) return true

                val insideEarlierQueryOrFrag = firstOuterQueryOrFrag >= 0 && sep > firstOuterQueryOrFrag
                val authStart = sep + 3
                var authEnd = authStart
                while (authEnd < trimmed.length) {
                    val c = trimmed[authEnd]
                    if (c == '/' || c == '?' || c == '#' ||
                        (insideEarlierQueryOrFrag && c == '&') ||
                        c == ' ' || c == '\t' || c == '\r' || c == '\n'
                    ) {
                        break
                    }
                    if (isForbiddenRawControl(c)) return true
                    authEnd++
                }
                val rawAuth = trimmed.substring(authStart, authEnd)
                if (!insideEarlierQueryOrFrag &&
                    authEnd < trimmed.length &&
                    (trimmed[authEnd] == ' ' || trimmed[authEnd] == '\t' || trimmed[authEnd] == '\r' || trimmed[authEnd] == '\n')
                ) {
                    val normalizedAuth = UrlProcessor.trimSurroundingProsePunctuation(rawAuth)
                    val isCompleteAuthority = normalizedAuth.isNotEmpty() &&
                        UrlNormalizer.extractAsciiHost("https://$normalizedAuth") != null &&
                        (normalizedAuth.startsWith("[") || '.' in normalizedAuth)
                    if (!isCompleteAuthority) return true
                    var nextNonSpace = authEnd
                    while (nextNonSpace < trimmed.length && trimmed[nextNonSpace].isWhitespace()) {
                        nextNonSpace++
                    }
                    if (nextNonSpace < trimmed.length) {
                        val nextChar = trimmed[nextNonSpace]
                        val nextNext = trimmed.getOrNull(nextNonSpace + 1)
                        val continuesPort = (nextChar == ':' && nextNext != null && nextNext in '0'..'9') ||
                            (rawAuth.endsWith(':') && nextChar in '0'..'9')
                        val continuesDomain = nextChar == '.' && nextNext != null &&
                            (nextNext.isLetterOrDigit() || nextNext == '-')
                        if (continuesPort || continuesDomain) {
                            return true
                        }
                    }
                } else if (!insideEarlierQueryOrFrag && authEnd < trimmed.length && firstOuterQueryOrFrag < 0) {
                    val qOrFrag = trimmed.indexOfAny(charArrayOf('?', '#'), authEnd)
                    if (qOrFrag >= 0) {
                        firstOuterQueryOrFrag = qOrFrag
                    }
                }
            }
            return false
        }

        // Scheme-less inputs: inspect the ENTIRE authority prefix of any standalone token
        // or domain-like token from its own start index (internal "www." must never skip
        // preceding control characters like "exa\u007Fmple.www.test").
        val tokens = trimmed.split(Regex("[ \\t\\r\\n]+")).filter { it.isNotEmpty() }
        if (tokens.size == 1) {
            return authorityPrefixHasForbiddenControl(tokens.single())
        }
        return tokens.any { token ->
            val beforeBoundary = token.substringBefore('/').substringBefore('?').substringBefore('#')
            val cleaned = beforeBoundary.filterNot(::isForbiddenRawControl)
            ('.' in cleaned || cleaned.startsWith("www.", ignoreCase = true)) &&
                authorityPrefixHasForbiddenControl(token)
        }
    }

    private fun authorityPrefixHasForbiddenControl(token: String): Boolean {
        for (c in token) {
            if (c == '/' || c == '?' || c == '#') break
            if (isForbiddenRawControl(c)) return true
        }
        return false
    }

    /**
     * Sanitize input by removing problematic characters and normalizing
     */
    private fun sanitizeInput(input: String): String {
        return input
            .trim() // Remove leading/trailing whitespace
            .replace(Regex("\\s+"), " ") // Normalize multiple spaces to single
            .replace(ZERO_WIDTH_PATTERN, "") // Remove zero-width characters
            .replace(Regex("[\\u0000-\\u001F\\u007F-\\u009F]"), "") // Remove control characters
    }
    
    /**
     * Inspect each URL without decoding delimiters or normalizing the returned
     * value. Prose around a URL is allowed; downstream extraction owns it.
     */
    private fun hasUnsafeUrlComponents(input: String): Boolean {
        val rawMatches = URL_TOKEN.findAll(input).toList()
        val hasProse = rawMatches.size == 1 && rawMatches.single().range != input.indices
        val tokens = rawMatches.map { match ->
            val raw = match.value
            if (hasProse || (raw.endsWith(">") && match.range.first > 0 && input[match.range.first - 1] == '<')) {
                UrlProcessor.trimSurroundingProsePunctuation(raw)
            } else {
                raw
            }
        }
        // Plain domains without a scheme are also accepted by UrlProcessor.
        val candidates = if (tokens.isEmpty() && input.isNotBlank() && input.none { it.isWhitespace() }) {
            listOf(input)
        } else {
            tokens
        }
        return candidates.any { token ->
            val url = if (token.startsWith("http://", true) || token.startsWith("https://", true)) {
                token
            } else {
                "https://$token"
            }
            if (isUnsafeUriComponent(url)) return@any true
            val waybackMatch = WAYBACK_ARCHIVE_TOKEN.matchEntire(url)
            if (waybackMatch != null && isUnsafeUriComponent(waybackMatch.groupValues[1])) {
                return@any true
            }
            false
        }
    }

    private fun isUnsafeUriComponent(url: String): Boolean {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return true // Includes incomplete/non-hex percent escapes.
        }
        val authority = uri.rawAuthority ?: return true
        val hostAndPort = authority.substringAfterLast('@')
        // Keep host spoofing checks in the authority. Encoded host characters
        // must not hide separators; ordinary Unicode/IDN labels are preserved.
        if ('%' in hostAndPort || COMBINING_MARKS_PATTERN.containsMatchIn(hostAndPort)) {
            return true
        }
        // Decode components only for control-character inspection, never for
        // URL boundaries, multi-URL detection or the value returned to callers.
        if (listOf(uri.authority, uri.path, uri.query, uri.fragment).any {
                it != null && CONTROL_CHARS_PATTERN.containsMatchIn(it)
            }) {
            return true
        }
        // An encoded filename dot is data. Preserve the existing rejection of
        // encoded dot segments, matching only real '/' path boundaries. Query,
        // fragment and encoded slashes are not filesystem/path separators.
        return uri.rawPath.orEmpty().split('/').any { segment ->
            '%' in segment && DOT_SEGMENT_PATTERN.matches(segment)
        }
    }
    
    /**
     * Check if input length is within acceptable limits
     */
    private fun validateInputLength(input: String): Boolean {
        return input.length <= Constants.MAX_INPUT_LENGTH
    }
    
    /**
     * Deterministic multiple-URL and glued-authority detection bounded by MAX_INPUT_LENGTH.
     *
     * Supports:
     * - Nested redirect destinations inside a URL's query/fragment (both standalone and in prose)
     * - Narrow anchored Wayback Machine archive prefix (`web.archive.org/web/<ts_or_*>/https?://...`)
     * - Scoping TLD-glue and dot-count heuristics strictly to the authority (never path segments)
     */
    private fun hasMultipleUrls(sanitized: String): Boolean {
        val tokenMatches = URL_TOKEN.findAll(sanitized).toList()
        if (tokenMatches.size > 32) return true

        val probeBuilder = StringBuilder(sanitized.length)
        val authorities = mutableListOf<String>()
        var cursor = 0

        for (match in tokenMatches) {
            if (match.range.first > cursor) {
                probeBuilder.append(sanitized, cursor, match.range.first)
            }
            val rawToken = match.value
            val candidateToken = if (tokenMatches.size == 1 && match.range != sanitized.indices) {
                UrlProcessor.trimSurroundingProsePunctuation(rawToken)
            } else {
                rawToken
            }
            val waybackMatch = WAYBACK_ARCHIVE_TOKEN.matchEntire(candidateToken)
            val probedToken = if (waybackMatch != null && isCleanWaybackInnerTarget(waybackMatch.groupValues[1])) {
                authorities += "web.archive.org"
                "https://web.archive.org/web/"
            } else {
                val head = candidateToken.substringBefore('?').substringBefore('#')
                val authority = extractAuthorityHost(head)
                if (authority.isNotEmpty()) authorities += authority
                head
            }
            probeBuilder.append(probedToken)
            cursor = match.range.last + 1
        }
        if (cursor < sanitized.length) {
            probeBuilder.append(sanitized, cursor, sanitized.length)
        }

        val probe = probeBuilder.toString()
        val protocolCount = PROTOCOL_PATTERN.findAll(probe).count()
        val wwwCount = WWW_PATTERN.findAll(probe).count()
        if (protocolCount > 1 || wwwCount > 1) return true

        if (authorities.isNotEmpty()) {
            for (authority in authorities) {
                if (TLD_GLUE_PATTERN.containsMatchIn(authority)) return true
                if (authority.count { it == '.' } > 5) return true
                if (DOMAIN_PATTERN.findAll(authority).count() > 1) return true
            }
            if (authorities.size > 1) return true
            val singleTokenHasScheme = tokenMatches.size == 1 &&
                SCHEME_PREFIX_PATTERN.containsMatchIn(tokenMatches.single().value)
            val proseOnly = buildString {
                var pos = 0
                for (match in tokenMatches) {
                    if (match.range.first > pos) append(sanitized, pos, match.range.first)
                    append(' ')
                    pos = match.range.last + 1
                }
                if (pos < sanitized.length) append(sanitized, pos, sanitized.length)
            }
            if (singleTokenHasScheme) {
                if (DOMAIN_WITH_PATH_PATTERN.containsMatchIn(proseOnly)) return true
            } else if (DOMAIN_PATTERN.containsMatchIn(proseOnly)) {
                return true
            }
            return false
        }

        val mainPart = probe.substringBefore('?').substringBefore('#')
        val authority = extractAuthorityHost(mainPart)
        val domainsMatches = DOMAIN_PATTERN.findAll(mainPart).count()
        val domainDots = authority.count { it == '.' }
        val hasTldGlue = TLD_GLUE_PATTERN.containsMatchIn(authority)
        return domainsMatches > 1 || domainDots > 5 || hasTldGlue
    }

    private fun isCleanWaybackInnerTarget(innerUrl: String): Boolean {
        val innerHead = innerUrl.substringBefore('?').substringBefore('#')
        if (PROTOCOL_PATTERN.findAll(innerHead).count() != 1) return false
        if (WWW_PATTERN.findAll(innerHead).count() > 1) return false
        val innerAuthority = extractAuthorityHost(innerHead)
        if (innerAuthority.isEmpty() || !innerAuthority.contains('.')) return false
        if (TLD_GLUE_PATTERN.containsMatchIn(innerAuthority)) return false
        if (innerAuthority.count { it == '.' } > 5) return false
        if (DOMAIN_PATTERN.findAll(innerAuthority).count() > 1) return false
        return true
    }

    private fun extractAuthorityHost(urlHead: String): String {
        val withoutScheme = SCHEME_PREFIX_PATTERN.replaceFirst(urlHead, "")
        val rawAuthority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = rawAuthority.substringAfterLast('@')
        if (hostPort.isEmpty()) return ""
        if (hostPort.startsWith('[')) {
            val close = hostPort.indexOf(']')
            return if (close > 1) hostPort.substring(1, close) else hostPort
        }
        return UrlNormalizer.extractAsciiHost("https://$rawAuthority")
            ?: hostPort.substringBefore(':')
    }
}

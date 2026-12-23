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

import com.fixupxer.utils.Constants
import java.net.IDN
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class NormalizedUrl(
    val comparisonUrl: String,
    val scheme: String,
    val rawAuthority: String,
    val userInfo: String?,
    val asciiHost: String,
    val port: Int?,
    val rawPath: String,
    val rawQuery: String?,
    val rawFragment: String?
) {
    val cycleKey: String
        get() = buildString {
            append(scheme)
            append("://")
            if (asciiHost.contains(':')) {
                append('[').append(asciiHost).append(']')
            } else {
                append(asciiHost)
            }
            if (port != null) append(":$port")
            append(rawPath)
            if (rawQuery != null) append('?').append(rawQuery)
            if (rawFragment != null) append('#').append(rawFragment)
        }
}

/**
 * Structural HTTP(S) parser that never decodes path, query, or fragment and
 * never triggers network/DNS resolution.
 */
@Singleton
class UrlNormalizer @Inject constructor() {
    fun normalize(input: String): NormalizedUrl {
        val value = input.trim().removePrefix("@")
        require(value.length <= Constants.MAX_URL_LENGTH) { "URL is too long" }
        require(value.none(::isForbiddenUrlChar)) {
            "URL contains invalid characters"
        }

        val schemeEnd = value.indexOf("://")
        require(schemeEnd > 0) { "URL must be absolute" }
        val rawScheme = value.substring(0, schemeEnd)
        require(rawScheme.none(::isForbiddenSchemeOrAuthorityChar)) {
            "URL scheme contains invalid characters"
        }
        val scheme = rawScheme.lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") { "Only HTTP(S) URLs are supported" }

        val authorityStart = schemeEnd + 3
        val authorityEnd = value.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
            .let { if (it == -1) value.length else it }
        val authority = value.substring(authorityStart, authorityEnd)
        val parsedAuthority = parseAuthority(authority)

        val fragmentIndex = value.indexOf('#', authorityEnd)
        val queryIndex = value.indexOf('?', authorityEnd)
            .takeIf { it >= 0 && (fragmentIndex < 0 || it < fragmentIndex) } ?: -1
        val pathEnd = listOf(queryIndex, fragmentIndex).filter { it >= 0 }.minOrNull() ?: value.length
        val rawPath = value.substring(authorityEnd, pathEnd)
        val rawQuery = if (queryIndex >= 0) {
            value.substring(queryIndex + 1, if (fragmentIndex >= 0) fragmentIndex else value.length)
        } else {
            null
        }
        val rawFragment = if (fragmentIndex >= 0) value.substring(fragmentIndex + 1) else null

        return NormalizedUrl(
            comparisonUrl = value,
            scheme = scheme,
            rawAuthority = authority,
            userInfo = parsedAuthority.userInfo,
            asciiHost = parsedAuthority.asciiHost,
            port = parsedAuthority.port,
            rawPath = rawPath,
            rawQuery = rawQuery,
            rawFragment = rawFragment
        )
    }

    fun isValidHttpUrl(value: String): Boolean = runCatching { normalize(value) }.isSuccess

    companion object {
        private data class ParsedAuthority(
            val userInfo: String?,
            val asciiHost: String,
            val port: Int?
        )

        /**
         * Extract an ASCII hostname without decoding URL components or performing DNS.
         *
         * Uses the same strict local authority parser as [normalize], while deliberately
         * accepting scheme-less authorities for lightweight domain checks and rejecting
         * explicit non-HTTP(S) schemes.
         */
        fun extractAsciiHost(url: String): String? = runCatching {
            val value = url.trim()
            if (value.isBlank()) return@runCatching null

            val schemeEnd = value.indexOf("://")
            val authorityStart = if (schemeEnd >= 0) {
                val rawScheme = value.substring(0, schemeEnd)
                if (rawScheme.isEmpty() || rawScheme.any(::isForbiddenSchemeOrAuthorityChar)) {
                    return@runCatching null
                }
                if (!rawScheme.equals("http", ignoreCase = true) &&
                    !rawScheme.equals("https", ignoreCase = true)
                ) {
                    return@runCatching null
                }
                schemeEnd + 3
            } else {
                0
            }
            val authorityEnd = value.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
                .let { if (it == -1) value.length else it }
            val authority = value.substring(authorityStart, authorityEnd)
            parseAuthority(authority).asciiHost
        }.getOrNull()

        fun hostMatchesDomain(host: String?, domain: String): Boolean {
            val normalizedDomain = domain.trim().lowercase(Locale.ROOT).removePrefix(".")
            return host != null &&
                normalizedDomain.isNotBlank() &&
                (host == normalizedDomain || host.endsWith(".$normalizedDomain"))
        }

        fun urlMatchesDomain(url: String, domain: String): Boolean =
            hostMatchesDomain(extractAsciiHost(url), domain)

        fun urlMatchesAnyDomain(url: String, domains: Collection<String>): Boolean {
            val host = extractAsciiHost(url)
            return domains.any { hostMatchesDomain(host, it) }
        }

        private fun isForbiddenUrlChar(c: Char): Boolean {
            val code = c.code
            return c == '\\' || code in 0x00..0x1F || code in 0x7F..0x9F
        }

        private fun isForbiddenSchemeOrAuthorityChar(c: Char): Boolean =
            isForbiddenUrlChar(c) || c.isWhitespace()

        private fun parseAuthority(authority: String): ParsedAuthority {
            require(authority.isNotEmpty()) { "URL host is required" }
            require(authority.none(::isForbiddenSchemeOrAuthorityChar)) {
                "URL authority contains invalid characters"
            }

            val at = authority.lastIndexOf('@')
            val userInfo = authority.takeIf { at >= 0 }?.substring(0, at)
            val hostPort = authority.substring(at + 1)
            require(hostPort.isNotEmpty()) { "URL host is required" }

            if (hostPort.startsWith('[')) {
                val close = hostPort.indexOf(']')
                require(close > 1) { "Invalid IPv6 host" }
                val literal = hostPort.substring(1, close)
                require(isValidIpv6Literal(literal)) { "Invalid IPv6 host" }
                val suffix = hostPort.substring(close + 1)
                val port = when {
                    suffix.isEmpty() -> null
                    suffix.startsWith(':') -> parseStrictPort(suffix.substring(1))
                    else -> throw IllegalArgumentException("Invalid authority")
                }
                return ParsedAuthority(
                    userInfo = userInfo,
                    asciiHost = literal.lowercase(Locale.ROOT),
                    port = port
                )
            }

            require(']' !in hostPort && '[' !in hostPort) { "Invalid authority brackets" }

            val firstColon = hostPort.indexOf(':')
            val rawHost: String
            val port: Int?
            if (firstColon >= 0) {
                require(firstColon > 0) { "URL host is required" }
                require(hostPort.indexOf(':', firstColon + 1) == -1) { "Invalid port syntax" }
                rawHost = hostPort.substring(0, firstColon)
                port = parseStrictPort(hostPort.substring(firstColon + 1))
            } else {
                rawHost = hostPort
                port = null
            }

            val withoutTrailingDot = rawHost.removeSuffix(".")
            require(withoutTrailingDot.isNotEmpty() && !withoutTrailingDot.endsWith('.')) {
                "URL host is required"
            }
            val asciiHost = IDN.toASCII(withoutTrailingDot, IDN.USE_STD3_ASCII_RULES)
                .lowercase(Locale.ROOT)
            require(
                asciiHost.isNotEmpty() &&
                    asciiHost.none(::isForbiddenSchemeOrAuthorityChar) &&
                    ':' !in asciiHost
            ) {
                "URL host is required"
            }
            return ParsedAuthority(userInfo = userInfo, asciiHost = asciiHost, port = port)
        }

        private fun parseStrictPort(value: String): Int {
            require(value.isNotEmpty() && value.length <= 5 && value.all { it in '0'..'9' }) {
                "Invalid port"
            }
            val port = value.toIntOrNull() ?: throw IllegalArgumentException("Invalid port")
            require(port in 1..65535) { "Invalid port" }
            return port
        }

        /**
         * Offline RFC 3986 / RFC 4291 IPv6 literal validator (supports `::` compression and
         * trailing embedded IPv4 dotted-quad; rejects zone IDs, non-hex characters, and DNS names).
         */
        internal fun isValidIpv6Literal(literal: String): Boolean {
            if (literal.isEmpty() || literal.length > 45) return false
            if (literal.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' && it != ':' && it != '.' }) {
                return false
            }
            if (":::" in literal) return false

            val doubleColonIdx = literal.indexOf("::")
            val hasCompression = doubleColonIdx >= 0
            if (hasCompression && literal.indexOf("::", doubleColonIdx + 2) >= 0) {
                return false
            }

            val leftPart: String
            val rightPart: String
            if (hasCompression) {
                leftPart = literal.substring(0, doubleColonIdx)
                rightPart = literal.substring(doubleColonIdx + 2)
                if (leftPart.startsWith(':') || leftPart.endsWith(':')) return false
                if (rightPart.startsWith(':') || rightPart.endsWith(':')) return false
            } else {
                if (literal.startsWith(':') || literal.endsWith(':')) return false
                leftPart = literal
                rightPart = ""
            }

            // RFC 3986 §3.2.2: embedded IPv4 may appear only as the trailing 32 bits, never before "::".
            if ('.' in leftPart && hasCompression) return false

            val leftCount = countIpv6Groups(leftPart, allowIpv4Tail = !hasCompression)
                ?: return false
            val rightCount = if (hasCompression) {
                countIpv6Groups(rightPart, allowIpv4Tail = true) ?: return false
            } else {
                0
            }

            val totalGroups = leftCount + rightCount
            return if (hasCompression) totalGroups < 8 else totalGroups == 8
        }

        private fun countIpv6Groups(part: String, allowIpv4Tail: Boolean): Int? {
            if (part.isEmpty()) return 0
            val segments = part.split(':')
            var count = 0
            for (i in segments.indices) {
                val seg = segments[i]
                if (seg.isEmpty()) return null
                if ('.' in seg) {
                    if (!allowIpv4Tail || i != segments.lastIndex) return null
                    if (!isValidIpv4Literal(seg)) return null
                    count += 2
                } else {
                    if (seg.length !in 1..4 || !seg.all(::isAsciiHexDigit)) return null
                    count += 1
                }
            }
            return count
        }

        private fun isValidIpv4Literal(value: String): Boolean {
            val parts = value.split('.')
            if (parts.size != 4) return false
            return parts.all { octet ->
                if (octet.isEmpty() || octet.length > 3 || !octet.all { it in '0'..'9' }) {
                    false
                } else if (octet.length > 1 && octet[0] == '0') {
                    false
                } else {
                    octet.toInt() in 0..255
                }
            }
        }

        private fun isAsciiHexDigit(c: Char): Boolean =
            c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
    }
}

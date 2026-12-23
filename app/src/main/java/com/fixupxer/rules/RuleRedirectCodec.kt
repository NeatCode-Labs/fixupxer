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

package com.fixupxer.rules

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin strict decoders and name utilities shared by [RuleActionExecutor]
 * and [RuleExampleInference] so runtime rule execution and example inference use
 * identical semantics on both Android and plain JVM test environments.
 */
internal object RuleRedirectCodec {
    const val MAX_RULE_NAME_LENGTH = 120

    fun asciiHexValue(ch: Char): Int? = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> null
    }

    fun hasValidPercentEscapes(value: String): Boolean {
        var index = value.indexOf('%')
        while (index >= 0) {
            if (index + 2 >= value.length ||
                asciiHexValue(value[index + 1]) == null ||
                asciiHexValue(value[index + 2]) == null
            ) {
                return false
            }
            index = value.indexOf('%', index + 3)
        }
        return true
    }

    fun strictFormDecode(value: String): String? =
        strictPercentDecode(value.replace('+', ' '))

    fun strictPercentDecode(value: String): String? {
        if (value.all { it.code < 128 && it != '%' }) return value
        return runCatching {
            val output = ByteArrayOutputStream(value.length)
            var index = 0
            while (index < value.length) {
                val ch = value[index]
                if (ch == '%') {
                    require(index + 2 < value.length)
                    val hi = asciiHexValue(value[index + 1]) ?: return null
                    val lo = asciiHexValue(value[index + 2]) ?: return null
                    output.write((hi shl 4) or lo)
                    index += 3
                } else if (Character.isHighSurrogate(ch)) {
                    if (index + 1 >= value.length || !Character.isLowSurrogate(value[index + 1])) {
                        return null
                    }
                    output.write(value.substring(index, index + 2).toByteArray(StandardCharsets.UTF_8))
                    index += 2
                } else if (Character.isLowSurrogate(ch)) {
                    return null
                } else {
                    var runEnd = index + 1
                    while (runEnd < value.length) {
                        val next = value[runEnd]
                        if (next == '%' || Character.isSurrogate(next)) break
                        runEnd++
                    }
                    output.write(value.substring(index, runEnd).toByteArray(StandardCharsets.UTF_8))
                    index = runEnd
                }
            }
            decodeStrictUtf8(output.toByteArray())
        }.getOrNull()
    }

    fun decodeBase64Url(value: String): String? = runCatching {
        val paddingStart = value.indexOf('=')
        val core = if (paddingStart >= 0) {
            require(value.substring(paddingStart).all { it == '=' })
            value.substring(0, paddingStart)
        } else {
            value
        }
        val paddingCount = if (paddingStart >= 0) value.length - paddingStart else 0
        require(paddingCount <= 2 && core.length % 4 != 1)
        if (paddingCount > 0) {
            require(value.length % 4 == 0)
            require(
                (core.length % 4 == 2 && paddingCount == 2) ||
                    (core.length % 4 == 3 && paddingCount == 1)
            )
        }

        val output = ByteArrayOutputStream((core.length * 3) / 4)
        var index = 0
        while (index < core.length) {
            val remaining = core.length - index
            require(remaining >= 2)
            val first = base64UrlValue(core[index++])
            val second = base64UrlValue(core[index++])
            output.write((first shl 2) or (second shr 4))
            if (remaining >= 3) {
                val third = base64UrlValue(core[index++])
                output.write(((second and 0x0f) shl 4) or (third shr 2))
                if (remaining >= 4) {
                    val fourth = base64UrlValue(core[index++])
                    output.write(((third and 0x03) shl 6) or fourth)
                }
            }
        }
        decodeStrictUtf8(output.toByteArray())
    }.getOrNull()

    fun truncateRuleName(rawName: String, maxLength: Int = MAX_RULE_NAME_LENGTH): String {
        val trimmed = rawName.trim()
        if (trimmed.length <= maxLength) return trimmed
        var cut = maxLength
        if (cut > 0 && cut < trimmed.length && Character.isHighSurrogate(trimmed[cut - 1])) {
            cut--
        }
        return trimmed.substring(0, cut).trimEnd()
    }

    private fun base64UrlValue(character: Char): Int = when (character) {
        in 'A'..'Z' -> character - 'A'
        in 'a'..'z' -> character - 'a' + 26
        in '0'..'9' -> character - '0' + 52
        '-' -> 62
        '_' -> 63
        else -> throw IllegalArgumentException("Invalid Base64 URL character")
    }

    private fun decodeStrictUtf8(bytes: ByteArray): String =
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
}

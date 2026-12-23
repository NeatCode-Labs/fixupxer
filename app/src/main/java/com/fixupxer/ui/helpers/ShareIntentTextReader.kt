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

package com.fixupxer.ui.helpers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import com.fixupxer.utils.Constants
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

internal sealed interface ShareExtractionPlan {
    data class ImmediateText(val text: String) : ShareExtractionPlan
    data class ContentUri(val uri: Uri) : ShareExtractionPlan
    data object Empty : ShareExtractionPlan
}

internal sealed interface ShareStreamReadResult {
    data class Text(val text: String) : ShareStreamReadResult
    data object TooLarge : ShareStreamReadResult
    data object Failed : ShareStreamReadResult
}

/**
 * Resolves shared plain-text payloads in strict priority order without ever calling
 * [android.content.ClipData.Item.coerceToText] on the main thread:
 * 1. [Intent.EXTRA_TEXT]
 * 2. [android.content.ClipData.Item.getText]
 * 3. Direct HTTP(S) URI in [android.content.ClipData.Item.getUri]
 * 4. Bounded background stream read for `content://` URIs with independent byte and char caps.
 */
internal object ShareIntentTextReader {
    // 4 UTF-8 bytes per UTF-16 unit worst-case + 3-byte optional UTF-8 BOM.
    internal const val MAX_STREAM_BYTES: Int = Constants.MAX_INPUT_LENGTH * 4 + 3
    internal const val MAX_STREAM_CHARS: Int = Constants.MAX_INPUT_LENGTH
    private const val CHUNK_BYTES: Int = 1_024
    private const val UTF8_CARRY_BYTES: Int = 4

    fun isPlainTextSend(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_SEND) return false
        val mimeType = intent.type ?: return true
        val normalized = mimeType.substringBefore(';').trim().lowercase(java.util.Locale.ROOT)
        return normalized == "text/plain" || normalized == "text/*"
    }

    fun resolvePlan(intent: Intent): ShareExtractionPlan {
        if (!isPlainTextSend(intent)) return ShareExtractionPlan.Empty

        val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotEmpty() }
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotEmpty() }
        if (extraText != null) {
            return ShareExtractionPlan.ImmediateText(extraText)
        }

        val clipItem = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?: return ShareExtractionPlan.Empty

        val clipText = clipItem.text?.toString()?.takeIf { it.isNotEmpty() }
        if (clipText != null) {
            return ShareExtractionPlan.ImmediateText(clipText)
        }

        val uri = clipItem.uri ?: return ShareExtractionPlan.Empty
        val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT)
        return when (scheme) {
            "http", "https" -> ShareExtractionPlan.ImmediateText(uri.toString())
            "content" -> ShareExtractionPlan.ContentUri(uri)
            else -> ShareExtractionPlan.Empty
        }
    }

    @Volatile
    internal var contentStreamOpener: (Context, Uri, CancellationSignal?) -> InputStream? =
        ::openContentStreamDefault

    fun openContentStream(
        context: Context,
        uri: Uri,
        cancellationSignal: CancellationSignal? = null,
    ): InputStream? = contentStreamOpener(context, uri, cancellationSignal)

    internal fun openContentStreamDefault(
        context: Context,
        uri: Uri,
        cancellationSignal: CancellationSignal? = null,
    ): InputStream? {
        if (cancellationSignal?.isCanceled == true) return null
        val resolver = context.contentResolver
        val afd = runCatching {
            resolver.openTypedAssetFileDescriptor(uri, "text/*", null, cancellationSignal)
        }.getOrNull()
        if (afd != null) {
            if (cancellationSignal?.isCanceled == true) {
                runCatching { afd.close() }
                return null
            }
            val typedStream = runCatching { afd.createInputStream() }.getOrElse {
                runCatching { afd.close() }
                null
            }
            if (typedStream != null) return typedStream
        }
        if (cancellationSignal?.isCanceled == true) return null
        val fallbackAfd = runCatching {
            resolver.openAssetFileDescriptor(uri, "r", cancellationSignal)
        }.getOrNull() ?: return null
        if (cancellationSignal?.isCanceled == true) {
            runCatching { fallbackAfd.close() }
            return null
        }
        return runCatching { fallbackAfd.createInputStream() }.getOrElse {
            runCatching { fallbackAfd.close() }
            null
        }
    }

    /**
     * Incrementally decodes UTF-8 from [inputStream] while enforcing independent [maxBytes]
     * and [maxChars] limits before materializing the resulting string.
     */
    fun readBoundedStream(
        inputStream: InputStream,
        maxBytes: Int = MAX_STREAM_BYTES,
        maxChars: Int = MAX_STREAM_CHARS,
        isCancelled: () -> Boolean = { false },
    ): ShareStreamReadResult {
        if (maxBytes <= 0 || maxChars <= 0) return ShareStreamReadResult.TooLarge

        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val rawChunk = ByteArray(CHUNK_BYTES)
        val inBuffer = ByteBuffer.allocate(CHUNK_BYTES + UTF8_CARRY_BYTES)
        val charBuffer = CharBuffer.allocate(CHUNK_BYTES)
        val out = StringBuilder(minOf(maxChars, 256))
        var totalBytes = 0L
        var checkedBom = false

        fun appendDecoded(endOfInput: Boolean): Boolean {
            inBuffer.flip()
            while (true) {
                charBuffer.clear()
                val result = decoder.decode(inBuffer, charBuffer, endOfInput)
                charBuffer.flip()
                if (!checkedBom && charBuffer.hasRemaining()) {
                    checkedBom = true
                    if (charBuffer.get(charBuffer.position()) == '\uFEFF') {
                        charBuffer.get()
                    }
                }
                if (out.length + charBuffer.remaining() > maxChars) {
                    return false
                }
                out.append(charBuffer)
                if (!result.isOverflow) break
            }
            inBuffer.compact()
            return true
        }

        while (true) {
            if (isCancelled() || Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("Share stream read interrupted")
            }
            val spaceLeft = inBuffer.remaining()
            val toRead = minOf(rawChunk.size, spaceLeft)
            val count = inputStream.read(rawChunk, 0, toRead)
            if (count < 0) break
            if (count == 0) continue

            totalBytes += count
            if (totalBytes > maxBytes) {
                return ShareStreamReadResult.TooLarge
            }
            inBuffer.put(rawChunk, 0, count)
            if (!appendDecoded(endOfInput = false)) {
                return ShareStreamReadResult.TooLarge
            }
        }

        if (!appendDecoded(endOfInput = true)) {
            return ShareStreamReadResult.TooLarge
        }

        while (true) {
            charBuffer.clear()
            val flushResult = decoder.flush(charBuffer)
            charBuffer.flip()
            if (out.length + charBuffer.remaining() > maxChars) {
                return ShareStreamReadResult.TooLarge
            }
            out.append(charBuffer)
            if (!flushResult.isOverflow) break
        }

        return if (out.isEmpty()) {
            ShareStreamReadResult.Failed
        } else {
            ShareStreamReadResult.Text(out.toString())
        }
    }
}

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

package com.fixupxer.utils

import android.os.SystemClock
import java.util.Locale

/**
 * In-memory anti-loop guard preventing ping-pong cycles when a native app
 * bounces a VIEW intent back to FixupXer (often with mutated query parameters
 * such as Facebook's `rwtsid`, or a mutated path, or across multiple clients).
 *
 * All timing uses monotonic [SystemClock.elapsedRealtime] (with a pure-JVM
 * fallback for non-Robolectric unit tests). No URLs are persisted to disk.
 */
object NativeBounceGuard {
    internal const val SAME_CALLER_ANY_PATH_WINDOW_MS = 1_500L
    internal const val SAME_CALLER_SAME_PATH_WINDOW_MS = 5_000L
    internal const val SAME_TARGET_PATH_BURST_WINDOW_MS = 4_000L
    internal const val SAME_TARGET_PATH_BURST_LIMIT = 2
    internal const val SAME_PACKAGE_BURST_WINDOW_MS = 4_000L
    internal const val SAME_PACKAGE_BURST_LIMIT = 3
    internal const val GLOBAL_BURST_WINDOW_MS = 1_500L
    internal const val GLOBAL_BURST_LIMIT = 3
    internal const val SUPPRESSION_TTL_MS = 10_000L
    private const val MAX_EVENTS = 16
    private const val MAX_SUPPRESSED = 16

    private data class LaunchEvent(
        val packageName: String,
        val normalizedPath: String,
        val timestampMs: Long,
    )

    private val lock = Any()
    private val recentLaunches = ArrayDeque<LaunchEvent>()
    private val suppressedUntilMs = LinkedHashMap<String, Long>()

    @Volatile
    internal var clockMs: () -> Long = ::defaultMonotonicMs

    private fun defaultMonotonicMs(): Long = try {
        SystemClock.elapsedRealtime()
    } catch (_: RuntimeException) {
        System.nanoTime() / 1_000_000L
    }

    /**
     * Evaluate which native packages must be suppressed for an incoming VIEW
     * intent before handing off to [PostCleanRunner].
     */
    fun evaluateSuppressedPackages(
        urls: List<String>,
        callerPackage: String?,
    ): Set<String> = synchronized(lock) {
        val now = clockMs()
        pruneLocked(now)

        val incomingPaths = urls.mapNotNull(::normalizePath).toSet()

        // 1. Caller-accelerated suppression: a rapid bounce from the exact
        //    package we just launched (or a repeated bounce from an already
        //    suppressed caller) immediately suppresses / extends TTL.
        if (!callerPackage.isNullOrBlank()) {
            val alreadySuppressed = callerPackage in suppressedUntilMs
            val fastBounce = recentLaunches.any { event ->
                event.packageName == callerPackage &&
                    now - event.timestampMs <= SAME_CALLER_ANY_PATH_WINDOW_MS
            }
            val samePathBounce = incomingPaths.isNotEmpty() && recentLaunches.any { event ->
                event.packageName == callerPackage &&
                    now - event.timestampMs <= SAME_CALLER_SAME_PATH_WINDOW_MS &&
                    event.normalizedPath in incomingPaths
            }
            if (alreadySuppressed || fastBounce || samePathBounce) {
                suppressLocked(callerPackage, now)
            }
        }

        // 2. Caller-agnostic burst caps (defeats hidden/spoofed referrers,
        //    trampolines, path mutations, and A<->B multi-client loops).
        evaluateBurstCapsLocked(incomingPaths, now)

        suppressedUntilMs.keys.toSet()
    }

    /**
     * Final guard executed right before launching a specific native package
     * with its actual canonicalized [nativeUri].
     */
    fun isBlockedForAutomaticLaunch(
        packageName: String,
        nativeUri: String,
    ): Boolean = synchronized(lock) {
        val now = clockMs()
        pruneLocked(now)

        if (packageName in suppressedUntilMs) {
            return@synchronized true
        }

        val path = normalizePath(nativeUri)
        if (path != null) {
            val sameTargetPathCount = recentLaunches.count { event ->
                event.packageName == packageName &&
                    event.normalizedPath == path &&
                    now - event.timestampMs <= SAME_TARGET_PATH_BURST_WINDOW_MS
            }
            if (sameTargetPathCount >= SAME_TARGET_PATH_BURST_LIMIT) {
                suppressLocked(packageName, now)
                return@synchronized true
            }
        }

        val samePackageCount = recentLaunches.count { event ->
            event.packageName == packageName &&
                now - event.timestampMs <= SAME_PACKAGE_BURST_WINDOW_MS
        }
        if (samePackageCount >= SAME_PACKAGE_BURST_LIMIT) {
            suppressLocked(packageName, now)
            return@synchronized true
        }

        val globalBurstEvents = recentLaunches.filter { event ->
            now - event.timestampMs <= GLOBAL_BURST_WINDOW_MS
        }
        if (globalBurstEvents.size >= GLOBAL_BURST_LIMIT) {
            globalBurstEvents.forEach { suppressLocked(it.packageName, now) }
            suppressLocked(packageName, now)
            return@synchronized true
        }

        false
    }

    /**
     * Record a SUCCESSFUL native-app launch. Never called for browser launches
     * or when startActivity throws.
     */
    fun recordNativeLaunch(packageName: String, nativeUri: String) {
        if (packageName.isBlank()) return
        synchronized(lock) {
            val now = clockMs()
            pruneLocked(now)
            val path = normalizePath(nativeUri) ?: "/"
            recentLaunches.addLast(LaunchEvent(packageName, path, now))
            while (recentLaunches.size > MAX_EVENTS) {
                recentLaunches.removeFirst()
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            recentLaunches.clear()
            suppressedUntilMs.clear()
            clockMs = ::defaultMonotonicMs
        }
    }

    internal fun normalizePath(url: String): String? {
        if (url.isBlank()) return null
        val authorityStart = url.indexOf("://").let { if (it >= 0) it + 3 else 0 }
        val pathStart = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        val raw = if (pathStart < 0 || url[pathStart] != '/') {
            "/"
        } else {
            val pathEnd = url.indexOfAny(charArrayOf('?', '#'), pathStart)
                .let { if (it >= 0) it else url.length }
            url.substring(pathStart, pathEnd)
        }
        val lowered = raw.lowercase(Locale.ROOT)
        val trimmed = lowered.trimEnd('/')
        return trimmed.ifEmpty { "/" }
    }

    private fun evaluateBurstCapsLocked(incomingPaths: Set<String>, now: Long) {
        val window4s = recentLaunches.filter { now - it.timestampMs <= SAME_TARGET_PATH_BURST_WINDOW_MS }
        if (incomingPaths.isNotEmpty()) {
            window4s
                .filter { it.normalizedPath in incomingPaths }
                .groupingBy { it.packageName to it.normalizedPath }
                .eachCount()
                .forEach { (key, count) ->
                    if (count >= SAME_TARGET_PATH_BURST_LIMIT) {
                        suppressLocked(key.first, now)
                    }
                }
        }

        val windowPkg = recentLaunches.filter { now - it.timestampMs <= SAME_PACKAGE_BURST_WINDOW_MS }
        windowPkg
            .groupingBy { it.packageName }
            .eachCount()
            .forEach { (pkg, count) ->
                if (count >= SAME_PACKAGE_BURST_LIMIT) {
                    suppressLocked(pkg, now)
                }
            }

        val globalBurst = recentLaunches.filter { now - it.timestampMs <= GLOBAL_BURST_WINDOW_MS }
        if (globalBurst.size >= GLOBAL_BURST_LIMIT) {
            globalBurst.forEach { suppressLocked(it.packageName, now) }
        }
    }

    private fun suppressLocked(packageName: String, now: Long) {
        suppressedUntilMs.remove(packageName)
        suppressedUntilMs[packageName] = now + SUPPRESSION_TTL_MS
        while (suppressedUntilMs.size > MAX_SUPPRESSED) {
            val oldest = suppressedUntilMs.keys.firstOrNull() ?: break
            suppressedUntilMs.remove(oldest)
        }
    }

    private fun pruneLocked(now: Long) {
        val retentionMs = maxOf(
            SAME_CALLER_SAME_PATH_WINDOW_MS,
            SAME_TARGET_PATH_BURST_WINDOW_MS,
            SAME_PACKAGE_BURST_WINDOW_MS,
            GLOBAL_BURST_WINDOW_MS,
        )
        while (recentLaunches.isNotEmpty()) {
            val age = now - recentLaunches.first().timestampMs
            if (age > retentionMs || age < 0L) {
                recentLaunches.removeFirst()
            } else {
                break
            }
        }
        val iter = suppressedUntilMs.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.value <= now || entry.value - now > SUPPRESSION_TTL_MS) {
                iter.remove()
            }
        }
    }
}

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

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NativeBounceGuardTest {
    private var nowMs = 10_000L

    @Before
    fun setup() {
        NativeBounceGuard.reset()
        NativeBounceGuard.clockMs = { nowMs }
    }

    @After
    fun tearDown() {
        NativeBounceGuard.reset()
    }

    @Test
    fun `same referrer bounce with mutated rwtsid query suppresses on hop 1`() {
        val original = "https://m.facebook.com/flx/warn/?u=invalid"
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", original)

        nowMs += 80L
        val bounced = "https://m.facebook.com/flx/warn/?u=invalid&cah=2&rwtsid=Random123"
        val suppressed = NativeBounceGuard.evaluateSuppressedPackages(
            urls = listOf(bounced),
            callerPackage = "com.facebook.katana",
        )

        assertTrue("com.facebook.katana" in suppressed)
        assertTrue(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", bounced))
    }

    @Test
    fun `unknown referrer bounce with mutating query stops at 2 launches`() {
        val url1 = "https://m.facebook.com/some/path?rwtsid=a"
        val url2 = "https://m.facebook.com/some/path?rwtsid=b"
        val url3 = "https://m.facebook.com/some/path?rwtsid=c"

        assertFalse(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", url1))
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", url1)
        nowMs += 60L
        assertFalse(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", url2))
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", url2)
        nowMs += 60L

        val suppressed = NativeBounceGuard.evaluateSuppressedPackages(listOf(url3), callerPackage = null)
        assertTrue("com.facebook.katana" in suppressed)
        assertTrue(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", url3))
    }

    @Test
    fun `different or spoofed referrer trampoline still stops at 2 launches`() {
        val url = "https://m.facebook.com/some/path?rwtsid=1"
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", url)
        nowMs += 60L
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", "$url&rwtsid=2")
        nowMs += 60L

        val suppressed = NativeBounceGuard.evaluateSuppressedPackages(
            urls = listOf("$url&rwtsid=3"),
            callerPackage = "com.trampoline.helper",
        )
        assertTrue("com.facebook.katana" in suppressed)
    }

    @Test
    fun `mutating path on every hop with unknown caller stops at 3 launches`() {
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", "https://m.facebook.com/hop/1")
        nowMs += 60L
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", "https://m.facebook.com/hop/2")
        nowMs += 60L
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", "https://m.facebook.com/hop/3")
        nowMs += 60L

        val suppressed = NativeBounceGuard.evaluateSuppressedPackages(
            urls = listOf("https://m.facebook.com/hop/4"),
            callerPackage = null,
        )
        assertTrue("com.facebook.katana" in suppressed)
        assertTrue(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", "https://m.facebook.com/hop/4"))
    }

    @Test
    fun `multi-client YouTube ReVanced ping-pong retains union of suppressed packages`() {
        val video = "https://www.youtube.com/watch?v=abc"
        val revanced = "app.revanced.android.youtube"
        val youtube = "com.google.android.youtube"

        // Hop 1: launch ReVanced -> bounces back with referrer = ReVanced
        NativeBounceGuard.recordNativeLaunch(revanced, video)
        nowMs += 70L
        val afterFirstBounce = NativeBounceGuard.evaluateSuppressedPackages(listOf(video), revanced)
        assertTrue(revanced in afterFirstBounce)
        assertFalse(youtube in afterFirstBounce)

        // Hop 2: falls through to YouTube -> bounces back with referrer = YouTube
        NativeBounceGuard.recordNativeLaunch(youtube, video)
        nowMs += 70L
        val afterSecondBounce = NativeBounceGuard.evaluateSuppressedPackages(listOf(video), youtube)
        // Both ReVanced AND YouTube must now be suppressed simultaneously!
        assertTrue(revanced in afterSecondBounce)
        assertTrue(youtube in afterSecondBounce)
    }

    @Test
    fun `global burst cap stops alternating unknown-caller clients within 1500ms`() {
        val url = "https://www.youtube.com/watch?v=xyz"
        NativeBounceGuard.recordNativeLaunch("app.revanced.android.youtube", url)
        nowMs += 100L
        NativeBounceGuard.recordNativeLaunch("app.morphe.android.youtube", url)
        nowMs += 100L
        NativeBounceGuard.recordNativeLaunch("com.google.android.youtube", url)
        nowMs += 100L

        assertTrue(NativeBounceGuard.isBlockedForAutomaticLaunch("app.revanced.android.youtube", url))
        assertTrue(NativeBounceGuard.isBlockedForAutomaticLaunch("com.google.android.youtube", url))
        assertTrue(NativeBounceGuard.isBlockedForAutomaticLaunch("com.another.app", url))
    }

    @Test
    fun `benign repeated user click from browser after window is not suppressed`() {
        val url = "https://www.facebook.com/post/123"
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", url)

        // User returns to Brave 6 seconds later and clicks the same link again.
        nowMs += 6_000L
        val suppressed = NativeBounceGuard.evaluateSuppressedPackages(listOf(url), "com.brave.browser")
        assertTrue(suppressed.isEmpty())
        assertFalse(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", url))
    }

    @Test
    fun `suppression expires cleanly after TTL`() {
        val url = "https://m.facebook.com/x"
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", url)
        nowMs += 50L
        val suppressed = NativeBounceGuard.evaluateSuppressedPackages(listOf(url), "com.facebook.katana")
        assertTrue("com.facebook.katana" in suppressed)

        nowMs += NativeBounceGuard.SUPPRESSION_TTL_MS + 1L
        val afterExpiry = NativeBounceGuard.evaluateSuppressedPackages(listOf(url), "com.brave.browser")
        assertFalse("com.facebook.katana" in afterExpiry)
        assertFalse(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", url))
    }

    @Test
    fun `repeated bounce from already suppressed caller extends TTL even after recentLaunches pruned`() {
        val url = "https://m.facebook.com/x"
        NativeBounceGuard.recordNativeLaunch("com.facebook.katana", url)
        nowMs += 50L
        assertTrue("com.facebook.katana" in NativeBounceGuard.evaluateSuppressedPackages(listOf(url), "com.facebook.katana"))

        // Advance 9s: recentLaunches (>5s) is pruned, but suppression TTL (10s) is still active.
        nowMs += 9_000L
        val extended = NativeBounceGuard.evaluateSuppressedPackages(listOf(url), "com.facebook.katana")
        assertTrue("com.facebook.katana" in extended)

        // Past the original 10s expiry (+1010ms -> total 10_010ms from first suppression),
        // it must STILL be suppressed because the bounce at +9000ms refreshed the TTL.
        nowMs += 1_010L
        assertTrue(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", url))

        // After the refreshed TTL elapses, suppression clears.
        nowMs += NativeBounceGuard.SUPPRESSION_TTL_MS
        assertFalse(NativeBounceGuard.isBlockedForAutomaticLaunch("com.facebook.katana", url))
    }
}

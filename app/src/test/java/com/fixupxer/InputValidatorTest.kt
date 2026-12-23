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


package com.fixupxer

import com.fixupxer.utils.InputValidator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for [InputValidator] — the security gate in front of every user
 * input path (Main text watcher, paste, Share intent, browser VIEW intent).
 *
 * The redirect-wrapper cases guard the root-cause fix: any app that wraps an
 * outbound link in a redirect (Gmail's google.com/url?q=, Reddit's
 * out.reddit.com/…?url=, Facebook's l.facebook.com/l.php?u=, …) carries a nested
 * "https://" in the query. That used to trip the multiple-URL rejection and
 * break the link in browser/share mode ("Error processing URL" before
 * UrlProcessor ever ran). A single URL with a nested target is now accepted on
 * ANY host; genuine multi-URL pastes and glued host names stay rejected.
 */
class InputValidatorTest {

    private fun validate(input: String): String? = runBlocking {
        InputValidator.validateAndSanitizeInput(input)
    }

    // --- Google redirect wrapper (Gmail / Google Search) — regression fix ---

    @Test
    fun `gmail redirect with plain nested url is accepted`() {
        val gmail = "https://www.google.com/url?q=https://gls-group.com/HR/hr/pracenje-posiljke?match%3D48610661969&source=gmail&ust=1751234567890000&usg=AOvVaw0GkR3sXyZ"
        assertNotNull(validate(gmail))
    }

    @Test
    fun `gmail redirect with percent-encoded nested url is accepted`() {
        val gmail = "https://www.google.com/url?q=https%3A%2F%2Fexample.com%2Fpath%3Fid%3D42&source=gmail&usg=AOvVaw0"
        assertNotNull(validate(gmail))
    }

    @Test
    fun `google redirect without www is accepted`() {
        val redirect = "https://google.com/url?q=https://example.com/page&sa=D"
        assertNotNull(validate(redirect))
    }

    @Test
    fun `google redirect on regional domain is accepted`() {
        val redirect = "https://www.google.co.uk/url?q=https://example.com/page&sa=D"
        assertNotNull(validate(redirect))
    }

    @Test
    fun `google redirect with nested www url is accepted`() {
        // Nested destination carries its own www. — wwwCount would be 2
        val gmail = "https://www.google.com/url?q=https://www.example.com/article&source=gmail"
        assertNotNull(validate(gmail))
    }

    // --- The exemption must not weaken multi-URL rejection ---

    @Test
    fun `two urls separated by whitespace are still rejected`() {
        assertNull(validate("https://example.com/a https://other.com/b"))
    }

    @Test
    fun `google redirect followed by second url is still rejected`() {
        // Whitespace breaks the full-string wrapper match → normal rejection applies
        val input = "https://www.google.com/url?q=https://example.com/a https://attacker.com/b"
        assertNull(validate(input))
    }

    @Test
    fun `google url wrapper with encoded-space destination is accepted`() {
        // %20 may legitimately appear in a Gmail destination (file names with
        // spaces). The wrapper exemption is decided on the raw form, so this
        // passes the validator; smuggled extra URLs are neutralized downstream
        // (GoogleSearchCleaner extracts a single url=/q= URL — covered by
        // UrlProcessorTest `google url wrapper cannot smuggle extra urls`).
        val input = "https://www.google.com/url?q=https://example.com/my%20file.pdf&source=gmail"
        assertNotNull(validate(input))
    }

    @Test
    fun `glued urls are still rejected`() {
        assertNull(validate("https://www.instagram.comwww.x.com"))
    }

    // --- Root-cause generalization: nested redirect target on ANY host ---
    // A single navigable URL that merely carries another URL in its query is not
    // a multi-URL paste, whatever the host. Maintaining a per-service allow-list
    // (google.*/url? only) broke every other wrapper: Reddit's out.reddit.com,
    // Facebook's l.facebook.com, LinkedIn/YouTube redirects, newsletters, …

    @Test
    fun `reddit outbound redirect with nested url is accepted`() {
        val reddit = "https://out.reddit.com/t3_abc123?url=https%3A%2F%2Fexample.com%2Farticle&token=xyz"
        assertNotNull(validate(reddit))
    }

    @Test
    fun `facebook outbound redirect with nested url is accepted`() {
        val fb = "https://l.facebook.com/l.php?u=https%3A%2F%2Fexample.com%2Fpost&h=AT1"
        assertNotNull(validate(fb))
    }

    @Test
    fun `generic single url with nested query url is accepted regardless of host`() {
        assertNotNull(validate("https://example.org/redir?to=https://target.com/x"))
    }

    @Test
    fun `plain nested query url on any host is accepted`() {
        // Same shape as the old google.*/url? case, now host-agnostic.
        assertNotNull(validate("https://any.host/url?q=https://example.com/a"))
    }

    @Test
    fun `second protocol glued into the path is still rejected`() {
        // The nested URL must live in the query/fragment; a second protocol in
        // the PATH is treated as suspicious and falls through to rejection.
        assertNull(validate("https://example.com/redir/https://attacker.com/x"))
    }

    // --- Baseline behaviour unchanged ---

    @Test
    fun `plain single url is accepted`() {
        assertEquals("https://example.com/page", validate("https://example.com/page"))
    }

    @Test
    fun `single url with tracking params is accepted`() {
        assertNotNull(validate("https://example.com/page?utm_source=x&utm_medium=y"))
    }

    @Test
    fun `glued host and multiple protocol checks remain active without redundant scan`() {
        listOf(
            "https://google.cominstagram.com/path",
            "https://example.netsecond.org/path",
            "https://x.com/pathhttps://instagram.com/p/ABC",
            "https://x.com/a https://instagram.com/p/ABC",
        ).forEach { assertNull(it, validate(it)) }
        listOf(
            "https://x.com/alice/status/123",
            "https://vm.tiktok.com/ZMabc/",
            "https://reader.custom.example/alice?next=https://example.org/a#x.com",
        ).forEach { assertEquals(it, it, validate(it)) }
    }

    @Test
    fun `google search url is accepted`() {
        assertNotNull(validate("https://www.google.com/search?q=kotlin+coroutines"))
    }

    @Test
    fun `encoded control characters are rejected`() {
        // Raw control chars are STRIPPED by sanitizeInput; the rejection check
        // targets ones that only appear after URL-decoding (e.g. %01)
        assertNull(validate("https://example.com/%01page"))
    }

    @Test
    fun `raw control characters are stripped from accepted url`() {
        assertEquals("https://example.com/page", validate("https://example.com/\u0001page"))
    }

    @Test
    fun `encoded dot attack is rejected`() {
        assertNull(validate("https://example%2Ecom/page"))
    }

    @Test
    fun `encoded filename dots in path query and fragment are preserved`() {
        listOf(
            "https://example.com/report%2Epdf",
            "https://example.com/download?filename=report%2Epdf",
            "https://example.com/page#report%2epdf",
            "https://example.com/versions/v1%2E2/file",
        ).forEach { url -> assertEquals(url, url, validate(url)) }
    }

    @Test
    fun `encoded reserved delimiters and plus signs remain data`() {
        val url = "https://example.com/a%2Fb%3Fq%3D1%26x%3D2%23part" +
            "?value=a+b%2Bc%26d%3De%3Ff%23g%25#part%2Fone"
        assertEquals(url, validate(url))
    }

    @Test
    fun `encoded query or fragment delimiter in path cannot hide a second protocol`() {
        listOf("%3F", "%23").forEach { delimiter ->
            val url = "https://example.com/path${delimiter}https://attacker.com/page"
            val result = runBlocking { InputValidator.validate(url) }
            assertEquals(
                url,
                InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
                result,
            )
        }
    }

    @Test
    fun `malformed percent escapes are rejected in every url component`() {
        listOf(
            "https://example%GG.com/page",
            "https://example.com/file%",
            "https://example.com/file%2",
            "https://example.com/?value=%GG",
            "https://example.com/#part%0X",
            "https://example.com/?value=%GG%01",
        ).forEach { url ->
            val result = runBlocking { InputValidator.validate(url) }
            assertEquals(
                url,
                InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.OTHER),
                result,
            )
        }
    }

    @Test
    fun `encoded authority separators remain rejected`() {
        listOf("%2e", "%2F", "%3F", "%23", "%40", "%3A").forEach { separator ->
            val url = "https://example${separator}com/page"
            assertNull(url, validate(url))
        }
        assertNull(validate("www.example%2Ecom/page"))
        assertNull(validate("example%2Ecom/page"))
    }

    @Test
    fun `unicode and idn urls preserve combining characters outside the host`() {
        listOf(
            "https://bücher.example/cafe\u0301?q=na\u0308ive#re\u0301sume\u0301",
            "https://xn--bcher-kva.example/search?q=नमस्ते",
            "https://example.com/?q=cafe%CC%81#re%CC%81sume%CC%81",
        ).forEach { url -> assertEquals(url, url, validate(url)) }
    }

    @Test
    fun `combining host characters still fail the authority guard`() {
        assertNull(validate("https://bu\u0308cher.example/page"))
        assertNull(validate("https://bu%CC%88cher.example/page"))
    }

    @Test
    fun `encoded dot segments are rejected only at real path boundaries`() {
        listOf("%2e", "%2E%2e", ".%2e", "%2e.").forEach { segment ->
            assertNull(segment, validate("https://example.com/a/$segment/b"))
            assertNull(segment, validate("https://example.com/a/$segment?name=report%2Epdf"))
        }
        listOf(
            "https://example.com/a/../b",
            "https://example.com/a/./b",
            "https://example.com/a%2F%2e%2e%2Fb",
            "https://example.com/%2e%2e%2Fnotes",
            "https://example.com/%2e%2e%3Fname",
            "https://example.com/?value=../%2e%2e/#%2e%2e",
            "https://example.com/%252e%252e/b",
        ).forEach { url -> assertEquals(url, url, validate(url)) }
    }

    @Test
    fun `encoded controls remain rejected in path query and fragment`() {
        listOf(
            "https://example.com/path%00",
            "https://example.com/?value=%0A",
            "https://example.com/#part%0D",
        ).forEach { url -> assertNull(url, validate(url)) }
    }

    @Test
    fun `shared prose and url components keep legitimate unicode and escapes`() {
        val input = "Cafe\u0301: https://example.com/file%2Epdf?name=re\u0301sume\u0301"
        assertEquals(input, validate(input))
    }

    @Test
    fun `overlong input is rejected`() {
        val long = "https://example.com/" + "a".repeat(3000)
        assertNull(validate(long))
    }

    @Test
    fun `zero width characters are stripped from accepted url`() {
        val zw = "https://exam\u200Bple.com/page"
        assertEquals("https://example.com/page", validate(zw))
    }

    @Test
    fun `wayback machine single-token archive urls are accepted while lookalikes and glued multi-urls stay rejected`() {
        val validWayback = listOf(
            "https://web.archive.org/web/20250101120000/https://example.com/article?utm_source=x",
            "https://web.archive.org/web/*/https://www.example.com/page",
            "https://web.archive.org/web/20250101id_/http://example.org/p?a=1",
            "Archive copy: https://web.archive.org/web/20250101/https://example.com/page.",
        )
        validWayback.forEach { url ->
            assertNotNull("Valid Wayback URL must be accepted: $url", validate(url))
        }

        val rejectedWayback = listOf(
            "https://evil.web.archive.org/web/20250101/https://example.com/a",
            "https://web.archive.org/web/20250101/https://example.com/a https://other.com/b",
            "https://web.archive.org/web/20250101/https://example.com/redir/https://attacker.com/x",
            "https://web.archive.org/web/not-a-timestamp/https://example.com/a",
            "https://web.archive.org/web/20250101/https://google.cominstagram.com/a",
            "https://web.archive.org/web/20250101/https://exa\u007Fmple.com/a",
        )
        rejectedWayback.forEach { url ->
            assertNull("Unsafe or multi-URL Wayback input must be rejected: $url", validate(url))
        }
    }

    @Test
    fun `nested query url alongside prose and tld-like path segments are accepted`() {
        val proseWithRedirect = "Read this: https://www.google.com/url?q=https://example.com/article&sa=D thanks"
        assertEquals(proseWithRedirect, validate(proseWithRedirect))

        val tldInPath = "https://docs.example.com/archive/foo.com-backup.org/report.html"
        assertEquals(tldInPath, validate(tldInPath))

        val uppercaseScheme = "HTTPS://EXAMPLE.COM/path?utm_source=1"
        assertEquals(uppercaseScheme, validate(uppercaseScheme))

        val wrappedLink = "See (<https://www.tiktok.com/@alice/video/123456>)!"
        assertEquals(wrappedLink, validate(wrappedLink))
    }

    @Test
    fun `control-glued multiple URLs report MULTIPLE_URLS while single-URL control attacks report OTHER`() = runBlocking {
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("www.instagram.com\u0000www.x.com"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.OTHER),
            InputValidator.validate("www.insta\u0000gram.com"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.OTHER),
            InputValidator.validate("https://exa\u007Fmple.com/a"),
        )
    }

    @Test
    fun `userinfo cannot bypass glued-domain checks and prose with dots or commas around a schemed URL is accepted`() = runBlocking {
        // Userinfo with ':' must not truncate host inspection before glued domain
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://u:1@google.cominstagram.com/"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://web.archive.org/web/20250101/https://u:1@google.cominstagram.com/a"),
        )
        // Legitimate userinfo + port still passes
        assertEquals("https://user:pass@example.com:8443/path", validate("https://user:pass@example.com:8443/path"))
        // Space before port still fails
        assertNull(validate("https://example.com: 80/a"))

        // Prose containing dot-bearing tokens or trailing comma around a single schemed URL must pass
        val acceptedProse = listOf(
            "Look: https://x.com/u/status/1 via example.com",
            "Release notes https://x.com/u/status/1 for Node.js and report.pdf",
            "Sent by ana@mail.com https://x.com/u/status/1 Hvala.Pozdrav",
            "Read https://example.com, thanks",
            "Read (https://example.com/search?q=why?)",
        )
        acceptedProse.forEach { input ->
            assertEquals("Expected prose input to pass: $input", input, validate(input))
        }

        // Bare domain WITH path/port/query/fragment (even wrapped in parens) after a schemed URL must fail as MULTIPLE_URLS
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://a.com/x?id=1 b.com/y"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://a.com/x?id=1 sub.b.org?ref=2"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://a.com/?q=1 b.com:443/x"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://a.com/?q=1 (b.com/x)"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://a.com/?q=1 b.com#!/route"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://a.com/?q=1 b.com#:~:text=hello"),
        )
        assertEquals(
            InputValidator.ValidationResult.Invalid(InputValidator.InvalidReason.MULTIPLE_URLS),
            InputValidator.validate("https://a.com/?q=1 b.com#.chapter"),
        )
        // Sentence-ending question mark after a dot-bearing prose token must NOT trigger MULTIPLE_URLS
        assertEquals(
            "Do you use Node.js? https://a.com/x",
            validate("Do you use Node.js? https://a.com/x"),
        )
    }
}

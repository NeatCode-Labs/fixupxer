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

import com.fixupxer.cleaners.CleanerService
import com.fixupxer.cleaners.CleanerCatalog
import com.fixupxer.cleaners.CleanerRegistry
import com.fixupxer.processing.UrlNormalizer
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class UrlProcessorTest {
    private lateinit var urlProcessor: UrlProcessor
    private lateinit var cleanerService: CleanerService
    
    @Before
    fun setup() {
        // Build real CleanerService with all cleaners
        val registry = CleanerRegistry().apply {
            registerAll(CleanerCatalog.createBuiltInCleaners())
        }
        val cache = com.fixupxer.cleaners.cache.CleanerCache()
        cleanerService = com.fixupxer.cleaners.CleanerService(registry, cache)
        urlProcessor = UrlProcessor(cleanerService)
    }
    
    @Test
    fun `reported Instagram stkn is removed through the full cleaner service`() {
        val url = "https://www.instagram.com/reel/Dc4fAOCs97R/?stkn=anBpYnlkeG82MDJz&img_index=2&keep=value#slide"
        val expected = "https://toinstagram.com/reel/Dc4fAOCs97R/?img_index=2"
        val cleaned = urlProcessor.processUrl(url, cleanTracking = true, convertTwitter = true).first
        assertEquals(expected, cleaned)
        assertEquals(expected, urlProcessor.processUrl(cleaned, cleanTracking = true, convertTwitter = true).first)
    }

    @Test
    fun `reported Instagram exln is removed through the full cleaner service`() {
        val url = "https://www.instagram.com/reel/DeQMt21oZ9Y/?exln=MWQ2dWVhcm1pYndsag=="
        val expected = "https://toinstagram.com/reel/DeQMt21oZ9Y/"
        val cleaned = urlProcessor.processUrl(url, cleanTracking = true, convertTwitter = true).first

        assertEquals(expected, cleaned)
        assertEquals(expected, urlProcessor.processUrl(cleaned, cleanTracking = true, convertTwitter = true).first)
    }

    @Test
    fun `reported Instagram obrf is removed through the full cleaner service`() {
        val url = "https://www.instagram.com/reel/DeO0lB3ub9j/?obrf=MWozZ3k1aGgyYzlnMQ=="
        val expected = "https://toinstagram.com/reel/DeO0lB3ub9j/"
        val cleaned = urlProcessor.processUrl(url, cleanTracking = true, convertTwitter = true).first

        assertEquals(expected, cleaned)
        assertEquals(expected, urlProcessor.processUrl(cleaned, cleanTracking = true, convertTwitter = true).first)
    }

    @Test
    fun `Instagram rotating keys are removed before optional proxy conversion`() {
        val input = "https://www.instagram.com/reel/Dd_BUoKTr-N/?vrfl=MXVyMTZhZnU4OWNjMA==&future_key=opaque&img_index=2#tracking"
        val expected = "https://toinstagram.com/reel/Dd_BUoKTr-N/?img_index=2"
        assertEquals(expected, urlProcessor.processUrl(input, cleanTracking = true, convertTwitter = true).first)
        assertEquals(expected, urlProcessor.processUrl(expected, cleanTracking = true, convertTwitter = true).first)
    }

    @Test
    fun `disabled cleaning retains Instagram parameters`() {
        val input = "https://www.instagram.com/reel/Dd_BUoKTr-N/?vrfl=token&img_index=2#part"
        assertEquals(input, urlProcessor.processUrl(input, cleanTracking = false, convertTwitter = false).first)
    }

    @Test
    fun `test remove tracking parameters from URL`() {
        val urlWithTracking = "https://example.com/page?utm_source=twitter&utm_campaign=test&ref=social"
        val expected = "https://example.com/page?ref=social"
        val result = urlProcessor.processUrl(urlWithTracking, cleanTracking = true, convertTwitter = false).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test keep non-tracking parameters`() {
        val urlWithParams = "https://example.com/search?q=kotlin&utm_source=google&page=2"
        // No extra stubbing needed; real CleanerService will remove tracking params but keep q & page
        
        val expected = "https://example.com/search?q=kotlin&page=2"
        val result = urlProcessor.processUrl(urlWithParams, cleanTracking = true, convertTwitter = false).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test Gmail Google redirect with nested URL is accepted and extracted`() {
        val gmailRedirect = "https://www.google.com/url?q=https://gls-group.com/HR/hr/pracenje-posiljke?match%3D48610661969&source=gmail&ust=1777816100096000&usg=AOvVaw3ti1EXaAqM2E3SY72ndZNy"
        
        val result = urlProcessor.processUrl(gmailRedirect, cleanTracking = true, convertTwitter = false).first
        
        assertEquals("https://gls-group.com/HR/hr/pracenje-posiljke?match=48610661969", result)
    }
    
    @Test
    fun `test static URL extraction accepts Google redirect with nested URL`() {
        val gmailRedirect = "https://www.google.com/url?q=https://gls-group.com/HR/hr/pracenje-posiljke?match%3D48610661969&source=gmail"
        
        val result = UrlProcessor.findFirstValidUrl(gmailRedirect)
        
        assertEquals(gmailRedirect, result)
    }
    
    @Test
    fun `Reddit shared post cleans to its permalink without a tracking key catalog`() {
        val post = "https://www.reddit.com/r/pcmasterrace/comments/1y53oeg/pc_gta_6_running_better_every_day/"
        val input = post + "?solution=sample&js_challenge=1&jsc_token=sample&jsc_orig_r=" +
            "&share_id=sample&utm_content=1&utm_medium=android_app&utm_name=androidcss&utm_source=share&utm_term=1"
        for (raw in listOf(input, post + "?new_unlisted_key=one&another_future_key=two", post)) {
            assertEquals(post, urlProcessor.processUrl(raw, cleanTracking = true, convertTwitter = false).first)
        }
        assertEquals(input, urlProcessor.processUrl(input, cleanTracking = false, convertTwitter = false).first)
    }

    @Test
    fun `reddit outbound wrapper is unwrapped and destination cleaned`() {
        // Real Reddit-app shape: percent-encoded destination that itself carries
        // tracking params. Must (1) pass validation, (2) unwrap to the
        // destination, (3) deep-clean the destination with its own cleaner.
        val redditOutbound = "https://out.reddit.com/t3_1abcde?url=https%3A%2F%2Fexample.com%2Farticle%3Futm_source%3Dreddit%26utm_medium%3Dsocial&token=AQAAxyz&app_name=android"
        
        val result = urlProcessor.processUrl(redditOutbound, cleanTracking = true, convertTwitter = false).first
        
        assertEquals("https://example.com/article", result)
    }
    
    @Test
    fun `google url wrapper cannot smuggle extra urls`() {
        // The InputValidator multiple-URL exemption for google.*/url? wrappers
        // relies on this: only the q=/url= destination is ever extracted, any
        // additional URL in other params is dropped with the wrapper.
        val crafted = "https://www.google.com/url?q=https://example.com/a&extra=https://attacker.com/b"
        
        val result = urlProcessor.processUrl(crafted, cleanTracking = true, convertTwitter = false).first
        
        assertEquals("https://example.com/a", result)
    }
    
    @Test
    fun `test convert Twitter URL to FixupX`() {
        val twitterUrl = "https://twitter.com/user/status/1234567890"
        val resultPair = urlProcessor.processUrl(twitterUrl, cleanTracking = false, convertTwitter = true)
        println("Converted Twitter result: ${resultPair.first}")
        val expected = "https://fixupx.com/user/status/1234567890"
        assertEquals(expected, resultPair.first)
    }
    
    @Test
    fun `test convert X com URL to FixupX`() {
        val xUrl = "https://x.com/user/status/1234567890"
        val resultPair = urlProcessor.processUrl(xUrl, cleanTracking = false, convertTwitter = true)
        println("Converted X result: ${resultPair.first}")
        val expected = "https://fixupx.com/user/status/1234567890"
        assertEquals(expected, resultPair.first)
    }
    
    @Test
    fun `test convert Instagram URL to default proxy strips www`() {
        // v1.4.8: www. is stripped on conversion + default proxy = toinstagram.com
        val instagramUrl = "https://www.instagram.com/p/ABC123/"
        val expected = "https://toinstagram.com/p/ABC123/"
        val result = urlProcessor.processUrl(instagramUrl, cleanTracking = false, convertTwitter = true).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test Instagram URL with tracking parameters`() {
        val instagramUrl = "https://instagram.com/p/ABC123/?igshid=abcdef&utm_source=ig_web"
        val expected = "https://toinstagram.com/p/ABC123/"
        val result = urlProcessor.processUrl(instagramUrl, cleanTracking = true, convertTwitter = true).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test bare toinstagram URL remains unchanged when converting`() {
        val proxyUrl = "https://toinstagram.com/p/ABC123/"
        val result = urlProcessor.processUrl(proxyUrl, cleanTracking = false, convertTwitter = true).first
        assertEquals(proxyUrl, result)
    }
    
    @Test
    fun `test Twitter URL with query parameters`() {
        val twitterUrl = "https://twitter.com/user/status/1234567890?s=20&t=abc123"
        // No stubbing needed
        
        val expected = "https://fixupx.com/user/status/1234567890"
        val result = urlProcessor.processUrl(twitterUrl, cleanTracking = true, convertTwitter = true).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test non-status Twitter URL remains unchanged`() {
        val twitterProfileUrl = "https://twitter.com/user"
        val expected = twitterProfileUrl // profile URLs should not be converted
        val result = urlProcessor.processUrl(twitterProfileUrl, cleanTracking = false, convertTwitter = true).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test URL with multiple tracking parameters`() {
        val complexUrl = "https://example.com/page?fbclid=123&gclid=456&utm_source=fb&utm_medium=social&ref=tw&important=keep"
        // No stubbing needed
        
        val expected = "https://example.com/page?ref=tw&important=keep"
        val result = urlProcessor.processUrl(complexUrl, cleanTracking = true, convertTwitter = false).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test Facebook URL with mibextid parameter`() {
        val fbUrl = "https://www.facebook.com/story.php?story_fbid=123&id=456&mibextid=abc"
        // No stubbing needed
        
        val expected = "https://www.facebook.com/story.php?story_fbid=123&id=456"
        val result = urlProcessor.processUrl(fbUrl, cleanTracking = true, convertTwitter = false).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test Amazon URL with tracking`() {
        val amazonUrl = "https://www.amazon.com/dp/B08N5WRWNW?tag=affiliate-20&linkCode=ogi"
        // No stubbing needed
        
        val expected = "https://www.amazon.com/dp/B08N5WRWNW"
        val result = urlProcessor.processUrl(amazonUrl, cleanTracking = true, convertTwitter = false).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test empty URL returns empty`() {
        try {
            urlProcessor.processUrl("", cleanTracking = true, convertTwitter = true).first
            fail("Expected IllegalArgumentException for empty URL")
        } catch (e: IllegalArgumentException) {
            assertEquals("Please enter a URL", e.message)
        }
    }
    
    @Test
    fun `test invalid URL returns original`() {
        val invalidUrl = "not a url"
        try {
            urlProcessor.processUrl(invalidUrl, cleanTracking = true, convertTwitter = true).first
            fail("Expected IllegalArgumentException for invalid URL")
        } catch (e: IllegalArgumentException) {
            assertEquals("Invalid URL format", e.message)
        }
    }
    
    @Test
    fun `test URL with @ prefix for Instagram`() {
        val urlWithAt = "@https://instagram.com/p/ABC123/"
        val expected = "https://toinstagram.com/p/ABC123/"
        val result = urlProcessor.processUrl(urlWithAt, cleanTracking = true, convertTwitter = true).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test encoded URL is decoded`() {
        val encodedUrl = "https%3A%2F%2Fexample.com%2Fpage%3Futm_source%3Dtwitter"
        try {
            urlProcessor.processUrl(encodedUrl, cleanTracking = true, convertTwitter = false).first
            fail("Expected IllegalArgumentException for invalid encoded URL")
        } catch (e: IllegalArgumentException) {
            assertEquals("Invalid URL format", e.message)
        }
    }
    
    @Test
    fun `test processUrlForSharing always cleans and converts`() {
        val twitterUrl = "https://twitter.com/user/status/123?utm_source=share"
        // No stubbing needed
        
        val expected = "https://fixupx.com/user/status/123"
        val result = urlProcessor.processUrlForSharing(twitterUrl)
        assertEquals(expected, result)
    }

    @Test
    fun `processUrlForSharing does not restore default for blank instagram selection`() {
        val instagramUrl = "https://instagram.com/p/ABC123/"

        val result = urlProcessor.processUrlForSharing(
            url = instagramUrl,
            instagramProxy = "",
        )

        assertEquals(instagramUrl, result)
    }
    
    @Test
    fun `test Instagram subdomain stripped on conversion`() {
        // v1.4.8: any host-level prefix (www., business., etc.) is dropped when converting to a proxy
        val businessUrl = "https://business.instagram.com/p/ABC123/"
        val expected = "https://toinstagram.com/p/ABC123/"
        val result = urlProcessor.processUrl(businessUrl, cleanTracking = false, convertTwitter = true).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test convert TikTok URL to default proxy keeps subdomain`() {
        // v1.7.0: default proxy = tnktok.com; host prefix is preserved
        val tiktokUrl = "https://www.tiktok.com/@username/video/1234567890123456789"
        val expected = "https://www.tnktok.com/@username/video/1234567890123456789"
        val result = urlProcessor.processUrl(tiktokUrl, cleanTracking = false, convertTwitter = true).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test TikTok URL with tracking parameters`() {
        val tiktokUrl = "https://www.tiktok.com/@username/video/123?is_from_webapp=1&sender_device=pc&_r=1"
        val expected = "https://www.tnktok.com/@username/video/123?is_from_webapp=1&sender_device=pc"
        val result = urlProcessor.processUrl(tiktokUrl, cleanTracking = true, convertTwitter = true).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `test bare tnktok URL remains unchanged when converting`() {
        val proxyUrl = "https://tnktok.com/@username/video/123"
        val result = urlProcessor.processUrl(proxyUrl, cleanTracking = false, convertTwitter = true).first
        assertEquals(proxyUrl, result)
    }
    
    @Test
    fun `test tnktok URL reverts to TikTok when conversion off`() {
        val proxyUrl = "https://vm.tnktok.com/ZMabcdef/"
        val expected = "https://vm.tiktok.com/ZMabcdef/"
        val result = urlProcessor.processUrl(proxyUrl, cleanTracking = false, convertTwitter = false).first
        assertEquals(expected, result)
    }
    
    @Test
    fun `findFirstValidUrl encodes query spaces without truncating decoded AliExpress URL`() {
        val decodedUrl = "https://he.aliexpress.com/item/1005007790675247.html?" +
            "pdp_npi=4@dis!USD!US \$25.80!US \$12.40!!!25.80!12.40!" +
            "@2102ef5e17849031233483899e10b3!12000042214375874!sh!IL!134321167!X" +
            "&spm=tracked"
        val expected = decodedUrl.replace(" ", "%20")

        val result = UrlProcessor.findFirstValidUrl(decodedUrl)

        assertEquals(expected, result)
    }

    @Test
    fun `findFirstValidUrl rejects whitespace before query delimiter`() {
        assertNull(
            UrlProcessor.findFirstValidUrl(
                "https://example.com/page and?commentary=true"
            )
        )
    }

    @Test
    fun `findFirstValidUrl rejects whitespace when query is absent`() {
        assertNull(
            UrlProcessor.findFirstValidUrl(
                "https://example.com/page and commentary"
            )
        )
    }

    @Test
    fun `findFirstValidUrl preserves host while encoding query spaces`() {
        val input = "https://evil.com/?x=1 @good.com/path"
        val expected = "https://evil.com/?x=1%20@good.com/path"

        val result = UrlProcessor.findFirstValidUrl(input)

        assertEquals(expected, result)
        assertEquals("evil.com", UrlNormalizer.extractAsciiHost(result!!))
    }

    @Test
    fun `findFirstValidUrl returns null for invalid single line URL without whitespace`() {
        assertNull(UrlProcessor.findFirstValidUrl("https://nodotdomain"))
    }

    @Test
    fun `test extract URLs from text`() {
        val text = "Check out https://example.com and http://test.org/page"
        val urls = UrlProcessor.extractUrls(text)
        assertEquals(2, urls.size)
        assertEquals("https://example.com", urls[0])
        assertEquals("http://test.org/page", urls[1])
    }

    @Test
    fun `findFirstValidUrl handles uppercase scheme, social paths with special chars, punctuation, nested query urls, and wayback end-to-end`() {
        assertEquals(
            "HTTPS://EXAMPLE.COM/Path?a=1",
            UrlProcessor.findFirstValidUrl("HTTPS://EXAMPLE.COM/Path?a=1"),
        )
        assertEquals(
            "https://www.tiktok.com/@alice/video/123456",
            UrlProcessor.findFirstValidUrl("Watch this: https://www.tiktok.com/@alice/video/123456!"),
        )
        assertEquals(
            "https://www.threads.net/@alice/post/ABC123",
            UrlProcessor.findFirstValidUrl("Thread (https://www.threads.net/@alice/post/ABC123)."),
        )
        assertEquals(
            "https://www.youtube.com/@AndroidDevelopers",
            UrlProcessor.findFirstValidUrl("Channel: <https://www.youtube.com/@AndroidDevelopers>,"),
        )
        assertEquals(
            "https://www.google.com/maps/@45.8150,15.9819,14z",
            UrlProcessor.findFirstValidUrl("Pin: https://www.google.com/maps/@45.8150,15.9819,14z;"),
        )
        assertEquals(
            "https://en.wikipedia.org/wiki/Category:Android_(operating_system)",
            UrlProcessor.findFirstValidUrl("Wiki: https://en.wikipedia.org/wiki/Category:Android_(operating_system)."),
        )
        assertEquals(
            "https://www.google.com/url?q=https://example.com/article&sa=D",
            UrlProcessor.findFirstValidUrl("Read: https://www.google.com/url?q=https://example.com/article&sa=D thanks"),
        )
        assertEquals(
            "https://web.archive.org/web/20250101120000/https://example.com/page?utm_source=x",
            UrlProcessor.findFirstValidUrl("Archive: https://web.archive.org/web/20250101120000/https://example.com/page?utm_source=x."),
        )
    }

    @Test
    fun `findFirstValidUrl does not truncate a valid URL spanning past char 1000 and rejects over-2048 inputs`() {
        val prosePrefix = "word ".repeat(198) // 990 chars
        val url = "https://example.com/complete-path-past-1000-chars?id=42"
        val combined = "$prosePrefix$url"
        assertTrue(combined.length in 1020..2048)
        assertEquals(url, UrlProcessor.findFirstValidUrl(combined))

        val overLimit = "a".repeat(2050) + " https://example.com/never"
        assertNull(UrlProcessor.findFirstValidUrl(overLimit))
    }

    @Test
    fun `wayback machine URL passes end-to-end through InputValidator and GeneralTrackingCleaner`() {
        val raw = "https://web.archive.org/web/20250101120000/https://example.com/article?utm_source=mail&id=7"
        val validated = kotlinx.coroutines.runBlocking {
            com.fixupxer.utils.InputValidator.validateAndSanitizeInput(raw)
        }
        assertEquals(raw, validated)
        val (cleaned, _) = urlProcessor.processUrl(
            requireNotNull(validated),
            cleanTracking = true,
            convertTwitter = false,
        )
        assertEquals(
            "https://web.archive.org/web/20250101120000/https://example.com/article?id=7",
            cleaned,
        )
    }

    @Test
    fun `prose extraction preserves query question marks, handles comma-followed hosts, and extracts single schemed URLs beside dotted prose`() {
        assertEquals(
            "https://example.com/search?q=why?",
            UrlProcessor.findFirstValidUrl("Read (https://example.com/search?q=why?)"),
        )
        assertEquals(
            "https://example.com/page",
            UrlProcessor.findFirstValidUrl("Did you see https://example.com/page?"),
        )
        assertEquals(
            "https://example.com",
            UrlProcessor.findFirstValidUrl("Read https://example.com, thanks"),
        )
        assertEquals(
            "https://x.com/u/status/1",
            UrlProcessor.findFirstValidUrl("Look: https://x.com/u/status/1 via example.com"),
        )
        // Non-backtracking host regex handles long hyphenated label quickly
        val longLabel = "https://" + "a".repeat(60) + "-.example.com/path:with,chars"
        assertNull(UrlProcessor.findFirstValidUrl(longLabel))
    }
}

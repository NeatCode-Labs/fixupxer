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


package com.fixupxer.cleaners.impl

import com.fixupxer.cleaners.CleanerCategory
import com.fixupxer.cleaners.UrlCleaner
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.utils.Constants
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.utils.ProxyRoster
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * Cleaner for Reddit URLs - comprehensive tracking removal
 */
object RedditCleaner : UrlCleaner {
    override val id = "reddit"
    override val displayName = "Reddit"
    override val category = CleanerCategory.SOCIAL_MEDIA
    
    // Selective fallback for searches, listings, readers and other routes.
    private val redditTracking = setOf(
        // Basic tracking
        "context", "correlator", "rdt_cid", "share_id",
        "ref", "ref_source", "ref_campaign", "ref_share",
        
        // Mobile app tracking
        "_branch_match_id", "_branch_referrer", "_bta_tid",
        "app", "app_name", "app_id", "device_id",
        
        // Analytics & attribution
        "utm_source", "utm_medium", "utm_campaign", "utm_term",
        "utm_content", "utm_id", "utm_name", "utm_reader",
        
        // Session & request tracking
        "session_id", "request_id", "correlation_id",
        "impression_id", "experiment_id", "variant_id",
        
        // Share & referral tracking
        "share", "shared_via", "share_from", "share_source",
        "source", "medium", "campaign", "\$deep_link",
        
        // Navigation tracking
        "nav_source", "entry_point", "surface", "trigger",
        "source_element", "action_source", "ref_ui",
        
        // A/B testing & experiments
        "variant", "experiment", "treatment", "bucket",
        "feature", "rollout_hash", "test_group",
        
        // Notification tracking
        "notification_id", "message_id", "email_id",
        "push_id", "alert_id", "digest_id",
        
        // Ads & promoted content
        "ad_id", "campaign_id", "creative_id", "placement_id",
        "promoted", "sponsor_id", "attribution_id",
        
        // Feed & timeline tracking
        "feed_sort", "timeline_sort", "feed_position",
        "nsfw_reason", "quarantine_opt_in", "show_media",
        
        // Award & coin tracking
        "award_id", "coin_reward_id", "coin_bonus_id",
        "gilding_detail", "award_type", "is_anonymous",
        
        // Chat & messaging
        "chat_id", "channel_id", "thread_id", "invite_code",
        "chat_subreddit_id", "member_count",
        
        // Legacy & misc parameters
        "st", "sh", "s", "dest", "id_token", "state",
        "quicklink", "subredditName", "creation_source"
    )
    
    // Existing Reddit controls, including comment context (also found in share links).
    private val preserveParams = setOf(
        "context",      // Comment context (how many parent comments)
        "sort",         // Sort order (hot, new, top, etc.)
        "t",            // Time filter (day, week, month, year, all)
        "q",            // Search query
        "type",         // Search type (link, comment, user)
        "restrict_sr",  // Restrict to subreddit
        "include_over_18", // NSFW filter
        "after",        // Pagination cursor
        "before",       // Pagination cursor
        "limit",        // Results per page
        "count",        // Pagination count
        "show",         // Show parameter
        "raw_json",     // JSON format preference
        "depth",        // Comment depth
        "showmore",     // Show more comments
        "sr_detail",    // Subreddit details
        "sr",           // Subreddit
        "is_multi"      // Multi-reddit indicator
    )

    private val permalinkPath = Regex(
        "/(?:r/[A-Za-z0-9_]+/)?comments/[a-z0-9]+(?:/[\\p{L}\\p{M}\\p{N}_-]+(?:/[a-z0-9]+)?)?/?"
    )
    private val permalinkHosts = setOf("", "www.", "old.", "new.", "sh.").mapTo(mutableSetOf()) {
        it + Constants.REDDIT_DOMAIN
    }
    private val outboundHost = setOf("out.reddit.com")
    private val outboundPathPattern = Regex("^/(?:t[135]_[A-Za-z0-9]+/?)?$")

    // Reddit's comments endpoint supports focused comments and thread display controls.
    // The web client also uses tl for translation and devvitshare for in-post deep links.
    private val permalinkControls = preserveParams + setOf(
        "comment", "showedits", "showmedia", "showtitle", "theme", "threaded", "truncate",
        "tl", "lang", "p", "img_index", "comments_ad", "devvitshare", "already_submitted",
        "submit_url", "submit_title"
    )
    
    override fun matches(url: String): Boolean {
        return UrlNormalizer.urlMatchesAnyDomain(
            url,
            listOf(Constants.REDDIT_DOMAIN, Constants.REDDIT_SHORT_DOMAIN) +
                ProxyRoster.allKnownDomains(ProxyPlatform.REDDIT),
        )
    }
    
    override fun clean(url: String): String {
        if (!matches(url)) return url

        // Outbound redirect wrapper (out.reddit.com/…?url=<dest>&token=…): the
        // Reddit app wraps every external link in it. Its token/url params are
        // NOT tracking — stripping them hands the browser a redirect without a
        // destination, which Reddit rejects with /invalid_token. Extract the
        // destination strictly (valid wrapper authority/path, single-pass percent-decode
        // preserving '+', unambiguous target, no userinfo/invalid port).
        if (UrlNormalizer.urlMatchesDomain(url, "out.reddit.com")) {
            extractOutboundUrl(url)?.let { return it }
            // No extractable destination — leave the wrapper untouched so the
            // redirect (with its token) still works server-side.
            return url
        }
        
        try {
            // If no query parameters, return as is
            val idx = url.indexOf('?')
            if (idx == -1 || url.indexOf('#').let { it >= 0 && it < idx }) {
                return url
            }
            
            val base = url.substring(0, idx)
            val queryAndFragment = url.substring(idx + 1)
            
            // Handle fragment
            val fragmentIdx = queryAndFragment.indexOf('#')
            val query = if (fragmentIdx > -1) {
                queryAndFragment.substring(0, fragmentIdx)
            } else {
                queryAndFragment
            }
            val fragment = if (fragmentIdx > -1) {
                queryAndFragment.substring(fragmentIdx)
            } else {
                ""
            }
            
            val permalink = isFirstPartyPermalink(base)
            val kept = query.split('&').filter { pair ->
                val key = pair.substringBefore('=')
                if (permalink) {
                    // Decode only the name. Keep the original value, encoding and order.
                    URLDecoder.decode(key, "UTF-8") in permalinkControls
                } else {
                    pair.isNotEmpty() && (key in preserveParams || key !in redditTracking)
                }
            }
            
            return if (kept.isEmpty()) {
                base + fragment
            } else {
                base + "?" + kept.joinToString("&") + fragment
            }
        } catch (e: Exception) {
            // On error, return original URL
            return url
        }
    }
    
    private fun isFirstPartyPermalink(base: String): Boolean {
        val uri = runCatching { URI(base) }.getOrNull() ?: return false
        val port = when (uri.scheme?.lowercase(Locale.ROOT)) {
            "https" -> 443
            "http" -> 80
            else -> return false
        }
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val authority = uri.rawAuthority.lowercase(Locale.ROOT)
        // Decoding an escaped slash must not turn a different route into a permalink.
        return host in permalinkHosts && (authority == host || authority == "$host:$port") &&
            !uri.rawPath.contains("%2f", ignoreCase = true) && permalinkPath.matches(uri.path)
    }

    override fun shouldPreserveUnchanged(url: String): Boolean =
        UrlNormalizer.urlMatchesDomain(url, "out.reddit.com") &&
            extractOutboundUrl(url) == null

    override fun isRedirectExtraction(originalUrl: String, cleanedUrl: String): Boolean =
        UrlNormalizer.urlMatchesDomain(originalUrl, "out.reddit.com") &&
            originalUrl != cleanedUrl

    private fun extractOutboundUrl(url: String): String? {
        if (!StrictRedirectExtractor.isValidWrapperAuthority(url, outboundHost)) return null
        val path = StrictRedirectExtractor.rawPath(url)
        if (path.isNotEmpty() && !outboundPathPattern.matches(path)) return null
        return StrictRedirectExtractor.extractUnambiguousTarget(url, setOf("url"))
    }
}

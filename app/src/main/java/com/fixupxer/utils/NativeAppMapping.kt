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

package com.fixupxer.utils

import com.fixupxer.processing.PlatformDomainConverter
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.rules.RuleRedirectCodec
import java.util.Locale

/**
 * Pure JVM-safe host → native Android package mapping for cleaned URLs.
 */
object NativeAppMapping {

    private val YOUTUBE_PACKAGES = listOf(
        "app.revanced.android.youtube",
        "app.morphe.android.youtube",
        "com.google.android.youtube",
    )

    data class NativeAppDecision(
        val packageName: String?,
        val reason: String? = null,
    )

    fun resolvePackage(url: String, host: String?): NativeAppDecision {
        if (host.isNullOrBlank()) return NativeAppDecision(null)

        if (isReaderOnlyUrl(url, host)) {
            return NativeAppDecision(null, "privacy_reader")
        }

        if ((UrlNormalizer.hostMatchesDomain(host, Constants.YOUTUBE_DOMAIN) ||
                UrlNormalizer.hostMatchesDomain(host, Constants.YOUTUBE_SHORT_DOMAIN)) &&
            isYouTubeRedirectPath(url)
        ) {
            return NativeAppDecision(null, "redirect_wrapper")
        }

        if (UrlNormalizer.hostMatchesDomain(host, Constants.YOUTUBE_DOMAIN) ||
            UrlNormalizer.hostMatchesDomain(host, Constants.YOUTUBE_SHORT_DOMAIN) ||
            ProxyRoster.allKnownDomains(ProxyPlatform.YOUTUBE).any {
                UrlNormalizer.hostMatchesDomain(host, it)
            }
        ) {
            return NativeAppDecision(null, "youtube_handled_separately")
        }

        return when {
            isInstagramNativeHost(host) ->
                NativeAppDecision("com.instagram.android")
            isTwitterNativeHost(host) ->
                NativeAppDecision("com.twitter.android")
            isFacebookNativeUrl(url, host) ->
                NativeAppDecision("com.facebook.katana")
            isRedditNativeHost(host) ->
                NativeAppDecision("com.reddit.frontpage")
            isLinkedInNativeUrl(url, host) ->
                NativeAppDecision("com.linkedin.android")
            UrlNormalizer.hostMatchesDomain(host, Constants.AMAZON_DOMAIN) ||
                UrlNormalizer.hostMatchesDomain(host, Constants.AMAZON_SHORT_DOMAIN) ->
                NativeAppDecision("com.amazon.mShop.android.shopping")
            isGoogleAppUrl(url, host) ->
                NativeAppDecision("com.google.android.googlequicksearchbox")
            isTikTokNativeHost(host) ->
                NativeAppDecision("com.zhiliaoapp.musically")
            UrlNormalizer.hostMatchesDomain(host, Constants.SUBSTACK_DOMAIN) ->
                NativeAppDecision("com.substack.app")
            else -> NativeAppDecision(null)
        }
    }

    fun packagesFor(url: String, host: String?): List<String> {
        val decision = resolvePackage(url, host)
        return if (decision.reason == "youtube_handled_separately") {
            YOUTUBE_PACKAGES
        } else {
            listOfNotNull(decision.packageName)
        }
    }

    fun isReaderOnlyHost(host: String): Boolean {
        if (UrlNormalizer.hostMatchesDomain(host, Constants.FARSIDE_DOMAIN)) return false
        ProxyPlatform.entries.forEach { platform ->
            AlternativeFrontendCatalog.builtIn(platform).forEach { target ->
                if (!target.allowNativeApp &&
                    target.pathPrefix == null &&
                    UrlNormalizer.hostMatchesDomain(host, target.domain)
                ) {
                    return true
                }
            }
            ProxyRoster.getCustomProxies(platform).forEach { custom ->
                if (UrlNormalizer.hostMatchesDomain(host, custom)) return true
            }
        }
        return false
    }

    /**
     * True when the FINAL url points at a reader-only destination, including the
     * Farside/nitter path form that [isReaderOnlyHost] alone cannot detect.
     */
    fun isReaderOnlyUrl(url: String, host: String): Boolean {
        if (UrlNormalizer.hostMatchesDomain(host, Constants.FARSIDE_DOMAIN)) {
            return PlatformDomainConverter.isFarsideNitterUrl(url)
        }
        if (isReaderOnlyHost(host)) return true
        return false
    }

    private fun rawPath(url: String): String {
        val authorityStart = url.indexOf("://").let { if (it >= 0) it + 3 else 0 }
        val pathStart = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        if (pathStart < 0 || url[pathStart] != '/') return ""
        val pathEnd = url.indexOfAny(charArrayOf('?', '#'), pathStart)
            .let { if (it >= 0) it else url.length }
        return url.substring(pathStart, pathEnd)
    }

    private fun normalizedLowerPath(url: String): String =
        rawPath(url).lowercase(Locale.ROOT)

    private fun pathMatchesAnyRedirectPrefix(url: String, vararg prefixes: String): Boolean {
        val raw = rawPath(url)
        if (raw.isEmpty()) return false
        val candidates = buildList {
            add(raw.lowercase(Locale.ROOT))
            if ('%' in raw) {
                RuleRedirectCodec.strictPercentDecode(raw)?.lowercase(Locale.ROOT)?.let(::add)
            }
        }
        return candidates.any { path ->
            prefixes.any { prefix -> path == prefix || path.startsWith("$prefix/") }
        }
    }

    private fun isYouTubeRedirectPath(url: String): Boolean =
        pathMatchesAnyRedirectPrefix(url, "/redirect")

    private fun isFacebookNativeUrl(url: String, host: String): Boolean {
        if (!UrlNormalizer.hostMatchesDomain(host, Constants.FACEBOOK_DOMAIN)) return false
        if (UrlNormalizer.hostMatchesDomain(host, Constants.FACEBOOK_LINK_SHIM_DOMAIN) ||
            UrlNormalizer.hostMatchesDomain(host, Constants.FACEBOOK_MOBILE_LINK_SHIM_DOMAIN)
        ) {
            return false
        }
        if (pathMatchesAnyRedirectPrefix(url, "/l.php", "/flx/warn")) {
            return false
        }
        return true
    }

    private fun isLinkedInNativeUrl(url: String, host: String): Boolean {
        if (!UrlNormalizer.hostMatchesDomain(host, Constants.LINKEDIN_DOMAIN)) return false
        if (pathMatchesAnyRedirectPrefix(url, "/safety/go")) {
            return false
        }
        return true
    }

    private fun isGoogleAppUrl(url: String, host: String): Boolean {
        if (!UrlNormalizer.hostMatchesDomain(host, Constants.GOOGLE_DOMAIN)) return false
        val path = normalizedLowerPath(url)
        return path == "/search" ||
            path.startsWith("/search/") ||
            path == "/url" ||
            path.startsWith("/url/")
    }

    private fun isInstagramNativeHost(host: String): Boolean {
        if (UrlNormalizer.hostMatchesDomain(host, Constants.INSTAGRAM_LINK_SHIM_DOMAIN)) {
            return false
        }
        if (UrlNormalizer.hostMatchesDomain(host, Constants.INSTAGRAM_DOMAIN)) return true
        val nativeBuiltIns = AlternativeFrontendCatalog.builtIn(ProxyPlatform.INSTAGRAM)
            .filter { it.role == FrontendRole.EMBED && it.allowNativeApp }
            .map { it.domain }
        val legacyEmbeds = AlternativeFrontendCatalog.legacyDomains(ProxyPlatform.INSTAGRAM)
        return (nativeBuiltIns + legacyEmbeds).any { proxy ->
            UrlNormalizer.hostMatchesDomain(host, proxy)
        }
    }

    private fun isTwitterNativeHost(host: String): Boolean {
        if (UrlNormalizer.hostMatchesDomain(host, Constants.X_DOMAIN) ||
            UrlNormalizer.hostMatchesDomain(host, Constants.TWITTER_DOMAIN) ||
            Constants.TWITTER_PROXY_DOMAINS.any { UrlNormalizer.hostMatchesDomain(host, it) }
        ) {
            return true
        }
        return false
    }

    private fun isRedditNativeHost(host: String): Boolean =
        host == Constants.REDDIT_DOMAIN ||
            host == "www.${Constants.REDDIT_DOMAIN}" ||
            host == "old.${Constants.REDDIT_DOMAIN}" ||
            host == "new.${Constants.REDDIT_DOMAIN}"

    private fun isTikTokNativeHost(host: String): Boolean {
        if (UrlNormalizer.hostMatchesDomain(host, Constants.TIKTOK_DOMAIN)) return true
        val nativeBuiltIns = AlternativeFrontendCatalog.builtIn(ProxyPlatform.TIKTOK)
            .filter { it.role == FrontendRole.EMBED && it.allowNativeApp }
            .map { it.domain }
        val legacyEmbeds = AlternativeFrontendCatalog.legacyDomains(ProxyPlatform.TIKTOK)
        return (nativeBuiltIns + legacyEmbeds).any { proxy ->
            UrlNormalizer.hostMatchesDomain(host, proxy)
        }
    }

}

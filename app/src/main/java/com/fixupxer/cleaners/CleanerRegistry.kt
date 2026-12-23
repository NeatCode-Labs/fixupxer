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


package com.fixupxer.cleaners

import com.fixupxer.cleaners.impl.CatalogParameterCleaner
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.utils.Constants
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.utils.ProxyRoster
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registry for managing URL cleaners with efficient domain-based dispatch.
 *
 * Thread safety: all registrations serialize on [mutationLock] and publish a
 * fresh immutable [RegistrySnapshot] via a single `@Volatile` reference. Readers
 * observe a consistent cleaners list, domain index, and [revision] without locking.
 * Once [freeze] is called (e.g. after Hilt built-in registration), further
 * mutations are rejected with [IllegalStateException].
 */
@Singleton
class CleanerRegistry @Inject constructor() {
    private data class RegistrySnapshot(
        val allCleaners: List<UrlCleaner> = Collections.emptyList(),
        val generalCleaners: List<UrlCleaner> = Collections.emptyList(),
        val domainMap: Map<String, List<UrlCleaner>> = Collections.emptyMap(),
        val revision: Long = 0L,
    )

    private val mutationLock = Any()

    @Volatile
    private var snapshot: RegistrySnapshot = RegistrySnapshot()

    @Volatile
    private var frozen: Boolean = false

    val revision: Long
        get() = snapshot.revision

    val isFrozen: Boolean
        get() = frozen

    /**
     * Register a new cleaner.
     *
     * @throws IllegalStateException if this registry has been frozen.
     */
    fun register(cleaner: UrlCleaner) {
        registerAll(listOf(cleaner))
    }

    /**
     * Register multiple cleaners atomically in a single snapshot publish.
     *
     * @throws IllegalStateException if this registry has been frozen.
     */
    fun registerAll(cleaners: List<UrlCleaner>) {
        synchronized(mutationLock) {
            check(!frozen) { "CleanerRegistry is frozen and cannot accept new cleaners" }
            if (cleaners.isEmpty()) return
            val current = snapshot
            val updatedCleaners = current.allCleaners.toMutableList()
            val updatedDomainMap = current.domainMap
                .mapValues { (_, list) -> list.toMutableList() }
                .toMutableMap()
            cleaners.forEach { cleaner ->
                updatedCleaners.add(cleaner)
                precomputeDomainAssociations(cleaner, updatedDomainMap)
            }
            val immutableCleaners = Collections.unmodifiableList(ArrayList(updatedCleaners))
            val immutableGeneral = Collections.unmodifiableList(
                ArrayList(updatedCleaners.filter { it.category == CleanerCategory.GENERAL }),
            )
            val frozenDomainMap = LinkedHashMap<String, List<UrlCleaner>>(updatedDomainMap.size)
            updatedDomainMap.forEach { (domain, list) ->
                frozenDomainMap[domain] = Collections.unmodifiableList(ArrayList(list))
            }
            snapshot = RegistrySnapshot(
                allCleaners = immutableCleaners,
                generalCleaners = immutableGeneral,
                domainMap = Collections.unmodifiableMap(frozenDomainMap),
                revision = current.revision + 1L,
            )
        }
    }

    /**
     * Permanently prevents subsequent [register] / [registerAll] mutations.
     */
    fun freeze(): CleanerRegistry {
        synchronized(mutationLock) {
            frozen = true
        }
        return this
    }

    /**
     * Get cleaners that can handle the given URL.
     */
    fun getCleanersFor(url: String): List<UrlCleaner> {
        val current = snapshot
        val host = UrlNormalizer.extractAsciiHost(url)

        var candidate = host
        val domainSpecific = mutableListOf<UrlCleaner>()
        while (!candidate.isNullOrBlank()) {
            current.domainMap[candidate]
                ?.filter { it.matches(url) }
                ?.let(domainSpecific::addAll)
            candidate = candidate.substringAfter('.', missingDelimiterValue = "")
        }

        if (domainSpecific.isNotEmpty()) {
            val generalCleaners = current.generalCleaners.filter { it.matches(url) }
            return (domainSpecific + generalCleaners).distinct()
        }

        // Fallback to checking all cleaners
        return current.allCleaners.filter { cleaner ->
            cleaner.matches(url)
        }
    }

    /**
     * Get all registered cleaners.
     */
    fun getAllCleaners(): List<UrlCleaner> = snapshot.allCleaners

    /**
     * Pre-compute domain associations for efficient lookup.
     */
    private fun precomputeDomainAssociations(
        cleaner: UrlCleaner,
        targetMap: MutableMap<String, MutableList<UrlCleaner>>,
    ) {
        if (cleaner is CatalogParameterCleaner) {
            cleaner.rule.domains.forEach { addDomainAssociation(targetMap, it, cleaner) }
            return
        }

        // For known domain-specific cleaners, pre-populate the domain map
        // This is a simple heuristic based on common patterns
        when (cleaner.id) {
            "amazon" -> {
                addDomainAssociation(targetMap, Constants.AMAZON_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.AMAZON_SHORT_DOMAIN, cleaner)
            }
            "google_search" -> {
                addDomainAssociation(targetMap, Constants.GOOGLE_DOMAIN, cleaner)
                addDomainAssociation(targetMap, "google.co.uk", cleaner)
                addDomainAssociation(targetMap, "google.de", cleaner)
                // Add more Google domains as needed
            }
            "google_maps" -> {
                addDomainAssociation(targetMap, Constants.GOOGLE_MAPS_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.GOOGLE_DOMAIN, cleaner)
            }
            "youtube" -> {
                addDomainAssociation(targetMap, Constants.YOUTUBE_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.YOUTUBE_SHORT_DOMAIN, cleaner)
                addDomainAssociation(targetMap, "m.${Constants.YOUTUBE_DOMAIN}", cleaner)
                addDomainAssociation(targetMap, "youtube-nocookie.com", cleaner)
                ProxyRoster.allKnownDomains(ProxyPlatform.YOUTUBE).forEach {
                    addDomainAssociation(targetMap, it, cleaner)
                }
            }
            "facebook" -> {
                addDomainAssociation(targetMap, Constants.FACEBOOK_DOMAIN, cleaner)
                addDomainAssociation(targetMap, "m.${Constants.FACEBOOK_DOMAIN}", cleaner)
                addDomainAssociation(targetMap, Constants.FB_SHORT_DOMAIN, cleaner)
            }
            "reddit" -> {
                addDomainAssociation(targetMap, Constants.REDDIT_DOMAIN, cleaner)
                addDomainAssociation(targetMap, "old.${Constants.REDDIT_DOMAIN}", cleaner)
                addDomainAssociation(targetMap, "new.${Constants.REDDIT_DOMAIN}", cleaner)
                addDomainAssociation(targetMap, Constants.REDDIT_SHORT_DOMAIN, cleaner)
                ProxyRoster.allKnownDomains(ProxyPlatform.REDDIT).forEach {
                    addDomainAssociation(targetMap, it, cleaner)
                }
            }
            "twitter" -> {
                addDomainAssociation(targetMap, Constants.TWITTER_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.X_DOMAIN, cleaner)
                ProxyRoster.allKnownDomains(ProxyPlatform.X).forEach {
                    addDomainAssociation(targetMap, it, cleaner)
                }
            }
            "instagram" -> {
                addDomainAssociation(targetMap, Constants.INSTAGRAM_DOMAIN, cleaner)
                ProxyRoster.allKnownDomains(ProxyPlatform.INSTAGRAM).forEach {
                    addDomainAssociation(targetMap, it, cleaner)
                }
            }
            "tiktok" -> {
                addDomainAssociation(targetMap, Constants.TIKTOK_DOMAIN, cleaner)
                addDomainAssociation(targetMap, "vm.${Constants.TIKTOK_DOMAIN}", cleaner)
                addDomainAssociation(targetMap, "m.${Constants.TIKTOK_DOMAIN}", cleaner)
                ProxyRoster.allKnownDomains(ProxyPlatform.TIKTOK).forEach {
                    addDomainAssociation(targetMap, it, cleaner)
                }
            }
            "linkedin" -> {
                addDomainAssociation(targetMap, Constants.LINKEDIN_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.LINKEDIN_SHORT_DOMAIN, cleaner)
            }
            "substack" -> {
                addDomainAssociation(targetMap, Constants.SUBSTACK_DOMAIN, cleaner)
            }
            "offline_redirect" -> {
                addDomainAssociation(targetMap, Constants.FACEBOOK_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.FACEBOOK_LINK_SHIM_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.FACEBOOK_MOBILE_LINK_SHIM_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.LINKEDIN_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.YOUTUBE_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.BLUESKY_GO_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.GOOGLE_ADSERVICES_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.REDDITMAIL_CLICK_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.GEORIOT_TARGET_DOMAIN, cleaner)
                addDomainAssociation(targetMap, Constants.LINKSYNERGY_CLICK_DOMAIN, cleaner)
            }
        }
    }

    private fun addDomainAssociation(
        targetMap: MutableMap<String, MutableList<UrlCleaner>>,
        domain: String,
        cleaner: UrlCleaner,
    ) {
        val key = domain.lowercase()
        val list = targetMap[key] ?: mutableListOf<UrlCleaner>().also { targetMap[key] = it }
        list.add(cleaner)
    }
}

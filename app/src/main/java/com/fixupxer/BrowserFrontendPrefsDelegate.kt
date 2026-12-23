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


package com.fixupxer

import android.content.SharedPreferences
import com.fixupxer.processing.BrowserConversionMode
import com.fixupxer.processing.BrowserFrontendPolicy
import com.fixupxer.processing.BrowserFrontendPreference
import com.fixupxer.utils.AlternativeFrontendCatalog
import com.fixupxer.utils.BrowserViewGate
import com.fixupxer.utils.FrontendRole
import com.fixupxer.utils.FrontendTarget
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.utils.ProxyRoster
import timber.log.Timber
import java.security.MessageDigest

/**
 * Internal delegate encapsulating Browser Mode frontend preferences, v2 migration,
 * optimistic-concurrency atomic saves, fingerprinting, and legacy reader adapters.
 *
 * Mutators are expected to be called under [PreferencesManager]'s monitor lock.
 */
internal class BrowserFrontendPrefsDelegate(
    private val prefs: SharedPreferences,
    private val manager: PreferencesManager,
) {
    @Volatile
    private var browserPreferenceWriteFailed = false

    fun recordWriteResult(committed: Boolean) {
        browserPreferenceWriteFailed = !committed
    }

    fun migrateIfNeeded() {
        if (prefs.getBoolean(PreferencesManager.KEY_BROWSER_FRONTEND_MIGRATED, false)) return

        val legacyToggles = mapOf(
            ProxyPlatform.X to PreferencesManager.KEY_BROWSER_CONVERT_TWITTER,
            ProxyPlatform.BLUESKY to PreferencesManager.KEY_BROWSER_CONVERT_BLUESKY,
            ProxyPlatform.REDDIT to PreferencesManager.KEY_BROWSER_CONVERT_REDDIT,
            ProxyPlatform.PINTEREST to PreferencesManager.KEY_BROWSER_CONVERT_PINTEREST,
        )
        val editor = prefs.edit()
        ProxyPlatform.entries.forEach { platform ->
            val enabled = legacyToggles[platform]?.let { prefs.getBoolean(it, false) } == true
            val rawTargetId = legacyToggles[platform]?.let {
                prefs.getString(PreferencesManager.keyForBrowserPrivacyTarget(platform), null)
            }
            val target = rawTargetId?.let(AlternativeFrontendCatalog::byId)
            val targetId = rawTargetId.takeIf {
                target?.platform == platform && target.role == FrontendRole.READER
            }
            val preference = if (enabled) {
                BrowserFrontendPreference(BrowserConversionMode.READER, targetId)
            } else {
                BrowserFrontendPreference(BrowserConversionMode.CLEAN_ONLY, targetId)
            }
            editor.putString(PreferencesManager.keyForBrowserFrontendMode(platform), preference.mode.name)
            if (preference.targetId == null) {
                editor.remove(PreferencesManager.keyForBrowserFrontendTarget(platform))
            } else {
                editor.putString(PreferencesManager.keyForBrowserFrontendTarget(platform), preference.targetId)
            }
        }
        editor.putBoolean(PreferencesManager.KEY_BROWSER_FRONTEND_MIGRATED, true)
        if (!editor.commit()) {
            browserPreferenceWriteFailed = true
            Timber.w("Browser frontend preference migration could not be committed")
        }
    }

    fun getPreferences(): Map<ProxyPlatform, BrowserFrontendPreference> =
        ProxyPlatform.entries.associateWith(::readPreference)

    fun readPreference(platform: ProxyPlatform): BrowserFrontendPreference {
        val mode = prefs.getString(PreferencesManager.keyForBrowserFrontendMode(platform), null)
            ?.let { raw -> BrowserConversionMode.entries.firstOrNull { it.name == raw } }
            ?: BrowserConversionMode.CLEAN_ONLY
        val targetId = prefs.getString(PreferencesManager.keyForBrowserFrontendTarget(platform), null)
        val candidate = BrowserFrontendPreference(mode, targetId)
        return candidate.takeIf {
            BrowserFrontendPolicy.isCombinationAllowed(platform, it, knownBrowserTargets(platform))
        } ?: BrowserFrontendPreference.CLEAN_ONLY
    }

    fun hasInvalidPreferences(): Boolean = browserPreferenceWriteFailed || ProxyPlatform.entries.any { platform ->
        val rawMode = prefs.getString(PreferencesManager.keyForBrowserFrontendMode(platform), null)
        val mode = rawMode?.let { value ->
            BrowserConversionMode.entries.firstOrNull { it.name == value }
        } ?: return@any true
        val targetId = prefs.getString(PreferencesManager.keyForBrowserFrontendTarget(platform), null)
        !BrowserFrontendPolicy.isCombinationAllowed(
            platform,
            BrowserFrontendPreference(mode, targetId),
            knownBrowserTargets(platform),
        )
    }

    fun savePreferences(
        changes: Map<ProxyPlatform, BrowserFrontendPreference>,
        expected: Map<ProxyPlatform, BrowserFrontendPreference>,
        restoreBuiltInIds: Map<ProxyPlatform, Set<String>>,
        customProxyOverrides: Map<ProxyPlatform, List<String>>,
        expectedCustomProxies: Map<ProxyPlatform, List<String>>,
        disabledBuiltInOverrides: Map<ProxyPlatform, Set<String>>,
        expectedDisabledBuiltIns: Map<ProxyPlatform, Set<String>>,
        selectedProxyDomains: Map<ProxyPlatform, String?>,
        expectedSelectedProxyDomains: Map<ProxyPlatform, String?>,
    ): Boolean {
        val touched = (
            changes.keys +
                restoreBuiltInIds.keys +
                customProxyOverrides.keys +
                disabledBuiltInOverrides.keys +
                selectedProxyDomains.keys
            ).toSet()
        val current = getPreferences()
        if (touched.any { expected[it] == null || expected[it] != current[it] }) return false

        val currentCustom = ProxyPlatform.entries.associateWith { manager.getCustomProxies(it) }
        if (customProxyOverrides.keys.any { platform ->
                !expectedCustomProxies.containsKey(platform) ||
                    expectedCustomProxies[platform] != currentCustom[platform]
            }
        ) return false

        val currentDisabled = ProxyPlatform.entries.associateWith { manager.getDisabledBuiltIns(it) }
        if (disabledBuiltInOverrides.keys.any { platform ->
                !expectedDisabledBuiltIns.containsKey(platform) ||
                    expectedDisabledBuiltIns[platform] != currentDisabled[platform]
            }
        ) return false

        val currentSelections = ProxyPlatform.entries.associateWith { manager.getSelectedProxyDomain(it) }
        if (selectedProxyDomains.keys.any { platform ->
                !expectedSelectedProxyDomains.containsKey(platform) ||
                    expectedSelectedProxyDomains[platform] != currentSelections[platform]
            }
        ) return false

        if (touched.isEmpty()) return true

        val finalCustom = currentCustom.toMutableMap().apply {
            putAll(customProxyOverrides)
        }
        val finalDisabled = currentDisabled.toMutableMap().apply {
            putAll(disabledBuiltInOverrides)
            restoreBuiltInIds.forEach { (platform, ids) ->
                put(platform, this[platform].orEmpty() - ids)
            }
        }
        val finalSelections = currentSelections.toMutableMap().apply {
            putAll(selectedProxyDomains)
        }
        ProxyRoster.validateCustomProxyMap(finalCustom)

        ProxyPlatform.entries.forEach { platform ->
            val activeDomains = AlternativeFrontendCatalog.builtIn(platform)
                .filterNot { it.id in finalDisabled[platform].orEmpty() }
                .map { it.domain } + finalCustom[platform].orEmpty()
            require(
                finalSelections[platform].isNullOrBlank() ||
                    finalSelections[platform] in activeDomains,
            ) { "Invalid selected proxy domain for $platform" }
        }

        val finalBrowser = current.toMutableMap().apply { putAll(changes) }
        ProxyPlatform.entries.forEach { platform ->
            val knownTargets = knownBrowserTargets(platform, finalCustom[platform].orEmpty())
            val desired = finalBrowser.getValue(platform)
            require(
                BrowserFrontendPolicy.isCombinationAllowed(platform, desired, knownTargets),
            ) { "Invalid Browser frontend preference for $platform" }
        }

        restoreBuiltInIds.forEach { (platform, ids) ->
            ids.forEach { id ->
                val target = requireNotNull(AlternativeFrontendCatalog.byId(id)) {
                    "Invalid built-in restore for $platform"
                }
                require(target.platform == platform) { "Invalid built-in restore for $platform" }
                require(
                    target in BrowserFrontendPolicy.allowedTargets(
                        platform,
                        AlternativeFrontendCatalog.builtIn(platform),
                    ) && target.role in setOf(FrontendRole.READER, FrontendRole.EMBED),
                ) { "Built-in restore is outside the selected Browser category" }
            }
        }

        val editor = prefs.edit()
        changes.forEach { (platform, preference) ->
            editor.putString(PreferencesManager.keyForBrowserFrontendMode(platform), preference.mode.name)
            if (preference.targetId == null) {
                editor.remove(PreferencesManager.keyForBrowserFrontendTarget(platform))
            } else {
                editor.putString(PreferencesManager.keyForBrowserFrontendTarget(platform), preference.targetId)
            }
        }
        val rosterPlatforms = (customProxyOverrides.keys + disabledBuiltInOverrides.keys + restoreBuiltInIds.keys).toSet()
        customProxyOverrides.forEach { (platform, values) ->
            if (values.isEmpty()) editor.remove(PreferencesManager.keyForCustomProxies(platform))
            else editor.putString(PreferencesManager.keyForCustomProxies(platform), values.joinToString(","))
        }
        val updatedDisabled = rosterPlatforms.associateWith { platform -> finalDisabled[platform].orEmpty() }
        updatedDisabled.forEach { (platform, ids) ->
            if (ids.isEmpty()) editor.remove(PreferencesManager.keyForDisabledBuiltIns(platform))
            else editor.putString(PreferencesManager.keyForDisabledBuiltIns(platform), ids.sorted().joinToString(","))
        }
        selectedProxyDomains.forEach { (platform, domain) ->
            if (domain.isNullOrBlank()) editor.remove(PreferencesManager.keyForSelection(platform))
            else editor.putString(PreferencesManager.keyForSelection(platform), domain)
        }
        val committed = editor.commit()
        browserPreferenceWriteFailed = !committed
        BrowserViewGate.invalidate()
        if (committed && rosterPlatforms.isNotEmpty()) {
            ProxyRoster.replaceAll(finalCustom, finalDisabled)
        }
        return committed
    }

    fun fingerprint(): String {
        val browser = getPreferences()
        val canonical = buildString {
            append("v2|")
            append(manager.isBrowserModeEnabled()).append('|')
            append(manager.getActionMode()).append('|')
            append(manager.getActionPriority().joinToString(",")).append('|')
            append(manager.getPreferredBrowserPackage().orEmpty()).append('|')
            append(manager.areCustomRulesEnabled()).append('|')
            manager.getRememberedRoutes().toSortedMap().forEach { (host, route) ->
                append(host).append(':')
                append(route.kind.wireName).append(':')
                append(route.packageName).append('|')
            }
            ProxyPlatform.entries.forEach { platform ->
                val preference = browser.getValue(platform)
                append(platform.name).append(':')
                append(preference.mode.name).append(':')
                append(preference.targetId.orEmpty()).append(':')
                append(manager.getCustomProxies(platform).joinToString(",")).append(':')
                append(manager.getDisabledBuiltIns(platform).sorted().joinToString(",")).append('|')
            }
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun setLegacyBrowserReaderEnabled(platform: ProxyPlatform, enabled: Boolean) {
        val expected = getPreferences()
        val previous = expected.getValue(platform)
        val preference = if (enabled) {
            val retainedReaderId = previous.targetId?.takeIf { id ->
                AlternativeFrontendCatalog.byId(id)?.let { target ->
                    target.platform == platform && target.role == FrontendRole.READER
                } == true
            }
            BrowserFrontendPreference(
                BrowserConversionMode.READER,
                retainedReaderId,
            )
        } else {
            BrowserFrontendPreference(BrowserConversionMode.CLEAN_ONLY, previous.targetId)
        }
        manager.saveBrowserFrontendPreferences(mapOf(platform to preference), expected)
    }

    fun isBrowserPrivacyConversionEnabled(platform: ProxyPlatform): Boolean =
        getPreferences()[platform]?.mode == BrowserConversionMode.READER

    fun setBrowserPrivacyTargetId(platform: ProxyPlatform, targetId: String) {
        val target = AlternativeFrontendCatalog.byId(targetId)
        if (target == null || target.platform != platform || target.role != FrontendRole.READER) {
            Timber.w("Ignoring invalid browser privacy target for platform=%s", platform)
            return
        }
        val expected = getPreferences()
        manager.saveBrowserFrontendPreferences(
            mapOf(platform to BrowserFrontendPreference(BrowserConversionMode.READER, targetId)),
            expected,
        )
    }

    fun getBrowserPrivacyTargetId(platform: ProxyPlatform): String? =
        getPreferences()[platform]
            ?.targetId
            ?.takeIf { id ->
                AlternativeFrontendCatalog.byId(id)?.let { target ->
                    target.platform == platform && target.role == FrontendRole.READER
                } == true
            }

    fun resolveBrowserPrivacyTarget(platform: ProxyPlatform): FrontendTarget? {
        val storedId = getBrowserPrivacyTargetId(platform)
        return BrowserFrontendPolicy.resolve(
            platform,
            BrowserFrontendPreference(BrowserConversionMode.READER, storedId),
            ProxyRoster.activeTargets(platform),
        )
    }

    fun resolveBrowserPrivacySelections(): Map<ProxyPlatform, String?> {
        val preferences = getPreferences()
        return ProxyPlatform.entries.associateWith { platform ->
            BrowserFrontendPolicy.resolve(
                platform,
                preferences.getValue(platform),
                ProxyRoster.activeTargets(platform),
            )?.domain
        }
    }

    private fun knownBrowserTargets(
        platform: ProxyPlatform,
        customDomains: List<String> = PreferencesManager.readCsvList(
            prefs,
            PreferencesManager.keyForCustomProxies(platform),
        ),
    ): List<FrontendTarget> = AlternativeFrontendCatalog.builtIn(platform) + customDomains.map { domain ->
        FrontendTarget(
            id = "custom:$domain",
            platform = platform,
            domain = domain,
            role = FrontendRole.READER,
            allowNativeApp = false,
        )
    }
}

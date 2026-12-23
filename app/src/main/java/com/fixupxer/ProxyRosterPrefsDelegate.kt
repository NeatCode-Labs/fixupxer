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
import androidx.core.content.edit
import com.fixupxer.processing.BrowserConversionMode
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.utils.AlternativeFrontendCatalog
import com.fixupxer.utils.BrowserViewGate
import com.fixupxer.utils.Constants
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.utils.ProxyRoster
import com.fixupxer.utils.RetiredFrontendMigration

/**
 * Internal delegate handling per-platform proxy selections, custom domains,
 * disabled built-in targets, retired-frontend migration, and [ProxyRoster] syncing.
 *
 * Mutators are expected to be called under [PreferencesManager]'s monitor lock.
 */
internal class ProxyRosterPrefsDelegate(
    private val prefs: SharedPreferences,
    private val browserFrontendPrefs: BrowserFrontendPrefsDelegate,
) {
    fun migrateRetiredFrontendsIfNeeded() {
        val igDisabledKey = PreferencesManager.keyForDisabledBuiltIns(ProxyPlatform.INSTAGRAM)
        val fbDisabledKey = PreferencesManager.keyForDisabledBuiltIns(ProxyPlatform.FACEBOOK)
        val igDisabled = PreferencesManager.readCsvSet(prefs, igDisabledKey) -
            RetiredFrontendMigration.RETIRED_INSTAGRAM_DISABLED_ID
        val fbDisabled = PreferencesManager.readCsvSet(prefs, fbDisabledKey) -
            RetiredFrontendMigration.RETIRED_FACEBOOK_DISABLED_ID

        val igSelectionKey = PreferencesManager.keyForSelection(ProxyPlatform.INSTAGRAM)
        val fbSelectionKey = PreferencesManager.keyForSelection(ProxyPlatform.FACEBOOK)
        val igSelection = prefs.getString(igSelectionKey, null)
        val fbSelection = prefs.getString(fbSelectionKey, null)
        val storedCustomProxies = ProxyPlatform.entries.associateWith { platform ->
            PreferencesManager.readCsvList(prefs, PreferencesManager.keyForCustomProxies(platform))
        }
        val migratedCustomProxies = storedCustomProxies.mapValues { (_, domains) ->
            domains.filterNot(::matchesRetiredFrontendDomain)
        }
        val igCustom = migratedCustomProxies[ProxyPlatform.INSTAGRAM].orEmpty()
        val fbCustom = migratedCustomProxies[ProxyPlatform.FACEBOOK].orEmpty()

        val migratedIgSelection = if (igSelection == Constants.KKINSTAGRAM_DOMAIN) {
            RetiredFrontendMigration.firstActiveInstagramDomain(igDisabled, igCustom)
        } else {
            null
        }
        val removeFbSelection = fbSelection == Constants.FACEBOOKEZ_DOMAIN
        val shouldDisableConvertFacebook = removeFbSelection &&
            fbCustom.isEmpty() &&
            prefs.getBoolean(PreferencesManager.KEY_CONVERT_FACEBOOK, true)

        prefs.edit {
            writeDisabledBuiltInsCsv(igDisabledKey, igDisabled)
            writeDisabledBuiltInsCsv(fbDisabledKey, fbDisabled)
            ProxyPlatform.entries.forEach { platform ->
                val stored = storedCustomProxies[platform].orEmpty()
                val migrated = migratedCustomProxies[platform].orEmpty()
                if (migrated != stored) {
                    val key = PreferencesManager.keyForCustomProxies(platform)
                    if (migrated.isEmpty()) {
                        remove(key)
                    } else {
                        putString(key, migrated.joinToString(","))
                    }
                }
            }

            if (igSelection == Constants.KKINSTAGRAM_DOMAIN) {
                if (migratedIgSelection != null) {
                    putString(igSelectionKey, migratedIgSelection)
                } else {
                    remove(igSelectionKey)
                }
            }
            if (removeFbSelection) {
                remove(fbSelectionKey)
            }
            if (shouldDisableConvertFacebook) {
                putBoolean(PreferencesManager.KEY_CONVERT_FACEBOOK, false)
            }
        }
    }

    fun seedProxyRosterFromPrefs() {
        // Legacy InstagramProxyStore / TikTokProxyStore facades read directly from ProxyRoster.
        ProxyRoster.replaceAll(
            customProxies = ProxyPlatform.entries.associateWith(::getCustomProxies),
            disabledBuiltIns = ProxyPlatform.entries.associateWith(::getDisabledBuiltIns),
        )
    }

    fun getSelectedProxyDomain(platform: ProxyPlatform): String? {
        val key = PreferencesManager.keyForSelection(platform)
        val defaultDomain = AlternativeFrontendCatalog.defaultTarget(platform)?.domain
        val stored = prefs.getString(key, defaultDomain) ?: defaultDomain
        return resolveActiveSelection(platform, stored)
    }

    fun setSelectedProxyDomain(platform: ProxyPlatform, domain: String) {
        if (domain !in activeDomainStrings(platform)) return
        prefs.edit { putString(PreferencesManager.keyForSelection(platform), domain) }
    }

    fun clearSelectedProxyDomain(platform: ProxyPlatform) {
        prefs.edit { remove(PreferencesManager.keyForSelection(platform)) }
    }

    fun getCustomProxies(platform: ProxyPlatform): List<String> =
        PreferencesManager.readCsvList(prefs, PreferencesManager.keyForCustomProxies(platform))

    fun addCustomProxy(platform: ProxyPlatform, domain: String) {
        if (matchesRetiredFrontendDomain(domain)) return
        val current = getCustomProxies(platform)
        if (domain in current) return
        persistCustomProxies(platform, current + domain)
    }

    fun removeCustomProxy(platform: ProxyPlatform, domain: String) {
        val current = getCustomProxies(platform)
        if (domain !in current) return
        val updated = current - domain
        val browserPreference = browserFrontendPrefs.readPreference(platform)
        val clearsBrowserChoice = browserPreference.targetId == "custom:$domain"
        val editor = prefs.edit()
        if (updated.isEmpty()) editor.remove(PreferencesManager.keyForCustomProxies(platform))
        else editor.putString(PreferencesManager.keyForCustomProxies(platform), updated.joinToString(","))
        if (clearsBrowserChoice) {
            editor.putString(
                PreferencesManager.keyForBrowserFrontendMode(platform),
                BrowserConversionMode.CLEAN_ONLY.name,
            )
            editor.remove(PreferencesManager.keyForBrowserFrontendTarget(platform))
        }
        if (!editor.commit()) return
        updateProxyRosterCustoms(platform, updated)
        BrowserViewGate.invalidate()
    }

    fun getDisabledBuiltIns(platform: ProxyPlatform): Set<String> =
        PreferencesManager.readCsvSet(prefs, PreferencesManager.keyForDisabledBuiltIns(platform))

    fun disableBuiltIn(platform: ProxyPlatform, id: String) {
        val current = getDisabledBuiltIns(platform)
        if (id in current) return
        val newDisabled = current + id

        ProxyRoster.setDisabledBuiltIns(platform, newDisabled)
        val disabledTarget = AlternativeFrontendCatalog.byId(id)
        val selectionKey = PreferencesManager.keyForSelection(platform)
        val storedSelection = prefs.getString(selectionKey, null)
        val needsReselect = disabledTarget != null && storedSelection == disabledTarget.domain
        val nextSelection = if (needsReselect) resolveActiveSelection(platform, null) else null

        val editor = prefs.edit().putString(
            PreferencesManager.keyForDisabledBuiltIns(platform),
            newDisabled.joinToString(","),
        )
        if (needsReselect) {
            if (nextSelection != null) {
                editor.putString(selectionKey, nextSelection)
            } else {
                editor.remove(selectionKey)
            }
        }
        if (!editor.commit()) {
            ProxyRoster.setDisabledBuiltIns(platform, current)
            return
        }
        BrowserViewGate.invalidate()
    }

    fun enableBuiltIn(platform: ProxyPlatform, id: String) {
        val current = getDisabledBuiltIns(platform)
        if (id !in current) return
        val updated = current - id
        ProxyRoster.setDisabledBuiltIns(platform, updated)
        val editor = prefs.edit()
        if (updated.isEmpty()) {
            editor.remove(PreferencesManager.keyForDisabledBuiltIns(platform))
        } else {
            editor.putString(PreferencesManager.keyForDisabledBuiltIns(platform), updated.joinToString(","))
        }
        if (!editor.commit()) {
            ProxyRoster.setDisabledBuiltIns(platform, current)
            return
        }
        BrowserViewGate.invalidate()
    }

    fun restoreBuiltIns(platform: ProxyPlatform) {
        if (!prefs.edit().remove(PreferencesManager.keyForDisabledBuiltIns(platform)).commit()) return
        ProxyRoster.setDisabledBuiltIns(platform, emptySet())
        BrowserViewGate.invalidate()
    }

    fun restoreBuiltInReaders(platform: ProxyPlatform) {
        val readerIds = AlternativeFrontendCatalog.builtInReaders(platform).map { it.id }.toSet()
        setDisabledBuiltIns(platform, getDisabledBuiltIns(platform) - readerIds)
    }

    fun setDisabledBuiltIns(platform: ProxyPlatform, ids: Set<String>) {
        if (ids == getDisabledBuiltIns(platform)) return
        val editor = prefs.edit()
        if (ids.isEmpty()) editor.remove(PreferencesManager.keyForDisabledBuiltIns(platform))
        else editor.putString(PreferencesManager.keyForDisabledBuiltIns(platform), ids.joinToString(","))
        if (!editor.commit()) return
        ProxyRoster.setDisabledBuiltIns(platform, ids)
        BrowserViewGate.invalidate()
    }

    private fun persistCustomProxies(platform: ProxyPlatform, proxies: List<String>) {
        if (!prefs.edit().putString(PreferencesManager.keyForCustomProxies(platform), proxies.joinToString(",")).commit()) {
            return
        }
        updateProxyRosterCustoms(platform, proxies)
        BrowserViewGate.invalidate()
    }

    private fun updateProxyRosterCustoms(platform: ProxyPlatform, proxies: List<String>) {
        // Legacy InstagramProxyStore / TikTokProxyStore facades read directly from ProxyRoster.
        ProxyRoster.setCustomProxies(platform, proxies)
    }

    private fun matchesRetiredFrontendDomain(domain: String): Boolean =
        Constants.RETIRED_UNSAFE_FRONTEND_DOMAINS.any { retired ->
            UrlNormalizer.hostMatchesDomain(domain, retired) ||
                UrlNormalizer.hostMatchesDomain(retired, domain)
        }

    private fun SharedPreferences.Editor.writeDisabledBuiltInsCsv(key: String, ids: Set<String>) {
        if (ids.isEmpty()) {
            remove(key)
        } else {
            putString(key, ids.joinToString(","))
        }
    }

    private fun activeDomainStrings(platform: ProxyPlatform): List<String> =
        ProxyRoster.activeTargets(platform).map { it.domain }

    private fun resolveActiveSelection(platform: ProxyPlatform, stored: String?): String? {
        if (stored != null && stored in activeDomainStrings(platform)) return stored
        val defaultDomain = AlternativeFrontendCatalog.defaultTarget(platform)?.domain
        if (defaultDomain != null && defaultDomain in activeDomainStrings(platform)) return defaultDomain
        return activeDomainStrings(platform).firstOrNull()
    }
}

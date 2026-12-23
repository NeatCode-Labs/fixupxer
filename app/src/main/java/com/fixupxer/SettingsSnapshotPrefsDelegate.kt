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

import android.content.Context
import android.content.SharedPreferences
import com.fixupxer.backup.SettingsSnapshot
import com.fixupxer.backup.SettingsSnapshotValidator
import com.fixupxer.utils.BrowserViewGate
import com.fixupxer.utils.ProxyPlatform

/**
 * Internal delegate encapsulating full settings backup export and atomic validated restore.
 *
 * [replaceSettingsSnapshot] is expected to be called under [PreferencesManager]'s monitor lock.
 */
internal class SettingsSnapshotPrefsDelegate(
    private val appContext: Context,
    private val prefs: SharedPreferences,
    private val manager: PreferencesManager,
    private val browserFrontendPrefs: BrowserFrontendPrefsDelegate,
    private val proxyRosterPrefs: ProxyRosterPrefsDelegate,
    private val rememberedRoutesPrefs: RememberedRoutesPrefsDelegate,
) {
    fun exportSettingsSnapshot(): SettingsSnapshot = SettingsSnapshot(
        cleanTracking = manager.isCleanTrackingEnabled(),
        convertTwitter = manager.isConvertTwitterEnabled(),
        convertInstagram = manager.isConvertInstagramEnabled(),
        convertTikTok = manager.isConvertTikTokEnabled(),
        convertBluesky = manager.isConvertBlueskyEnabled(),
        convertFacebook = manager.isConvertFacebookEnabled(),
        convertReddit = manager.isConvertRedditEnabled(),
        convertYoutube = manager.isConvertYoutubeEnabled(),
        convertPinterest = manager.isConvertPinterestEnabled(),
        convertThreads = manager.isConvertThreadsEnabled(),
        customRulesEnabled = manager.areCustomRulesEnabled(),
        historyEnabled = manager.isHistoryEnabled(),
        maxHistoryEntries = manager.getSupportedHistoryLimit(),
        themeMode = manager.getThemeMode(),
        dominantHand = manager.getDominantHand(),
        browserEnabled = manager.isBrowserModeEnabled(),
        showConfigurationStatusWidget = manager.isConfigurationStatusWidgetEnabled(),
        actionMode = manager.getActionMode(),
        actionPriority = manager.getActionPriority(),
        proxySelections = ProxyPlatform.entries.associateWith { manager.getSelectedProxyDomain(it) },
        customProxies = ProxyPlatform.entries.associateWith { manager.getCustomProxies(it) },
        disabledBuiltIns = ProxyPlatform.entries.associateWith { manager.getDisabledBuiltIns(it) },
        browserFrontends = manager.getBrowserFrontendPreferences(),
        rememberedRoutes = manager.getRememberedRoutes(),
        preferredBrowserPackage = manager.getPreferredBrowserPackage(),
        autoCopySharedLinks = manager.isAutoCopySharedLinksEnabled(),
        shareAfterCleanAction = manager.getShareAfterCleanAction(),
    )

    fun replaceSettingsSnapshot(snapshot: SettingsSnapshot): Boolean {
        SettingsSnapshotValidator.validate(snapshot, ownPackageName = appContext.packageName)
        val editor = prefs.edit()
        // Retain the backup field for schema compatibility, but never restore
        // the retired setting that allowed core tracking cleaning to be disabled.
        editor.putBoolean(PreferencesManager.KEY_CLEAN_TRACKING, true)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_TWITTER, snapshot.convertTwitter)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_INSTAGRAM, snapshot.convertInstagram)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_TIKTOK, snapshot.convertTikTok)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_BLUESKY, snapshot.convertBluesky)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_FACEBOOK, snapshot.convertFacebook)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_REDDIT, snapshot.convertReddit)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_YOUTUBE, snapshot.convertYoutube)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_PINTEREST, snapshot.convertPinterest)
        editor.putBoolean(PreferencesManager.KEY_CONVERT_THREADS, snapshot.convertThreads)
        editor.putBoolean(PreferencesManager.KEY_CUSTOM_RULES_ENABLED, snapshot.customRulesEnabled)
        editor.putBoolean(PreferencesManager.KEY_HISTORY_ENABLED, snapshot.historyEnabled)
        editor.putInt(PreferencesManager.KEY_MAX_HISTORY_ENTRIES, snapshot.maxHistoryEntries)
        editor.putString(PreferencesManager.KEY_THEME_MODE, snapshot.themeMode)
        editor.putString(PreferencesManager.KEY_DOMINANT_HAND, snapshot.dominantHand)
        editor.putBoolean(PreferencesManager.KEY_BROWSER_ENABLED, snapshot.browserEnabled)
        editor.putBoolean(
            PreferencesManager.KEY_SHOW_CONFIGURATION_STATUS_WIDGET,
            snapshot.showConfigurationStatusWidget,
        )
        editor.putString(PreferencesManager.KEY_ACTION_MODE, snapshot.actionMode)
        editor.putString(PreferencesManager.KEY_ACTION_PRIORITY, snapshot.actionPriority.joinToString(","))
        if (snapshot.preferredBrowserPackage.isNullOrBlank()) {
            editor.remove(PreferencesManager.KEY_PREFERRED_BROWSER_PACKAGE)
        } else {
            editor.putString(PreferencesManager.KEY_PREFERRED_BROWSER_PACKAGE, snapshot.preferredBrowserPackage)
        }
        editor.putBoolean(PreferencesManager.KEY_AUTO_COPY_SHARED_LINKS, snapshot.autoCopySharedLinks)
        editor.putString(PreferencesManager.KEY_SHARE_AFTER_CLEAN_ACTION, snapshot.shareAfterCleanAction.name)
        ProxyPlatform.entries.forEach { platform ->
            val selection = snapshot.proxySelections[platform]
            if (selection.isNullOrBlank()) {
                editor.remove(PreferencesManager.keyForSelection(platform))
            } else {
                editor.putString(PreferencesManager.keyForSelection(platform), selection)
            }
            val custom = snapshot.customProxies[platform].orEmpty()
            if (custom.isEmpty()) {
                editor.remove(PreferencesManager.keyForCustomProxies(platform))
            } else {
                editor.putString(PreferencesManager.keyForCustomProxies(platform), custom.joinToString(","))
            }
            val disabled = snapshot.disabledBuiltIns[platform].orEmpty()
            if (disabled.isEmpty()) {
                editor.remove(PreferencesManager.keyForDisabledBuiltIns(platform))
            } else {
                editor.putString(PreferencesManager.keyForDisabledBuiltIns(platform), disabled.joinToString(","))
            }
            val browserFrontend = snapshot.browserFrontends.getValue(platform)
            editor.putString(PreferencesManager.keyForBrowserFrontendMode(platform), browserFrontend.mode.name)
            if (browserFrontend.targetId.isNullOrBlank()) {
                editor.remove(PreferencesManager.keyForBrowserFrontendTarget(platform))
            } else {
                editor.putString(PreferencesManager.keyForBrowserFrontendTarget(platform), browserFrontend.targetId)
            }
        }
        editor.putBoolean(PreferencesManager.KEY_BROWSER_FRONTEND_MIGRATED, true)
        editor.putString(
            PreferencesManager.KEY_REMEMBERED_ROUTES,
            rememberedRoutesPrefs.encodeRoutesJson(snapshot.rememberedRoutes),
        )

        val committed = editor.commit()
        browserFrontendPrefs.recordWriteResult(committed)
        if (committed) {
            proxyRosterPrefs.seedProxyRosterFromPrefs()
        }
        BrowserViewGate.invalidate()
        return committed
    }
}

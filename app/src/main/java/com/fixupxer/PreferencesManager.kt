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
import androidx.core.content.edit
import com.fixupxer.backup.RememberedRoute
import com.fixupxer.backup.RememberedRouteValidator
import com.fixupxer.backup.SettingsSnapshot
import com.fixupxer.processing.BrowserFrontendPreference
import com.fixupxer.utils.BrowserViewGate
import com.fixupxer.utils.Constants
import com.fixupxer.utils.FrontendTarget
import com.fixupxer.utils.InstagramProxyStore
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.utils.ProxyRoster
import com.fixupxer.utils.ShareAfterCleanAction
import com.fixupxer.utils.TikTokProxyStore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Manages user preferences for the app.
 *
 * Specialized domains (proxy roster, Browser Mode frontends, remembered routes,
 * and atomic settings backup snapshots) are delegated to cohesive internal helpers
 * while preserving a single public facade and synchronization boundary.
 */
class PreferencesManager(context: Context) {
    companion object {

        // Preference keys (internal for reactive Flow consumers and internal delegates)
        internal const val KEY_CLEAN_TRACKING = "clean_tracking"
        internal const val KEY_CONVERT_TWITTER = "convert_twitter"
        internal const val KEY_CONVERT_INSTAGRAM = "convert_instagram"
        internal const val KEY_CONVERT_TIKTOK = "convert_tiktok"
        internal const val KEY_CONVERT_BLUESKY = "convert_bluesky"
        internal const val KEY_CONVERT_FACEBOOK = "convert_facebook"
        internal const val KEY_CONVERT_REDDIT = "convert_reddit"
        internal const val KEY_CONVERT_YOUTUBE = "convert_youtube"
        internal const val KEY_CONVERT_PINTEREST = "convert_pinterest"
        internal const val KEY_CONVERT_THREADS = "convert_threads"
        private const val KEY_INSTAGRAM_PROXY = "instagram_proxy_domain"
        private const val KEY_CUSTOM_INSTAGRAM_PROXIES = "custom_instagram_proxies"
        private const val KEY_TIKTOK_PROXY = "tiktok_proxy_domain"
        private const val KEY_CUSTOM_TIKTOK_PROXIES = "custom_tiktok_proxies"
        internal const val KEY_HISTORY_ENABLED = "history_enabled"
        internal const val KEY_MAX_HISTORY_ENTRIES = "max_history_entries"
        private const val DEFAULT_MAX_HISTORY_ENTRIES = 100
        internal const val KEY_THEME_MODE = "theme_mode"
        internal const val KEY_DOMINANT_HAND = "dominant_hand"
        internal const val KEY_CUSTOM_RULES_ENABLED = "custom_rules_enabled"

        // Theme mode values
        const val THEME_MODE_SYSTEM = "system"
        const val THEME_MODE_LIGHT = "light"
        const val THEME_MODE_DARK = "dark"

        // Dominant hand values
        const val DOMINANT_HAND_RIGHT = "right"
        const val DOMINANT_HAND_LEFT = "left"

        // Browser mode keys
        internal const val KEY_BROWSER_ENABLED = "browser_enabled"
        internal const val KEY_ACTION_MODE = "action_mode"
        internal const val KEY_ACTION_PRIORITY = "action_priority"
        internal const val KEY_PREFERRED_BROWSER_PACKAGE = "preferred_browser_package"
        internal const val KEY_SHOW_CONFIGURATION_STATUS_WIDGET = "show_configuration_status_widget"
        internal const val KEY_AUTO_COPY_SHARED_LINKS = "auto_copy_shared_links"
        internal const val KEY_SHARE_AFTER_CLEAN_ACTION = "share_after_clean_action"

        // Browser mode conversion keys (retained for v2 migration)
        internal const val KEY_BROWSER_CONVERT_TWITTER = "browser_convert_twitter"
        private const val KEY_BROWSER_CONVERT_INSTAGRAM = "browser_convert_instagram"
        private const val KEY_BROWSER_CONVERT_FACEBOOK = "browser_convert_facebook"
        private const val KEY_BROWSER_CONVERT_TIKTOK = "browser_convert_tiktok"
        internal const val KEY_BROWSER_CONVERT_BLUESKY = "browser_convert_bluesky"
        internal const val KEY_BROWSER_CONVERT_REDDIT = "browser_convert_reddit"
        private const val KEY_BROWSER_CONVERT_YOUTUBE = "browser_convert_youtube"
        internal const val KEY_BROWSER_CONVERT_PINTEREST = "browser_convert_pinterest"
        private const val KEY_BROWSER_CONVERT_THREADS = "browser_convert_threads"

        // Action mode constants
        const val ACTION_MODE_ASK = "ask"
        const val ACTION_MODE_PRIORITY = "priority"

        // Action types
        const val ACTION_NATIVE_APP = "native_app"
        const val ACTION_BROWSER = "browser"
        const val ACTION_SHARE_MENU = "share_menu"
        const val ACTION_CLIPBOARD = "clipboard"

        internal fun keyForSelection(platform: ProxyPlatform): String = when (platform) {
            ProxyPlatform.INSTAGRAM -> KEY_INSTAGRAM_PROXY
            ProxyPlatform.TIKTOK -> KEY_TIKTOK_PROXY
            ProxyPlatform.X -> "proxy_selection_x"
            ProxyPlatform.FACEBOOK -> "proxy_selection_facebook"
            ProxyPlatform.BLUESKY -> "proxy_selection_bluesky"
            ProxyPlatform.REDDIT -> "proxy_selection_reddit"
            ProxyPlatform.YOUTUBE -> "proxy_selection_youtube"
            ProxyPlatform.PINTEREST -> "proxy_selection_pinterest"
            ProxyPlatform.THREADS -> "proxy_selection_threads"
        }

        internal fun keyForCustomProxies(platform: ProxyPlatform): String = when (platform) {
            ProxyPlatform.INSTAGRAM -> KEY_CUSTOM_INSTAGRAM_PROXIES
            ProxyPlatform.TIKTOK -> KEY_CUSTOM_TIKTOK_PROXIES
            else -> "custom_proxies_${platform.name.lowercase()}"
        }

        internal fun keyForDisabledBuiltIns(platform: ProxyPlatform): String =
            "disabled_builtin_proxies_${platform.name.lowercase()}"

        internal fun keyForBrowserPrivacyTarget(platform: ProxyPlatform): String =
            "browser_privacy_target_${platform.name.lowercase()}"

        internal fun keyForBrowserFrontendMode(platform: ProxyPlatform): String =
            "browser_frontend_mode_${platform.name.lowercase()}"

        internal fun keyForBrowserFrontendTarget(platform: ProxyPlatform): String =
            "browser_frontend_target_${platform.name.lowercase()}"

        internal const val KEY_BROWSER_FRONTEND_MIGRATED = "browser_frontend_preferences_v2_migrated"

        internal const val KEY_REMEMBERED_ROUTES = "remembered_routes"

        private const val PREFS_NAME = "FixupXerPrefs"

        internal fun readCsvList(prefs: SharedPreferences, key: String): List<String> {
            val stored = prefs.getString(key, null)
            return if (stored.isNullOrEmpty()) emptyList() else stored.split(",").filter { it.isNotBlank() }
        }

        internal fun readCsvSet(prefs: SharedPreferences, key: String): Set<String> {
            val stored = prefs.getString(key, null)
            return if (stored.isNullOrEmpty()) emptySet() else stored.split(",").filter { it.isNotBlank() }.toSet()
        }
    }

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val rememberedRoutesPrefs = RememberedRoutesPrefsDelegate(appContext, prefs)
    private val browserFrontendPrefs = BrowserFrontendPrefsDelegate(prefs, this)
    private val proxyRosterPrefs = ProxyRosterPrefsDelegate(prefs, browserFrontendPrefs)
    private val settingsSnapshotPrefs = SettingsSnapshotPrefsDelegate(
        appContext = appContext,
        prefs = prefs,
        manager = this,
        browserFrontendPrefs = browserFrontendPrefs,
        proxyRosterPrefs = proxyRosterPrefs,
        rememberedRoutesPrefs = rememberedRoutesPrefs,
    )

    /**
     * Reactive stream for a boolean preference. Emits the current value immediately,
     * then on every subsequent change to [key].
     */
    fun booleanFlow(key: String, default: Boolean): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == key) {
                trySend(prefs.getBoolean(key, default))
            }
        }
        trySend(prefs.getBoolean(key, default))
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    init {
        enforceTrackingCleaningEnabled()
        migrateConvertFacebookIfNeeded()
        proxyRosterPrefs.migrateRetiredFrontendsIfNeeded()
        browserFrontendPrefs.migrateIfNeeded()
        proxyRosterPrefs.seedProxyRosterFromPrefs()
    }

    private fun enforceTrackingCleaningEnabled() {
        if (!prefs.getBoolean(KEY_CLEAN_TRACKING, true)) {
            prefs.edit { putBoolean(KEY_CLEAN_TRACKING, true) }
        }
    }

    private fun migrateConvertFacebookIfNeeded() {
        if (!prefs.contains(KEY_CONVERT_FACEBOOK)) {
            prefs.edit {
                putBoolean(KEY_CONVERT_FACEBOOK, prefs.getBoolean(KEY_CONVERT_INSTAGRAM, true))
            }
        }
    }

    // ---------------------------------------------------------------------
    // Proxy selections, custom domains, and disabled built-in targets
    // ---------------------------------------------------------------------

    /**
     * Returns the stored proxy domain when it maps to an active target; otherwise the
     * platform default if still active; otherwise the first active target; otherwise null.
     */
    fun getSelectedProxyDomain(platform: ProxyPlatform): String? =
        proxyRosterPrefs.getSelectedProxyDomain(platform)

    fun setSelectedProxyDomain(platform: ProxyPlatform, domain: String) =
        proxyRosterPrefs.setSelectedProxyDomain(platform, domain)

    fun clearSelectedProxyDomain(platform: ProxyPlatform) =
        proxyRosterPrefs.clearSelectedProxyDomain(platform)

    fun getCustomProxies(platform: ProxyPlatform): List<String> =
        proxyRosterPrefs.getCustomProxies(platform)

    @Synchronized
    fun addCustomProxy(platform: ProxyPlatform, domain: String) =
        proxyRosterPrefs.addCustomProxy(platform, domain)

    @Synchronized
    fun removeCustomProxy(platform: ProxyPlatform, domain: String) =
        proxyRosterPrefs.removeCustomProxy(platform, domain)

    fun getDisabledBuiltIns(platform: ProxyPlatform): Set<String> =
        proxyRosterPrefs.getDisabledBuiltIns(platform)

    @Synchronized
    fun disableBuiltIn(platform: ProxyPlatform, id: String) =
        proxyRosterPrefs.disableBuiltIn(platform, id)

    @Synchronized
    fun enableBuiltIn(platform: ProxyPlatform, id: String) =
        proxyRosterPrefs.enableBuiltIn(platform, id)

    @Synchronized
    fun restoreBuiltIns(platform: ProxyPlatform) =
        proxyRosterPrefs.restoreBuiltIns(platform)

    /**
     * Re-enables only the built-in READER targets for [platform]. Disabled embed or
     * automatic targets stay disabled: Browser privacy recovery needs Readers and must
     * not resurrect targets the user removed from the Main/Share pickers.
     */
    @Synchronized
    fun restoreBuiltInReaders(platform: ProxyPlatform) =
        proxyRosterPrefs.restoreBuiltInReaders(platform)

    /**
     * Overwrites the disabled built-in set for [platform] in both prefs and
     * [ProxyRoster]. Used to roll back an unsaved in-dialog roster restore.
     */
    @Synchronized
    fun setDisabledBuiltIns(platform: ProxyPlatform, ids: Set<String>) =
        proxyRosterPrefs.setDisabledBuiltIns(platform, ids)

    // ---------------------------------------------------------------------
    // Platform conversion toggles & legacy IG/TikTok convenience facades
    // ---------------------------------------------------------------------

    /** Tracking cleaning is a core app invariant and cannot be disabled. */
    fun isCleanTrackingEnabled(): Boolean = true

    /** Check if Twitter/X URL conversion is enabled. */
    fun isConvertTwitterEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_TWITTER, true)

    /** Set whether Twitter/X URL conversion is enabled. */
    fun setConvertTwitterEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_TWITTER, enabled) }
    }

    /** Check if Instagram URL conversion is enabled. */
    fun isConvertInstagramEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_INSTAGRAM, true)

    /** Set whether Instagram URL conversion is enabled. */
    fun setConvertInstagramEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_INSTAGRAM, enabled) }
    }

    /** Check if TikTok URL conversion is enabled. */
    fun isConvertTikTokEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_TIKTOK, true)

    /** Set whether TikTok URL conversion is enabled. */
    fun setConvertTikTokEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_TIKTOK, enabled) }
    }

    /** Check if Bluesky post URL conversion is enabled. */
    fun isConvertBlueskyEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_BLUESKY, true)

    /** Set whether Bluesky post URL conversion is enabled. */
    fun setConvertBlueskyEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_BLUESKY, enabled) }
    }

    /** Check if Facebook URL conversion is enabled (independent from Instagram since v2). */
    fun isConvertFacebookEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_FACEBOOK, true)

    /** Set whether Facebook URL conversion is enabled. */
    fun setConvertFacebookEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_FACEBOOK, enabled) }
    }

    fun isConvertRedditEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_REDDIT, false)

    fun setConvertRedditEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_REDDIT, enabled) }
    }

    fun isConvertYoutubeEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_YOUTUBE, false)

    fun setConvertYoutubeEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_YOUTUBE, enabled) }
    }

    fun isConvertPinterestEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_PINTEREST, false)

    fun setConvertPinterestEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_PINTEREST, enabled) }
    }

    fun isConvertThreadsEnabled(): Boolean = prefs.getBoolean(KEY_CONVERT_THREADS, false)

    fun setConvertThreadsEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CONVERT_THREADS, enabled) }
    }

    /**
     * Get the currently selected Instagram embed proxy domain.
     * Returns empty string when no active target exists (conversion no-op).
     */
    fun getInstagramProxy(): String = getSelectedProxyDomain(ProxyPlatform.INSTAGRAM) ?: ""

    /**
     * Set the selected Instagram embed proxy domain. Must be one of the active
     * proxies (fixed roster or a saved custom proxy); anything else is ignored.
     */
    fun setInstagramProxy(domain: String) {
        setSelectedProxyDomain(ProxyPlatform.INSTAGRAM, domain)
    }

    /** User-defined custom Instagram proxies (persisted comma-separated). */
    fun getCustomInstagramProxies(): List<String> = getCustomProxies(ProxyPlatform.INSTAGRAM)

    /**
     * Add a custom Instagram proxy. The caller is expected to pass a domain that
     * already passed [InstagramProxyStore] normalization + validation.
     */
    fun addCustomInstagramProxy(domain: String) {
        addCustomProxy(ProxyPlatform.INSTAGRAM, domain)
    }

    /**
     * Remove a custom Instagram proxy. If it was the selected proxy,
     * [getInstagramProxy] transparently falls back to the next active target.
     */
    fun removeCustomInstagramProxy(domain: String) {
        removeCustomProxy(ProxyPlatform.INSTAGRAM, domain)
    }

    /**
     * Get the currently selected TikTok embed proxy domain.
     * Returns empty string when no active target exists (conversion no-op).
     */
    fun getTikTokProxy(): String = getSelectedProxyDomain(ProxyPlatform.TIKTOK) ?: ""

    /**
     * Set the selected TikTok embed proxy domain. Must be one of the active
     * proxies (fixed roster or a saved custom proxy); anything else is ignored.
     */
    fun setTikTokProxy(domain: String) {
        setSelectedProxyDomain(ProxyPlatform.TIKTOK, domain)
    }

    /** User-defined custom TikTok proxies (persisted comma-separated). */
    fun getCustomTikTokProxies(): List<String> = getCustomProxies(ProxyPlatform.TIKTOK)

    /**
     * Add a custom TikTok proxy. The caller is expected to pass a domain that
     * already passed [TikTokProxyStore] normalization + validation.
     */
    fun addCustomTikTokProxy(domain: String) {
        addCustomProxy(ProxyPlatform.TIKTOK, domain)
    }

    /**
     * Remove a custom TikTok proxy. If it was the selected proxy,
     * [getTikTokProxy] transparently falls back to the next active target.
     */
    fun removeCustomTikTokProxy(domain: String) {
        removeCustomProxy(ProxyPlatform.TIKTOK, domain)
    }

    // ---------------------------------------------------------------------
    // Appearance, custom rules, share actions, and history settings
    // ---------------------------------------------------------------------

    /**
     * Get the selected theme mode: [THEME_MODE_SYSTEM] (default), [THEME_MODE_LIGHT]
     * or [THEME_MODE_DARK].
     */
    fun getThemeMode(): String {
        return when (val stored = prefs.getString(KEY_THEME_MODE, THEME_MODE_SYSTEM)) {
            THEME_MODE_LIGHT, THEME_MODE_DARK, THEME_MODE_SYSTEM -> stored
            // Unknown value (corrupted prefs / backup restore from a newer
            // version) — fall back to following the system.
            else -> THEME_MODE_SYSTEM
        }
    }

    /** Persist the selected theme mode. */
    fun setThemeMode(mode: String) {
        prefs.edit { putString(KEY_THEME_MODE, mode) }
    }

    /** Returns the selected dominant hand. Unknown values safely fall back to right-handed. */
    fun getDominantHand(): String {
        return when (val stored = prefs.getString(KEY_DOMINANT_HAND, DOMINANT_HAND_RIGHT)) {
            DOMINANT_HAND_RIGHT, DOMINANT_HAND_LEFT -> stored
            else -> DOMINANT_HAND_RIGHT
        }
    }

    /** Persists only supported dominant-hand values. */
    fun setDominantHand(hand: String) {
        if (hand != DOMINANT_HAND_RIGHT && hand != DOMINANT_HAND_LEFT) return
        prefs.edit { putString(KEY_DOMINANT_HAND, hand) }
    }

    fun areCustomRulesEnabled(): Boolean = prefs.getBoolean(KEY_CUSTOM_RULES_ENABLED, false)

    fun setCustomRulesEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_CUSTOM_RULES_ENABLED, enabled) }
        BrowserViewGate.invalidate()
    }

    fun isAutoCopySharedLinksEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_COPY_SHARED_LINKS, false)

    fun setAutoCopySharedLinksEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_COPY_SHARED_LINKS, enabled) }
    }

    fun getShareAfterCleanAction(): ShareAfterCleanAction =
        prefs.getString(KEY_SHARE_AFTER_CLEAN_ACTION, null)
            ?.let { stored -> ShareAfterCleanAction.entries.firstOrNull { it.name == stored } }
            ?: ShareAfterCleanAction.SHOW_RESULT

    fun setShareAfterCleanAction(action: ShareAfterCleanAction) {
        prefs.edit { putString(KEY_SHARE_AFTER_CLEAN_ACTION, action.name) }
    }

    fun customRulesEnabledFlow(): Flow<Boolean> = booleanFlow(KEY_CUSTOM_RULES_ENABLED, false)

    /** Check if history is enabled. */
    fun isHistoryEnabled(): Boolean = prefs.getBoolean(KEY_HISTORY_ENABLED, true) // Enabled by default

    /** Set whether history is enabled. */
    fun setHistoryEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_HISTORY_ENABLED, enabled) }
    }

    /** Get maximum number of history entries to keep. */
    fun getMaxHistoryEntries(): Int = prefs.getInt(KEY_MAX_HISTORY_ENTRIES, DEFAULT_MAX_HISTORY_ENTRIES)

    /**
     * Returns the raw legacy value only when it is outside the currently supported range.
     * The value remains in preferences until the user explicitly accepts normalization.
     */
    fun getPendingLegacyHistoryLimit(): Int? =
        getMaxHistoryEntries().takeUnless {
            it in Constants.MIN_HISTORY_ENTRIES..Constants.MAX_HISTORY_ENTRIES
        }

    fun isHistoryLimitMigrationPending(): Boolean = getPendingLegacyHistoryLimit() != null

    fun getSupportedHistoryLimit(): Int =
        getMaxHistoryEntries().coerceIn(
            Constants.MIN_HISTORY_ENTRIES,
            Constants.MAX_HISTORY_ENTRIES,
        )

    internal fun restorePendingLegacyHistoryLimitForRollback(limit: Int?): Boolean {
        if (limit == null) return true
        require(limit !in Constants.MIN_HISTORY_ENTRIES..Constants.MAX_HISTORY_ENTRIES)
        return prefs.edit().putInt(KEY_MAX_HISTORY_ENTRIES, limit).commit()
    }

    /** Set maximum number of history entries to keep. */
    fun setMaxHistoryEntries(maxEntries: Int) {
        require(maxEntries in Constants.MIN_HISTORY_ENTRIES..Constants.MAX_HISTORY_ENTRIES) {
            "History limit is outside the supported range"
        }
        prefs.edit { putInt(KEY_MAX_HISTORY_ENTRIES, maxEntries) }
    }

    // ---------------------------------------------------------------------
    // Browser Mode settings & routing preferences
    // ---------------------------------------------------------------------

    /** Check if browser mode is enabled. */
    fun isBrowserModeEnabled(): Boolean = prefs.getBoolean(KEY_BROWSER_ENABLED, false)

    /** Set whether browser mode is enabled. */
    fun setBrowserModeEnabled(enabled: Boolean): Boolean {
        val committed = prefs.edit().putBoolean(KEY_BROWSER_ENABLED, enabled).commit()
        BrowserViewGate.invalidate()
        return committed
    }

    fun isConfigurationStatusWidgetEnabled(): Boolean =
        prefs.getBoolean(KEY_SHOW_CONFIGURATION_STATUS_WIDGET, true)

    fun setConfigurationStatusWidgetEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SHOW_CONFIGURATION_STATUS_WIDGET, enabled) }
    }

    /** Get the action mode (ask or priority). */
    fun getActionMode(): String = prefs.getString(KEY_ACTION_MODE, ACTION_MODE_ASK) ?: ACTION_MODE_ASK

    /** Set the action mode. */
    fun setActionMode(mode: String) {
        prefs.edit { putString(KEY_ACTION_MODE, mode) }
        BrowserViewGate.invalidate()
    }

    /** Get the action priority list. */
    fun getActionPriority(): List<String> {
        val priorityString = prefs.getString(KEY_ACTION_PRIORITY, null)
        return if (priorityString.isNullOrEmpty()) {
            listOf(ACTION_NATIVE_APP, ACTION_BROWSER, ACTION_SHARE_MENU, ACTION_CLIPBOARD)
        } else {
            priorityString.split(",")
        }
    }

    /** Set the action priority list. */
    fun setActionPriority(priority: List<String>) {
        prefs.edit { putString(KEY_ACTION_PRIORITY, priority.joinToString(",")) }
        BrowserViewGate.invalidate()
    }

    /**
     * Package selected for Browser actions. A null value means that Browser actions
     * should ask every time; the package is intentionally retained even when it is
     * temporarily unavailable so an uninstall does not silently rewrite user intent.
     */
    fun getPreferredBrowserPackage(): String? =
        prefs.getString(KEY_PREFERRED_BROWSER_PACKAGE, null)?.takeIf { it.isNotBlank() }

    fun setPreferredBrowserPackage(packageName: String?): Boolean {
        if (packageName != null && !RememberedRouteValidator.canSaveRoute(appContext, packageName)) {
            return false
        }
        val editor = prefs.edit()
        if (packageName.isNullOrBlank()) editor.remove(KEY_PREFERRED_BROWSER_PACKAGE)
        else editor.putString(KEY_PREFERRED_BROWSER_PACKAGE, packageName)
        val committed = editor.commit()
        if (committed) BrowserViewGate.invalidate()
        return committed
    }

    fun getBrowserFrontendPreferences(): Map<ProxyPlatform, BrowserFrontendPreference> =
        browserFrontendPrefs.getPreferences()

    /** True when persisted Browser state cannot be interpreted without silently changing it. */
    fun hasInvalidBrowserFrontendPreferences(): Boolean =
        browserFrontendPrefs.hasInvalidPreferences()

    /**
     * Atomically saves only touched Browser choices and optional built-in restores.
     * The write is rejected if any touched platform changed since [expected] was captured.
     */
    @Synchronized
    fun saveBrowserFrontendPreferences(
        changes: Map<ProxyPlatform, BrowserFrontendPreference>,
        expected: Map<ProxyPlatform, BrowserFrontendPreference>,
        restoreBuiltInIds: Map<ProxyPlatform, Set<String>> = emptyMap(),
        customProxyOverrides: Map<ProxyPlatform, List<String>> = emptyMap(),
        expectedCustomProxies: Map<ProxyPlatform, List<String>> = emptyMap(),
        disabledBuiltInOverrides: Map<ProxyPlatform, Set<String>> = emptyMap(),
        expectedDisabledBuiltIns: Map<ProxyPlatform, Set<String>> = emptyMap(),
        selectedProxyDomains: Map<ProxyPlatform, String?> = emptyMap(),
        expectedSelectedProxyDomains: Map<ProxyPlatform, String?> = emptyMap(),
    ): Boolean = browserFrontendPrefs.savePreferences(
        changes = changes,
        expected = expected,
        restoreBuiltInIds = restoreBuiltInIds,
        customProxyOverrides = customProxyOverrides,
        expectedCustomProxies = expectedCustomProxies,
        disabledBuiltInOverrides = disabledBuiltInOverrides,
        expectedDisabledBuiltIns = expectedDisabledBuiltIns,
        selectedProxyDomains = selectedProxyDomains,
        expectedSelectedProxyDomains = expectedSelectedProxyDomains,
    )

    fun browserFrontendFingerprint(): String = browserFrontendPrefs.fingerprint()

    // Compatibility adapters for callers being migrated to the map API.
    fun isBrowserConvertTwitterEnabled(): Boolean = isBrowserPrivacyConversionEnabled(ProxyPlatform.X)
    fun setBrowserConvertTwitterEnabled(enabled: Boolean) =
        browserFrontendPrefs.setLegacyBrowserReaderEnabled(ProxyPlatform.X, enabled)
    fun isBrowserConvertBlueskyEnabled(): Boolean =
        isBrowserPrivacyConversionEnabled(ProxyPlatform.BLUESKY)
    fun setBrowserConvertBlueskyEnabled(enabled: Boolean) =
        browserFrontendPrefs.setLegacyBrowserReaderEnabled(ProxyPlatform.BLUESKY, enabled)
    fun isBrowserConvertRedditEnabled(): Boolean =
        isBrowserPrivacyConversionEnabled(ProxyPlatform.REDDIT)
    fun setBrowserConvertRedditEnabled(enabled: Boolean) =
        browserFrontendPrefs.setLegacyBrowserReaderEnabled(ProxyPlatform.REDDIT, enabled)
    fun isBrowserConvertPinterestEnabled(): Boolean =
        isBrowserPrivacyConversionEnabled(ProxyPlatform.PINTEREST)
    fun setBrowserConvertPinterestEnabled(enabled: Boolean) =
        browserFrontendPrefs.setLegacyBrowserReaderEnabled(ProxyPlatform.PINTEREST, enabled)

    fun isBrowserPrivacyConversionEnabled(platform: ProxyPlatform): Boolean =
        browserFrontendPrefs.isBrowserPrivacyConversionEnabled(platform)

    fun setBrowserPrivacyTargetId(platform: ProxyPlatform, targetId: String) =
        browserFrontendPrefs.setBrowserPrivacyTargetId(platform, targetId)

    fun getBrowserPrivacyTargetId(platform: ProxyPlatform): String? =
        browserFrontendPrefs.getBrowserPrivacyTargetId(platform)

    fun resolveBrowserPrivacyTarget(platform: ProxyPlatform): FrontendTarget? =
        browserFrontendPrefs.resolveBrowserPrivacyTarget(platform)

    fun resolveBrowserPrivacySelections(): Map<ProxyPlatform, String?> =
        browserFrontendPrefs.resolveBrowserPrivacySelections()

    // ---------------------------------------------------------------------
    // Remembered per-host routes
    // ---------------------------------------------------------------------

    fun normalizeRoutingHost(raw: String?): String? = rememberedRoutesPrefs.normalizeRoutingHost(raw)

    fun getRememberedRoutes(): Map<String, RememberedRoute> = rememberedRoutesPrefs.getRememberedRoutes()

    fun getRememberedRoute(host: String): RememberedRoute? = rememberedRoutesPrefs.getRememberedRoute(host)

    fun getRememberedRouteCount(): Int = rememberedRoutesPrefs.getRememberedRouteCount()

    fun setRememberedRoute(host: String, route: RememberedRoute): Boolean =
        rememberedRoutesPrefs.setRememberedRoute(host, route)

    fun removeRememberedRoute(host: String) = rememberedRoutesPrefs.removeRememberedRoute(host)

    fun clearRememberedRoutes() = rememberedRoutesPrefs.clearRememberedRoutes()

    // ---------------------------------------------------------------------
    // Full settings backup snapshot export / restore
    // ---------------------------------------------------------------------

    fun exportSettingsSnapshot(): SettingsSnapshot = settingsSnapshotPrefs.exportSettingsSnapshot()

    /**
     * Replaces all backed-up settings atomically. Validates the whole snapshot
     * up front (throwing on any semantic problem, including own-package routes)
     * so an invalid snapshot is never partially written.
     */
    @Synchronized
    fun replaceSettingsSnapshot(snapshot: SettingsSnapshot): Boolean =
        settingsSnapshotPrefs.replaceSettingsSnapshot(snapshot)
}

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
import androidx.room.Room
import com.fixupxer.backup.LocalBackupCodec
import com.fixupxer.backup.LocalBackupManager
import com.fixupxer.data.database.FixupXerDatabase
import com.fixupxer.domain.repository.HistoryRepository
import com.fixupxer.processing.BrowserConversionMode
import com.fixupxer.processing.BrowserFrontendPreference
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.rules.CustomRuleEngine
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.RedirectDecodeMode
import com.fixupxer.rules.RuleAction
import com.fixupxer.rules.RuleActionExecutor
import com.fixupxer.rules.RuleBundleCodec
import com.fixupxer.rules.RuleCompiler
import com.fixupxer.rules.RuleMatcher
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleScope
import com.fixupxer.rules.RuleSnapshot
import com.fixupxer.rules.RuleTestVector
import com.fixupxer.rules.RuleVectorRunner
import com.fixupxer.utils.BrowserModeUtils
import com.fixupxer.utils.BrowserViewGate
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.utils.ProxyRoster
import com.fixupxer.utils.ShareAfterCleanAction
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.UUID

/**
 * Verifies that locale-sensitive case folding (Turkish/Azerbaijani dotted/dotless I)
 * cannot corrupt persisted preferences, custom rules, URL normalization, or JSON
 * backup/restore round-trips across `en-US`, `tr-TR`, and `az-AZ`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LocaleRoundTripRegressionTest {

    private lateinit var originalLocale: Locale
    private lateinit var context: Context
    private lateinit var database: FixupXerDatabase
    private lateinit var historyRepository: HistoryRepository

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        BrowserViewGate.resetForTests()
        ProxyRoster.reset()
        context = RuntimeEnvironment.getApplication().applicationContext
        context.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE).edit().clear().commit()
        BrowserModeUtils.setBrowserAliasEnabled(context, false)
        database = Room.inMemoryDatabaseBuilder(context, FixupXerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        historyRepository = mock()
    }

    @After
    fun tearDown() {
        try {
            database.close()
        } finally {
            ProxyRoster.reset()
            BrowserViewGate.resetForTests()
            Locale.setDefault(originalLocale)
        }
    }

    private fun createStack(): Triple<PreferencesManager, CustomRuleRepository, LocalBackupManager> {
        val prefs = PreferencesManager(context)
        val codec = RuleBundleCodec()
        val normalizer = UrlNormalizer()
        val compiler = RuleCompiler()
        val engine = CustomRuleEngine(RuleMatcher(normalizer), RuleActionExecutor(normalizer))
        val repo = CustomRuleRepository(
            database = database,
            ruleDao = database.customRuleDao(),
            snapshotDao = database.ruleSnapshotDao(),
            codec = codec,
            compiler = compiler,
            vectorRunner = RuleVectorRunner(compiler, engine),
            preferences = prefs,
        )
        val backupManager = LocalBackupManager(
            context = context,
            preferencesManager = prefs,
            customRuleRepository = repo,
            ruleBundleCodec = codec,
            backupCodec = LocalBackupCodec(codec),
            historyRepository = historyRepository,
        )
        return Triple(prefs, repo, backupManager)
    }

    @Test
    fun `preferences, custom rules, and JSON backup round-trip losslessly across en-US, tr-TR, and az-AZ`() = runTest {
        val localePairs = listOf(
            Locale.forLanguageTag("en-US") to Locale.forLanguageTag("tr-TR"),
            Locale.forLanguageTag("tr-TR") to Locale.forLanguageTag("en-US"),
            Locale.forLanguageTag("az-AZ") to Locale.forLanguageTag("en-US"),
            Locale.forLanguageTag("tr-TR") to Locale.forLanguageTag("az-AZ"),
            Locale.forLanguageTag("en-US") to Locale.forLanguageTag("az-AZ"),
        )

        for ((saveLocale, loadLocale) in localePairs) {
            context.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE).edit().clear().commit()
            ProxyRoster.reset()
            database.clearAllTables()

            // 1. Save preferences + rules + export JSON backup in saveLocale
            Locale.setDefault(saveLocale)
            val (savePrefs, saveRepo, saveBackup) = createStack()
            val igCustom = ProxyRoster.normalizeCustomProxyInput("IG-MIRROR.EXAMPLE")
            val tkCustom = ProxyRoster.normalizeCustomProxyInput("TIK-MIRROR.EXAMPLE")
            val fbCustom = ProxyRoster.normalizeCustomProxyInput("FB-MIRROR.EXAMPLE")
            assertEquals("ig-mirror.example", igCustom)
            assertEquals("tik-mirror.example", tkCustom)
            assertEquals("fb-mirror.example", fbCustom)
            savePrefs.addCustomProxy(ProxyPlatform.INSTAGRAM, igCustom)
            savePrefs.addCustomProxy(ProxyPlatform.TIKTOK, tkCustom)
            savePrefs.addCustomProxy(ProxyPlatform.FACEBOOK, fbCustom)
            savePrefs.setConvertInstagramEnabled(true)
            savePrefs.setConvertTikTokEnabled(true)
            savePrefs.setConvertPinterestEnabled(true)
            savePrefs.setSelectedProxyDomain(ProxyPlatform.INSTAGRAM, igCustom)
            savePrefs.setShareAfterCleanAction(ShareAfterCleanAction.SHARE)
            savePrefs.setAutoCopySharedLinksEnabled(true)
            savePrefs.setDominantHand(PreferencesManager.DOMINANT_HAND_LEFT)
            savePrefs.setThemeMode(PreferencesManager.THEME_MODE_DARK)
            val initialBrowserPrefs = savePrefs.getBrowserFrontendPreferences()
            val updatedBrowserPrefs = initialBrowserPrefs.toMutableMap().apply {
                this[ProxyPlatform.INSTAGRAM] =
                    BrowserFrontendPreference(BrowserConversionMode.CUSTOM, "custom:$igCustom")
                this[ProxyPlatform.X] =
                    BrowserFrontendPreference(BrowserConversionMode.READER, "x_xcancel")
                this[ProxyPlatform.FACEBOOK] =
                    BrowserFrontendPreference(BrowserConversionMode.CUSTOM, "custom:$fbCustom")
            }
            assertTrue(savePrefs.saveBrowserFrontendPreferences(updatedBrowserPrefs, initialBrowserPrefs))
            savePrefs.setCustomRulesEnabled(true)

            val rule = CustomUrlRule(
                id = UUID.randomUUID().toString(),
                name = "Turkish I Rule",
                enabled = true,
                sortOrder = 0,
                phase = RulePhase.POST_CLEAN,
                contexts = setOf(ProcessingProfile.MAIN, ProcessingProfile.SHARE, ProcessingProfile.BROWSER),
                includeScope = RuleScope.ExactHost("INSTAGRAM.EXAMPLE"),
                action = RuleAction.RemoveParams(listOf("IGSHID", "SI"), ignoreCase = true),
                testVectors = listOf(
                    RuleTestVector(
                        input = "https://instagram.example/p/1?IGSHID=abc&si=def&keep=1",
                        expected = "https://instagram.example/p/1?keep=1",
                    ),
                ),
            )
            val redirectRule = CustomUrlRule(
                id = UUID.randomUUID().toString(),
                name = "Redirect I Rule",
                enabled = true,
                sortOrder = 1,
                phase = RulePhase.PRE_CLEAN,
                contexts = setOf(ProcessingProfile.MAIN),
                includeScope = RuleScope.DomainAndSubdomains("LINK.EXAMPLE"),
                action = RuleAction.ExtractRedirect(
                    parameterName = "URI",
                    decodeMode = RedirectDecodeMode.PERCENT_ONCE,
                    ignoreCase = true,
                ),
            )
            saveRepo.save(rule)
            saveRepo.save(redirectRule)
            val backupJson = saveBackup.exportJson()

            // 2. Load existing SharedPreferences + Room directly in loadLocale
            Locale.setDefault(loadLocale)
            ProxyRoster.reset()
            val (loadPrefs, loadRepo, _) = createStack()
            assertEquals("ig-mirror.example", loadPrefs.getSelectedProxyDomain(ProxyPlatform.INSTAGRAM))
            assertEquals(ShareAfterCleanAction.SHARE, loadPrefs.getShareAfterCleanAction())
            assertEquals(PreferencesManager.DOMINANT_HAND_LEFT, loadPrefs.getDominantHand())
            assertEquals(PreferencesManager.THEME_MODE_DARK, loadPrefs.getThemeMode())
            assertEquals(
                BrowserFrontendPreference(BrowserConversionMode.CUSTOM, "custom:ig-mirror.example"),
                loadPrefs.getBrowserFrontendPreferences()[ProxyPlatform.INSTAGRAM],
            )
            assertEquals(
                BrowserFrontendPreference(BrowserConversionMode.READER, "x_xcancel"),
                loadPrefs.getBrowserFrontendPreferences()[ProxyPlatform.X],
            )
            assertEquals(
                BrowserFrontendPreference(BrowserConversionMode.CUSTOM, "custom:fb-mirror.example"),
                loadPrefs.getBrowserFrontendPreferences()[ProxyPlatform.FACEBOOK],
            )
            val loadedRules = loadRepo.getRules()
            assertEquals(2, loadedRules.size)
            assertEquals(rule.id, loadedRules[0].id)
            assertEquals(redirectRule.id, loadedRules[1].id)

            // 3. Wipe state and restore the exported JSON backup in loadLocale
            context.getSharedPreferences("FixupXerPrefs", Context.MODE_PRIVATE).edit().clear().commit()
            ProxyRoster.reset()
            database.clearAllTables()
            val (restoredPrefs, restoredRepo, restoredBackup) = createStack()
            val preview = restoredBackup.previewRestore(backupJson)
            assertNotNull(preview)
            assertEquals(2, preview.ruleCount)
            assertTrue(restoredBackup.restore(backupJson).isSuccess)

            assertEquals("ig-mirror.example", restoredPrefs.getSelectedProxyDomain(ProxyPlatform.INSTAGRAM))
            assertTrue(restoredPrefs.getCustomProxies(ProxyPlatform.TIKTOK).contains("tik-mirror.example"))
            assertEquals(ShareAfterCleanAction.SHARE, restoredPrefs.getShareAfterCleanAction())
            assertEquals(
                BrowserFrontendPreference(BrowserConversionMode.CUSTOM, "custom:fb-mirror.example"),
                restoredPrefs.getBrowserFrontendPreferences()[ProxyPlatform.FACEBOOK],
            )
            val restoredRules = restoredRepo.getRules()
            assertEquals(2, restoredRules.size)
            assertEquals(rule.action, restoredRules[0].action)
            assertEquals(redirectRule.action, restoredRules[1].action)
        }
    }

    @Test
    fun `UrlNormalizer and CustomRuleEngine keep ASCII case folding under tr-TR and az-AZ`() {
        val normalizer = UrlNormalizer()
        val compiler = RuleCompiler()
        val engine = CustomRuleEngine(RuleMatcher(normalizer), RuleActionExecutor(normalizer))
        val rule = CustomUrlRule(
            id = UUID.randomUUID().toString(),
            name = "Case Rule",
            enabled = true,
            sortOrder = 0,
            phase = RulePhase.POST_CLEAN,
            contexts = setOf(ProcessingProfile.MAIN),
            includeScope = RuleScope.ExactHost("WIKIPEDIA.ORG"),
            action = RuleAction.RemoveParams(listOf("IGSHID", "SI"), ignoreCase = true),
        )
        val snapshot = RuleSnapshot(compiler.compileAll(listOf(rule)), revision = 1L)

        for (locale in listOf(
            Locale.forLanguageTag("en-US"),
            Locale.forLanguageTag("tr-TR"),
            Locale.forLanguageTag("az-AZ"),
        )) {
            Locale.setDefault(locale)
            val parsed = requireNotNull(
                normalizer.normalize("HTTPS://WIKIPEDIA.ORG/wiki/Item?IGSHID=1&SI=2&ID=3"),
            )
            assertEquals(
                "Locale ${locale.toLanguageTag()} must fold scheme to ASCII lowercase",
                "https",
                parsed.scheme,
            )
            assertEquals(
                "Locale ${locale.toLanguageTag()} must fold host to ASCII lowercase",
                "wikipedia.org",
                parsed.asciiHost,
            )
            val result = engine.applyPhase(
                url = parsed.comparisonUrl,
                phase = RulePhase.POST_CLEAN,
                profile = ProcessingProfile.MAIN,
                snapshot = snapshot,
                traceEnabled = false,
            )
            assertEquals(
                "Locale ${locale.toLanguageTag()} must match IGSHID/SI case-insensitively with ASCII folding",
                "HTTPS://WIKIPEDIA.ORG/wiki/Item?ID=3",
                result.url,
            )
        }
    }
}

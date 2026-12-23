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

package com.fixupxer.cleaners

import com.fixupxer.cleaners.impl.GeneralTrackingCleaner
import com.fixupxer.utils.AlternativeFrontendCatalog
import com.fixupxer.utils.Constants
import com.fixupxer.utils.ProxyPlatform
import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies build-time parity between `catalog/rules-catalog.json`,
 * `GeneratedRulesCatalog`, `ParameterRuleCatalog`, `GeneralTrackingCleaner`,
 * `Constants`, and `AlternativeFrontendCatalog`.
 */
class RulesCatalogParityTest {

    private fun locateCatalogFile(): File {
        val candidates = listOf(
            File("catalog/rules-catalog.json"),
            File("../catalog/rules-catalog.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate catalog/rules-catalog.json from ${File(".").absolutePath}")
    }

    @Test
    fun `generated general tracking matches canonical catalog json`() {
        val root = JsonParser.parseString(locateCatalogFile().readText(Charsets.UTF_8)).asJsonObject
        assertEquals(1, root.get("schemaVersion").asInt)

        val general = root.getAsJsonObject("generalTracking")
        val jsonParams = general.getAsJsonArray("params").map { it.asString }.toSet()
        val jsonPrefixes = general.getAsJsonArray("prefixes").map { it.asString }
        val jsonFragments = general.getAsJsonArray("stripFragmentPrefixes").map { it.asString }

        assertEquals(jsonParams, GeneralTrackingCleaner.COMMON_TRACKING_PARAMS)
        assertEquals(jsonPrefixes, GeneralTrackingCleaner.TRACKING_PREFIXES)
        assertEquals(jsonFragments, GeneralTrackingCleaner.STRIP_FRAGMENT_PREFIXES)
        assertTrue(GeneralTrackingCleaner.COMMON_TRACKING_PARAMS.all { it == it.lowercase() })
        assertTrue(GeneralTrackingCleaner.TRACKING_PREFIXES.all { it == it.lowercase() })
    }

    @Test
    fun `generated platform parameter rules are unique valid and match catalog json`() {
        val root = JsonParser.parseString(locateCatalogFile().readText(Charsets.UTF_8)).asJsonObject
        val jsonRules = root.getAsJsonArray("platformParameterRules")

        val rules = ParameterRuleCatalog.rules
        assertEquals(jsonRules.size(), rules.size)
        assertEquals(rules.size, rules.map { it.id }.toSet().size)

        rules.forEach { rule ->
            assertTrue("Rule ${rule.id} must have at least one domain", rule.domains.isNotEmpty())
            assertTrue(
                "Rule ${rule.id} must remove at least one key or prefix",
                rule.removeKeys.isNotEmpty() || rule.removePrefixes.isNotEmpty()
            )
            rule.domains.forEach { domain ->
                assertEquals("Domain must be lowercase trimmed", domain.trim().lowercase(), domain)
                assertFalse("Domain must not contain scheme", domain.contains("://"))
            }
            val overlap = rule.removeKeys.intersect(rule.preserveKeys)
            assertTrue("Rule ${rule.id} has remove/preserve overlap: $overlap", overlap.isEmpty())
        }
    }

    @Test
    fun `frontend embed legacy and retired rosters match Constants and AlternativeFrontendCatalog`() {
        assertEquals(
            GeneratedRulesCatalog.retiredUnsafeFrontendDomains,
            Constants.RETIRED_UNSAFE_FRONTEND_DOMAINS
        )
        assertEquals(GeneratedRulesCatalog.xEmbedDefault, Constants.FIXUPX_DOMAIN)
        assertEquals(
            GeneratedRulesCatalog.xLegacyEmbedDomains,
            AlternativeFrontendCatalog.legacyDomains(ProxyPlatform.X)
        )
        assertEquals(
            GeneratedRulesCatalog.instagramPrimaryProxies,
            Constants.INSTAGRAM_PRIMARY_PROXIES
        )
        assertEquals(
            GeneratedRulesCatalog.instagramBackupProxies,
            Constants.INSTAGRAM_BACKUP_PROXIES
        )
        assertEquals(
            GeneratedRulesCatalog.instagramLegacyProxies,
            Constants.INSTAGRAM_LEGACY_PROXIES
        )
        assertEquals(
            GeneratedRulesCatalog.tiktokPrimaryProxies,
            Constants.TIKTOK_PRIMARY_PROXIES
        )
        assertEquals(
            GeneratedRulesCatalog.tiktokBackupProxies,
            Constants.TIKTOK_BACKUP_PROXIES
        )
        assertEquals(
            GeneratedRulesCatalog.tiktokLegacyProxies,
            Constants.TIKTOK_LEGACY_PROXIES
        )
        assertEquals(GeneratedRulesCatalog.blueskyEmbedDefault, Constants.FXBSKY_DOMAIN)
    }
}

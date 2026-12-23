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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fixupxer.data.database.FixupXerDatabase
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.rules.CustomRuleEngine
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.ImportMode
import com.fixupxer.rules.RuleAction
import com.fixupxer.rules.RuleActionExecutor
import com.fixupxer.rules.RuleBundleCodec
import com.fixupxer.rules.RuleCompiler
import com.fixupxer.rules.RuleMatcher
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleScope
import com.fixupxer.rules.RuleTestVector
import com.fixupxer.rules.RuleVectorRunner
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * Real Android SQLite / CursorWindow instrumentation test proving that multi-megabyte
 * (>= 3 MiB, exceeding Android's 2 MiB CursorWindow) custom-rule rollback snapshots
 * write, verify inside the REPLACE_ALL transaction, and restore identically via chunked reads.
 */
@RunWith(AndroidJUnit4::class)
class CustomRuleSnapshotRecoveryInstrumentedTest {
    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var database: FixupXerDatabase
    private lateinit var repository: CustomRuleRepository
    private val codec = RuleBundleCodec()
    private val compiler = RuleCompiler()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "snapshot-recovery-test-${UUID.randomUUID()}.db"
        database = Room.databaseBuilder(context, FixupXerDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val engine = CustomRuleEngine(
            RuleMatcher(UrlNormalizer()),
            RuleActionExecutor(UrlNormalizer()),
        )
        repository = CustomRuleRepository(
            database = database,
            ruleDao = database.customRuleDao(),
            snapshotDao = database.ruleSnapshotDao(),
            codec = codec,
            compiler = compiler,
            vectorRunner = RuleVectorRunner(compiler, engine),
            preferences = PreferencesManager(context),
        )
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun multiMegabyteSnapshotSurvivesReplaceAllAndRollbackOnRealAndroidCursorWindow() = runTest {
        val largeRules = (0 until 160).map { i ->
            val params = (1..100).map { j -> "param_${i}_${j}_" + "x".repeat(190) }
            CustomUrlRule(
                name = "Large \uD83D\uDD12 Rule #$i",
                enabled = i % 2 == 0,
                sortOrder = i,
                phase = RulePhase.POST_CLEAN,
                contexts = setOf(ProcessingProfile.MAIN, ProcessingProfile.SHARE),
                includeScope = RuleScope.DomainAndSubdomains("site$i.example"),
                excludeScopes = listOf(RuleScope.ExactHost("keep.site$i.example")),
                action = RuleAction.RemoveParams(params, ignoreCase = false),
                stopAfterMatch = i % 3 == 0,
                testVectors = listOf(
                    RuleTestVector(
                        "https://site$i.example/p?${params.first()}=1&keep=2",
                        "https://site$i.example/p?keep=2",
                    )
                ),
            )
        }
        val compactBytes = codec.encodeBundleCompact(largeRules).toByteArray(Charsets.UTF_8).size
        assertTrue(
            "Expected compact snapshot >= 3 MiB to exceed Android's 2 MiB CursorWindow, got $compactBytes",
            compactBytes >= 3 * 1024 * 1024,
        )

        database.customRuleDao().upsertAll(largeRules.map(codec::toEntity))
        assertEquals(160, repository.awaitSnapshot().rules.size)

        val tinyReplacement = CustomUrlRule(
            name = "Tiny Replacement",
            action = RuleAction.RemoveAllParams,
        )
        repository.importBundle(codec.encodeBundle(listOf(tinyReplacement)), ImportMode.REPLACE_ALL)
        assertEquals(listOf(tinyReplacement.id), repository.getRules().map { it.id })

        assertTrue(repository.rollbackLatest())

        val restored = repository.getRules()
        assertEquals(largeRules.size, restored.size)
        assertEquals(null, repository.overRuleLimitCount.value)
        assertEquals(largeRules.size, repository.awaitSnapshot().rules.size)

        val expectedById = largeRules.associateBy { it.id }
        restored.forEach { actual ->
            val expected = requireNotNull(expectedById[actual.id])
            assertEquals(expected.name, actual.name)
            assertEquals(expected.enabled, actual.enabled)
            assertEquals(expected.sortOrder, actual.sortOrder)
            assertEquals(expected.phase, actual.phase)
            assertEquals(expected.contexts, actual.contexts)
            assertEquals(expected.includeScope, actual.includeScope)
            assertEquals(expected.excludeScopes, actual.excludeScopes)
            assertEquals(expected.action, actual.action)
            assertEquals(expected.stopAfterMatch, actual.stopAfterMatch)
            assertEquals(expected.testVectors, actual.testVectors)
        }
    }

    @Test
    fun oversizedSingleRuleInRecoveryBundleIsRejectedAtomicallyOnRealAndroidRoom() = runTest {
        val existing = CustomUrlRule(
            name = "Existing Safe Rule",
            enabled = true,
            phase = RulePhase.POST_CLEAN,
            action = RuleAction.RemoveAllParams,
        )
        repository.save(existing)

        val oversizedDisabledRule = CustomUrlRule(
            name = "Oversized Disabled Rule",
            enabled = false,
            phase = RulePhase.POST_CLEAN,
            action = RuleAction.RemoveAllParams,
            testVectors = listOf(
                RuleTestVector(
                    input = "https://example.com/?utm_source=x",
                    expected = "https://example.com/" + "a".repeat(3 * 1024 * 1024),
                )
            ),
        )
        val craftedRecoveryJson = codec.encodeBundleCompact(listOf(oversizedDisabledRule))

        val previewResult = runCatching { repository.previewRecoveryRestore(craftedRecoveryJson) }
        val restoreResult = runCatching { repository.restoreRecoveryBundle(craftedRecoveryJson) }

        assertTrue("Oversized single rule must fail recovery preview", previewResult.isFailure)
        assertTrue("Oversized single rule must fail recovery restore", restoreResult.isFailure)

        val remaining = repository.getRules()
        assertEquals(listOf(existing.id), remaining.map { it.id })
        assertEquals(existing.name, remaining.single().name)
        assertEquals(1, repository.awaitSnapshot().rules.size)
    }
}

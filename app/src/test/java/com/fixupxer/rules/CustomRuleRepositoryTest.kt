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

package com.fixupxer.rules

import androidx.room.Room
import com.fixupxer.PreferencesManager
import com.fixupxer.data.database.FixupXerDatabase
import com.fixupxer.data.database.RuleSnapshotEntity
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.utils.Constants
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class CustomRuleRepositoryTest {
    private lateinit var database: FixupXerDatabase
    private lateinit var repository: CustomRuleRepository
    private val codec = RuleBundleCodec()
    private val compiler = RuleCompiler()

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication().applicationContext
        database = Room.inMemoryDatabaseBuilder(context, FixupXerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = CustomRuleRepository(
            database,
            database.customRuleDao(),
            database.ruleSnapshotDao(),
            codec,
            compiler,
            RuleVectorRunner(
                compiler,
                CustomRuleEngine(
                    RuleMatcher(UrlNormalizer()),
                    RuleActionExecutor(UrlNormalizer())
                )
            ),
            PreferencesManager(context)
        )
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `failed import is atomic`() = runTest {
        val original = rule("Original")
        repository.save(original)
        val invalid = codec.encodeBundle(
            listOf(rule("Invalid").copy(includeScope = RuleScope.DomainAndSubdomains("127.0.0.1")))
        )

        assertTrue(runCatching { repository.importBundle(invalid, ImportMode.REPLACE_ALL) }.isFailure)
        assertEquals(listOf(original.id), repository.getRules().map { it.id })
    }

    @Test
    fun `import creates rollback snapshot and restores prior rules`() = runTest {
        val original = rule("Original")
        val imported = rule("Imported")
        repository.save(original)

        repository.importBundle(codec.encodeBundle(listOf(imported)), ImportMode.REPLACE_ALL)
        assertEquals(listOf(imported.id), repository.getRules().map { it.id })
        assertTrue(repository.rollbackLatest())
        assertEquals(listOf(original.id), repository.getRules().map { it.id })
    }

    @Test
    fun `empty room with restored master switch is safe`() = runTest {
        repository.setEnabled(true)

        val snapshot = repository.awaitSnapshot()

        assertTrue(repository.isEnabled())
        assertTrue(snapshot.rules.isEmpty())
        assertFalse(snapshot.revision == 0L)
    }

    @Test
    fun `save blocks enabling rule with failing vectors`() = runTest {
        val disabled = rule("Draft").copy(
            enabled = false,
            testVectors = listOf(
                RuleTestVector("https://example.com/?x=1", "https://other.example/")
            )
        )
        repository.save(disabled)

        val failure = runCatching { repository.save(disabled.copy(enabled = true)) }.exceptionOrNull()

        assertTrue(failure is RuleActivationBlockedException)
        assertFalse(requireNotNull(repository.getRule(disabled.id)).enabled)
    }

    @Test
    fun `save allows enabled rule with zero vectors`() = runTest {
        val rule = rule("No vectors")

        repository.save(rule)

        assertTrue(requireNotNull(repository.getRule(rule.id)).enabled)
    }

    @Test
    fun `save allows enabled rule when all vectors pass`() = runTest {
        val rule = rule("Passing vectors").copy(
            testVectors = listOf(
                RuleTestVector("https://example.com/?x=1", "https://example.com/")
            )
        )

        repository.save(rule)

        assertTrue(requireNotNull(repository.getRule(rule.id)).enabled)
    }

    @Test
    fun `import preview reports failures and imported failing rules are disabled`() = runTest {
        val imported = rule("Broken import").copy(
            testVectors = listOf(
                RuleTestVector("https://example.com/?x=1", "https://other.example/")
            )
        )
        val json = codec.encodeBundle(listOf(imported))

        val preview = repository.previewImport(json, ImportMode.ADD_NEW)
        val result = repository.importBundle(json, ImportMode.ADD_NEW)

        assertEquals(1, preview.vectorFailures.size)
        assertEquals(imported.id, preview.vectorFailures.single().ruleId)
        assertEquals(1, preview.vectorFailures.single().failingVectorCount)
        assertEquals(preview.vectorFailures, result.vectorFailures)
        assertFalse(requireNotNull(repository.getRule(imported.id)).enabled)
    }

    @Test
    fun `save enforces 200 rule limit pre-transaction while allowing edits and phase moves at 200`() = runTest {
        val seeded = (1..199).map { rule("Rule $it") }
        database.customRuleDao().upsertAll(seeded.map(codec::toEntity))

        val rule200 = rule("Rule 200").copy(phase = RulePhase.PRE_CLEAN)
        repository.save(rule200)
        assertEquals(200, repository.getRules().size)

        // Updating existing 200th rule (including changing phase) succeeds
        repository.save(rule200.copy(name = "Rule 200 moved", phase = RulePhase.POST_CONVERSION))
        assertEquals(200, repository.getRules().size)
        assertEquals(RulePhase.POST_CONVERSION, requireNotNull(repository.getRule(rule200.id)).phase)

        // Adding 201st rule is rejected before mutating Room
        val rule201 = rule("Rule 201")
        assertTrue(runCatching { repository.save(rule201) }.isFailure)
        assertEquals(200, repository.getRules().size)
        assertEquals(null, repository.getRule(rule201.id))
    }

    @Test
    fun `duplicate enforces limit pre-transaction and truncates 120-char names safely`() = runTest {
        val maxLenName = "a".repeat(120)
        val surrogateBoundaryName = "a".repeat(112) + "\uD83D\uDE00" + "123456"
        val r1 = rule(maxLenName)
        val r2 = rule(surrogateBoundaryName)
        repository.save(r1)
        repository.save(r2)

        val copy1 = repository.duplicate(r1.id)
        assertTrue(copy1.name.length <= 120)
        assertTrue(copy1.name.endsWith(" (copy)"))

        val copy2 = repository.duplicate(r2.id)
        assertTrue(copy2.name.length <= 120)
        assertTrue(copy2.name.endsWith(" (copy)"))
        // Must not leave an unpaired high surrogate before " (copy)"
        val prefix2 = copy2.name.removeSuffix(" (copy)")
        assertFalse(Character.isHighSurrogate(prefix2.last()))

        // Fill to 200 and verify duplicate is rejected before writing
        val extra = (1..(200 - repository.getRules().size)).map { rule("Fill $it") }
        database.customRuleDao().upsertAll(extra.map(codec::toEntity))
        assertEquals(200, repository.getRules().size)
        assertTrue(runCatching { repository.duplicate(r1.id) }.isFailure)
        assertEquals(200, repository.getRules().size)
    }

    @Test
    fun `previewImport and importBundle enforce shared limit and exact counts per mode`() = runTest {
        val existing = (1..199).map { rule("Existing $it") }
        database.customRuleDao().upsertAll(existing.map(codec::toEntity))

        val incoming = listOf(
            existing.first().copy(name = "Updated 1"),
            rule("New 1"),
            rule("New 2")
        )
        val json = codec.encodeBundle(incoming)

        // ADD_NEW (199 + 2 = 201) and UPDATE_MATCHING (199 + 2 = 201) must fail in preview too
        assertTrue(runCatching { repository.previewImport(json, ImportMode.ADD_NEW) }.isFailure)
        assertTrue(runCatching { repository.previewImport(json, ImportMode.UPDATE_MATCHING) }.isFailure)

        // REPLACE_ALL (3 <= 200) succeeds in preview and matches importBundle counts exactly
        val replacePreview = repository.previewImport(json, ImportMode.REPLACE_ALL)
        assertEquals(3, replacePreview.added)
        assertEquals(0, replacePreview.updated)
        assertEquals(0, replacePreview.skipped)

        val replaceResult = repository.importBundle(json, ImportMode.REPLACE_ALL)
        assertEquals(replacePreview, replaceResult)
        assertEquals(3, repository.getRules().size)
    }

    @Test
    fun `degraded recovery mode on 201+ DB preserves rules, disables custom execution, and resumes at 200`() = runTest {
        val overLimit = (1..201).map { rule("Over $it") }
        database.customRuleDao().upsertAll(overLimit.map(codec::toEntity))

        // App starts and awaits snapshot without throwing; custom rules paused (empty snapshot)
        val degradedSnapshot = repository.awaitSnapshot()
        assertTrue(degradedSnapshot.rules.isEmpty())
        assertEquals(201, repository.overRuleLimitCount.value)

        // Existing rules remain readable and exportable
        assertEquals(201, repository.getRules().size)
        val exported = repository.exportRules(repository.getRules())
        assertEquals(201, codec.decodeBundle(exported).rules.size)

        // New writes and duplicate are blocked while over limit
        assertTrue(runCatching { repository.save(rule("Extra")) }.isFailure)
        assertTrue(runCatching { repository.duplicate(overLimit.first().id) }.isFailure)

        // Deleting a rule works and restores active compilation once count drops to 200
        repository.delete(overLimit.last().id)
        assertEquals(200, repository.getRules().size)
        assertEquals(null, repository.overRuleLimitCount.value)
        assertEquals(200, repository.awaitSnapshot().rules.size)
    }

    @Test
    fun `importBundle REPLACE_ALL and rollbackLatest handle 201+ pre-import state`() = runTest {
        val overLimit = (1..201).map { rule("Over $it") }
        database.customRuleDao().upsertAll(overLimit.map(codec::toEntity))

        val replacement = codec.encodeBundle(listOf(rule("Fresh")))
        repository.importBundle(replacement, ImportMode.REPLACE_ALL)
        assertEquals(1, repository.getRules().size)
        assertEquals(null, repository.overRuleLimitCount.value)

        assertTrue(repository.rollbackLatest())
        assertEquals(201, repository.getRules().size)
        assertEquals(201, repository.overRuleLimitCount.value)
        assertTrue(repository.awaitSnapshot().rules.isEmpty())
    }

    @Test
    fun `importBundle REPLACE_ALL and rollbackLatest handle over-1MiB pre-import state`() = runTest {
        val replacement = codec.encodeBundle(listOf(rule("Fresh")))
        val largeRules = (1..120).map { i ->
            val bigParams = (1..40).map { j -> "param_${i}_${j}_" + "x".repeat(200) }
            CustomUrlRule(
                name = "Large $i",
                action = RuleAction.RemoveParams(bigParams, ignoreCase = false)
            )
        }
        assertTrue(
            codec.encodeBundle(largeRules).toByteArray(Charsets.UTF_8).size >
                com.fixupxer.utils.Constants.MAX_RULE_BUNDLE_BYTES
        )
        database.customRuleDao().upsertAll(largeRules.map(codec::toEntity))
        assertEquals(120, repository.awaitSnapshot().rules.size)

        repository.importBundle(replacement, ImportMode.REPLACE_ALL)
        assertEquals(1, repository.getRules().size)

        assertTrue(repository.rollbackLatest())
        assertEquals(120, repository.getRules().size)
        assertEquals(null, repository.overRuleLimitCount.value)
        assertEquals(120, repository.awaitSnapshot().rules.size)
    }

    @Test
    fun `recovery export and re-import round-trips 201+ and over-1MiB sets losslessly while public import rejects both`() =
        runTest {
            // 1. 201 rules across all phases with mixed enabled, excludes, actions, and vectors
            val over200 = (0 until 201).map { i ->
                val phase = RulePhase.entries[i % RulePhase.entries.size]
                CustomUrlRule(
                    name = "Over200 #$i",
                    enabled = i % 2 == 0,
                    sortOrder = i / RulePhase.entries.size,
                    phase = phase,
                    contexts = setOf(ProcessingProfile.MAIN, ProcessingProfile.SHARE),
                    includeScope = RuleScope.ExactHost("host$i.example"),
                    excludeScopes = listOf(RuleScope.UrlRegex("keep-$i", ignoreCase = i % 3 == 0)),
                    action = RuleAction.RemoveParams(listOf("track_$i", "ref_$i"), ignoreCase = i % 2 == 1),
                    stopAfterMatch = i % 4 == 0,
                    testVectors = listOf(
                        RuleTestVector(
                            "https://host$i.example/p?track_$i=1&ok=2",
                            "https://host$i.example/p?ok=2",
                        )
                    ),
                )
            }
            database.customRuleDao().upsertAll(over200.map(codec::toEntity))
            val exported201 = repository.exportRules(repository.getRules())

            // Public import MUST still reject 201 rules
            assertTrue(runCatching { repository.previewImport(exported201, ImportMode.REPLACE_ALL) }.isFailure)
            assertTrue(runCatching { repository.importBundle(exported201, ImportMode.REPLACE_ALL) }.isFailure)

            // Clear and restore via user recovery path
            repository.clear()
            assertEquals(0, repository.getRules().size)
            val preview201 = repository.previewRecoveryRestore(exported201)
            assertEquals(201, preview201.ruleCount)
            assertTrue(preview201.exceedsActiveLimit)

            val restored201Result = repository.restoreRecoveryBundle(exported201)
            assertEquals(201, restored201Result.restoredCount)
            assertTrue(restored201Result.degradedMode)
            assertEquals(201, repository.overRuleLimitCount.value)
            assertTrue(repository.awaitSnapshot().rules.isEmpty())
            assertRulesSemanticallyEqual(over200, repository.getRules())

            // 2. <=200 rules whose JSON exceeds 1 MiB
            repository.clear()
            val over1MiB = (0 until 120).map { i ->
                val params = (1..40).map { j -> "p_${i}_${j}_" + "z".repeat(200) }
                CustomUrlRule(
                    name = "LargeRule #$i",
                    enabled = i % 3 != 0,
                    sortOrder = i,
                    phase = RulePhase.POST_CLEAN,
                    contexts = setOf(ProcessingProfile.MAIN, ProcessingProfile.BROWSER),
                    includeScope = RuleScope.DomainAndSubdomains("large$i.example"),
                    excludeScopes = listOf(RuleScope.ExactHost("skip$i.large$i.example")),
                    action = RuleAction.RemoveParams(params, ignoreCase = false),
                    stopAfterMatch = i % 2 == 0,
                    testVectors = listOf(
                        RuleTestVector(
                            "https://large$i.example/?${params.first()}=v&k=1",
                            "https://large$i.example/?k=1",
                        )
                    ),
                )
            }
            database.customRuleDao().upsertAll(over1MiB.map(codec::toEntity))
            val exportedLarge = repository.exportRules(repository.getRules())
            assertTrue(exportedLarge.toByteArray(Charsets.UTF_8).size > Constants.MAX_RULE_BUNDLE_BYTES)

            // Public import MUST still reject >1 MiB bundle
            assertTrue(runCatching { repository.previewImport(exportedLarge, ImportMode.REPLACE_ALL) }.isFailure)
            assertTrue(runCatching { repository.importBundle(exportedLarge, ImportMode.REPLACE_ALL) }.isFailure)

            // Clear and restore via user recovery path -> immediately active (<=200)
            repository.clear()
            val previewLarge = repository.previewRecoveryRestore(exportedLarge)
            assertEquals(120, previewLarge.ruleCount)
            assertFalse(previewLarge.exceedsActiveLimit)

            val restoredLargeResult = repository.restoreRecoveryBundle(exportedLarge)
            assertEquals(120, restoredLargeResult.restoredCount)
            assertFalse(restoredLargeResult.degradedMode)
            assertEquals(null, repository.overRuleLimitCount.value)
            assertEquals(120, repository.awaitSnapshot().rules.size)
            assertRulesSemanticallyEqual(over1MiB, repository.getRules())
        }

    @Test
    fun `snapshot selection and pruning use monotonic id order even with three future timestamps`() =
        runTest {
            val futureBase = System.currentTimeMillis() + 86_400_000L * 365L
            val stale1 = rule("Future 1")
            val stale2 = rule("Future 2")
            val stale3 = rule("Future 3")
            database.ruleSnapshotDao().insert(
                RuleSnapshotEntity(createdAt = futureBase + 1_000L, bundleJson = codec.encodeBundleCompact(listOf(stale1)))
            )
            database.ruleSnapshotDao().insert(
                RuleSnapshotEntity(createdAt = futureBase + 2_000L, bundleJson = codec.encodeBundleCompact(listOf(stale2)))
            )
            database.ruleSnapshotDao().insert(
                RuleSnapshotEntity(createdAt = futureBase + 3_000L, bundleJson = codec.encodeBundleCompact(listOf(stale3)))
            )

            // Immediately preceding rule set created with current (earlier) system clock
            val immediatePrevious = rule("Immediate Previous")
            repository.save(immediatePrevious)

            val incoming = rule("Incoming Replacement")
            repository.importBundle(codec.encodeBundle(listOf(incoming)), ImportMode.REPLACE_ALL)
            assertEquals(listOf(incoming.id), repository.getRules().map { it.id })

            // Rollback must restore Immediate Previous, not any of the 3 future-timestamp snapshots
            assertTrue(repository.rollbackLatest())
            assertEquals(listOf(immediatePrevious.id), repository.getRules().map { it.id })
        }

    @Test
    fun `multi-megabyte snapshot over 3 MiB with supplementary Unicode round-trips via chunked SQLite reads`() =
        runTest {
            val hugeRules = (0 until 160).map { i ->
                val params = (1..100).map { j -> "p_${i}_${j}_" + "q".repeat(190) }
                CustomUrlRule(
                    name = "Huge \uD83D\uDD12 #$i",
                    sortOrder = i,
                    phase = RulePhase.POST_CLEAN,
                    action = RuleAction.RemoveParams(params, ignoreCase = false),
                )
            }
            val compactSize = codec.encodeBundleCompact(hugeRules).toByteArray(Charsets.UTF_8).size
            assertTrue("Expected compact snapshot >= 3 MiB, got $compactSize", compactSize >= 3 * 1024 * 1024)

            database.customRuleDao().upsertAll(hugeRules.map(codec::toEntity))
            val replacement = codec.encodeBundle(listOf(rule("Tiny Replacement")))

            repository.importBundle(replacement, ImportMode.REPLACE_ALL)
            assertEquals(1, repository.getRules().size)

            assertTrue(repository.rollbackLatest())
            assertRulesSemanticallyEqual(hugeRules, repository.getRules())
        }

    @Test
    fun `bounded multi-part export and recovery round-trips valid 200-rule library exceeding 16 MiB while public import rejects it`() =
        runTest {
            // Astra's exact B03-1 boundary: 200 valid rules with 20x 2000-char vectors + 100x 100-char params (> 18 MiB)
            val bigUrlSuffix = "a".repeat(1960)
            val hugeLibrary = (0 until 200).map { i ->
                val params = (1..100).map { j -> "p_${i}_${j}_" + "k".repeat(90) }
                val vectors = (1..20).map { v ->
                    val url = "https://site$i.example/v$v/$bigUrlSuffix"
                    RuleTestVector(url, url)
                }
                CustomUrlRule(
                    name = "MaxRule #$i",
                    enabled = i % 2 == 0,
                    sortOrder = i,
                    phase = RulePhase.POST_CLEAN,
                    contexts = setOf(ProcessingProfile.MAIN),
                    includeScope = RuleScope.ExactHost("site$i.example"),
                    action = RuleAction.RemoveParams(params, ignoreCase = false),
                    testVectors = vectors,
                )
            }
            database.customRuleDao().upsertAll(hugeLibrary.map(codec::toEntity))
            val singleCompact = repository.exportRulesCompact(repository.getRules())
            val compactBytes = singleCompact.toByteArray(Charsets.UTF_8).size
            assertTrue("Expected valid 200-rule library > 16 MiB, got $compactBytes", compactBytes > 16 * 1024 * 1024)

            // Standard public import MUST reject it
            assertTrue(runCatching { repository.previewImport(singleCompact, ImportMode.REPLACE_ALL) }.isFailure)

            // Bounded multi-part export produces chunks strictly <= 1 MiB
            val chunks = repository.exportRulesAsBoundedChunks(repository.getRules())
            assertTrue("Expected multiple bounded chunks", chunks.size > 16)
            chunks.forEach { chunk ->
                assertTrue(
                    "Each exported chunk must be <= 1 MiB",
                    chunk.toByteArray(Charsets.UTF_8).size <= Constants.MAX_RULE_BUNDLE_BYTES
                )
            }

            // Clear and restore via multi-part recovery restore
            repository.clear()
            assertEquals(0, repository.getRules().size)
            val preview = repository.previewRecoveryRestoreBundles(chunks)
            assertEquals(200, preview.ruleCount)
            assertFalse(preview.exceedsActiveLimit)

            val restored = repository.restoreRecoveryBundles(chunks)
            assertEquals(200, restored.restoredCount)
            assertFalse(restored.degradedMode)
            assertEquals(null, repository.overRuleLimitCount.value)
            assertEquals(200, repository.awaitSnapshot().rules.size)
            assertRulesSemanticallyEqual(hugeLibrary, repository.getRules())
        }

    @Test
    fun `recovery bundle with oversized single rule (3 MiB vector) is rejected atomically preserving existing rules`() =
        runTest {
            val existing = rule("Existing Safe Rule")
            repository.save(existing)

            val oversizedRule = CustomUrlRule(
                name = "Oversized Vector Rule",
                enabled = false,
                action = RuleAction.RemoveAllParams,
                testVectors = listOf(
                    RuleTestVector(
                        input = "https://example.com/?a=1",
                        expected = "https://example.com/" + "x".repeat(3 * 1024 * 1024),
                    )
                ),
            )
            val craftedJson = codec.encodeBundleCompact(listOf(oversizedRule))
            assertTrue(runCatching { repository.previewRecoveryRestore(craftedJson) }.isFailure)
            assertTrue(runCatching { repository.restoreRecoveryBundle(craftedJson) }.isFailure)

            assertEquals(listOf(existing.id), repository.getRules().map { it.id })
            assertEquals(1, repository.awaitSnapshot().rules.size)
        }

    @Test
    fun `pre-existing Room rule with over-2048-char disabled test vector remains loadable, replaceable, and rollbackable`() =
        runTest {
            val legacyRule = CustomUrlRule(
                name = "Legacy Long Vector Rule",
                enabled = false,
                action = RuleAction.RemoveAllParams,
                testVectors = listOf(
                    RuleTestVector(
                        input = "https://example.com/?a=1",
                        expected = "https://example.com/" + "v".repeat(3_000),
                    )
                ),
            )
            // Simulate pre-existing Room database persisted before the write-side vector length cap.
            database.customRuleDao().upsert(codec.toEntity(legacyRule))

            val snapshot = repository.awaitSnapshot()
            assertEquals(1, snapshot.rules.size)
            assertEquals(legacyRule.id, snapshot.rules.single().rule.id)

            // REPLACE_ALL snapshots the pre-existing DB and succeeds.
            val replacement = codec.encodeBundle(listOf(rule("Replacement")))
            repository.importBundle(replacement, ImportMode.REPLACE_ALL)
            assertEquals(1, repository.getRules().size)

            // Rollback restores the pre-existing legacy rule cleanly.
            assertTrue(repository.rollbackLatest())
            assertEquals(listOf(legacyRule.id), repository.getRules().map { it.id })

            // Internal LocalBackupManager recovery path also restores the legacy rule cleanly.
            repository.replaceRulesForRecovery(listOf(legacyRule))
            assertEquals(listOf(legacyRule.id), repository.getRules().map { it.id })

            // Exporting the pre-existing legacy rule and restoring it via Recovery Restore also succeeds.
            val exportedLegacy = repository.exportRulesCompact(repository.getRules())
            repository.clear()
            assertEquals(0, repository.getRules().size)
            val recoveryPreview = repository.previewRecoveryRestore(exportedLegacy)
            assertEquals(1, recoveryPreview.ruleCount)
            val recoveryResult = repository.restoreRecoveryBundle(exportedLegacy)
            assertEquals(1, recoveryResult.restoredCount)
            assertEquals(listOf(legacyRule.id), repository.getRules().map { it.id })

            // New writes/imports of >2048-char test vectors are still rejected.
            val writeAttempt = runCatching { repository.save(legacyRule.copy(id = java.util.UUID.randomUUID().toString())) }
            assertTrue(writeAttempt.exceptionOrNull() is CustomRuleStorageLimitException)
            assertEquals(
                CustomRuleStorageLimitException.Kind.TEST_VECTOR_TOO_LONG,
                (writeAttempt.exceptionOrNull() as CustomRuleStorageLimitException).kind,
            )
        }

    @Test
    fun `duplicate rejects a rule whose copy suffix pushes row size past MAX_SINGLE_RULE_ROW_BYTES`() =
        runTest {
            // Craft a compiler-valid rule whose entity UTF-8 size is exactly MAX_SINGLE_RULE_ROW_BYTES
            // so adding " (copy)" (+7 UTF-8 bytes) exceeds the single-rule storage cap.
            val label = "a".repeat(56)
            val vectors = (0 until 20).map { v ->
                val u = "https://v$v.example/" + "p".repeat(2_000)
                RuleTestVector(u, u)
            }
            fun entityBytes(r: CustomUrlRule): Int {
                val e = codec.toEntity(r)
                return e.id.toByteArray(Charsets.UTF_8).size +
                    e.name.toByteArray(Charsets.UTF_8).size +
                    e.phase.toByteArray(Charsets.UTF_8).size +
                    e.contextsJson.toByteArray(Charsets.UTF_8).size +
                    e.includeScopeJson.toByteArray(Charsets.UTF_8).size +
                    e.excludeScopesJson.toByteArray(Charsets.UTF_8).size +
                    e.actionJson.toByteArray(Charsets.UTF_8).size +
                    e.testVectorsJson.toByteArray(Charsets.UTF_8).size
            }
            val excludes = mutableListOf<RuleScope>()
            for (e in 0 until Constants.MAX_EXCLUDES_PER_RULE) {
                val nextExclude = RuleScope.HostList(
                    (0 until Constants.MAX_SCOPE_ENTRIES).map { h ->
                        HostScopeEntry(
                            host = "e${e}h${h}.$label.$label.$label.$label.ex",
                            mode = HostMatchMode.EXACT,
                        )
                    }
                )
                val probe = CustomUrlRule(
                    name = "R",
                    enabled = false,
                    excludeScopes = excludes + nextExclude,
                    action = RuleAction.RemoveParams(listOf("p0"), ignoreCase = false),
                    testVectors = vectors,
                )
                if (entityBytes(probe) > Constants.MAX_SINGLE_RULE_ROW_BYTES - 500) break
                excludes += nextExclude
            }
            val baseRule = CustomUrlRule(
                name = "R",
                enabled = false,
                excludeScopes = excludes,
                action = RuleAction.RemoveParams(listOf("p0"), ignoreCase = false),
                testVectors = vectors,
            )
            val baseBytes = entityBytes(baseRule)
            assertTrue("Expected baseBytes < MAX_SINGLE_RULE_ROW_BYTES, got $baseBytes", baseBytes < Constants.MAX_SINGLE_RULE_ROW_BYTES)
            val params = mutableListOf<String>()
            var idx = 0
            while (params.size < Constants.MAX_SCOPE_ENTRIES - 1) {
                val next = "k${idx}_" + "q".repeat(240)
                val candidate = baseRule.copy(action = RuleAction.RemoveParams(params + next, ignoreCase = false))
                if (entityBytes(candidate) > Constants.MAX_SINGLE_RULE_ROW_BYTES - 20) break
                params += next
                idx++
            }
            val withPadPlaceholder = baseRule.copy(action = RuleAction.RemoveParams(params + "z", ignoreCase = false))
            val deficit = Constants.MAX_SINGLE_RULE_ROW_BYTES - entityBytes(withPadPlaceholder)
            assertTrue("Expected 0 < deficit <= 250, got $deficit", deficit in 1..250)
            val exactBoundaryRule = baseRule.copy(
                action = RuleAction.RemoveParams(params + ("z" + "w".repeat(deficit)), ignoreCase = false)
            )
            assertEquals(Constants.MAX_SINGLE_RULE_ROW_BYTES, entityBytes(exactBoundaryRule))

            repository.save(exactBoundaryRule)
            val dupResult = runCatching { repository.duplicate(exactBoundaryRule.id) }
            assertTrue("duplicate() must reject copy exceeding MAX_SINGLE_RULE_ROW_BYTES", dupResult.isFailure)
            assertEquals(
                CustomRuleStorageLimitException.Kind.RULE_ROW_TOO_LARGE,
                (dupResult.exceptionOrNull() as? CustomRuleStorageLimitException)?.kind,
            )
            assertEquals(listOf(exactBoundaryRule.id), repository.getRules().map { it.id })
        }

    @Test
    fun `201-rule CJK library exceeding 32 MiB UTF-8 round-trips via bounded multi-part export and recovery`() =
        runTest {
            val cjkUrl = "https://e.test/" + "界".repeat(1_500)
            val cjkVectors = (0 until 20).map { RuleTestVector(cjkUrl, cjkUrl) }
            val cjkLibrary = (0 until 201).map { i ->
                CustomUrlRule(
                    name = "CJK Rule #$i",
                    enabled = false,
                    sortOrder = i,
                    phase = RulePhase.POST_CLEAN,
                    includeScope = RuleScope.ExactHost("e.test"),
                    action = RuleAction.RemoveAllParams,
                    testVectors = cjkVectors,
                )
            }
            database.customRuleDao().upsertAll(cjkLibrary.map(codec::toEntity))

            val chunks = repository.exportRulesAsBoundedChunks(repository.getRules())
            val totalUtf8Bytes = chunks.sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() }
            assertTrue("Expected >36 MB UTF-8 across bounded chunks, got $totalUtf8Bytes", totalUtf8Bytes > 36_000_000L)
            chunks.forEach { chunk ->
                assertTrue(
                    "Each exported chunk must stay <= 1 MiB",
                    chunk.toByteArray(Charsets.UTF_8).size <= Constants.MAX_RULE_BUNDLE_BYTES,
                )
            }

            repository.clear()
            assertEquals(0, repository.getRules().size)

            val preview = repository.previewRecoveryRestoreBundles(chunks)
            assertEquals(201, preview.ruleCount)
            assertTrue(preview.exceedsActiveLimit)

            val restored = repository.restoreRecoveryBundles(chunks)
            assertEquals(201, restored.restoredCount)
            assertTrue(restored.degradedMode)
            assertEquals(201, repository.overRuleLimitCount.value)
            assertEquals(201, repository.getRules().size)
        }

    @Test
    fun `multi-file recovery rejects cumulative payloads exceeding MAX_RECOVERY_RULE_BUNDLE_BYTES`() =
        runTest {
            val validBase = codec.encodeBundleCompact(emptyList())
            val singleChunk = "$validBase${" ".repeat(48 * 1024 * 1024)}"
            // Reuse the same 48 MiB String reference 3x => 144 MiB cumulative (> 128 MiB cap)
            val result = runCatching {
                repository.previewRecoveryRestoreBundles(listOf(singleChunk, singleChunk, singleChunk))
            }
            assertTrue("Combined >128 MiB recovery chunks must be rejected", result.isFailure)
            assertEquals(
                CustomRuleStorageLimitException.Kind.RECOVERY_BUNDLE_TOO_LARGE,
                (result.exceptionOrNull() as? CustomRuleStorageLimitException)?.kind,
            )
        }

    @Test
    fun `setRuleEnabled publishes fresh runtime snapshot even when caller coroutine cancels right after Room commit`() =
        runTest {
            val target = rule("ToggleCancel").copy(enabled = false)
            repository.save(target)
            assertFalse(repository.awaitSnapshot().rules.single().rule.enabled)

            val ruleDaoField = CustomRuleRepository::class.java.getDeclaredField("ruleDao").apply {
                isAccessible = true
            }
            val originalDao = ruleDaoField.get(repository) as com.fixupxer.data.database.CustomRuleDao
            val postCommitRefreshStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
            val allowRefreshFinish = kotlinx.coroutines.CompletableDeferred<Unit>()
            val upsertDone = java.util.concurrent.atomic.AtomicBoolean(false)
            val postUpsertGetAllCalls = java.util.concurrent.atomic.AtomicInteger(0)
            ruleDaoField.set(
                repository,
                object : com.fixupxer.data.database.CustomRuleDao by originalDao {
                    override suspend fun upsert(rule: com.fixupxer.data.database.CustomRuleEntity) {
                        originalDao.upsert(rule)
                        upsertDone.set(true)
                    }

                    override suspend fun getAll(): List<com.fixupxer.data.database.CustomRuleEntity> {
                        val rows = originalDao.getAll()
                        // Call #1 after upsert is verifyPersistedRulesReadableLocked inside tx;
                        // Call #2 is refreshSnapshotLocked right AFTER Room commit!
                        if (upsertDone.get() && postUpsertGetAllCalls.incrementAndGet() == 2) {
                            postCommitRefreshStarted.complete(Unit)
                            allowRefreshFinish.await()
                        }
                        return rows
                    }
                },
            )
            try {
                val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                    repository.setRuleEnabled(target.id, true)
                }
                postCommitRefreshStarted.await()
                // Cancel caller AFTER Room commit while refreshSnapshotLocked is in flight
                job.cancel()
                allowRefreshFinish.complete(Unit)
                job.join()

                assertTrue("Room commit must have persisted enabled=true", requireNotNull(repository.getRule(target.id)).enabled)
                assertTrue(
                    "NonCancellable refresh must publish enabled=true to runtime snapshot",
                    repository.awaitSnapshot().rules.single().rule.enabled,
                )

                // Even if snapshotDirty were somehow true, a repeated same-value toggle refreshes snapshot
                val dirtyField = CustomRuleRepository::class.java.getDeclaredField("snapshotDirty").apply {
                    isAccessible = true
                }
                dirtyField.setBoolean(repository, true)
                val revBefore = repository.revision.value
                repository.setRuleEnabled(target.id, true)
                assertTrue("Repeated same-value toggle must refresh when snapshotDirty=true", repository.revision.value > revBefore)
                assertFalse("snapshotDirty must be cleared after refresh", dirtyField.getBoolean(repository))
            } finally {
                allowRefreshFinish.complete(Unit)
                ruleDaoField.set(repository, originalDao)
            }
        }

    private fun assertRulesSemanticallyEqual(expected: List<CustomUrlRule>, actual: List<CustomUrlRule>) {
        val expSorted = expected.sortedBy { "${it.phase.ordinal}:${it.sortOrder.toString().padStart(5, '0')}:${it.id}" }
        val actSorted = actual.sortedBy { "${it.phase.ordinal}:${it.sortOrder.toString().padStart(5, '0')}:${it.id}" }
        assertEquals(expSorted.size, actSorted.size)
        for (i in expSorted.indices) {
            val e = expSorted[i]
            val a = actSorted[i]
            assertEquals("id mismatch at $i", e.id, a.id)
            assertEquals("name mismatch at $i", e.name, a.name)
            assertEquals("enabled mismatch at $i", e.enabled, a.enabled)
            assertEquals("phase mismatch at $i", e.phase, a.phase)
            assertEquals("contexts mismatch at $i", e.contexts, a.contexts)
            assertEquals("includeScope mismatch at $i", e.includeScope, a.includeScope)
            assertEquals("excludeScopes mismatch at $i", e.excludeScopes, a.excludeScopes)
            assertEquals("action mismatch at $i", e.action, a.action)
            assertEquals("stopAfterMatch mismatch at $i", e.stopAfterMatch, a.stopAfterMatch)
            assertEquals("testVectors mismatch at $i", e.testVectors, a.testVectors)
        }
    }

    private fun rule(name: String) = CustomUrlRule(
        name = name,
        action = RuleAction.RemoveAllParams
    )
}

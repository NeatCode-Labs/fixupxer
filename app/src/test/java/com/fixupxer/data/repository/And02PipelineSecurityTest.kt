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

package com.fixupxer.data.repository

import android.app.Application
import com.fixupxer.PreferencesManager
import com.fixupxer.UrlProcessor
import com.fixupxer.cleaners.CleanerCatalog
import com.fixupxer.cleaners.CleanerCategory
import com.fixupxer.cleaners.CleanerRegistry
import com.fixupxer.cleaners.CleanerService
import com.fixupxer.cleaners.UrlCleaner
import com.fixupxer.cleaners.cache.CleanerCache
import com.fixupxer.domain.model.ProcessedUrlResult
import com.fixupxer.domain.repository.HistoryRepository
import com.fixupxer.domain.repository.UrlRepository
import com.fixupxer.presentation.main.MainViewModel
import com.fixupxer.presentation.processtext.ProcessTextUiState
import com.fixupxer.presentation.processtext.ProcessTextViewModel
import com.fixupxer.presentation.rules.RuleEditorViewModel
import com.fixupxer.presentation.share.ShareViewModel
import com.fixupxer.processing.DomainConversionService
import com.fixupxer.processing.LeakCategory
import com.fixupxer.processing.LeakComponent
import com.fixupxer.processing.LeakFinding
import com.fixupxer.processing.LinkLeakAnalyzer
import com.fixupxer.processing.PipelineStatus
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.processing.RawUrlExtractor
import com.fixupxer.processing.UrlNormalizer
import com.fixupxer.processing.UrlProcessingOrchestrator
import com.fixupxer.rules.CustomRuleEngine
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.RedirectDecodeMode
import com.fixupxer.rules.ReplaceMode
import com.fixupxer.rules.RuleAction
import com.fixupxer.rules.RuleActionExecutor
import com.fixupxer.rules.RuleCompiler
import com.fixupxer.rules.RuleExampleInference
import com.fixupxer.rules.RuleMatcher
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleScope
import com.fixupxer.rules.RuleSnapshot
import com.fixupxer.rules.RuleVectorRunner
import com.fixupxer.utils.Constants
import com.fixupxer.utils.InstagramProxyStore
import com.fixupxer.utils.ProxyPlatform
import com.fixupxer.utils.TikTokProxyStore
import androidx.lifecycle.SavedStateHandle
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
class And02PipelineSecurityTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        InstagramProxyStore.reset()
        TikTokProxyStore.reset()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        InstagramProxyStore.reset()
        TikTokProxyStore.reset()
    }

    @Test
    fun `transient sensitive data in PRE_CLEAN redacts history and evicts both empty and pre-populated cache`() =
        runTest {
            assertTransientLeakInPhase(RulePhase.PRE_CLEAN, prePopulateCache = false)
            assertTransientLeakInPhase(RulePhase.PRE_CLEAN, prePopulateCache = true)
        }

    @Test
    fun `transient sensitive data in POST_CLEAN redacts history and evicts both empty and pre-populated cache`() =
        runTest {
            assertTransientLeakInPhase(RulePhase.POST_CLEAN, prePopulateCache = false)
            assertTransientLeakInPhase(RulePhase.POST_CLEAN, prePopulateCache = true)
        }

    @Test
    fun `transient sensitive data in POST_CONVERSION redacts history and evicts both empty and pre-populated cache`() =
        runTest {
            assertTransientLeakInPhase(RulePhase.POST_CONVERSION, prePopulateCache = false)
            assertTransientLeakInPhase(RulePhase.POST_CONVERSION, prePopulateCache = true)
        }

    @Test
    fun `transient sensitive data between two built-in cleaners redacts history and evicts empty and pre-populated cache`() =
        runTest {
            for (prePopulateCache in listOf(false, true)) {
                val secretRef = "intercleaner987654"
                val input = "https://stage.example/item?refcode=$secretRef&keep=1"
                val expectedOutput = "https://stage.example/item?keep=1"

                val introducer = object : UrlCleaner {
                    override val id = "stage_introducer"
                    override val displayName = "Stage Introducer"
                    override val category = CleanerCategory.OTHER
                    override fun matches(url: String) = url.contains("refcode=")
                    override fun clean(url: String): String = url.replace("refcode=", "token=")
                }
                val stripper = object : UrlCleaner {
                    override val id = "stage_stripper"
                    override val displayName = "Stage Stripper"
                    override val category = CleanerCategory.OTHER
                    override fun matches(url: String) = url.contains("token=")
                    override fun clean(url: String): String =
                        url.replace(Regex("token=[^&]+&?"), "").trimEnd('&', '?')
                }

                val cache = CleanerCache()
                val preRegistry = CleanerRegistry().apply {
                    registerAll(CleanerCatalog.createBuiltInCleaners())
                }
                if (prePopulateCache) {
                    // Simulate a pre-populated entry for the same URL before the sensitive cleaner ran.
                    CleanerService(preRegistry, cache).deepCleanWithDetails(input)
                    assertEquals(1, cache.getStats().size)
                }

                val registry = CleanerRegistry().apply {
                    register(introducer)
                    register(stripper)
                    registerAll(CleanerCatalog.createBuiltInCleaners())
                }
                val cleanerService = CleanerService(registry, cache)
                val fixture = createFixture(cache, cleanerService)

                val result = fixture.repository.processUrl(input)

                assertEquals(expectedOutput, result.url)
                assertEquals(PipelineStatus.COMPLETE, result.status)
                assertTrue(result.leakFindings.isEmpty())
                assertEquals("Inter-cleaner transient leak must leave cache empty", 0, cache.getStats().size)

                val originalCaptor = argumentCaptor<String>()
                val cleanedCaptor = argumentCaptor<String>()
                val conversionCaptor = argumentCaptor<String>()
                verify(fixture.history).insertHistory(
                    originalCaptor.capture(),
                    cleanedCaptor.capture(),
                    any(),
                    conversionCaptor.capture(),
                )
                assertEquals(expectedOutput, originalCaptor.firstValue)
                assertEquals(expectedOutput, cleanedCaptor.firstValue)
                assertFalse(originalCaptor.firstValue.contains(secretRef))
                assertEquals(Constants.HISTORY_CONVERSION_INPUT_REDACTED, conversionCaptor.firstValue)
            }
        }

    @Test
    fun `incomplete pipeline statuses INVALID_RESULT CYCLE and HOP_LIMIT leave no cache or history entries`() =
        runTest {
            val compiler = RuleCompiler()

            // 1. INVALID_RESULT in POST_CLEAN (missing ExtractRedirect target param)
            val invalidInput = "https://example.com/p?keep=1"
            val invalidSnapshot = RuleSnapshot(
                compiler.compileAll(
                    listOf(
                        CustomUrlRule(
                            name = "Extract missing dest",
                            phase = RulePhase.POST_CLEAN,
                            action = RuleAction.ExtractRedirect(parameterName = "dest"),
                        )
                    )
                ),
                revision = 1,
            )
            assertIncompletePipelineLeavesNoCacheOrHistory(
                input = invalidInput,
                snapshot = invalidSnapshot,
                expectedStatus = PipelineStatus.INVALID_RESULT,
            )

            // 2. CYCLE via POST_CLEAN redirect loop (a?next=1 -> b?next=a%3Fnext%3D1 -> a?next=1)
            val cycleRule = CustomUrlRule(
                name = "Loop back",
                phase = RulePhase.POST_CLEAN,
                sortOrder = 0,
                action = RuleAction.RegexReplace(
                    pattern = "/a\\?.*$",
                    replacement = "/b?next=https%3A%2F%2Floop.example%2Fa%3Fnext%3D1",
                    mode = ReplaceMode.FIRST,
                ),
            )
            val cycleBackRule = CustomUrlRule(
                name = "Loop return",
                phase = RulePhase.POST_CLEAN,
                sortOrder = 1,
                action = RuleAction.ExtractRedirect(
                    parameterName = "next",
                    decodeMode = RedirectDecodeMode.PERCENT_ONCE,
                ),
            )
            val cycleSnapshot = RuleSnapshot(
                compiler.compileAll(listOf(cycleRule, cycleBackRule)),
                revision = 2,
            )
            assertIncompletePipelineLeavesNoCacheOrHistory(
                input = "https://loop.example/a?next=1",
                snapshot = cycleSnapshot,
                expectedStatus = PipelineStatus.CYCLE,
            )

            // 3. HOP_LIMIT via POST_CLEAN redirect chain exceeding MAX_PIPELINE_REENTRIES
            val hopRules = (0..Constants.MAX_PIPELINE_REENTRIES + 1).map { step ->
                val target = "https://hops.example/step${step + 1}?next=1"
                CustomUrlRule(
                    name = "Hop $step",
                    phase = RulePhase.POST_CLEAN,
                    sortOrder = step,
                    includeScope = RuleScope.UrlRegex("/step$step\\?"),
                    action = RuleAction.RegexReplace(
                        pattern = "next=1",
                        replacement = "go=${URLEncoder.encode(target, "UTF-8")}",
                        mode = ReplaceMode.FIRST,
                    ),
                )
            } + CustomUrlRule(
                name = "Follow go redirect",
                phase = RulePhase.POST_CLEAN,
                sortOrder = 99,
                action = RuleAction.ExtractRedirect(
                    parameterName = "go",
                    decodeMode = RedirectDecodeMode.PERCENT_ONCE,
                ),
            )
            val hopSnapshot = RuleSnapshot(compiler.compileAll(hopRules), revision = 3)
            assertIncompletePipelineLeavesNoCacheOrHistory(
                input = "https://hops.example/step0?next=1",
                snapshot = hopSnapshot,
                expectedStatus = PipelineStatus.HOP_LIMIT,
            )
        }

    private suspend fun assertIncompletePipelineLeavesNoCacheOrHistory(
        input: String,
        snapshot: RuleSnapshot,
        expectedStatus: PipelineStatus,
    ) {
        for (prePopulateCache in listOf(false, true)) {
            val cache = CleanerCache()
            val registry = CleanerRegistry().apply {
                registerAll(CleanerCatalog.createBuiltInCleaners())
            }
            val cleanerService = CleanerService(registry, cache)
            if (prePopulateCache) {
                cleanerService.deepCleanWithDetails(input)
                assertEquals(1, cache.getStats().size)
            }
            val fixture = createFixture(cache, cleanerService, customRuleSnapshot = snapshot)

            val result = fixture.repository.processUrl(input)

            assertEquals("Status mismatch (prePopulated=$prePopulateCache)", expectedStatus, result.status)
            assertEquals("Cache must be empty for $expectedStatus (prePopulated=$prePopulateCache)", 0, cache.getStats().size)
            verify(fixture.history, never()).insertHistory(any(), any(), any(), any())
        }
    }

    @Test
    fun `cancelled pipeline leaves no cache or history entries for empty and pre-populated cache`() =
        runTest {
            val input = "https://cancel.example/page?utm_source=ad&keep=1"
            for (prePopulateCache in listOf(false, true)) {
                val cache = CleanerCache()
                val baseRegistry = CleanerRegistry().apply {
                    registerAll(CleanerCatalog.createBuiltInCleaners())
                }
                if (prePopulateCache) {
                    CleanerService(baseRegistry, cache).deepCleanWithDetails(input)
                    assertEquals(1, cache.getStats().size)
                }

                var activeJob: kotlinx.coroutines.Job? = null
                // Cancels the parent coroutine *after* built-in cleaning produces a pendingCacheWrite,
                // verifying that finalizeCacheState() drops pending writes and evicts pre-populated entries.
                val cancellingCleaner = object : UrlCleaner {
                    override val id = "cancel_mid_pipeline"
                    override val displayName = "Cancel Mid Pipeline"
                    override val category = CleanerCategory.OTHER
                    override fun matches(url: String) = url.contains("cancel.example")
                    override fun clean(url: String): String {
                        activeJob?.cancel(CancellationException("cancelled mid-pipeline"))
                        return url
                    }
                }
                val registry = CleanerRegistry().apply {
                    register(cancellingCleaner)
                    registerAll(CleanerCatalog.createBuiltInCleaners())
                }
                val cleanerService = CleanerService(registry, cache)
                val fixture = createFixture(cache, cleanerService)

                activeJob = launch {
                    fixture.repository.processUrl(input)
                }
                advanceUntilIdle()
                activeJob.join()

                assertEquals("Cancelled run must leave cache empty (prePopulated=$prePopulateCache)", 0, cache.getStats().size)
                verify(fixture.history, never()).insertHistory(any(), any(), any(), any())
            }
        }

    @Test
    fun `cancellation during suspended awaitSnapshot evicts pre-populated cleaner cache entry`() =
        runTest {
            val input = "https://snapshot-cancel.example/item?utm_source=ad&keep=1"
            val cache = CleanerCache()
            val registry = CleanerRegistry().apply {
                registerAll(CleanerCatalog.createBuiltInCleaners())
            }
            val cleanerService = CleanerService(registry, cache)
            // Pre-populate cache from an earlier run before custom rules were enabled.
            cleanerService.deepCleanWithDetails(input)
            assertEquals(1, cache.getStats().size)

            val snapshotEntered = CompletableDeferred<Unit>()
            val snapshotBlocker = CompletableDeferred<RuleSnapshot>()
            val customRuleRepo: CustomRuleRepository = mock()
            customRuleRepo.stub {
                onBlocking { awaitSnapshot() } doSuspendableAnswer {
                    snapshotEntered.complete(Unit)
                    snapshotBlocker.await()
                }
            }
            val normalizer = UrlNormalizer()
            val orchestrator = UrlProcessingOrchestrator(
                extractor = RawUrlExtractor(),
                normalizer = normalizer,
                cleanerService = cleanerService,
                domainConversionService = DomainConversionService(UrlProcessor(cleanerService)),
                ruleEngine = CustomRuleEngine(RuleMatcher(normalizer), RuleActionExecutor(normalizer)),
                customRuleRepository = customRuleRepo,
            )

            val job = launch {
                orchestrator.process(
                    rawInput = input,
                    options = com.fixupxer.processing.ProcessingOptions(
                        profile = ProcessingProfile.SHARE,
                        cleanTracking = true,
                        convertDomains = false,
                        proxySelections = com.fixupxer.processing.ProxySelections.DEFAULT,
                        customRulesEnabled = true,
                        useCache = true,
                    ),
                )
            }
            snapshotEntered.await()
            job.cancel(CancellationException("superseded by newer share request"))
            job.join()

            assertEquals("Pre-populated cache entry must be evicted when awaitSnapshot is cancelled", 0, cache.getStats().size)
        }

    @Test
    fun `deferred cache commit honors CleanerCache generation invalidation`() {
        val cache = CleanerCache()
        val registry = CleanerRegistry().apply {
            registerAll(CleanerCatalog.createBuiltInCleaners())
        }
        val cleanerService = CleanerService(registry, cache)
        val url = "https://example.com/item?utm_source=test&keep=1"

        val deferred = cleanerService.deepCleanWithDeferredCache(url, allowCacheRead = true)
        assertTrue(deferred.pendingCacheWrite != null)
        assertEquals("Cache must remain untouched before commit", 0, cache.getStats().size)

        // Clearing the cache advances generation; stale deferred write must be dropped.
        cache.clear()
        cleanerService.commitCacheWrites(listOfNotNull(deferred.pendingCacheWrite))
        assertEquals("Stale generation write must not populate cache", 0, cache.getStats().size)

        // A fresh run with unchanged generation commits cleanly.
        val fresh = cleanerService.deepCleanWithDeferredCache(url, allowCacheRead = true)
        cleanerService.commitCacheWrites(listOfNotNull(fresh.pendingCacheWrite))
        assertEquals(1, cache.getStats().size)
    }

    @Test
    fun `MainViewModel updates effective platform from known to another known and from known to unsupported while preserving input`() =
        runTest {
            val cache = CleanerCache()
            val registry = CleanerRegistry().apply {
                registerAll(CleanerCatalog.createBuiltInCleaners())
            }
            val cleanerService = CleanerService(registry, cache)
            val fixture = createFixture(
                cache = cache,
                cleanerService = cleanerService,
                convertTwitter = true,
            )
            val app: Application = mock()
            val vm = MainViewModel(
                urlRepository = fixture.repository,
                application = app,
                customRuleRepository = null,
                savedStateHandle = SavedStateHandle(),
            )
            advanceUntilIdle()

            // Known (Facebook redirect) -> another known platform (X/Twitter)
            val fbToX = "https://l.facebook.com/l.php?u=${URLEncoder.encode("https://x.com/user/status/123456?s=20", "UTF-8")}"
            vm.onUrlChanged(fbToX)
            assertEquals(ProxyPlatform.FACEBOOK, vm.uiState.value.detectedPlatform)
            assertTrue(vm.uiState.value.isFacebookUrl)

            vm.processUrl()
            awaitUntil {
                advanceUntilIdle()
                !vm.uiState.value.isLoading && vm.uiState.value.processedUrl.isNotEmpty()
            }
            assertEquals("https://fixupx.com/user/status/123456", vm.uiState.value.processedUrl)
            assertEquals(ProxyPlatform.X, vm.uiState.value.detectedPlatform)
            assertTrue(vm.uiState.value.isTwitterUrl)
            assertFalse(vm.uiState.value.isFacebookUrl)
            assertEquals(fbToX, vm.uiState.value.inputUrl)
            // Re-emitting the same input keeps the resolved effective platform.
            vm.onUrlChanged(fbToX)
            assertEquals(ProxyPlatform.X, vm.uiState.value.detectedPlatform)

            // Known (Facebook redirect) -> unsupported destination (example.com)
            val fbToUnsupported = "https://l.facebook.com/l.php?u=${URLEncoder.encode("https://example.com/facebook", "UTF-8")}"
            vm.onUrlChanged(fbToUnsupported)
            assertEquals(ProxyPlatform.FACEBOOK, vm.uiState.value.detectedPlatform)
            assertTrue(vm.uiState.value.isFacebookUrl)

            vm.processUrl()
            awaitUntil {
                advanceUntilIdle()
                !vm.uiState.value.isLoading && vm.uiState.value.processedUrl.isNotEmpty()
            }
            assertEquals("https://example.com/facebook", vm.uiState.value.processedUrl)
            assertNull(vm.uiState.value.detectedPlatform)
            assertFalse(vm.uiState.value.isFacebookUrl)
            assertFalse(vm.uiState.value.isTwitterUrl)
            assertEquals(fbToUnsupported, vm.uiState.value.inputUrl)
        }

    @Test
    fun `ShareViewModel updates effective platform from known to another known and from known to unsupported while preserving shared text`() =
        runTest {
            val cache = CleanerCache()
            val registry = CleanerRegistry().apply {
                registerAll(CleanerCatalog.createBuiltInCleaners())
            }
            val cleanerService = CleanerService(registry, cache)
            val fixture = createFixture(
                cache = cache,
                cleanerService = cleanerService,
                convertTwitter = true,
            )
            val app: Application = mock()
            val vm = ShareViewModel(
                urlRepository = fixture.repository,
                urlProcessor = UrlProcessor(cleanerService),
                application = app,
            )
            advanceUntilIdle()

            // Known (Facebook redirect) -> another known platform (X/Twitter)
            val fbToX = "https://l.facebook.com/l.php?u=${URLEncoder.encode("https://x.com/user/status/987654?s=20", "UTF-8")}"
            vm.processSharedText(fbToX, newRequest = true)
            awaitUntil {
                testDispatcher.scheduler.runCurrent()
                !vm.uiState.value.isLoading && vm.uiState.value.processedUrl.isNotEmpty()
            }
            assertEquals("https://fixupx.com/user/status/987654", vm.uiState.value.processedUrl)
            assertEquals(ProxyPlatform.X, vm.uiState.value.detectedPlatform)
            assertTrue(vm.uiState.value.isTwitterUrl)
            assertFalse(vm.uiState.value.isFacebookUrl)
            assertEquals(fbToX, vm.uiState.value.sharedText)

            // Known (Facebook redirect) -> unsupported destination (example.com)
            val fbToUnsupported = "https://l.facebook.com/l.php?u=${URLEncoder.encode("https://example.com/facebook", "UTF-8")}"
            vm.processSharedText(fbToUnsupported, newRequest = true)
            awaitUntil {
                testDispatcher.scheduler.runCurrent()
                !vm.uiState.value.isLoading && vm.uiState.value.processedUrl.isNotEmpty()
            }
            assertEquals("https://example.com/facebook", vm.uiState.value.processedUrl)
            assertNull(vm.uiState.value.detectedPlatform)
            assertFalse(vm.uiState.value.isFacebookUrl)
            assertFalse(vm.uiState.value.isTwitterUrl)
            assertEquals(fbToUnsupported, vm.uiState.value.sharedText)
        }

    private fun awaitUntil(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(10)
        }
        fail("Condition not met within ${timeoutMs}ms")
    }

    private suspend fun assertTransientLeakInPhase(phase: RulePhase, prePopulateCache: Boolean) {
        val secretRef = "refsecret123456"
        val input = "https://example.com/page?refcode=$secretRef&keep=1"
        val expectedOutput = "https://example.com/page?keep=1"

        val cache = CleanerCache()
        val registry = CleanerRegistry().apply {
            registerAll(CleanerCatalog.createBuiltInCleaners())
        }
        val cleanerService = CleanerService(registry, cache)
        if (prePopulateCache) {
            // Simulate an earlier run before custom rules existed that cached the input.
            cleanerService.deepCleanWithDetails(input)
            assertEquals(1, cache.getStats().size)
        }

        val rule1 = CustomUrlRule(
            name = "Rewrite refcode to token",
            phase = phase,
            sortOrder = 0,
            action = RuleAction.RegexReplace("refcode=", "token=", ReplaceMode.FIRST),
        )
        val rule2 = CustomUrlRule(
            name = "Remove token",
            phase = phase,
            sortOrder = 1,
            action = RuleAction.RemoveParams(listOf("token")),
        )
        val compiler = RuleCompiler()
        val snapshot = RuleSnapshot(compiler.compileAll(listOf(rule1, rule2)), revision = 1)
        val fixture = createFixture(cache, cleanerService, customRuleSnapshot = snapshot)

        val result = fixture.repository.processUrl(input)

        assertEquals(expectedOutput, result.url)
        assertEquals(PipelineStatus.COMPLETE, result.status)
        assertTrue("Final URL is safe, so leakFindings stays empty", result.leakFindings.isEmpty())
        assertEquals("Sensitive intermediate must evict cache", 0, cache.getStats().size)

        val originalCaptor = argumentCaptor<String>()
        val cleanedCaptor = argumentCaptor<String>()
        val conversionCaptor = argumentCaptor<String>()
        verify(fixture.history).insertHistory(
            originalCaptor.capture(),
            cleanedCaptor.capture(),
            any(),
            conversionCaptor.capture(),
        )
        assertEquals(expectedOutput, originalCaptor.firstValue)
        assertEquals(expectedOutput, cleanedCaptor.firstValue)
        assertFalse(originalCaptor.firstValue.contains(secretRef))
        assertEquals(Constants.HISTORY_CONVERSION_INPUT_REDACTED, conversionCaptor.firstValue)
    }

    @Test
    fun `LinkLeakAnalyzer detects bare email without equals and once-decoded sensitive parameter names`() {
        val bareQueryEmail = LinkLeakAnalyzer.analyze("https://example.com/path?alice@example.com")
        assertTrue(
            bareQueryEmail.any {
                it.category == LeakCategory.EMAIL &&
                    it.component == LeakComponent.QUERY &&
                    it.parameterName == null
            }
        )

        val encodedToken = LinkLeakAnalyzer.analyze("https://example.com/?%74oken=abcdef123456")
        assertTrue(
            encodedToken.any {
                it.category == LeakCategory.TOKEN_PARAM &&
                    it.component == LeakComponent.QUERY &&
                    it.parameterName == "%74oken"
            }
        )

        val encodedCoords = LinkLeakAnalyzer.analyze(
            "https://example.com/?%6Cat=45.81501&%6Con=15.98192"
        )
        assertEquals(2, encodedCoords.count { it.category == LeakCategory.COORDINATES })
    }

    @Test
    fun `caught cleaner exception returns CLEANER_ERROR and skips cache and history`() = runTest {
        val crashingCleaner = object : UrlCleaner {
            override val id = "crash_test"
            override val displayName = "Crash Test"
            override val category = CleanerCategory.OTHER
            override fun matches(url: String) = url.contains("crash.example")
            override fun clean(url: String): String = throw IllegalStateException("boom")
        }
        val cache = CleanerCache()
        val registry = CleanerRegistry().apply {
            registerAll(CleanerCatalog.createBuiltInCleaners())
            register(crashingCleaner)
        }
        val cleanerService = CleanerService(registry, cache)
        val fixture = createFixture(cache, cleanerService)

        val result = fixture.repository.processUrl("https://crash.example/page?utm_source=ad")

        assertEquals(PipelineStatus.CLEANER_ERROR, result.status)
        assertEquals(0, cache.getStats().size)
        verify(fixture.history, never()).insertHistory(any(), any(), any(), any())
    }

    @Test
    fun `redirect unwrapped to Instagram applies Instagram toggle rather than Twitter toggle and supports unconvert`() =
        runTest {
            val cache = CleanerCache()
            val registry = CleanerRegistry().apply {
                registerAll(CleanerCatalog.createBuiltInCleaners())
            }
            val cleanerService = CleanerService(registry, cache)
            val fixture = createFixture(
                cache,
                cleanerService,
                convertInstagram = true,
                convertTwitter = false,
            )
            val igUrl = "https://www.instagram.com/p/ABC123/"
            val wrapped = "https://www.google.com/url?q=${URLEncoder.encode(igUrl, "UTF-8")}"

            val result = fixture.repository.processUrl(wrapped)

            assertEquals("https://toinstagram.com/p/ABC123/", result.url)
            assertEquals(ProxyPlatform.INSTAGRAM, result.effectivePlatform)

            // When Instagram toggle is false, existing proxy URL still unconverts back to instagram.com.
            val unconvertFixture = createFixture(
                CleanerCache(),
                CleanerService(registry, CleanerCache()),
                convertInstagram = false,
                convertTwitter = true,
            )
            val unconverted = unconvertFixture.repository.processUrl("https://toinstagram.com/p/ABC123/")
            assertEquals("https://instagram.com/p/ABC123/", unconverted.url)
            assertEquals(ProxyPlatform.INSTAGRAM, unconverted.effectivePlatform)
        }

    @Test
    fun `RuleEditorViewModel redundancy check respects disabled custom rules master toggle`() = runTest {
        val rule = CustomUrlRule(
            name = "Strip custom param",
            phase = RulePhase.POST_CLEAN,
            action = RuleAction.RemoveParams(listOf("custom_track")),
        )
        val compiler = RuleCompiler()
        val normalizer = UrlNormalizer()
        val cache = CleanerCache()
        val registry = CleanerRegistry().apply {
            registerAll(CleanerCatalog.createBuiltInCleaners())
        }
        val cleanerService = CleanerService(registry, cache)
        val processor = UrlProcessor(cleanerService)
        val preferences: PreferencesManager = mock()
        whenever(preferences.areCustomRulesEnabled()).thenReturn(false)
        whenever(preferences.isCleanTrackingEnabled()).thenReturn(true)
        whenever(preferences.getSelectedProxyDomain(any())).thenReturn(null)
        whenever(preferences.resolveBrowserPrivacySelections()).thenReturn(emptyMap())

        val customRuleRepo: CustomRuleRepository = mock()
        whenever(customRuleRepo.getRules()).thenReturn(listOf(rule))
        whenever(customRuleRepo.revision).thenReturn(MutableStateFlow(1L))
        whenever(customRuleRepo.awaitSnapshot()).thenReturn(
            RuleSnapshot(compiler.compileAll(listOf(rule)), 1L)
        )

        val ruleEngine = CustomRuleEngine(RuleMatcher(normalizer), RuleActionExecutor(normalizer))
        val orchestrator = UrlProcessingOrchestrator(
            extractor = RawUrlExtractor(),
            normalizer = normalizer,
            cleanerService = cleanerService,
            domainConversionService = DomainConversionService(processor),
            ruleEngine = ruleEngine,
            customRuleRepository = customRuleRepo,
        )
        val urlRepo: UrlRepository = mock()
        val vm = RuleEditorViewModel(
            savedStateHandle = SavedStateHandle(),
            repository = customRuleRepo,
            compiler = compiler,
            vectorRunner = RuleVectorRunner(compiler, ruleEngine),
            exampleInference = RuleExampleInference(normalizer),
            orchestrator = orchestrator,
            preferences = preferences,
            urlRepository = urlRepo,
        )

        val before = "https://example.com/item?custom_track=1&keep=2"
        val desired = "https://example.com/item?keep=2"
        // Master toggle is OFF, so existing rule does NOT run in MAIN -> NOT redundant!
        assertFalse(vm.isExampleRedundant(before, desired))
        // Test Lab preview still intentionally enables the draft even while master toggle is OFF.
        val preview = vm.preview(rule, before, ProcessingProfile.MAIN)
        assertEquals(desired, preview.url)
    }

    @Test
    fun `ProcessTextViewModel opens preview instead of inline replace on non-COMPLETE status or leak findings`() =
        runTest {
            val url = "https://example.com/page?token=abcdef123456"
            val leakRepo: UrlRepository = mock()
            whenever(leakRepo.processSharedUrl(url)).thenReturn(
                ProcessedUrlResult(
                    url = url,
                    wasAlreadyClean = true,
                    leakFindings = listOf(LeakFinding(LeakCategory.TOKEN_PARAM, LeakComponent.QUERY, "token")),
                    status = PipelineStatus.COMPLETE,
                )
            )
            val vmLeak = ProcessTextViewModel(leakRepo)
            vmLeak.onProcessTextRequested(url, readonly = false)
            advanceUntilIdle()
            assertEquals(ProcessTextUiState.OpenPreview(url), vmLeak.uiState.value)

            val errUrl = "https://example.com/page?utm_source=ad"
            val errRepo: UrlRepository = mock()
            whenever(errRepo.processSharedUrl(errUrl)).thenReturn(
                ProcessedUrlResult(
                    url = errUrl,
                    wasAlreadyClean = false,
                    status = PipelineStatus.CLEANER_ERROR,
                )
            )
            val vmErr = ProcessTextViewModel(errRepo)
            vmErr.onProcessTextRequested(errUrl, readonly = false)
            advanceUntilIdle()
            assertEquals(ProcessTextUiState.OpenPreview(errUrl), vmErr.uiState.value)
        }

    private suspend fun createFixture(
        cache: CleanerCache,
        cleanerService: CleanerService,
        customRuleSnapshot: RuleSnapshot? = null,
        convertInstagram: Boolean = false,
        convertTwitter: Boolean = false,
    ): Fixture {
        val processor = UrlProcessor(cleanerService)
        val preferences: PreferencesManager = mock()
        val history: HistoryRepository = mock()
        whenever(preferences.isCleanTrackingEnabled()).thenReturn(true)
        whenever(preferences.isConvertInstagramEnabled()).thenReturn(convertInstagram)
        whenever(preferences.isConvertTwitterEnabled()).thenReturn(convertTwitter)
        whenever(preferences.isConvertTikTokEnabled()).thenReturn(false)
        whenever(preferences.isConvertBlueskyEnabled()).thenReturn(false)
        whenever(preferences.isConvertFacebookEnabled()).thenReturn(false)
        whenever(preferences.isConvertRedditEnabled()).thenReturn(false)
        whenever(preferences.isConvertYoutubeEnabled()).thenReturn(false)
        whenever(preferences.isConvertPinterestEnabled()).thenReturn(false)
        whenever(preferences.isConvertThreadsEnabled()).thenReturn(false)
        whenever(preferences.getSelectedProxyDomain(ProxyPlatform.INSTAGRAM)).thenReturn("toinstagram.com")
        whenever(preferences.getSelectedProxyDomain(ProxyPlatform.TIKTOK)).thenReturn("tnktok.com")
        whenever(preferences.getSelectedProxyDomain(ProxyPlatform.X)).thenReturn("fixupx.com")
        whenever(preferences.areCustomRulesEnabled()).thenReturn(customRuleSnapshot != null)
        whenever(preferences.isHistoryEnabled()).thenReturn(true)
        whenever(preferences.getMaxHistoryEntries()).thenReturn(50)
        whenever(preferences.resolveBrowserPrivacySelections()).thenReturn(emptyMap())
        whenever(preferences.booleanFlow(any(), any())).thenReturn(flowOf(false))

        val customRuleRepository: CustomRuleRepository = mock()
        if (customRuleSnapshot != null) {
            whenever(customRuleRepository.awaitSnapshot()).thenReturn(customRuleSnapshot)
        }
        val normalizer = UrlNormalizer()
        val orchestrator = UrlProcessingOrchestrator(
            extractor = RawUrlExtractor(),
            normalizer = normalizer,
            cleanerService = cleanerService,
            domainConversionService = DomainConversionService(processor),
            ruleEngine = CustomRuleEngine(RuleMatcher(normalizer), RuleActionExecutor(normalizer)),
            customRuleRepository = customRuleRepository,
        )
        return Fixture(
            repository = UrlRepositoryImpl(processor, preferences, history, orchestrator, normalizer),
            history = history,
            cache = cache,
        )
    }

    private data class Fixture(
        val repository: UrlRepositoryImpl,
        val history: HistoryRepository,
        val cache: CleanerCache,
    )
}

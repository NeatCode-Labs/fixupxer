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

package com.fixupxer.processing

import com.fixupxer.cleaners.CleanerService
import com.fixupxer.rules.CustomRuleEngine
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleSnapshot
import com.fixupxer.rules.RuleTraceStatus
import com.fixupxer.rules.RuleTraceStep
import com.fixupxer.utils.Constants
import com.fixupxer.utils.InputValidator
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UrlProcessingOrchestrator @Inject constructor(
    private val extractor: RawUrlExtractor,
    private val normalizer: UrlNormalizer,
    private val cleanerService: CleanerService,
    private val domainConversionService: DomainConversionService,
    private val ruleEngine: CustomRuleEngine,
    private val customRuleRepository: CustomRuleRepository
) {
    suspend fun process(
        rawInput: String,
        options: ProcessingOptions,
        snapshotOverride: RuleSnapshot? = null
    ): PipelineProcessingResult {
        val validation = InputValidator.validate(rawInput)
        require(validation is InputValidator.ValidationResult.Valid) { "Invalid URL input" }
        val extracted = extractor.extract(validation.value)
            ?: throw IllegalArgumentException("Invalid URL format")
        val comparison = normalizer.normalize(extracted).comparisonUrl

        val cacheKeys = mutableListOf<String>()
        val pendingCacheWrites = mutableListOf<CleanerService.PendingCacheWrite>()

        try {
            val snapshot = snapshotOverride ?: if (options.customRulesEnabled) {
                customRuleRepository.awaitSnapshot()
            } else {
                RuleSnapshot.EMPTY
            }

            var current = comparison
            var builtinChanged = false
            var domainChanged = false
            var customChanged = false
            var touchedSensitiveData = LinkLeakAnalyzer.analyze(comparison).isNotEmpty()
            var effectivePlatform: com.fixupxer.utils.ProxyPlatform? = null
            val trace = mutableListOf<RuleTraceStep>()
            val operations = mutableListOf<ChangeOperation>()
            val seen = mutableSetOf<String>()
            var status = PipelineStatus.COMPLETE

            for (hop in 0..Constants.MAX_PIPELINE_REENTRIES) {
                currentCoroutineContext().ensureActive()
                val cycleKey = normalizer.normalize(current).cycleKey
                if (!seen.add(cycleKey)) {
                    addSystemTrace(trace, RuleTraceStatus.CYCLE, current, "Redirect cycle detected")
                    status = PipelineStatus.CYCLE
                    break
                }
                if (hop >= Constants.MAX_PIPELINE_REENTRIES) {
                    addSystemTrace(trace, RuleTraceStatus.HOP_LIMIT, current, "Redirect hop limit reached")
                    status = PipelineStatus.HOP_LIMIT
                    break
                }

                val pre = ruleEngine.applyPhase(
                    current,
                    RulePhase.PRE_CLEAN,
                    options.profile,
                    snapshot,
                    options.traceEnabled
                )
                current = pre.url
                touchedSensitiveData = touchedSensitiveData || pre.touchedSensitiveData
                if (pre.invalidOutput) status = PipelineStatus.INVALID_RESULT
                customChanged = customChanged || pre.changed
                trace.addBounded(pre.trace)
                operations.addCustomRuleOperation(pre.changed)
                if (pre.redirectRequested) continue

                if (options.cleanTracking) {
                    // Track keys entering cleanerService and defer cache writes until the
                    // entire pipeline finishes cleanly with no leaks or errors.
                    cacheKeys += current
                    val deferred = cleanerService.deepCleanWithDeferredCache(
                        url = current,
                        allowCacheRead = options.useCache && !touchedSensitiveData
                    )
                    val cleaningResult = deferred.result
                    if (options.useCache && !touchedSensitiveData) {
                        deferred.pendingCacheWrite?.let { pendingCacheWrites += it }
                    }
                    builtinChanged = builtinChanged || cleaningResult.cleanedUrl != current
                    touchedSensitiveData = touchedSensitiveData ||
                        cleaningResult.touchedSensitiveData ||
                        (cleaningResult.cleanedUrl != current &&
                            LinkLeakAnalyzer.analyze(cleaningResult.cleanedUrl).isNotEmpty())
                    operations.addOperationsBounded(cleaningResult.operations)
                    current = cleaningResult.cleanedUrl
                    if (cleaningResult.status != PipelineStatus.COMPLETE) status = cleaningResult.status
                }

                val post = ruleEngine.applyPhase(
                    current,
                    RulePhase.POST_CLEAN,
                    options.profile,
                    snapshot,
                    options.traceEnabled
                )
                current = post.url
                touchedSensitiveData = touchedSensitiveData || post.touchedSensitiveData
                if (post.invalidOutput) status = PipelineStatus.INVALID_RESULT
                customChanged = customChanged || post.changed
                trace.addBounded(post.trace)
                operations.addCustomRuleOperation(post.changed)
                if (post.redirectRequested) continue

                val beforeConversion = current
                val routingHost = UrlNormalizer.extractAsciiHost(beforeConversion)
                effectivePlatform = PlatformDomainConverter.detectPlatform(beforeConversion)
                val converted = if (options.profile == ProcessingProfile.BROWSER) {
                    val conversion = options.browserFrontends?.convert(current)
                    if (conversion != null && conversion.status != PipelineStatus.COMPLETE) status = conversion.status
                    conversion?.url ?: current
                } else {
                    val convertEnabled = options.platformConversionToggles?.let { toggles ->
                        effectivePlatform?.let { toggles[it] } ?: options.convertDomains
                    } ?: options.convertDomains
                    domainConversionService.convert(current, convertEnabled, options.proxySelections)
                }
                domainChanged = domainChanged || converted != current
                if (converted != beforeConversion) {
                    if (LinkLeakAnalyzer.analyze(converted).isNotEmpty()) {
                        touchedSensitiveData = true
                    }
                    operations.addOperationBounded(
                        ChangeOperation(
                            type = ChangeOperationType.HOST_CONVERTED,
                            source = "Conversion",
                            fromHost = UrlNormalizer.extractAsciiHost(beforeConversion),
                            toHost = UrlNormalizer.extractAsciiHost(converted)
                        )
                    )
                }
                current = converted

                val final = ruleEngine.applyPhase(
                    current,
                    RulePhase.POST_CONVERSION,
                    options.profile,
                    snapshot,
                    options.traceEnabled
                )
                current = final.url
                touchedSensitiveData = touchedSensitiveData || final.touchedSensitiveData
                if (final.invalidOutput) status = PipelineStatus.INVALID_RESULT
                customChanged = customChanged || final.changed
                trace.addBounded(final.trace)
                operations.addCustomRuleOperation(final.changed)
                if (final.redirectRequested) continue
                if (!normalizer.isValidHttpUrl(current)) status = PipelineStatus.INVALID_RESULT
                if (options.browserFrontends?.roster?.revision?.let { it != com.fixupxer.utils.ProxyRoster.revision } == true) {
                    status = PipelineStatus.STALE_CONFIGURATION
                }
                if (LinkLeakAnalyzer.analyze(current).isNotEmpty()) {
                    touchedSensitiveData = true
                }
                finalizeCacheState(
                    useCache = options.useCache,
                    status = status,
                    touchedSensitiveData = touchedSensitiveData,
                    evictionKeys = cacheKeys + comparison + rawInput,
                    pendingCacheWrites = pendingCacheWrites,
                )

                return PipelineProcessingResult(
                    originalUrl = comparison,
                    url = current,
                    wasAlreadyClean = current == comparison,
                    builtinChanged = builtinChanged,
                    domainConverted = domainChanged,
                    customRuleChanged = customChanged,
                    rulesRevision = snapshot.revision,
                    trace = trace,
                    operations = operations.toList(),
                    cleanerCacheKeys = cacheKeys.toList(),
                    routingHost = routingHost,
                    status = status,
                    touchedSensitiveData = touchedSensitiveData,
                    effectivePlatform = effectivePlatform,
                )
            }

            if (LinkLeakAnalyzer.analyze(current).isNotEmpty()) {
                touchedSensitiveData = true
            }
            finalizeCacheState(
                useCache = options.useCache,
                status = status,
                touchedSensitiveData = touchedSensitiveData,
                evictionKeys = cacheKeys + comparison + rawInput,
                pendingCacheWrites = pendingCacheWrites,
            )
            return PipelineProcessingResult(
                originalUrl = comparison,
                url = current,
                wasAlreadyClean = current == comparison,
                builtinChanged = builtinChanged,
                domainConverted = domainChanged,
                customRuleChanged = customChanged,
                rulesRevision = snapshot.revision,
                trace = trace,
                operations = operations.toList(),
                cleanerCacheKeys = cacheKeys.toList(),
                status = status,
                touchedSensitiveData = touchedSensitiveData,
                effectivePlatform = effectivePlatform,
            )
        } catch (t: Throwable) {
            (cacheKeys + comparison + rawInput).distinct().forEach(cleanerService::evictFromCache)
            throw t
        }
    }

    /** Removes a prior cleaner-cache entry when later pipeline stages reveal a leak. */
    fun evictFromCleanerCache(url: String) {
        cleanerService.evictFromCache(url)
    }

    private suspend fun finalizeCacheState(
        useCache: Boolean,
        status: PipelineStatus,
        touchedSensitiveData: Boolean,
        evictionKeys: List<String>,
        pendingCacheWrites: List<CleanerService.PendingCacheWrite>,
    ) {
        currentCoroutineContext().ensureActive()
        if (status == PipelineStatus.COMPLETE && !touchedSensitiveData) {
            if (useCache && pendingCacheWrites.isNotEmpty()) {
                cleanerService.commitCacheWrites(pendingCacheWrites)
            }
        } else {
            evictionKeys.distinct().forEach(cleanerService::evictFromCache)
        }
    }

    private fun MutableList<RuleTraceStep>.addBounded(steps: List<RuleTraceStep>) {
        val remaining = Constants.MAX_TRACE_STEPS - size
        if (remaining > 0) addAll(steps.take(remaining))
    }

    /**
     * Rule results deliberately omit names unless verbose rule tracing is enabled,
     * so the privacy-safe operation trace records a generic custom-rule action.
     * A blank source tells the UI to use its generic custom-rule wording.
     */
    private fun MutableList<ChangeOperation>.addCustomRuleOperation(changed: Boolean) {
        if (changed && size < Constants.MAX_CHANGE_OPERATIONS) {
            add(
                ChangeOperation(
                    type = ChangeOperationType.CUSTOM_RULE_APPLIED,
                    source = ""
                )
            )
        }
    }

    private fun MutableList<ChangeOperation>.addOperationsBounded(steps: List<ChangeOperation>) {
        val remaining = Constants.MAX_CHANGE_OPERATIONS - size
        if (remaining > 0) addAll(steps.take(remaining))
    }

    private fun MutableList<ChangeOperation>.addOperationBounded(operation: ChangeOperation) {
        if (size < Constants.MAX_CHANGE_OPERATIONS) add(operation)
    }

    private fun addSystemTrace(
        trace: MutableList<RuleTraceStep>,
        status: RuleTraceStatus,
        url: String,
        message: String
    ) {
        if (trace.size >= Constants.MAX_TRACE_STEPS) return
        trace += RuleTraceStep(
            ruleId = "pipeline",
            ruleName = "Pipeline",
            phase = RulePhase.PRE_CLEAN,
            status = status,
            before = url,
            after = url,
            message = message
        )
    }
}

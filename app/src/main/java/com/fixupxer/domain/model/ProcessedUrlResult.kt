// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * FixupXer - URL Enhancer
 * Copyright (C) 2020-2025  NeatCode Labs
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


package com.fixupxer.domain.model

import com.fixupxer.processing.ChangeOperation
import com.fixupxer.processing.LeakFinding
import com.fixupxer.utils.ProxyPlatform

/**
 * Result of URL processing
 */
data class ProcessedUrlResult(
    val url: String,
    val wasAlreadyClean: Boolean,
    val customRuleApplied: Boolean = false,
    val rulesRevision: Long = 0,
    val operations: List<ChangeOperation> = emptyList(),
    val leakFindings: List<LeakFinding> = emptyList(),
    val routingHost: String? = null,
    val status: com.fixupxer.processing.PipelineStatus = com.fixupxer.processing.PipelineStatus.COMPLETE,
    val effectivePlatform: ProxyPlatform? = null,
    val effectivePlatformEvaluated: Boolean = false,
)

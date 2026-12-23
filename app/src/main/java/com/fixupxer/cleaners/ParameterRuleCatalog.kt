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

data class PlatformParameterRule(
    val id: String,
    val displayName: String,
    val category: CleanerCategory,
    val domains: List<String>,
    val removeKeys: Set<String>,
    val removePrefixes: List<String> = emptyList(),
    val preserveKeys: Set<String> = emptySet(),
    val includeSubdomains: Boolean = true,
    val ignoreKeyCase: Boolean = false
)

/**
 * Declarative platform parameter rules generated offline at build time
 * from `catalog/rules-catalog.json`.
 */
object ParameterRuleCatalog {
    val rules: List<PlatformParameterRule>
        get() = GeneratedRulesCatalog.platformParameterRules
}

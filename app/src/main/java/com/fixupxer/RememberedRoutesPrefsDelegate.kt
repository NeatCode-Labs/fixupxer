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
import com.fixupxer.backup.RememberedRouteKind
import com.fixupxer.backup.RememberedRouteValidator
import com.fixupxer.utils.BrowserViewGate
import com.fixupxer.utils.Constants
import org.json.JSONObject
import timber.log.Timber

/**
 * Internal delegate encapsulating remembered per-host Browser Mode routing persistence.
 */
internal class RememberedRoutesPrefsDelegate(
    private val appContext: Context,
    private val prefs: SharedPreferences,
) {
    fun normalizeRoutingHost(raw: String?): String? = RememberedRouteValidator.normalizeHost(raw)

    fun getRememberedRoutes(): Map<String, RememberedRoute> = readRememberedRoutes()

    fun getRememberedRoute(host: String): RememberedRoute? {
        val normalizedHost = RememberedRouteValidator.normalizeHost(host) ?: return null
        return readRememberedRoutes()[normalizedHost]
    }

    fun getRememberedRouteCount(): Int = readRememberedRoutes().size

    fun setRememberedRoute(host: String, route: RememberedRoute): Boolean {
        val normalizedHost = RememberedRouteValidator.normalizeHost(host) ?: return false
        if (!RememberedRouteValidator.canSaveRoute(appContext, route.packageName)) {
            return false
        }
        val current = readRememberedRoutes().toMutableMap()
        if (normalizedHost !in current && current.size >= Constants.MAX_REMEMBERED_ROUTES) {
            return false
        }
        current[normalizedHost] = route
        return writeRememberedRoutes(current)
    }

    fun removeRememberedRoute(host: String) {
        val normalizedHost = RememberedRouteValidator.normalizeHost(host) ?: return
        val current = readRememberedRoutes()
        if (normalizedHost !in current) return
        writeRememberedRoutes(current - normalizedHost)
    }

    fun clearRememberedRoutes() {
        prefs.edit { remove(PreferencesManager.KEY_REMEMBERED_ROUTES) }
        BrowserViewGate.invalidate()
    }

    fun encodeRoutesJson(routes: Map<String, RememberedRoute>): String {
        val json = JSONObject().apply {
            routes.forEach { (host, route) ->
                put(
                    host,
                    JSONObject()
                        .put("kind", route.kind.wireName)
                        .put("packageName", route.packageName),
                )
            }
        }
        return json.toString()
    }

    private fun readRememberedRoutes(): Map<String, RememberedRoute> {
        val stored = prefs.getString(PreferencesManager.KEY_REMEMBERED_ROUTES, null) ?: return emptyMap()
        return runCatching {
            val root = JSONObject(stored)
            buildMap {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val host = keys.next()
                    val item = root.getJSONObject(host)
                    put(
                        host,
                        RememberedRoute(
                            kind = RememberedRouteKind.fromWire(item.getString("kind")),
                            packageName = item.getString("packageName"),
                        ),
                    )
                }
            }
        }.getOrElse {
            // No throwable: JSON parse messages can embed stored host strings.
            Timber.w("Failed to parse remembered routes; treating as empty")
            emptyMap()
        }
    }

    private fun writeRememberedRoutes(routes: Map<String, RememberedRoute>): Boolean {
        return prefs.edit()
            .putString(PreferencesManager.KEY_REMEMBERED_ROUTES, encodeRoutesJson(routes))
            .commit()
            .also { saved ->
                if (saved) BrowserViewGate.invalidate()
            }
    }
}

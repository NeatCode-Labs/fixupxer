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


package com.fixupxer

import android.graphics.Color
import android.widget.EditText
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import org.hamcrest.CoreMatchers.not
import org.hamcrest.Matchers.emptyString
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Accessibility tests for FixupXer
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityTest {
    @Test
    fun testMainActivityAccessibility() {
        ActivityScenario.launch(MainActivity::class.java).use {
            // Let the activity fully load
            Thread.sleep(1000)

            // Test input field has proper hint for accessibility
            onView(withId(R.id.editTextUrl))
                .check(matches(withHint(not(emptyString()))))

            // Test important buttons are displayed and accessible
            onView(withId(R.id.buttonProcess))
                .check(matches(isDisplayed()))
                .check(matches(isClickable()))

            onView(withId(R.id.buttonCopy))
                .check(matches(isDisplayed()))
                .check(matches(isClickable()))

            onView(withId(R.id.buttonShare))
                .check(matches(isDisplayed()))
                .check(matches(isClickable()))
        }
    }

    @Test
    fun testContentDescriptions() {
        ActivityScenario.launch(MainActivity::class.java).use {
            // Let the activity fully load
            Thread.sleep(1000)

            // Important UI elements should be properly labeled
            // URL input field has a hint
            onView(withId(R.id.editTextUrl))
                .check(matches(withHint("Enter URL to process")))

            // Buttons have text that serves as content description
            onView(withId(R.id.buttonProcess))
                .check(matches(withText("Process URL")))

            onView(withId(R.id.buttonCopy))
                .check(matches(withText("Copy")))

            onView(withId(R.id.buttonShare))
                .check(matches(withText("Share")))
        }
    }

    @Test
    fun testColorContrast() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val surface = MaterialColors.getColor(
                    activity,
                    com.google.android.material.R.attr.colorSurface,
                    Color.WHITE,
                )
                val surfaceContainer = MaterialColors.getColor(
                    activity,
                    com.google.android.material.R.attr.colorSurfaceContainer,
                    surface,
                )
                val onSurface = MaterialColors.getColor(
                    activity,
                    com.google.android.material.R.attr.colorOnSurface,
                    Color.BLACK,
                )
                val onSurfaceVariant = MaterialColors.getColor(
                    activity,
                    com.google.android.material.R.attr.colorOnSurfaceVariant,
                    Color.DKGRAY,
                )
                val primary = MaterialColors.getColor(
                    activity,
                    androidx.appcompat.R.attr.colorPrimary,
                    Color.BLUE,
                )
                val onPrimary = MaterialColors.getColor(
                    activity,
                    com.google.android.material.R.attr.colorOnPrimary,
                    Color.WHITE,
                )
                val secondaryContainer = MaterialColors.getColor(
                    activity,
                    com.google.android.material.R.attr.colorSecondaryContainer,
                    surfaceContainer,
                )
                val onSecondaryContainer = MaterialColors.getColor(
                    activity,
                    com.google.android.material.R.attr.colorOnSecondaryContainer,
                    onSurface,
                )

                assertWcagAa("onSurface/surface", onSurface, surface, 4.5)
                assertWcagAa("onSurfaceVariant/surfaceContainer", onSurfaceVariant, surfaceContainer, 4.5)
                assertWcagAa("onPrimary/primary", onPrimary, primary, 4.5)
                assertWcagAa(
                    "onSecondaryContainer/secondaryContainer",
                    onSecondaryContainer,
                    secondaryContainer,
                    4.5,
                )

                val editUrl = activity.findViewById<EditText>(R.id.editTextUrl)
                assertWcagAa("editTextUrl text/surfaceContainer", editUrl.currentTextColor, surfaceContainer, 4.5)

                val buttonProcess = activity.findViewById<MaterialButton>(R.id.buttonProcess)
                assertWcagAa("buttonProcess text/primary", buttonProcess.currentTextColor, primary, 4.5)

                val footer = activity.findViewById<TextView>(R.id.footerTextView)
                assertWcagAa("footerTextView text/surface", footer.currentTextColor, surface, 4.5)
            }
        }
    }

    private fun assertWcagAa(label: String, foreground: Int, background: Int, minRatio: Double) {
        val opaqueBg = ColorUtils.setAlphaComponent(background, 255)
        val effectiveFg = if (Color.alpha(foreground) < 255) {
            ColorUtils.compositeColors(foreground, opaqueBg)
        } else {
            foreground
        }
        val ratio = ColorUtils.calculateContrast(effectiveFg, opaqueBg)
        assertTrue(
            "$label contrast ratio ${"%.2f".format(ratio)} must be >= $minRatio (WCAG AA)",
            ratio >= minRatio,
        )
    }
}
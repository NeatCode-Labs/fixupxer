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

package com.fixupxer

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.fixupxer.cleaners.CleanerCatalog
import com.fixupxer.cleaners.CleanerRegistry
import com.fixupxer.cleaners.CleanerService
import com.fixupxer.cleaners.UrlCleaner
import com.fixupxer.cleaners.cache.CleanerCache
import com.fixupxer.ui.helpers.UrlActionHelper
import com.fixupxer.utils.PostCleanRunner
import com.fixupxer.utils.ProxyPlatform
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLog
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
class ReleaseLoggingPrivacyTest {

    private val recordedMessages = mutableListOf<String>()

    @Before
    fun setup() {
        Timber.uprootAll()
        ShadowLog.clear()
        recordedMessages.clear()
    }

    @After
    fun tearDown() {
        Timber.uprootAll()
        ShadowLog.clear()
    }

    @Test
    fun `release logging plants zero Timber trees and emits zero Logcat entries`() {
        FixupXerApplication.configureLogging(isDebug = false)

        assertEquals(0, Timber.treeCount)
        Timber.d("SENSITIVE_MARKER_DEBUG")
        Timber.w("SENSITIVE_MARKER_WARN")
        Timber.e(IllegalStateException("SENSITIVE_MARKER_ERR"), "SENSITIVE_MARKER_MSG")

        val emitted = ShadowLog.getLogs().mapNotNull { it.msg }
        assertTrue(emitted.none { it.contains("SENSITIVE_MARKER") })
    }

    @Test
    fun `application logging follows BuildConfig DEBUG and removes ReleaseTree`() {
        FixupXerApplication.configureLogging()
        assertEquals(if (BuildConfig.DEBUG) 1 else 0, Timber.treeCount)
        assertTrue(
            FixupXerApplication::class.java.declaredClasses.none { it.simpleName == "ReleaseTree" }
        )
    }

    @Test
    fun `cleaner service logs never include visited hostnames on modify or failure`() {
        val loggedThrowables = mutableListOf<Throwable>()
        Timber.plant(object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                recordedMessages += message
                if (t != null) {
                    loggedThrowables += t
                    t.message?.let { recordedMessages += it }
                }
            }
        })

        val modifyingCleaner = object : UrlCleaner {
            override val id: String = "test_modifier"
            override fun matches(url: String): Boolean = true
            override fun clean(url: String): String = "https://secret-modified.example/clean"
        }
        val failingCleaner = object : UrlCleaner {
            override val id: String = "test_failing"
            override fun matches(url: String): Boolean = true
            override fun clean(url: String): String = throw IllegalStateException("Failed parsing $url")
        }

        val service = CleanerService(
            CleanerRegistry().apply {
                register(modifyingCleaner)
                register(failingCleaner)
            },
            CleanerCache()
        )
        service.deepCleanWithDetails("https://secret-visited.example/path?utm_source=x&secret_q=999")

        assertTrue(recordedMessages.isNotEmpty())
        assertTrue("Cleaner failure must never pass raw Throwable to Timber", loggedThrowables.isEmpty())
        assertTrue(recordedMessages.any { it.contains("IllegalStateException") })
        assertTrue(recordedMessages.none { it.contains("secret-visited.example") })
        assertTrue(recordedMessages.none { it.contains("secret-modified.example") })
        assertTrue(recordedMessages.none { it.contains("secret_q=999") })
        assertTrue(recordedMessages.none { it.contains("host=") })
    }

    @Test
    fun `invalid browser privacy target log omits raw targetId`() {
        Timber.plant(object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                recordedMessages += message
            }
        })

        val prefs = PreferencesManager(RuntimeEnvironment.getApplication().applicationContext)
        prefs.setBrowserPrivacyTargetId(ProxyPlatform.REDDIT, "custom:private-user-proxy.example")

        assertTrue(recordedMessages.isNotEmpty())
        assertFalse(recordedMessages.any { it.contains("private-user-proxy.example") })
        assertFalse(recordedMessages.any { it.contains("id=") })
    }

    @Test
    fun `UrlProcessor and PostCleanRunner debug logs omit visited hosts and URLs`() {
        Timber.plant(object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                recordedMessages += message
            }
        })

        val service = CleanerService(
            CleanerRegistry().apply { registerAll(CleanerCatalog.createBuiltInCleaners()) },
            CleanerCache(),
        )
        val processor = UrlProcessor(service)
        val secretHost = "private-host-4419.example"
        val secretUrl = "https://$secretHost/secret-path?utm_source=tracker&keep=1"

        processor.processUrl(secretUrl, cleanTracking = true, convertTwitter = false)
        processor.cleanUrl(secretUrl)

        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        try {
            val activity = controller.get()
            val prefs = PreferencesManager(activity).apply {
                setActionMode(PreferencesManager.ACTION_MODE_PRIORITY)
                setActionPriority(listOf(PreferencesManager.ACTION_NATIVE_APP))
            }
            PostCleanRunner(activity, prefs).runGuarded(
                cleanedUri = Uri.parse("https://$secretHost/secret-path?keep=1"),
                routingHost = secretHost,
                isCurrent = { true },
                onOutcome = {},
            )
        } finally {
            controller.pause().stop().destroy()
        }

        assertTrue(recordedMessages.isNotEmpty())
        assertTrue(recordedMessages.none { it.contains(secretHost) })
        assertTrue(recordedMessages.none { it.contains("secret-path") })
        assertTrue(recordedMessages.none { it.contains("host=") })
    }

    @Test
    @Config(sdk = [33], application = FixupXerApplication::class)
    fun `MainActivity VIEW intent flow debug logs omit visited host and URL`() {
        Timber.uprootAll()
        Timber.plant(object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                recordedMessages += message
            }
        })

        val secretHost = "view-secret-7731.example"
        val viewIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://$secretHost/private-article?utm_source=mail"),
        )
        val controller = Robolectric.buildActivity(MainActivity::class.java, viewIntent).setup()
        try {
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
        }

        assertTrue(recordedMessages.any { it.contains("VIEW intent received") })
        assertTrue(recordedMessages.none { it.contains(secretHost) })
        assertTrue(recordedMessages.none { it.contains("private-article") })
        assertTrue(recordedMessages.none { it.contains("host=") })
    }

    class ThrowingStartActivity : AppCompatActivity() {
        var exceptionToThrow: RuntimeException? = null
        override fun startActivity(intent: Intent?) {
            exceptionToThrow?.let { throw it }
            super.startActivity(intent)
        }
        override fun startActivity(intent: Intent?, options: Bundle?) {
            exceptionToThrow?.let { throw it }
            super.startActivity(intent, options)
        }
    }

    @Test
    fun `browser launch SecurityException with URI in message never leaks host or URL into debug Timber logs`() {
        val secretHost = "secret-exc-host-8821.example"
        val secretUrl = "https://$secretHost/secret-path-8821?k=v"
        val loggedPayloads = mutableListOf<String>()
        Timber.plant(object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                loggedPayloads += message
                t?.message?.let { loggedPayloads += it }
                t?.toString()?.let { loggedPayloads += it }
            }
        })

        val controller = Robolectric.buildActivity(ThrowingStartActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setTheme(R.style.Theme_FixupXer)
            activity.exceptionToThrow = SecurityException(
                "Permission Denial: starting Intent { act=android.intent.action.VIEW dat=$secretUrl } not exported"
            )
            // Register an external browser candidate so chooseBrowserDestination shows picker and invokes startActivity
            val browserPkg = "org.example.browser"
            val shadowPm = shadowOf(activity.packageManager)
            val resolveInfo = ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = browserPkg
                    name = "$browserPkg.MainActivity"
                    exported = true
                    enabled = true
                    applicationInfo = ApplicationInfo().apply {
                        packageName = browserPkg
                        enabled = true
                    }
                }
            }
            @Suppress("DEPRECATION")
            run {
                shadowPm.addResolveInfoForIntent(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
                    resolveInfo,
                )
                shadowPm.addResolveInfoForIntent(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER),
                    resolveInfo,
                )
                shadowPm.addResolveInfoForIntent(
                    Intent(Intent.ACTION_VIEW, Uri.parse(secretUrl)).apply {
                        setPackage(browserPkg)
                        addCategory(Intent.CATEGORY_BROWSABLE)
                    },
                    resolveInfo,
                )
                shadowPm.addResolveInfoForIntent(
                    Intent(Intent.ACTION_VIEW, Uri.parse(secretUrl)).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                    },
                    resolveInfo,
                )
            }

            val prefs = PreferencesManager(activity).apply {
                setActionMode(PreferencesManager.ACTION_MODE_PRIORITY)
                setActionPriority(listOf(PreferencesManager.ACTION_BROWSER))
            }
            var outcome: PostCleanRunner.Outcome? = null
            PostCleanRunner(activity, prefs).runGuarded(
                cleanedUri = Uri.parse(secretUrl),
                routingHost = secretHost,
                isCurrent = { true },
                onOutcome = { outcome = it },
            )
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = ShadowAlertDialog.getLatestDialog() as AlertDialog
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(PostCleanRunner.Outcome.FAILED, outcome)
            // Also verify UrlActionHelper.openUrlInExternalBrowser catch path
            assertFalse(UrlActionHelper.openUrlInExternalBrowser(activity.window.decorView, activity, secretUrl))
        } finally {
            controller.pause().stop().destroy()
        }

        assertTrue(loggedPayloads.any { it.contains("SecurityException") })
        assertTrue(loggedPayloads.none { it.contains(secretHost) })
        assertTrue(loggedPayloads.none { it.contains("secret-path-8821") })
    }
}

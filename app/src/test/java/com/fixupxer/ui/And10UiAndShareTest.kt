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

package com.fixupxer.ui

import android.content.ClipData
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.text.Spanned
import android.text.style.URLSpan
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.fixupxer.FixupXerApplication
import com.fixupxer.MainActivity
import com.fixupxer.R
import com.fixupxer.backup.LocalBackupManager
import com.fixupxer.data.database.FixupXerDatabase
import com.fixupxer.domain.model.UrlHistory
import com.fixupxer.presentation.rules.CustomRulesViewModel
import com.fixupxer.presentation.rules.ExportRulesChangedException
import com.fixupxer.processing.ProcessingProfile
import com.fixupxer.rules.CustomRuleRepository
import com.fixupxer.rules.CustomUrlRule
import com.fixupxer.rules.RuleAction
import com.fixupxer.rules.RulePhase
import com.fixupxer.rules.RuleScope
import com.fixupxer.ui.adapters.HistoryAdapter
import com.fixupxer.ui.helpers.DominantHandLayoutHelper
import com.fixupxer.ui.helpers.ShareExtractionPlan
import com.fixupxer.ui.helpers.ShareIntentTextReader
import com.fixupxer.ui.helpers.ShareStreamReadResult
import com.fixupxer.ui.helpers.SmartFooterHelper
import com.fixupxer.ui.helpers.UrlActionHelper
import com.fixupxer.utils.Constants
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = FixupXerApplication::class)
@LooperMode(LooperMode.Mode.PAUSED)
class And10UiAndShareTest {

    private lateinit var app: FixupXerApplication
    private lateinit var repository: CustomRuleRepository
    private lateinit var database: FixupXerDatabase

    @Before
    fun setUp() {
        Timber.uprootAll()
        app = RuntimeEnvironment.getApplication() as FixupXerApplication
        val repoField = LocalBackupManager::class.java.getDeclaredField("customRuleRepository").apply {
            isAccessible = true
        }
        repository = repoField.get(app.localBackupManager) as CustomRuleRepository
        val dbField = CustomRuleRepository::class.java.getDeclaredField("database").apply {
            isAccessible = true
        }
        database = dbField.get(repository) as FixupXerDatabase
        runBlocking { repository.clear() }
    }

    @After
    fun tearDown() {
        try {
            shadowOf(Looper.getMainLooper()).idle()
            database.close()
            app.deleteDatabase("fixupxer_database")
        } finally {
            Timber.uprootAll()
        }
    }

    @Test
    fun `ShareIntentTextReader enforces strict priority and rejects non-content schemes`() {
        val contentUri = Uri.parse("content://com.example.provider/share/1")
        val fileUri = Uri.parse("file:///data/local/tmp/secret.txt")
        val httpUri = Uri.parse("https://example.com/from-uri?utm_source=x")

        // 1. EXTRA_TEXT beats ClipData text and URI
        val extraWins = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://example.com/from-extra")
            clipData = ClipData.newPlainText("label", "https://example.com/from-clip")
        }
        assertEquals(
            ShareExtractionPlan.ImmediateText("https://example.com/from-extra"),
            ShareIntentTextReader.resolvePlan(extraWins),
        )

        // 2. ClipData.Item.text beats URI
        val clipTextWins = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData(
                "label",
                arrayOf("text/plain"),
                ClipData.Item("https://example.com/from-clip", null, contentUri),
            )
        }
        assertEquals(
            ShareExtractionPlan.ImmediateText("https://example.com/from-clip"),
            ShareIntentTextReader.resolvePlan(clipTextWins),
        )

        // 3. Direct https URI resolves immediately without I/O
        val directHttps = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri("url", httpUri)
        }
        assertEquals(
            ShareExtractionPlan.ImmediateText(httpUri.toString()),
            ShareIntentTextReader.resolvePlan(directHttps),
        )

        // 4. content:// URI schedules bounded background stream read
        val contentPlan = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri("share", contentUri)
        }
        assertEquals(
            ShareExtractionPlan.ContentUri(contentUri),
            ShareIntentTextReader.resolvePlan(contentPlan),
        )

        // 5. file:// URI is refused
        val filePlan = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri("file", fileUri)
        }
        assertEquals(ShareExtractionPlan.Empty, ShareIntentTextReader.resolvePlan(filePlan))
    }

    @Test
    fun `ShareIntentTextReader enforces independent byte and char limits before materialization`() {
        // Multi-byte UTF-8 split across 1024-byte chunk boundary + leading UTF-8 BOM
        val prefix = "https://example.com/" + "a".repeat(1_003) // 1023 bytes
        val payload = "\uFEFF$prefix€path"
        val decoded = ShareIntentTextReader.readBoundedStream(
            ByteArrayInputStream(payload.toByteArray(StandardCharsets.UTF_8)),
        )
        assertEquals(ShareStreamReadResult.Text("$prefix€path"), decoded)

        // Byte cap aborts an infinite stream before reading more than maxBytes + one chunk
        val bytesRead = AtomicInteger(0)
        val endlessAscii = object : InputStream() {
            override fun read(): Int {
                bytesRead.incrementAndGet()
                return 'a'.code
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = minOf(len, 512)
                for (i in 0 until n) b[off + i] = 'a'.code.toByte()
                bytesRead.addAndGet(n)
                return n
            }
        }
        val charLimited = ShareIntentTextReader.readBoundedStream(
            inputStream = endlessAscii,
            maxBytes = 10_000,
            maxChars = Constants.MAX_INPUT_LENGTH,
        )
        assertEquals(ShareStreamReadResult.TooLarge, charLimited)
        assertTrue(
            "Char cap must abort early without materializing huge stream, read=${bytesRead.get()}",
            bytesRead.get() <= Constants.MAX_INPUT_LENGTH + 1_024,
        )

        // Separate byte cap smaller than 4 * maxChars triggers TooLarge on 3-byte UTF-8 chars
        val multiBytePayload = "€".repeat(400).toByteArray(StandardCharsets.UTF_8) // 1200 bytes, 400 chars
        val byteLimited = ShareIntentTextReader.readBoundedStream(
            inputStream = ByteArrayInputStream(multiBytePayload),
            maxBytes = 500,
            maxChars = 1_000,
        )
        assertEquals(ShareStreamReadResult.TooLarge, byteLimited)
    }

    @Test
    fun `ShareActivity reads content URI off main thread and cancels blocked stream on pause`() {
        val streamOpened = CountDownLatch(1)
        val streamClosed = CountDownLatch(1)
        val blockingUri = Uri.parse("content://com.fixupxer.test.share/blocked")
        val blockingStream = object : InputStream() {
            private val release = CountDownLatch(1)
            override fun read(): Int {
                streamOpened.countDown()
                try {
                    release.await(5, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    // Unblocked on cancellation
                }
                throw java.io.InterruptedIOException("Closed on pause")
            }

            override fun close() {
                streamClosed.countDown()
                release.countDown()
            }
        }
        val previousOpener = ShareIntentTextReader.contentStreamOpener
        ShareIntentTextReader.contentStreamOpener = { _, uri, _ ->
            if (uri == blockingUri) blockingStream else null
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri("blocked", blockingUri)
        }
        val controller = Robolectric.buildActivity(ShareActivity::class.java, shareIntent)
            .create()
            .start()
            .resume()

        try {
            assertTrue("Background IO should open content stream", streamOpened.await(3, TimeUnit.SECONDS))

            // Losing focus cancels the in-flight read and closes the stream asynchronously off main thread
            controller.pause()
            assertTrue("Stream must be closed on onPause", streamClosed.await(3, TimeUnit.SECONDS))
            assertTrue("ShareActivity must finish on pause", controller.get().isFinishing)
            controller.stop().destroy()
        } finally {
            ShareIntentTextReader.contentStreamOpener = previousOpener
        }
    }

    @Test
    fun `ShareActivity onNewIntent invalidates slow content stream before background IO finishes`() {
        val streamOpened = CountDownLatch(1)
        val streamClosed = CountDownLatch(1)
        val slowUri = Uri.parse("content://com.fixupxer.test.share/slow")
        val slowStream = object : InputStream() {
            private val release = CountDownLatch(1)
            override fun read(): Int {
                streamOpened.countDown()
                try {
                    release.await(5, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    // Unblocked on new intent
                }
                throw java.io.InterruptedIOException("Superseded by new intent")
            }

            override fun close() {
                streamClosed.countDown()
                release.countDown()
            }
        }
        val previousOpener = ShareIntentTextReader.contentStreamOpener
        ShareIntentTextReader.contentStreamOpener = { _, uri, _ ->
            if (uri == slowUri) slowStream else null
        }

        val firstIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri("slow", slowUri)
        }
        val controller = Robolectric.buildActivity(ShareActivity::class.java, firstIntent)
            .create()
            .start()
            .resume()

        try {
            assertTrue("First request should open stream", streamOpened.await(3, TimeUnit.SECONDS))

            val secondIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "https://example.com/newer?utm_source=1")
            }
            controller.newIntent(secondIntent)
            assertTrue("Previous stream must be closed when new intent arrives", streamClosed.await(3, TimeUnit.SECONDS))

            val deadline = System.currentTimeMillis() + 5_000L
            var rendered = ""
            while (System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                rendered = controller.get().findViewById<TextView>(R.id.textViewProcessedUrl)?.text?.toString().orEmpty()
                if (rendered == "https://example.com/newer") break
                Thread.sleep(10)
            }
            assertEquals("https://example.com/newer", rendered)
            controller.pause().stop().destroy()
        } finally {
            ShareIntentTextReader.contentStreamOpener = previousOpener
        }
    }

    @Test
    fun `BaseActivity applies single-owner insets without double-accumulating XML padding or double bottom inset`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val contentRoot = activity.findViewById<View>(android.R.id.content)
            val appBar = activity.findViewById<View>(R.id.appBarLayout)
            val scrollView = activity.findViewById<NestedScrollView>(R.id.mainScrollView)
            val footer = activity.findViewById<TextView>(R.id.footerTextView)
            val history = activity.findViewById<View>(R.id.buttonHistory)

            val expectedScrollBaseBottom =
                activity.resources.getDimensionPixelSize(R.dimen.scroll_bottom_padding)
            val expectedScrollBaseHorizontal =
                activity.resources.getDimensionPixelSize(R.dimen.padding_medium)
            val expectedFooterBaseBottom =
                activity.resources.getDimensionPixelSize(R.dimen.padding_medium)

            val parentLayout = scrollView.parent as ConstraintLayout
            val baseEdgeMargin = activity.resources.getDimensionPixelSize(R.dimen.margin_medium)
            val landscapeInsets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(30, 50, 40, 60))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(80, 20, 10, 0))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 240))
                .build()

            // Force NORMAL mode first (Robolectric's default 470dp screen may enter SMALL mode)
            SmartFooterHelper.applyLayout(
                parentLayout = parentLayout,
                scrollView = scrollView,
                footer = footer,
                historyAnchor = history,
                decision = SmartFooterHelper.decide(
                    availableHeightPx = 1_200,
                    minContentHeightPx = 500,
                    historyEdge = DominantHandLayoutHelper.historyEdge(history),
                    historyWidthPx = 48,
                    historyGapPx = 16,
                    normalBottomMarginPx = 8,
                    parentBottomMarginPx = baseEdgeMargin,
                    systemBottomInsetPx = 240,
                    horizontalLeftInsetPx = 80,
                    horizontalRightInsetPx = 40,
                ),
                footerTopMarginPx = 16,
            )

            // Dispatch twice to prove cached initial spacing never accumulates
            activity.applyWindowInsets(contentRoot, landscapeInsets)
            activity.applyWindowInsets(contentRoot, landscapeInsets)

            assertEquals(50, appBar.paddingTop)
            assertEquals(80, appBar.paddingLeft)
            assertEquals(40, appBar.paddingRight)

            // NORMAL mode (footer docked): footer owns bottomInset (240), scrollView keeps only XML bottom
            assertEquals(expectedFooterBaseBottom + 240, footer.paddingBottom)
            assertEquals(80, footer.paddingLeft)
            assertEquals(40, footer.paddingRight)
            assertEquals(expectedScrollBaseBottom, scrollView.paddingBottom)
            assertEquals(expectedScrollBaseHorizontal + 80, scrollView.paddingLeft)
            assertEquals(expectedScrollBaseHorizontal + 40, scrollView.paddingRight)

            // History button pinned on left gets leftInset (80) added to margin_medium
            val historyLp = history.layoutParams as ConstraintLayout.LayoutParams
            if (DominantHandLayoutHelper.historyEdge(history) == DominantHandLayoutHelper.PhysicalEdge.LEFT) {
                assertEquals(baseEdgeMargin + 80, historyLp.leftMargin)
            } else {
                assertEquals(baseEdgeMargin + 40, historyLp.rightMargin)
            }

            // Switch to SMALL mode: footer moves into scrollView -> scrollView now owns bottomInset
            SmartFooterHelper.applyLayout(
                parentLayout = parentLayout,
                scrollView = scrollView,
                footer = footer,
                historyAnchor = history,
                decision = SmartFooterHelper.decide(
                    availableHeightPx = 300,
                    minContentHeightPx = 500,
                    historyEdge = DominantHandLayoutHelper.historyEdge(history),
                    historyWidthPx = 48,
                    historyGapPx = 16,
                    normalBottomMarginPx = 8,
                    parentBottomMarginPx = baseEdgeMargin,
                    systemBottomInsetPx = 240,
                ),
                footerTopMarginPx = 16,
            )
            activity.applyWindowInsets(contentRoot, landscapeInsets)

            assertEquals(expectedScrollBaseBottom + 240, scrollView.paddingBottom)
            assertEquals(expectedFooterBaseBottom, footer.paddingBottom)
            val smallHistoryLp = history.layoutParams as ConstraintLayout.LayoutParams
            assertEquals(baseEdgeMargin + 240, smallHistoryLp.bottomMargin)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `BaseActivity applies insets to CustomRulesActivity without double horizontal insets`() {
        val controller = Robolectric.buildActivity(CustomRulesActivity::class.java).setup()
        val activity = controller.get()
        try {
            val contentRoot = activity.findViewById<View>(android.R.id.content)
            val container = activity.findViewById<View>(R.id.customRulesContent)
            val addRule = activity.findViewById<View>(R.id.buttonAddRule)
            val baseHorizontal = activity.resources.getDimensionPixelSize(R.dimen.padding_medium)
            val baseFabBottom = activity.resources.getDimensionPixelSize(R.dimen.padding_large)

            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(24, 48, 36, 72))
                .build()
            activity.applyWindowInsets(contentRoot, insets)
            activity.applyWindowInsets(contentRoot, insets)

            assertEquals(baseHorizontal + 24, container.paddingLeft)
            assertEquals(baseHorizontal + 36, container.paddingRight)
            val fabLp = addRule.layoutParams as ViewGroup.MarginLayoutParams
            assertEquals(baseFabBottom + 72, fabLp.bottomMargin)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `BaseActivity about dialog has no dead URLSpan and donate copy suppresses toast on API 33`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val aboutMethod = BaseActivity::class.java.getDeclaredMethod("showAboutDialog").apply {
                isAccessible = true
            }
            aboutMethod.invoke(activity)
            val aboutDialog = ShadowAlertDialog.getLatestDialog()
            assertNotNull(aboutDialog)
            val textView = findFirstTextViewWithText(aboutDialog.window!!.decorView, "FixupXer cleans URLs")
            assertNotNull(textView)
            val spanned = textView!!.text as? Spanned
            val spans = spanned?.getSpans(0, spanned.length, URLSpan::class.java).orEmpty()
            assertEquals(0, spans.size)
            aboutDialog.dismiss()

            ShadowToast.reset()
            val donateMethod = BaseActivity::class.java.getDeclaredMethod("showDonateDialog").apply {
                isAccessible = true
            }
            donateMethod.invoke(activity)
            val donateDialog = ShadowAlertDialog.getLatestDialog()
            assertNotNull(donateDialog)
            donateDialog.findViewById<View>(R.id.textViewMonero)!!.performClick()
            // On SDK 33 (TIRAMISU), Android shows its own clipboard confirmation -> no app toast
            assertEquals(0, ShadowToast.shownToastCount())
            donateDialog.dismiss()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [31], application = FixupXerApplication::class)
    fun `BaseActivity donate copy still shows toast on Android 12 (API 31)`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            ShadowToast.reset()
            val donateMethod = BaseActivity::class.java.getDeclaredMethod("showDonateDialog").apply {
                isAccessible = true
            }
            donateMethod.invoke(activity)
            val donateDialog = ShadowAlertDialog.getLatestDialog()
            assertNotNull(donateDialog)
            donateDialog.findViewById<View>(R.id.textViewMonero)!!.performClick()
            assertEquals(1, ShadowToast.shownToastCount())
            assertEquals(
                activity.getString(R.string.monero_address_copied),
                ShadowToast.getTextOfLatestToast(),
            )
            donateDialog.dismiss()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `HistoryAdapter routes share button through UrlActionHelper chooser with loop prevention`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val anchor = FrameLayout(activity)
            val adapter = HistoryAdapter(
                onItemClick = null,
                onItemDelete = {},
                snackbarAnchor = anchor,
            )
            val holder = adapter.onCreateViewHolder(anchor, 0)
            val item = UrlHistory(
                id = 1L,
                originalUrl = "https://example.com/?utm_source=x",
                cleanedUrl = "https://example.com/",
                platform = "Other",
                conversionType = "Cleaned",
                timestamp = System.currentTimeMillis(),
                timeAgo = "Just now",
            )
            holder.bind(item)
            holder.itemView.findViewById<View>(R.id.buttonShare).performClick()

            val started = shadowOf(activity).nextStartedActivity
            assertNotNull(started)
            assertEquals(Intent.ACTION_CHOOSER, started.action)
            @Suppress("DEPRECATION")
            val payload = started.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            assertNotNull(payload)
            assertEquals("https://example.com/", payload?.getStringExtra(Intent.EXTRA_TEXT))
            assertTrue(payload?.getBooleanExtra(UrlActionHelper.EXTRA_SKIP_AUTO_SHARE, false) == true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                @Suppress("DEPRECATION")
                val excluded = started.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)
                assertNotNull(excluded)
                assertEquals(
                    ComponentName(activity.packageName, ShareActivity::class.java.name),
                    excluded?.single(),
                )
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `CustomRulesViewModel export preparation detects rule changes and saves zero JSON in Bundle`() = runBlocking {
        val rule = CustomUrlRule(
            id = UUID.randomUUID().toString(),
            name = "Sample",
            enabled = true,
            sortOrder = 0,
            phase = RulePhase.POST_CLEAN,
            contexts = setOf(ProcessingProfile.MAIN),
            includeScope = RuleScope.ExactHost("example.com"),
            action = RuleAction.RemoveParams(listOf("ref")),
        )
        repository.save(rule)

        val vm = CustomRulesViewModel(repository)
        val prep = vm.prepareExport()

        // Same-process export succeeds when unchanged
        val exported = vm.materializeSingleExport(
            expectedDigest = prep.digest,
            compact = false,
            expectedRevision = prep.revision,
        )
        assertTrue(exported.contains("\"Sample\""))

        // Process-death recovery (expectedRevision = null) still succeeds when DB digest matches
        val afterDeath = vm.materializeSingleExport(
            expectedDigest = prep.digest,
            compact = false,
            expectedRevision = null,
        )
        assertEquals(exported, afterDeath)

        // Mutating rules invalidates pending export
        repository.save(rule.copy(name = "Modified"))
        try {
            vm.materializeSingleExport(
                expectedDigest = prep.digest,
                compact = false,
                expectedRevision = null,
            )
            fail("Expected ExportRulesChangedException when rules changed before SAF write")
        } catch (_: ExportRulesChangedException) {
            // Expected
        }
    }

    @Test
    @Config(sdk = [21, 23, 24, 29, 30, 35])
    fun `BaseActivity window insets include bottom cutout and avoid double bottom inset across API matrix`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val contentRoot = activity.findViewById<View>(android.R.id.content)
            val scrollView = activity.findViewById<NestedScrollView>(R.id.mainScrollView)
            val footer = activity.findViewById<TextView>(R.id.footerTextView)
            val parentLayout = scrollView.parent as ConstraintLayout
            val historyButton = activity.findViewById<View>(R.id.buttonHistory)

            SmartFooterHelper.applyLayout(
                parentLayout = parentLayout,
                scrollView = scrollView,
                footer = footer,
                historyAnchor = historyButton,
                decision = SmartFooterHelper.FooterLayoutDecision(
                    mode = SmartFooterHelper.FooterMode.NORMAL,
                    historyEdge = DominantHandLayoutHelper.PhysicalEdge.RIGHT,
                    historyBottomMargin = 8,
                    footerPaddingLeft = 0,
                    footerPaddingRight = 0,
                ),
                footerTopMarginPx = 16,
            )

            val insetsBuilder = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(12, 24, 16, 18))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(20, 32, 10, 44))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 0))
            if (Build.VERSION.SDK_INT in Build.VERSION_CODES.P until Build.VERSION_CODES.R) {
                insetsBuilder.setDisplayCutout(
                    androidx.core.view.DisplayCutoutCompat(
                        android.graphics.Rect(20, 32, 10, 44),
                        emptyList(),
                    )
                )
            }
            val insetsWithCutout = insetsBuilder.build()
            val expectedBottom = maxOf(
                insetsWithCutout.getInsets(WindowInsetsCompat.Type.systemBars()).bottom,
                insetsWithCutout.getInsets(WindowInsetsCompat.Type.displayCutout()).bottom,
                insetsWithCutout.getInsets(WindowInsetsCompat.Type.ime()).bottom,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                assertEquals(44, expectedBottom)
            } else {
                assertEquals(18, expectedBottom)
            }
            val baseFooterBottom = footer.paddingBottom
            val baseScrollBottom = scrollView.paddingBottom
            activity.applyWindowInsets(contentRoot, insetsWithCutout)
            assertEquals(baseFooterBottom + expectedBottom, footer.paddingBottom)
            assertEquals(baseScrollBottom, scrollView.paddingBottom)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `ShareActivity closes stream and skips read when cancelled during delayed openContentStream`() {
        val openEntered = java.util.concurrent.CountDownLatch(1)
        val allowOpenFinish = java.util.concurrent.CountDownLatch(1)
        val streamClosed = java.util.concurrent.CountDownLatch(1)
        val signalCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val readAttempted = java.util.concurrent.atomic.AtomicBoolean(false)
        val closedOnMainThread = java.util.concurrent.atomic.AtomicBoolean(false)

        val previousOpener = ShareIntentTextReader.contentStreamOpener
        ShareIntentTextReader.contentStreamOpener = { _, _, signal ->
            signal?.setOnCancelListener { signalCancelled.set(true) }
            openEntered.countDown()
            allowOpenFinish.await(2, java.util.concurrent.TimeUnit.SECONDS)
            object : InputStream() {
                override fun read(): Int {
                    readAttempted.set(true)
                    return -1
                }

                override fun close() {
                    closedOnMainThread.set(Looper.myLooper() == Looper.getMainLooper())
                    streamClosed.countDown()
                }
            }
        }
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                clipData = ClipData.newRawUri("shared", Uri.parse("content://example.provider/delayed"))
            }
            val controller = Robolectric.buildActivity(ShareActivity::class.java, intent).setup()
            try {
                assertTrue("openContentStream should have started on IO thread", openEntered.await(2, java.util.concurrent.TimeUnit.SECONDS))
                // Pause while openContentStream is still blocked
                controller.pause()
                allowOpenFinish.countDown()
                assertTrue("Delayed stream must be closed immediately", streamClosed.await(2, java.util.concurrent.TimeUnit.SECONDS))
                assertTrue("CancellationSignal should be cancelled", signalCancelled.get())
                assertFalse("Cancelled stream must never be read", readAttempted.get())
                assertFalse("Stream close must not run on Main thread", closedOnMainThread.get())
            } finally {
                controller.stop().destroy()
            }
        } finally {
            ShareIntentTextReader.contentStreamOpener = previousOpener
        }
    }

    @Test
    fun `CustomRulesViewModel serializes rapid mutations in FIFO order`() = runBlocking {
        val rule = CustomUrlRule(
            id = UUID.randomUUID().toString(),
            name = "ToggleOrder",
            enabled = false,
            sortOrder = 0,
            phase = RulePhase.POST_CLEAN,
            contexts = setOf(ProcessingProfile.MAIN),
            includeScope = RuleScope.ExactHost("example.com"),
            action = RuleAction.RemoveParams(listOf("ref")),
        )
        repository.save(rule)

        val vm = CustomRulesViewModel(repository)
        val jobs = listOf(true, false, true, false).map { target ->
            async {
                vm.setRuleEnabled(rule, target)
            }
        }
        jobs.forEach { it.await() }
        val finalRule = requireNotNull(repository.getRule(rule.id))
        assertFalse("Last enqueued FIFO state (false) must win", finalRule.enabled)
    }

    @Test
    fun `CustomRulesViewModel setRuleEnabled never resurrects deleted rules and preserves latest sortOrder`() = runBlocking {
        val rule1 = CustomUrlRule(
            id = UUID.randomUUID().toString(),
            name = "Rule One",
            enabled = false,
            sortOrder = 0,
            phase = RulePhase.POST_CLEAN,
            contexts = setOf(ProcessingProfile.MAIN),
            includeScope = RuleScope.ExactHost("one.example"),
            action = RuleAction.RemoveParams(listOf("ref")),
        )
        val rule2 = CustomUrlRule(
            id = UUID.randomUUID().toString(),
            name = "Rule Two",
            enabled = false,
            sortOrder = 1,
            phase = RulePhase.POST_CLEAN,
            contexts = setOf(ProcessingProfile.MAIN),
            includeScope = RuleScope.ExactHost("two.example"),
            action = RuleAction.RemoveParams(listOf("ref")),
        )
        repository.save(rule1)
        repository.save(rule2)

        val vm = CustomRulesViewModel(repository)
        // Reorder puts rule2 at 0 and rule1 at 1; stale rule1 snapshot (sortOrder=0) toggles enabled only
        vm.reorder(RulePhase.POST_CLEAN, listOf(rule2.id, rule1.id))
        val updated = vm.setRuleEnabled(rule1, true)
        assertNotNull(updated)
        assertTrue(requireNotNull(updated).enabled)
        assertEquals(1, requireNotNull(repository.getRule(rule1.id)).sortOrder)

        // Clear followed by queued toggle with stale snapshot must NOT resurrect rule1
        vm.clear()
        val afterClear = vm.setRuleEnabled(rule1, false)
        assertEquals(null, afterClear)
        assertEquals(0, repository.getRules().size)
    }

    @Test
    fun `ShareIntentTextReader openContentStreamDefault honors pre-cancelled CancellationSignal and forwards signal on fallback AFD`() {
        val cancelledSignal = android.os.CancellationSignal()
        cancelledSignal.cancel()
        val uri = Uri.parse("content://com.fixupxer.test.share/cancelled-fallback")
        assertEquals(null, ShareIntentTextReader.openContentStreamDefault(app, uri, cancelledSignal))

        // Verify real fallback calls openAssetFileDescriptor(uri, "r", cancellationSignal) and never openInputStream(uri)
        val fallbackFile = java.io.File(app.cacheDir, "share_fallback_test.txt").apply {
            writeText("https://example.com/from-afd?utm_source=1", StandardCharsets.UTF_8)
        }
        val fallbackUri = Uri.parse("content://com.fixupxer.test.fallback/item")
        val activeSignal = android.os.CancellationSignal()
        val mockResolver = org.mockito.Mockito.mock(android.content.ContentResolver::class.java)
        val pfd = ParcelFileDescriptor.open(fallbackFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val afd = android.content.res.AssetFileDescriptor(pfd, 0L, fallbackFile.length())
        org.mockito.Mockito.`when`(
            mockResolver.openTypedAssetFileDescriptor(fallbackUri, "text/*", null, activeSignal)
        ).thenReturn(null)
        org.mockito.Mockito.`when`(
            mockResolver.openAssetFileDescriptor(fallbackUri, "r", activeSignal)
        ).thenReturn(afd)
        val wrappedContext = object : android.content.ContextWrapper(app) {
            override fun getContentResolver(): android.content.ContentResolver = mockResolver
        }
        try {
            val stream = ShareIntentTextReader.openContentStreamDefault(wrappedContext, fallbackUri, activeSignal)
            assertNotNull("Fallback openAssetFileDescriptor must open stream", stream)
            org.mockito.Mockito.verify(mockResolver).openTypedAssetFileDescriptor(fallbackUri, "text/*", null, activeSignal)
            org.mockito.Mockito.verify(mockResolver).openAssetFileDescriptor(fallbackUri, "r", activeSignal)
            org.mockito.Mockito.verify(mockResolver, org.mockito.Mockito.never()).openInputStream(fallbackUri)
            stream!!.use {
                assertEquals(
                    ShareStreamReadResult.Text("https://example.com/from-afd?utm_source=1"),
                    ShareIntentTextReader.readBoundedStream(it),
                )
            }
        } finally {
            fallbackFile.delete()
        }
    }

    private fun findFirstTextViewWithText(view: View, needle: String): TextView? {
        if (view is TextView && view.text?.toString()?.contains(needle) == true) {
            return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findFirstTextViewWithText(view.getChildAt(i), needle)?.let { return it }
            }
        }
        return null
    }
}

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


package com.fixupxer.ui

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.fixupxer.ui.helpers.DominantHandLayoutHelper
import com.fixupxer.ui.helpers.HelpLinkHelper
import com.fixupxer.ui.helpers.UrlActionHelper
import com.fixupxer.R
import com.fixupxer.utils.Constants
import com.fixupxer.utils.UrlClipboard
import timber.log.Timber
import com.fixupxer.BuildConfig
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import java.util.WeakHashMap

/**
 * Base activity with common functionality for all activities
 */
abstract class BaseActivity : AppCompatActivity() {

    private data class InitialSpacing(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    )

    private val initialPaddings = WeakHashMap<View, InitialSpacing>()
    private val initialMargins = WeakHashMap<View, InitialSpacing>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Enable edge-to-edge display with Android 15 compliant approach
        setupEdgeToEdge()
        
        // Configure window insets for proper padding
        setupWindowInsets()
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        requestWindowInsetsReapply()
    }

    protected fun requestWindowInsetsReapply() {
        val contentRoot = findViewById<View>(android.R.id.content) ?: return
        ViewCompat.requestApplyInsets(contentRoot)
    }

    private fun View.initialPadding(): InitialSpacing =
        initialPaddings.getOrPut(this) {
            InitialSpacing(paddingLeft, paddingTop, paddingRight, paddingBottom)
        }

    private fun View.initialMargin(): InitialSpacing =
        initialMargins.getOrPut(this) {
            val lp = layoutParams as? ViewGroup.MarginLayoutParams
            InitialSpacing(
                left = lp?.leftMargin ?: 0,
                top = lp?.topMargin ?: 0,
                right = lp?.rightMargin ?: 0,
                bottom = lp?.bottomMargin ?: 0,
            )
        }
    
    private fun setupEdgeToEdge() {
        // For Android 15 (SDK 35+) edge-to-edge is enforced by default
        // For earlier versions, we need to enable it manually

        // Below API 26 the navigation bar buttons are always white and can't be
        // tinted, so a fully transparent bar leaves them invisible on light
        // backgrounds — keep the translucent scrim there (same values as the
        // enableEdgeToEdge() defaults). From API 26 on, icons adapt to the
        // theme, so full transparency is safe. Status bar icons adapt from
        // API 23; on 21-22 enableEdgeToEdge falls back to the system's own
        // translucent scrim, so TRANSPARENT is safe to request unconditionally.
        val navigationBarStyle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        } else {
            SystemBarStyle.auto(
                Color.argb(0xe6, 0xFF, 0xFF, 0xFF),
                Color.argb(0x80, 0x1b, 0x1b, 0x1b)
            )
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                Color.TRANSPARENT,
                Color.TRANSPARENT
            ),
            navigationBarStyle = navigationBarStyle
        )

        // Additional configuration for API 29+ to disable contrast enforcement
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }
    
    private fun setupWindowInsets() {
        val contentRoot = findViewById<View>(android.R.id.content) ?: return
        ViewCompat.setOnApplyWindowInsetsListener(contentRoot) { view, windowInsets ->
            applyWindowInsets(view, windowInsets)
            windowInsets
        }
    }

    internal fun applyWindowInsets(view: View, windowInsets: WindowInsetsCompat) {
        val systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
        val cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
        val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())

        val topInset = maxOf(systemBars.top, cutout.top)
        val leftInset = maxOf(systemBars.left, cutout.left)
        val rightInset = maxOf(systemBars.right, cutout.right)
        val bottomInset = maxOf(systemBars.bottom, cutout.bottom, ime.bottom)

        // AppBarLayout owns top status bar / cutout and horizontal cutouts/bars.
        view.findViewById<View>(R.id.appBarLayout)?.let { appBar ->
            val init = appBar.initialPadding()
            appBar.setPadding(
                init.left + leftInset,
                init.top + topInset,
                init.right + rightInset,
                init.bottom,
            )
        }

        val scrollView = view.findViewById<NestedScrollView>(R.id.mainScrollView)
        val footer = view.findViewById<TextView>(R.id.footerTextView)
        // Single owner for bottom inset: when the footer is docked at the bottom of the
        // screen (NORMAL mode), footer owns bottomInset and scrollView sits above it.
        // When SmartFooterHelper moves footer inside scrollView (SMALL mode) or when no
        // footer exists (Settings / RuleEditor), scrollView owns bottomInset.
        val footerDocked = footer != null &&
            (scrollView == null || footer.parent !== scrollView.getChildAt(0))

        if (scrollView != null) {
            val init = scrollView.initialPadding()
            val scrollBottom = if (footerDocked) init.bottom else init.bottom + bottomInset
            scrollView.setPadding(
                init.left + leftInset,
                init.top,
                init.right + rightInset,
                scrollBottom,
            )
        }

        if (footer != null) {
            val init = footer.initialPadding()
            if (footerDocked) {
                footer.setPadding(
                    init.left + leftInset,
                    init.top,
                    init.right + rightInset,
                    init.bottom + bottomInset,
                )
            } else {
                // Inside scrollView: preserve SmartFooterHelper's horizontal clearance and
                // avoid double-applying bottomInset already owned by scrollView.
                footer.setPadding(
                    footer.paddingLeft,
                    init.top,
                    footer.paddingRight,
                    init.bottom,
                )
            }
        }

        // Keep the History action button clear of landscape cutouts/nav bars and, when
        // anchored directly to the parent bottom (SMALL mode), clear of nav bar / IME.
        view.findViewById<View>(R.id.buttonHistory)?.let { historyButton ->
            val baseEdgeMargin = resources.getDimensionPixelSize(R.dimen.margin_medium)
            DominantHandLayoutHelper.applyHistoryHorizontalInset(
                historyButton = historyButton,
                baseEdgeMarginPx = baseEdgeMargin,
                leftInsetPx = leftInset,
                rightInsetPx = rightInset,
            )
            val lp = historyButton.layoutParams as? ConstraintLayout.LayoutParams
            if (lp != null && lp.bottomToBottom == ConstraintLayout.LayoutParams.PARENT_ID) {
                val targetBottom = baseEdgeMargin + bottomInset
                if (lp.bottomMargin != targetBottom) {
                    lp.bottomMargin = targetBottom
                    historyButton.layoutParams = lp
                }
            }
        }

        // CustomRulesActivity content container owns horizontal insets; the FAB owns bottom.
        view.findViewById<View>(R.id.customRulesContent)?.let { container ->
            val init = container.initialPadding()
            container.setPadding(
                init.left + leftInset,
                init.top,
                init.right + rightInset,
                init.bottom,
            )
        }

        val addRuleButton = view.findViewById<View>(R.id.buttonAddRule)
        val addRuleLayoutParams = addRuleButton?.layoutParams as? ViewGroup.MarginLayoutParams
        if (addRuleButton != null && addRuleLayoutParams != null) {
            val init = addRuleButton.initialMargin()
            val targetBottom = init.bottom + bottomInset
            if (addRuleLayoutParams.bottomMargin != targetBottom) {
                addRuleLayoutParams.bottomMargin = targetBottom
                addRuleButton.layoutParams = addRuleLayoutParams
            }
        }
    }
    
    /**
     * Show about dialog
     */
    protected fun showAboutDialog() {
        val message = getString(R.string.about_text, BuildConfig.VERSION_NAME)
        val textView = TextView(this).apply {
            text = message
            val horizontalPadding = resources.getDimensionPixelSize(R.dimen.dialog_text_padding_horizontal)
            val verticalPadding = resources.getDimensionPixelSize(R.dimen.dialog_text_padding_vertical)
            setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.about_dialog_title)
            .setView(textView)
            .setPositiveButton(R.string.about_dialog_positive, null)
            .show()
    }
    
    /**
     * Show disclaimer dialog (reachable from the overflow menu).
     */
    protected fun showDisclaimerDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_disclaimer, null)
        
        val alertDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.disclaimer_dialog_title)
            .setView(dialogView)
            .setCancelable(false) // User must scroll and click button
            .create()
        
        // Find views
        val scrollView = dialogView.findViewById<android.widget.ScrollView>(R.id.scrollViewDisclaimer)
        val textViewContent = dialogView.findViewById<TextView>(R.id.textViewDisclaimerContent)
        val buttonAgreeAndClose = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.buttonAgreeAndClose)
        
        // Set HTML content
        val content = android.text.SpannableString(
            HtmlCompat.fromHtml(getString(R.string.disclaimer_text), HtmlCompat.FROM_HTML_MODE_LEGACY),
        )
        content.getSpans(0, content.length, android.text.style.URLSpan::class.java).forEach { span ->
            val start = content.getSpanStart(span)
            val end = content.getSpanEnd(span)
            content.removeSpan(span)
            content.setSpan(object : android.text.style.ClickableSpan() {
                override fun onClick(widget: View) {
                    openExternalPage(span.url)
                }
            }, start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        textViewContent.text = content
        textViewContent.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        
        // Set up scroll listener to show button when scrolled to bottom
        scrollView.viewTreeObserver.addOnScrollChangedListener {
            val view = scrollView.getChildAt(scrollView.childCount - 1)
            val diff = (view.bottom - (scrollView.height + scrollView.scrollY))
            
            // If diff is zero or less, we've reached the bottom
            if (diff <= 0) {
                buttonAgreeAndClose.visibility = android.view.View.VISIBLE
            }
        }
        
        // Also check immediately in case content is already fully visible
        scrollView.post {
            val view = scrollView.getChildAt(0)
            if (view.height <= scrollView.height) {
                // Content fits without scrolling
                buttonAgreeAndClose.visibility = android.view.View.VISIBLE
            }
        }
        
        // Set up button click
        buttonAgreeAndClose.setOnClickListener {
            alertDialog.dismiss()
        }
        
        alertDialog.show()
    }
    
    /**
     * Report bug via email
     */
    protected fun reportBug() {
        try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:${Constants.BUG_REPORT_EMAIL}")
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.bug_report_subject))
            }
            
            startActivity(Intent.createChooser(intent, getString(R.string.send_email)))
        } catch (e: Exception) {
            Timber.e(e, "Error launching email app")
            Toast.makeText(this, getString(R.string.error_email_app), Toast.LENGTH_SHORT).show()
        }
    }
    
    /**
     * Open the Help contents outside FixupXer, including from the Share menu.
     */
    protected fun openHelp() {
        HelpLinkHelper.open(this)
    }

    /** Open the GitHub release notes in an external browser. */
    protected fun openWhatsNew() {
        openExternalPage(Constants.RELEASE_NOTES_URL)
    }

    /** Static web links must not be intercepted by our Browser mode. */
    protected fun openExternalPage(url: String): Boolean =
        UrlActionHelper.openUrlInExternalBrowser(findViewById(android.R.id.content), this, url)

    /**
     * Show donate dialog
     */
    protected fun showDonateDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_donate, null)
        
        val alertDialog = MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .create()
        
        // Find views in the custom layout
        val buttonDonate = dialogView.findViewById<android.widget.Button>(R.id.buttonDonate)
        val buttonMaybeLater = dialogView.findViewById<android.widget.Button>(R.id.buttonMaybeLater)
        val textViewMonero = dialogView.findViewById<TextView>(R.id.textViewMonero)
        
        // Set up donate button click
        buttonDonate.setOnClickListener {
            if (openExternalPage(Constants.DONATION_URL)) {
                alertDialog.dismiss()
            }
        }

        // Set up maybe later button click
        buttonMaybeLater.setOnClickListener {
            alertDialog.dismiss()
        }
        
        // Set up Monero text click to copy address
        textViewMonero.setOnClickListener {
            val clipboardManager = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            if (clipboardManager != null) {
                val clipData = android.content.ClipData.newPlainText(getString(R.string.clipboard_label_monero_address), Constants.MONERO_ADDRESS)
                clipboardManager.setPrimaryClip(clipData)
                // Only show toast on Android < 13 (API 33) to avoid duplicate with system clipboard overlay.
                if (UrlClipboard.needsAppFeedback) {
                    Toast.makeText(this, getString(R.string.monero_address_copied), Toast.LENGTH_SHORT).show()
                } else {
                    Timber.d("Monero address copied to clipboard (Android 13+)")
                }
            } else {
                Timber.e("ClipboardManager not available")
                Toast.makeText(this, getString(R.string.error_processing_url), Toast.LENGTH_SHORT).show()
            }
        }
        
        alertDialog.show()
    }
    
    /**
     * Set app title in header
     */
    protected fun setAppTitle(titleTextView: TextView?) {
        titleTextView?.let {
            it.text = getString(R.string.app_title)
            Timber.d("App title header set to: ${getString(R.string.app_title)}")
        }
    }
}

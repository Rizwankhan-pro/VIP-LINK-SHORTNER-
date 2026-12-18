package com.viplinkshortner

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var webContainer: FrameLayout
    private lateinit var status: TextView
    private lateinit var bookmarkButton: TextView
    private lateinit var lockScreenOverlay: LinearLayout
    private lateinit var webCard: FrameLayout
    private lateinit var lockDescText: TextView
    private lateinit var lockButtonsContainer: LinearLayout
    private lateinit var unlockBrowserButton: TextView
    private val clickedLockButtonIds = mutableSetOf<String>()
    private lateinit var tabsCountBtn: TextView
    private lateinit var searchBarBox: LinearLayout
    private lateinit var addressInput: EditText

    private val tabSessions = mutableListOf<TabSession>()
    private var activeTabIndex: Int = -1

    private val bookmarks = mutableListOf<Bookmark>()
    private val lockButtons = mutableListOf<LockButton>()

    data class TabSession(
        val id: Long,
        var title: String,
        var currentUrl: String,
        val webView: WebView
    )

    data class Bookmark(val id: String, val name: String, val url: String, val code: String)
    data class LockButton(val id: String, val title: String, val url: String)

    private fun currentWebView(): WebView? {
        return if (activeTabIndex in tabSessions.indices) tabSessions[activeTabIndex].webView else null
    }

    private fun Int.dp(): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, this.toFloat(), resources.displayMetrics
    ).toInt()

    private fun roundedBg(
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthDp: Int = 0
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadius = radiusDp * resources.displayMetrics.density
            if (strokeWidthDp > 0) {
                setStroke(strokeWidthDp.dp(), strokeColor)
            }
        }
    }

    private fun topRoundedBg(fillColor: Int, radiusDp: Float): GradientDrawable {
        val r = radiusDp * resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.rgb(10, 16, 32)
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.rgb(10, 16, 32)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        // Permanent Built-in Lock Screen Buttons
        lockButtons.clear()
        lockButtons.addAll(
            listOf(
                LockButton("builtin_vip_channel", "1. JOIN TELEGRAM", "https://t.me/VIPCHEATS_VIP"),
                LockButton("builtin_vip_group", "2. JOIN TELEGRAM", "https://t.me/+wqzT_Vu47TY2ZjA1"),
                LockButton("builtin_chat_group", "3. JOIN CHAT GROUP", "https://t.me/VIPChatsGroup")
            )
        )

        // Permanent Built-in Bookmark
        val activateScript = """javascript:(function(){var h=encodeURIComponent(location.hostname),s=['https://rabindrabypass.pages.dev/r.js','https://bhootbypass.pages.dev/r.js','https://rabindrabypass2.pages.dev/r.js','https://rabindrabypass3.pages.dev/r.js','https://rabindrabypassofc.rabindra-bypass-ofc.workers.dev/?host='+h,'https://bhootbypass.redbhoot505.workers.dev/?host='+h,'https://rabindrabypass.rabindrabypass2.workers.dev/?host='+h,'https://rabindrabypass.rabindrabypass3.workers.dev/?host='+h],i=0;function g(){if(i>=s.length)return;var e=document.createElement('script');e.src=s[i++];e.onerror=function(){e.remove();g();};(document.head||document.documentElement).appendChild(e);}g();})();"""
        bookmarks.clear()
        bookmarks.add(
            Bookmark(
                id = "builtin_activate",
                name = "Activate",
                url = activateScript,
                code = activateScript
            )
        )

        buildUi()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun showShortenDialog() {
        val input = EditText(this).apply {
            hint = "Paste long URL here"
            setText(currentWebView()?.url ?: addressInput.text?.toString().orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp())
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 8.dp(), 20.dp(), 4.dp())
            addView(input, LinearLayout.LayoutParams(-1, -2))
        }
        AlertDialog.Builder(this)
            .setTitle("🔗 Shorten Link")
            .setView(wrapper)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("SHORTEN", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val longUrl = input.text?.toString()?.trim().orEmpty()
                        if (!longUrl.startsWith("http://") && !longUrl.startsWith("https://")) {
                            input.error = "Enter a valid http/https URL"
                            return@setOnClickListener
                        }
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).text = "WAIT..."
                        thread {
                            var result: String? = null
                            var error: String? = null
                            try {
                                val encoded = java.net.URLEncoder.encode(longUrl, "UTF-8")
                                val conn = URL("https://is.gd/create.php?format=simple&url=$encoded").openConnection() as HttpURLConnection
                                conn.requestMethod = "GET"
                                conn.connectTimeout = 15000
                                conn.readTimeout = 15000
                                result = conn.inputStream.bufferedReader().use { it.readText() }.trim()
                                conn.disconnect()
                                if (result.isNullOrBlank() || !result!!.startsWith("https://is.gd/")) {
                                    error = result?.take(180) ?: "Shortening failed"
                                    result = null
                                }
                            } catch (e: Exception) {
                                error = e.message ?: "Network error"
                            }
                            runOnUiThread {
                                dialog.dismiss()
                                if (result != null) {
                                    val shortUrl = result!!
                                    val output = TextView(this).apply {
                                        text = shortUrl
                                        textSize = 16f
                                        setTextColor(Color.rgb(126, 34, 206))
                                        setPadding(20.dp(), 18.dp(), 20.dp(), 18.dp())
                                        setTextIsSelectable(true)
                                    }
                                    AlertDialog.Builder(this)
                                        .setTitle("Your Short Link")
                                        .setView(output)
                                        .setPositiveButton("COPY") { _, _ ->
                                            val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Short link", shortUrl))
                                            Toast.makeText(this, "Short link copied", Toast.LENGTH_SHORT).show()
                                        }
                                        .setNegativeButton("Close", null)
                                        .show()
                                } else {
                                    AlertDialog.Builder(this)
                                        .setTitle("Could not shorten link")
                                        .setMessage(error ?: "Please try again")
                                        .setPositiveButton("OK", null)
                                        .show()
                                }
                            }
                        }
                    }
                }
                dialog.show()
            }
    }

    private fun normalizeUrl(raw: String): String {
        var cleaned = raw.trim().replace(" ", "")
        if (cleaned.startsWith("Https://", ignoreCase = true)) {
            cleaned = "https://" + cleaned.substring(8)
        } else if (cleaned.startsWith("Http://", ignoreCase = true)) {
            cleaned = "http://" + cleaned.substring(7)
        }
        return cleaned
    }

    private fun launchUrl(rawUrl: String, openInNewTab: Boolean = true) {
        val finalUrl = normalizeUrl(rawUrl)
        lockScreenOverlay.visibility = View.GONE
        webCard.visibility = View.VISIBLE
        bookmarkButton.visibility = View.VISIBLE
        addressInput.setText(finalUrl)

        if (tabSessions.isEmpty() || openInNewTab) {
            createAndSwitchTab(finalUrl)
        } else {
            val wv = currentWebView()
            if (wv != null) {
                tabSessions[activeTabIndex].currentUrl = finalUrl
                wv.loadUrl(finalUrl)
            } else {
                createAndSwitchTab(finalUrl)
            }
        }
    }

    private fun handleIncomingIntent(incomingIntent: Intent?) {
        val incomingUrl = incomingIntent?.dataString?.trim()
        if (!incomingUrl.isNullOrBlank() &&
            (incomingUrl.startsWith("http://", ignoreCase = true) || incomingUrl.startsWith("https://", ignoreCase = true))
        ) {
            launchUrl(incomingUrl, openInNewTab = true)
        } else if (tabSessions.isEmpty()) {
            showWelcomeScreen()
        }
    }

    private fun showWelcomeScreen() {
        webCard.visibility = View.GONE
        bookmarkButton.visibility = View.GONE
        lockScreenOverlay.visibility = View.VISIBLE
        status.text = "Welcome • Unlock browser to start"
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun handleAddressBarSubmit() {
        val raw = addressInput.text.toString().trim()
        hideKeyboard(addressInput)
        if (raw.isEmpty()) return

        val candidate = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            raw
        } else if (raw.contains(".") && !raw.contains(" ")) {
            "https://$raw"
        } else {
            "https://www.google.com/search?q=" + Uri.encode(raw)
        }

        val finalUrl = normalizeUrl(candidate)
        addressInput.setText(finalUrl)
        if (currentWebView() == null) {
            launchUrl(finalUrl, openInNewTab = true)
        } else {
            currentWebView()?.loadUrl(finalUrl)
        }
    }

    private fun buildUi() {
        val darkNavy = Color.rgb(10, 16, 32)
        val cardNavy = Color.rgb(20, 30, 56)
        val primaryBlue = Color.rgb(37, 99, 235)
        val goldAccent = Color.rgb(245, 158, 11)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(darkNavy)
            fitsSystemWindows = true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val sysBars = insets.getInsets(WindowInsets.Type.systemBars())
                    v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(
                        insets.systemWindowInsetLeft,
                        insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight,
                        insets.systemWindowInsetBottom
                    )
                }
                insets
            }
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10.dp(), 10.dp(), 10.dp(), 8.dp())
        }

        val backButton = TextView(this).apply {
            text = "←"
            textSize = 22f
            contentDescription = "Back"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setOnClickListener {
                handleSmartBack()
            }
        }
        topBar.addView(backButton, LinearLayout.LayoutParams(36.dp(), 38.dp()))

        val title = TextView(this).apply {
            text = "VIP LINK SHORTNER"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.03f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            setPadding(4.dp(), 0, 4.dp(), 0)
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val refreshBtn = TextView(this).apply {
            text = "↻"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            contentDescription = "Refresh Page"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(cardNavy, 10f, Color.rgb(51, 65, 85), 1)
            setOnClickListener {
                val wv = currentWebView()
                if (wv != null) {
                    wv.reload()
                    Toast.makeText(this@MainActivity, "Refreshing...", Toast.LENGTH_SHORT).show()
                } else {
                    renderLockScreenButtons()
                }
            }
        }
        topBar.addView(refreshBtn, LinearLayout.LayoutParams(36.dp(), 36.dp()).apply {
            rightMargin = 6.dp()
        })

        tabsCountBtn = TextView(this).apply {
            text = "📑 0"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(cardNavy, 10f, Color.rgb(59, 130, 246), 1)
            setPadding(10.dp(), 0, 10.dp(), 0)
            setOnClickListener { showTabsSwitcherDialog() }
        }
        topBar.addView(tabsCountBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 36.dp()).apply {
            rightMargin = 6.dp()
        })

        val switchBrowserBtn = TextView(this).apply {
            text = "🌐 ⇄"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            contentDescription = "Switch to External Browser"
            setTextColor(goldAccent)
            gravity = Gravity.CENTER
            background = roundedBg(cardNavy, 10f, goldAccent, 1)
            setPadding(10.dp(), 0, 10.dp(), 0)
            setOnClickListener { switchCurrentPageToExternalBrowser() }
        }
        topBar.addView(switchBrowserBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 36.dp()).apply {
            rightMargin = 5.dp()
        })

        val shortenBtn = TextView(this).apply {
            text = "🔗"
            textSize = 16f
            contentDescription = "Shorten current link"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(Color.rgb(126, 34, 206), 10f)
            setOnClickListener { showShortenDialog() }
        }
        topBar.addView(shortenBtn, LinearLayout.LayoutParams(38.dp(), 36.dp()))

        root.addView(topBar, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))

        searchBarBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(cardNavy, 12f, Color.rgb(42, 58, 99), 1)
            setPadding(12.dp(), 2.dp(), 6.dp(), 2.dp())
        }

        val lockIcon = TextView(this).apply {
            text = "🛡️"
            textSize = 13f
            setPadding(0, 0, 6.dp(), 0)
        }
        searchBarBox.addView(lockIcon)

        addressInput = EditText(this).apply {
            hint = "Search or enter link..."
            setHintTextColor(Color.rgb(120, 135, 165))
            setTextColor(Color.WHITE)
            textSize = 13f
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setPadding(4.dp(), 8.dp(), 6.dp(), 8.dp())
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    handleAddressBarSubmit()
                    true
                } else {
                    false
                }
            }
        }
        searchBarBox.addView(addressInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val goBtn = TextView(this).apply {
            text = "GO"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(primaryBlue, 8f)
            setPadding(12.dp(), 6.dp(), 12.dp(), 6.dp())
            setOnClickListener { handleAddressBarSubmit() }
        }
        searchBarBox.addView(goBtn)

        root.addView(searchBarBox, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(12.dp(), 0, 12.dp(), 8.dp())
        })

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(16.dp(), 0, 16.dp(), 10.dp())
        }

        fun addSleekControl(isActive: Boolean, description: String, action: () -> Unit) {
            val pill = View(this).apply {
                contentDescription = description
                background = roundedBg(
                    if (isActive) Color.WHITE else Color.rgb(175, 180, 190),
                    4f
                )
                setOnClickListener { action() }
            }
            val lp = LinearLayout.LayoutParams(0, 5.dp(), 1f).apply {
                setMargins(4.dp(), 0, 4.dp(), 0)
            }
            controls.addView(pill, lp)
        }

        addSleekControl(true, "Back") {
            handleSmartBack()
        }
        addSleekControl(false, "Forward") {
            val wv = currentWebView()
            if (wv != null && wv.canGoForward()) wv.goForward()
        }
        addSleekControl(false, "Reload") {
            currentWebView()?.reload()
        }
        addSleekControl(false, "Bookmarks") {
            showBookmarks()
        }
        root.addView(controls, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))

        val contentWrapper = FrameLayout(this)

        val whiteSheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = topRoundedBg(Color.WHITE, 24f)
            setPadding(14.dp(), 24.dp(), 14.dp(), 12.dp())
        }

        lockScreenOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(20.dp(), 24.dp(), 20.dp(), 24.dp())
            background = roundedBg(Color.rgb(13, 21, 43), 20f, goldAccent, 2)
        }

        val lockBadge = TextView(this).apply {
            text = "✨ JOIN TELEGRAM AND MORE"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(goldAccent)
            gravity = Gravity.CENTER
            background = roundedBg(Color.rgb(28, 40, 75), 20f)
            setPadding(16.dp(), 6.dp(), 16.dp(), 6.dp())
        }
        lockScreenOverlay.addView(lockBadge, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = 16.dp() })

        val lockTitle = TextView(this).apply {
            text = "1. JOIN TELEGRAM AND MORE"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        lockScreenOverlay.addView(lockTitle, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10.dp() })

        lockDescText = TextView(this).apply {
            text = "Join our community using the buttons below, then unlock your browser."
            textSize = 14f
            setTextColor(Color.rgb(203, 213, 225))
            gravity = Gravity.CENTER
            setLineSpacing(4f, 1.15f)
        }
        lockScreenOverlay.addView(lockDescText, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 20.dp() })

        lockButtonsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        lockScreenOverlay.addView(lockButtonsContainer, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 12.dp() })

        unlockBrowserButton = TextView(this).apply {
            text = "🔓 UNLOCK BROWSER"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(primaryBlue, 14f)
            setPadding(24.dp(), 15.dp(), 24.dp(), 15.dp())
            setOnClickListener {
                if (lockButtons.any { !clickedLockButtonIds.contains(it.id) }) {
                    Toast.makeText(this@MainActivity, "Please visit all buttons first", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                lockScreenOverlay.visibility = View.GONE
                webCard.visibility = View.VISIBLE
                bookmarkButton.visibility = View.VISIBLE
                if (tabSessions.isEmpty()) createAndSwitchTab("about:blank")
                status.text = "Browser unlocked"
            }
        }
        lockScreenOverlay.addView(unlockBrowserButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp() })
        renderLockScreenButtons()

        whiteSheet.addView(lockScreenOverlay, LinearLayout.LayoutParams(-1, -1))

        webCard = FrameLayout(this).apply {
            visibility = View.GONE
            background = roundedBg(Color.WHITE, 16f, Color.rgb(230, 235, 242), 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                elevation = 4.dp().toFloat()
                clipToOutline = true
            }
        }

        webContainer = FrameLayout(this)
        webCard.addView(webContainer, FrameLayout.LayoutParams(-1, -1))
        whiteSheet.addView(webCard, LinearLayout.LayoutParams(-1, -1))

        val sheetParams = FrameLayout.LayoutParams(-1, -1).apply {
            topMargin = 18.dp()
        }
        contentWrapper.addView(whiteSheet, sheetParams)

        bookmarkButton = TextView(this).apply {
            visibility = View.GONE
            text = "CONTINUE BOOKMARK  🔖"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(primaryBlue, 22f)
            setPadding(22.dp(), 0, 22.dp(), 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                elevation = 8.dp().toFloat()
            }
            setOnClickListener { chooseBookmarkAction() }
        }
        val btnParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            40.dp(),
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        )
        contentWrapper.addView(bookmarkButton, btnParams)

        root.addView(contentWrapper, LinearLayout.LayoutParams(-1, 0, 1f))

        status = TextView(this).apply {
            text = "Ready"
            textSize = 10f
            setTextColor(Color.rgb(180, 190, 210))
            setBackgroundColor(darkNavy)
            gravity = Gravity.CENTER
            setPadding(8.dp(), 6.dp(), 8.dp(), 6.dp())
        }
        root.addView(status, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(root)
    }

    private fun updateTabsBadge() {
        tabsCountBtn.text = "📑 ${tabSessions.size}"
    }

    private fun createAndSwitchTab(initialUrl: String) {
        val tabId = System.currentTimeMillis()
        val wv = WebView(this).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            overScrollMode = View.OVER_SCROLL_NEVER
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
        }
        val session = TabSession(
            id = tabId,
            title = "Tab ${tabSessions.size + 1}",
            currentUrl = initialUrl,
            webView = wv
        )
        configureWebViewInstance(wv, session)
        tabSessions.add(session)
        webContainer.addView(wv, FrameLayout.LayoutParams(-1, -1))
        switchToTab(tabSessions.size - 1)
        wv.loadUrl(initialUrl)
    }

    private fun switchToTab(index: Int) {
        if (index !in tabSessions.indices) return
        activeTabIndex = index
        for (i in tabSessions.indices) {
            tabSessions[i].webView.visibility = if (i == index) View.VISIBLE else View.GONE
        }
        val active = tabSessions[index]
        addressInput.setText(active.webView.url ?: active.currentUrl)
        updateTabsBadge()
        status.text = "Tab ${index + 1}/${tabSessions.size}"
    }

    private fun closeTab(index: Int) {
        if (index !in tabSessions.indices) return
        val removed = tabSessions.removeAt(index)
        webContainer.removeView(removed.webView)
        removed.webView.stopLoading()
        removed.webView.destroy()

        if (tabSessions.isEmpty()) {
            activeTabIndex = -1
            updateTabsBadge()
            showWelcomeScreen()
        } else {
            val nextIdx = index.coerceAtMost(tabSessions.size - 1)
            switchToTab(nextIdx)
        }
    }

    private fun showTabsSwitcherDialog() {
        if (tabSessions.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Active VIP Tabs (0)")
                .setMessage("No active tabs open.")
                .setPositiveButton("➕ New Tab") { _, _ ->
                    launchUrl("https://www.google.com", openInNewTab = true)
                }
                .setNegativeButton("Close", null)
                .show()
            return
        }

        val items = tabSessions.mapIndexed { idx, tab ->
            val activeMark = if (idx == activeTabIndex) "✅ " else "📄 "
            val host = try {
                Uri.parse(tab.webView.url ?: tab.currentUrl).host ?: tab.title
            } catch (_: Exception) {
                tab.title
            }
            "$activeMark Tab ${idx + 1}: ${tab.title.take(22)} ($host)"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Active VIP Tabs (${tabSessions.size})")
            .setItems(items) { _, which -> switchToTab(which) }
            .setPositiveButton("➕ New Tab") { _, _ ->
                launchUrl("https://www.google.com", openInNewTab = true)
            }
            .setNeutralButton("🗑️ Close Current") { _, _ ->
                if (activeTabIndex in tabSessions.indices) closeTab(activeTabIndex)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun switchCurrentPageToExternalBrowser() {
        val currentUrl = currentWebView()?.url
            ?: tabSessions.getOrNull(activeTabIndex)?.currentUrl
            ?: addressInput.text.toString().trim()

        if (currentUrl.isBlank() ||
            (!currentUrl.startsWith("http://", true) && !currentUrl.startsWith("https://", true))
        ) {
            Toast.makeText(this, "Koi active link open nahi hai switch karne ke liye.", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val chromeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)).apply {
                setPackage("com.android.chrome")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(chromeIntent)
            Toast.makeText(this, "Switched to Google Chrome 🌐", Toast.LENGTH_SHORT).show()
            return
        } catch (_: Exception) {
        }

        try {
            val baseIntent = Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl))
            val resolveInfos = packageManager.queryIntentActivities(baseIntent, 0)
            val otherBrowser = resolveInfos.firstOrNull { it.activityInfo.packageName != packageName }
            if (otherBrowser != null) {
                val extIntent = Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)).apply {
                    setClassName(otherBrowser.activityInfo.packageName, otherBrowser.activityInfo.name)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(extIntent)
                Toast.makeText(this, "Switched to External Browser 🌐", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Phone mein koi doosra browser install nahi hai.", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Browser switch error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun tryOpenNativeApp(url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return try {
                intent.addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER)
                startActivity(intent)
                true
            } catch (_: android.content.ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }

        val browserPackages = setOf(
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev",
            "com.google.android.apps.chrome", "com.sec.android.app.sbrowser",
            "org.mozilla.firefox", "com.opera.browser", "com.microsoft.emmx",
            "com.brave.browser", "com.duckduckgo.mobile.android"
        )
        val candidates = packageManager.queryIntentActivities(intent, 0)
            .filter {
                it.activityInfo.packageName != packageName &&
                it.activityInfo.packageName !in browserPackages
            }
        val target = candidates.firstOrNull()?.activityInfo ?: return false
        return try {
            intent.component = android.content.ComponentName(target.packageName, target.name)
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun configureWebViewInstance(wv: WebView, session: TabSession) {
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.loadsImagesAutomatically = true
        wv.settings.cacheMode = WebSettings.LOAD_DEFAULT
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
        wv.settings.allowFileAccess = false
        wv.settings.allowContentAccess = false
        wv.settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        wv.settings.javaScriptCanOpenWindowsAutomatically = true
        wv.settings.setSupportMultipleWindows(false)

        CookieManager.getInstance().setAcceptCookie(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        }

        wv.settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: return false
                val rawUrl = uri.toString()

                if (scheme == "intent") {
                    try {
                        val intent = Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME)
                        val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                        if (intent.resolveActivity(packageManager) != null) {
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(intent)
                        } else if (!fallbackUrl.isNullOrBlank()) {
                            view?.loadUrl(fallbackUrl)
                        } else {
                            Toast.makeText(this@MainActivity, "No app found to open this link", Toast.LENGTH_SHORT).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open intent link", Toast.LENGTH_SHORT).show()
                    }
                    return true
                }

                if (scheme != "http" && scheme != "https") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "No app found to open this link", Toast.LENGTH_SHORT).show()
                    }
                    return true
                }

                if (request.isForMainFrame && tryOpenNativeApp(rawUrl)) {
                    return true
                }

                if (scheme == "http") {
                    view?.loadUrl(rawUrl.replaceFirst("http://", "https://"))
                    return true
                }
                return false
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && request?.isForMainFrame == true) {
                    val failedUrl = request.url.toString()
                    if (failedUrl.startsWith("http://")) {
                        view?.loadUrl(failedUrl.replaceFirst("http://", "https://"))
                    }
                }
            }

            @Suppress("DEPRECATION")
            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.proceed()
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank()) {
                    session.currentUrl = url
                    if (currentWebView() == view) {
                        addressInput.setText(url)
                    }
                }
                status.text = "Loading VIP Session..."
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank()) {
                    session.currentUrl = url
                    if (currentWebView() == view) {
                        addressInput.setText(url)
                    }
                }
                status.text = "Tab ${activeTabIndex + 1}/${tabSessions.size}"
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    session.title = title
                }
            }
        }
    }

    private fun showBookmarks() {
        if (bookmarks.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage("No bookmarks available.")
                .setNegativeButton("OK", null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Bookmarks (${bookmarks.size})")
            .setItems(bookmarks.map { it.name }.toTypedArray()) { _, which ->
                val item = bookmarks[which]
                if (item.url.startsWith("javascript:", ignoreCase = true)) {
                    val safe = item.url.removePrefix("javascript:").trim()
                    currentWebView()?.evaluateJavascript("(function(){ $safe })();", null)
                } else if (item.url.isNotBlank()) {
                    currentWebView()?.loadUrl(normalizeUrl(item.url))
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun chooseBookmarkAction() {
        val wv = currentWebView()
        if (wv == null || wv.url.isNullOrBlank()) {
            Toast.makeText(this, "Unlock the browser first", Toast.LENGTH_SHORT).show()
            return
        }
        if (bookmarks.isEmpty()) {
            Toast.makeText(this, "No active bookmarks configured", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Continue Bookmark")
            .setItems(bookmarks.map { it.name }.toTypedArray()) { _, which ->
                val code = bookmarks[which].code.trim()
                if (code.isEmpty()) {
                    Toast.makeText(this, "This bookmark has no code", Toast.LENGTH_SHORT).show()
                } else {
                    val safe = code.removePrefix("javascript:").trim()
                    wv.evaluateJavascript("(function(){ $safe })();", null)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderLockScreenButtons() {
        if (!::lockButtonsContainer.isInitialized) return
        lockButtonsContainer.removeAllViews()
        lockButtons.forEachIndexed { index, item ->
            val btn = TextView(this).apply {
                text = item.title
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = roundedBg(
                    if (clickedLockButtonIds.contains(item.id)) Color.rgb(22, 163, 74) else Color.rgb(37, 99, 235),
                    12f
                )
                setPadding(18.dp(), 13.dp(), 18.dp(), 13.dp())
                setOnClickListener {
                    clickedLockButtonIds.add(item.id)
                    background = roundedBg(Color.rgb(22, 163, 74), 12f)
                    updateUnlockButtonState()
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)))
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open link", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            lockButtonsContainer.addView(btn, LinearLayout.LayoutParams(-1, -2).apply {
                if (index > 0) topMargin = 9.dp()
            })
        }
        updateUnlockButtonState()
    }

    private fun updateUnlockButtonState() {
        if (!::unlockBrowserButton.isInitialized) return
        val allVisited = lockButtons.all { clickedLockButtonIds.contains(it.id) }
        unlockBrowserButton.isEnabled = allVisited
        unlockBrowserButton.alpha = if (allVisited) 1f else 0.48f
        unlockBrowserButton.text = if (allVisited) "🔓 UNLOCK BROWSER" else "🔒 VISIT ALL BUTTONS FIRST"
    }

    private fun handleSmartBack() {
        val wv = currentWebView()
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else if (tabSessions.size > 1) {
            closeTab(activeTabIndex)
        } else if (webCard.visibility == View.VISIBLE) {
            showWelcomeScreen()
        } else {
            finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        handleSmartBack()
    }
}

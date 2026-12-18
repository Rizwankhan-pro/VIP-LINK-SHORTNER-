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
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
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
    private val redirectRules = mutableListOf<RedirectRule>()
    private val lockButtons = mutableListOf<LockButton>()
    private val defaultDbUrl = "https://shallu-a902f-default-rtdb.firebaseio.com"
    private var dbUrl: String = ""
    private val firebasePrefs by lazy { getSharedPreferences("vip_link_shortner_settings", MODE_PRIVATE) }
    private val adminPin = "8710"
    private val secretAdminKeyword = "adminvip"

    private var pendingIncomingUrl: String? = null
    private var rulesLoadedOnce: Boolean = false

    data class TabSession(
        val id: Long,
        var title: String,
        var currentUrl: String,
        val webView: WebView
    )

    data class Bookmark(val id: String, val name: String, val url: String, val code: String)
    data class RedirectRule(val id: String, val matchPattern: String, val redirectUrl: String)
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

        dbUrl = firebasePrefs.getString("firebase_db_url", defaultDbUrl) ?: defaultDbUrl
        // Built-in lock-screen buttons are stored in the app source and remain available offline.
        lockButtons.clear()
        lockButtons.addAll(
            listOf(
                LockButton("builtin_vip_channel", "1. JOIN TELEGRAM", "https://t.me/VIPCHEATS_VIP"),
                LockButton("builtin_vip_group", "2. JOIN TELEGRAM", "https://t.me/+wqzT_Vu47TY2ZjA1"),
                LockButton("builtin_chat_group", "3. JOIN CHAT GROUP", "https://t.me/VIPChatsGroup")
            )
        )
        buildUi()

        if (dbUrl.isNotBlank()) {
            loadSharedBookmarks()
            loadLockScreenButtons()
            loadRedirectRules {
                pendingIncomingUrl?.let { url ->
                    pendingIncomingUrl = null
                    launchResolvedUrl(url)
                }
            }
        }

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }


    // Shorten a URL using the public is.gd endpoint. The entered URL is sent to is.gd.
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

    private fun resolveRedirectUrl(inputUrl: String): String {
        val normalized = normalizeUrl(inputUrl)
        val decodedLower = try {
            URLDecoder.decode(normalized, "UTF-8").lowercase()
        } catch (_: Exception) {
            normalized.lowercase()
        }
        val normalizedLower = normalized.lowercase()

        for (rule in redirectRules) {
            val pattern = rule.matchPattern.trim().lowercase()
            if (pattern.isEmpty()) continue
            val target = normalizeUrl(rule.redirectUrl)
            if (target.isEmpty()) continue

            if (normalizedLower == target.lowercase() || normalizedLower.startsWith(target.lowercase())) {
                continue
            }

            if (normalizedLower.contains(pattern) || decodedLower.contains(pattern)) {
                return target
            }
        }
        return normalized
    }

    private fun launchResolvedUrl(rawUrl: String, openInNewTab: Boolean = true) {
        val finalUrl = resolveRedirectUrl(rawUrl)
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
            if (!rulesLoadedOnce && dbUrl.isNotBlank()) {
                pendingIncomingUrl = incomingUrl
                status.text = "Syncing VIP redirect rules..."
            } else {
                launchResolvedUrl(incomingUrl, openInNewTab = true)
            }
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

        // Secret trigger: typing "adminvip" opens Admin PIN login
        if (raw.equals(secretAdminKeyword, ignoreCase = true)) {
            addressInput.setText(currentWebView()?.url ?: "")
            showAdminLogin()
            return
        }

        // Allow navigating inside active VIP session (with redirect rules applied)
        val candidate = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            raw
        } else if (raw.contains(".") && !raw.contains(" ")) {
            "https://$raw"
        } else {
            "https://www.google.com/search?q=" + Uri.encode(raw)
        }

        val finalUrl = resolveRedirectUrl(candidate)
        addressInput.setText(finalUrl)
        currentWebView()?.loadUrl(finalUrl)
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

        // 1. TOP HEADER BAR (← | VIP MINI BROWSER | 🔄 Refresh | 🗂️ Tabs | 🌐 Switch)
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
                val wv = currentWebView()
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    finish()
                }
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

        // REFRESH BUTTON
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
                    loadSharedBookmarks()
                    loadLockScreenButtons()
                    loadRedirectRules()
                    Toast.makeText(this@MainActivity, "Synced browser configuration", Toast.LENGTH_SHORT).show()
                }
            }
        }
        topBar.addView(refreshBtn, LinearLayout.LayoutParams(36.dp(), 36.dp()).apply {
            rightMargin = 6.dp()
        })

        // TABS SWITCHER BUTTON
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

        // FAST BROWSER SWITCH BUTTON (VIP Browser -> Chrome / External Browser)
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

        // 2. ADDRESS / SECRET COMMAND BAR (No visible Admin button — type "adminvip" to unlock Admin)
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

        // 3. QUICK NAVIGATION PILLS (Back | Forward | Reload | Bookmarks)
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
                setOnClickListener {
                    action()
                }
            }
            val lp = LinearLayout.LayoutParams(0, 5.dp(), 1f).apply {
                setMargins(4.dp(), 0, 4.dp(), 0)
            }
            controls.addView(pill, lp)
        }

        addSleekControl(true, "Back") {
            val wv = currentWebView()
            if (wv != null && wv.canGoBack()) wv.goBack()
        }
        addSleekControl(false, "Forward") {
            val wv = currentWebView()
            if (wv != null && wv.canGoForward()) wv.goForward()
        }
        addSleekControl(false, "Reload") {
            currentWebView()?.reload()
        }
        addSleekControl(false, "Bookmarks") {
            loadSharedBookmarks()
            showBookmarks()
        }
        root.addView(controls, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 4. MAIN CONTENT AREA
        val contentWrapper = FrameLayout(this)

        val whiteSheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = topRoundedBg(Color.WHITE, 24f)
            setPadding(14.dp(), 24.dp(), 14.dp(), 12.dp())
        }

        // CONFIGURABLE WELCOME / LOCK SCREEN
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
        updateUnlockButtonState()

        whiteSheet.addView(lockScreenOverlay, LinearLayout.LayoutParams(-1, -1))

        // AUTHORIZED MULTI-TAB WEBVIEW CARD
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

        // 5. BOTTOM STATUS BAR
        status = TextView(this).apply {
            text = "Loading browser configuration..."
            textSize = 10f
            setTextColor(Color.rgb(180, 190, 210))
            setBackgroundColor(darkNavy)
            gravity = Gravity.CENTER
            setPadding(8.dp(), 6.dp(), 8.dp(), 6.dp())
        }
        root.addView(status, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(root)
    }

    // ---------------- MULTI-TAB SYSTEM ----------------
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
        status.text = "Tab ${index + 1}/${tabSessions.size} • Redirects: ${redirectRules.size}"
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
            Toast.makeText(this, "No active tabs. Unlock the browser first.", Toast.LENGTH_SHORT).show()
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
            .setItems(items) { _, which ->
                switchToTab(which)
            }
            .setNeutralButton("🗑️ Close Current Tab") { _, _ ->
                if (activeTabIndex in tabSessions.indices) {
                    closeTab(activeTabIndex)
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ---------------- FAST VIP BROWSER -> EXTERNAL BROWSER SWITCH ----------------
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

        // Try Google Chrome first so it doesn't loop back into VIP Mini Browser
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

        // Fallback to any other installed browser (excluding VIP Mini Browser itself)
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

    /**
     * Try to hand an HTTP(S) link to its associated native app (YouTube, etc.).
     * On Android 11+, REQUIRE_NON_BROWSER avoids sending the URL to another browser.
     * If no native app handles it, the caller keeps the page in this WebView.
     */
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

        // Older Android fallback: choose a matching non-browser app if available.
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

                // Custom app schemes (intent://, youtube://, etc.) should open externally.
                if (scheme != "http" && scheme != "https") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "No app found to open this link", Toast.LENGTH_SHORT).show()
                    }
                    return true
                }

                val redirected = resolveRedirectUrl(rawUrl)
                if (redirected != rawUrl) {
                    view?.loadUrl(redirected)
                    return true
                }

                // Only hand top-level navigations to native apps; page assets stay in WebView.
                if (request.isForMainFrame && tryOpenNativeApp(rawUrl)) {
                    return true
                }

                if (scheme == "http") {
                    val httpsUrl = rawUrl.replaceFirst("http://", "https://")
                    view?.loadUrl(httpsUrl)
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
                    val redirected = resolveRedirectUrl(url)
                    if (redirected != url) {
                        view?.stopLoading()
                        view?.loadUrl(redirected)
                        return
                    }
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
                status.text = "Tab ${activeTabIndex + 1}/${tabSessions.size} • Redirects: ${redirectRules.size}"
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
                .setMessage("No shared bookmarks yet. Ask the admin to add bookmarks.")
                .setPositiveButton("Refresh") { _, _ -> loadSharedBookmarks() }
                .setNegativeButton("OK", null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Shared Bookmarks (${bookmarks.size})")
            .setItems(bookmarks.map { it.name }.toTypedArray()) { _, which ->
                val item = bookmarks[which]
                if (item.url.isNotBlank()) {
                    currentWebView()?.loadUrl(resolveRedirectUrl(item.url))
                }
            }
            .setNeutralButton("Refresh") { _, _ -> loadSharedBookmarks() }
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
            loadSharedBookmarks()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Continue Bookmark")
            .setItems(bookmarks.map { it.name }.toTypedArray()) { _, which ->
                val code = bookmarks[which].code.trim()
                if (code.isEmpty()) {
                    Toast.makeText(this, "This bookmark has no code", Toast.LENGTH_SHORT).show()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Run bookmark code?")
                        .setMessage(
                            "This code can read or change the currently open webpage. " +
                                "Only continue if you trust the administrator and the code."
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Run") { _, _ ->
                            val safe = code.removePrefix("javascript:").trim()
                            wv.evaluateJavascript("(function(){ $safe })();", null)
                        }
                        .show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- HIDDEN ADMIN PANEL (Triggered by typing "adminvip" + PIN 8710) ----------------
    private fun showAdminLogin() {
        val input = EditText(this).apply {
            hint = "Enter Admin Key / PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("🔐 VIP Admin Verification")
            .setMessage("Enter Admin Secret Key to unlock dashboard:")
            .setView(input)
            .setPositiveButton("Unlock") { _, _ ->
                if (input.text.toString() == adminPin) {
                    showAdminMenu()
                } else {
                    Toast.makeText(this, "Invalid Admin Key!", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAdminMenu() {
        val options = arrayOf(
            "➕ Add Lock Screen Button",
            "🗑️ Manage Lock Screen Buttons (${lockButtons.size})",
            "➕ Add Link Redirect Rule",
            "🗑️ View / Delete Redirect Rules (${redirectRules.size})",
            "🔖 Add Shared Bookmark (All Users)",
            "❌ Delete Shared Bookmark",
            "🔥 Firebase: Configure / Disconnect"
        )
        AlertDialog.Builder(this)
            .setTitle("⚙️ VIP Admin Controls")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showAddLockButtonPanel()
                    1 -> showManageLockButtonsPanel()
                    2 -> showAddRedirectRulePanel()
                    3 -> showManageRedirectRulesPanel()
                    4 -> showAdminAddPanel()
                    5 -> showAdminDeletePanel()
                    6 -> showFirebaseSettings()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showFirebaseSettings() {
        val input = EditText(this).apply {
            hint = "https://your-project-default-rtdb.firebaseio.com"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(dbUrl)
        }
        val message = if (dbUrl.isBlank()) {
            "Firebase is disconnected on this device. Enter a Realtime Database URL to connect."
        } else {
            "Connected URL: $dbUrl\\n\\nSet a new Realtime Database URL, or disconnect Firebase on this device."
        }
        AlertDialog.Builder(this)
            .setTitle("🔥 Firebase Settings")
            .setMessage(message)
            .setView(input)
            .setPositiveButton("Save / Connect") { _, _ ->
                val entered = input.text.toString().trim().trimEnd('/')
                val valid = entered.startsWith("https://") &&
                    (entered.contains("firebaseio.com") || entered.contains("firebasedatabase.app"))
                if (!valid) {
                    Toast.makeText(this, "Enter a valid HTTPS Firebase Realtime Database URL", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                dbUrl = entered
                firebasePrefs.edit().putString("firebase_db_url", dbUrl).apply()
                Toast.makeText(this, "Firebase URL saved. Syncing data...", Toast.LENGTH_SHORT).show()
                loadSharedBookmarks()
                loadLockScreenButtons()
                loadRedirectRules()
            }
            .setNeutralButton("Disconnect") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Disconnect Firebase?")
                    .setMessage("This only removes the Firebase connection from this app on this device. It does NOT delete anything from your Firebase database.")
                    .setPositiveButton("Disconnect") { _, _ ->
                        dbUrl = ""
                        firebasePrefs.edit().putString("firebase_db_url", "").apply()
                        bookmarks.clear()
                        redirectRules.clear()
                        lockButtons.removeAll { !it.id.startsWith("builtin_") }
                        clickedLockButtonIds.clear()
                        renderLockScreenButtons()
                        Toast.makeText(this, "Firebase disconnected on this device", Toast.LENGTH_LONG).show()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAddLockButtonPanel() {
        val titleInput = EditText(this).apply { hint = "Button text (e.g. JOIN TELEGRAM)" }
        val urlInput = EditText(this).apply { hint = "Button link (https://t.me/...)"; inputType = InputType.TYPE_TEXT_VARIATION_URI }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 8)
            addView(titleInput)
            addView(urlInput)
        }
        AlertDialog.Builder(this).setTitle("Add Lock Screen Button").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val title = titleInput.text.toString().trim()
                val link = urlInput.text.toString().trim()
                if (title.isBlank() || !(link.startsWith("https://") || link.startsWith("http://"))) {
                    Toast.makeText(this, "Enter button text and a valid http/https link", Toast.LENGTH_LONG).show()
                } else pushLockButton(title, link)
            }.setNegativeButton("Cancel", null).show()
    }

    private fun pushLockButton(title: String, link: String) {
        if (dbUrl.isBlank()) { Toast.makeText(this, "Connect Firebase in Admin first", Toast.LENGTH_LONG).show(); return }
        thread {
            try {
                val conn = URL(dbUrl.trimEnd('/') + "/config/lock_screen_buttons.json").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                conn.doOutput = true
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val obj = JSONObject().put("title", title).put("url", link)
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(obj.toString()) }
                val code = conn.responseCode
                conn.disconnect()
                runOnUiThread {
                    if (code in 200..299) {
                        Toast.makeText(this, "Lock screen button added for all users", Toast.LENGTH_SHORT).show()
                        loadLockScreenButtons()
                    } else Toast.makeText(this, "Save failed: HTTP $code", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() } }
        }
    }

    private fun loadLockScreenButtons() {
        if (dbUrl.isBlank()) return
        thread {
            try {
                val conn = URL(dbUrl.trimEnd('/') + "/config/lock_screen_buttons.json").openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val loaded = mutableListOf<LockButton>()
                if (raw.isNotBlank() && raw != "null") {
                    val obj = JSONObject(raw)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val id = keys.next()
                        val item = obj.optJSONObject(id) ?: continue
                        val title = item.optString("title").trim()
                        val url = item.optString("url").trim()
                        if (title.isNotBlank() && (url.startsWith("https://") || url.startsWith("http://"))) loaded.add(LockButton(id, title, url))
                    }
                }
                runOnUiThread {
                    // Keep built-in buttons and append Firebase-managed buttons without duplicates.
                    val builtIns = lockButtons.filter { it.id.startsWith("builtin_") }
                    lockButtons.clear()
                    lockButtons.addAll(builtIns)
                    lockButtons.addAll(loaded.filterNot { item -> builtIns.any { it.url == item.url } })
                    clickedLockButtonIds.retainAll(lockButtons.map { it.id }.toSet())
                    renderLockScreenButtons()
                }
            } catch (_: Exception) { }
        }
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
                background = roundedBg(if (clickedLockButtonIds.contains(item.id)) Color.rgb(22, 163, 74) else Color.rgb(37, 99, 235), 12f)
                setPadding(18.dp(), 13.dp(), 18.dp(), 13.dp())
                setOnClickListener {
                    clickedLockButtonIds.add(item.id)
                    background = roundedBg(Color.rgb(22, 163, 74), 12f)
                    updateUnlockButtonState()
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url))) }
                    catch (_: Exception) { Toast.makeText(this@MainActivity, "Unable to open link", Toast.LENGTH_SHORT).show() }
                }
            }
            lockButtonsContainer.addView(btn, LinearLayout.LayoutParams(-1, -2).apply { if (index > 0) topMargin = 9.dp() })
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

    private fun showManageLockButtonsPanel() {
        if (lockButtons.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Lock Screen Buttons").setMessage("No buttons added yet.")
                .setPositiveButton("Add Button") { _, _ -> showAddLockButtonPanel() }.show()
            return
        }
        AlertDialog.Builder(this).setTitle("Select a button to delete")
            .setItems(lockButtons.map { "${it.title}  •  ${it.url}" }.toTypedArray()) { _, which ->
                val item = lockButtons[which]
                AlertDialog.Builder(this).setTitle("Delete button?").setMessage(item.title)
                    .setPositiveButton("Delete") { _, _ -> deleteLockButton(item) }
                    .setNegativeButton("Cancel", null).show()
            }.setNeutralButton("Add New") { _, _ -> showAddLockButtonPanel() }.show()
    }

    private fun deleteLockButton(item: LockButton) {
        thread {
            try {
                val conn = URL(dbUrl.trimEnd('/') + "/config/lock_screen_buttons/${item.id}.json").openConnection() as HttpURLConnection
                conn.requestMethod = "DELETE"
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                val code = conn.responseCode; conn.disconnect()
                runOnUiThread {
                    if (code in 200..299) { Toast.makeText(this, "Button deleted", Toast.LENGTH_SHORT).show(); loadLockScreenButtons() }
                    else Toast.makeText(this, "Delete failed: HTTP $code", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() } }
        }
    }

    private fun showAddRedirectRulePanel() {
        val matchInput = EditText(this).apply {
            hint = "If link/search contains (e.g. apple or https://apple.com)"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val targetInput = EditText(this).apply {
            hint = "Redirect to URL (e.g. https://banana.com)"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 8)
            addView(matchInput)
            addView(targetInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Add Link Redirect Rule")
            .setMessage("Agar koi user upar wala link/keyword search ya open karega, toh woh neeche wale link par redirect ho jayega:")
            .setView(box)
            .setPositiveButton("Save Rule") { _, _ ->
                val matchText = matchInput.text.toString().trim()
                val targetUrl = normalizeUrl(targetInput.text.toString())
                if (matchText.isEmpty()) {
                    Toast.makeText(this, "Source link ya keyword likhein!", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (!targetUrl.startsWith("http://") && !targetUrl.startsWith("https://")) {
                    Toast.makeText(this, "Valid target URL likhein (https://...)", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                pushRedirectRuleToFirebase(matchText, targetUrl)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showManageRedirectRulesPanel() {
        if (redirectRules.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Redirect Rules (0)")
                .setMessage("Abhi koi redirect rule set nahi hai.")
                .setPositiveButton("Add Rule") { _, _ -> showAddRedirectRulePanel() }
                .setNegativeButton("Close", null)
                .show()
            return
        }
        val labels = redirectRules.map { "${it.matchPattern}  ➔  ${it.redirectUrl}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Tap Rule to Delete (${redirectRules.size})")
            .setItems(labels) { _, which ->
                val rule = redirectRules[which]
                AlertDialog.Builder(this)
                    .setTitle("Delete Redirect Rule?")
                    .setMessage("Remove rule:\n${rule.matchPattern} ➔ ${rule.redirectUrl}")
                    .setPositiveButton("Delete") { _, _ -> deleteRedirectRuleFromFirebase(rule) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNeutralButton("Add New") { _, _ -> showAddRedirectRulePanel() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun pushRedirectRuleToFirebase(matchPattern: String, redirectUrl: String) {
        if (dbUrl.isBlank()) { Toast.makeText(this, "Connect Firebase in Admin first", Toast.LENGTH_LONG).show(); return }
        status.text = "Saving Redirect Rule..."
        thread {
            try {
                val connection = URL(dbUrl.trimEnd('/') + "/config/redirect_rules.json")
                    .openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connection.doOutput = true
                connection.connectTimeout = 8000
                connection.readTimeout = 8000

                val payload = JSONObject().apply {
                    put("match", matchPattern)
                    put("target", redirectUrl)
                }

                OutputStreamWriter(connection.outputStream, "UTF-8").use {
                    it.write(payload.toString())
                    it.flush()
                }

                val responseCode = connection.responseCode
                connection.disconnect()

                runOnUiThread {
                    if (responseCode in 200..299) {
                        Toast.makeText(this, "Redirect Rule saved for all users!", Toast.LENGTH_SHORT).show()
                        loadRedirectRules()
                    } else {
                        status.text = "Failed to save rule (HTTP $responseCode)"
                        Toast.makeText(this, "Failed: HTTP $responseCode", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun deleteRedirectRuleFromFirebase(rule: RedirectRule) {
        if (dbUrl.isBlank()) { Toast.makeText(this, "Connect Firebase in Admin first", Toast.LENGTH_LONG).show(); return }
        if (rule.id.isBlank()) return
        status.text = "Deleting Redirect Rule..."
        thread {
            try {
                val connection = URL(dbUrl.trimEnd('/') + "/config/redirect_rules/${rule.id}.json")
                    .openConnection() as HttpURLConnection
                connection.requestMethod = "DELETE"
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                val responseCode = connection.responseCode
                connection.disconnect()

                runOnUiThread {
                    if (responseCode in 200..299) {
                        Toast.makeText(this, "Redirect Rule deleted!", Toast.LENGTH_SHORT).show()
                        loadRedirectRules()
                    } else {
                        Toast.makeText(this, "Delete failed: HTTP $responseCode", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadRedirectRules(onComplete: (() -> Unit)? = null) {
        if (dbUrl.isBlank()) { rulesLoadedOnce = true; onComplete?.invoke(); return }
        thread {
            try {
                val connection = URL(dbUrl.trimEnd('/') + "/config/redirect_rules.json")
                    .openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                val raw = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()

                val loaded = mutableListOf<RedirectRule>()
                if (raw.trim() != "null" && raw.trim().startsWith("{")) {
                    val parsed = JSONObject(raw)
                    val keys = parsed.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val obj = parsed.optJSONObject(key) ?: continue
                        val m = obj.optString("match").trim()
                        val t = obj.optString("target").trim()
                        if (m.isNotEmpty() && t.isNotEmpty()) {
                            loaded.add(RedirectRule(id = key, matchPattern = m, redirectUrl = t))
                        }
                    }
                }
                runOnUiThread {
                    redirectRules.clear()
                    redirectRules.addAll(loaded)
                    rulesLoadedOnce = true
                    onComplete?.invoke()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    rulesLoadedOnce = true
                    onComplete?.invoke()
                }
            }
        }
    }

    private fun showAdminAddPanel() {
        val name = EditText(this).apply { hint = "Bookmark name" }
        val url = EditText(this).apply { hint = "Bookmark URL (optional)" }
        val code = EditText(this).apply {
            hint = "Bookmarklet / JavaScript code (optional)"
            minLines = 3
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 8)
            addView(name)
            addView(url)
            addView(code)
        }
        AlertDialog.Builder(this)
            .setTitle("Add Bookmark For All Users")
            .setView(box)
            .setPositiveButton("Publish") { _, _ ->
                val bName = name.text.toString().trim()
                val bUrl = url.text.toString().trim()
                val bCode = code.text.toString().trim()
                if (bName.isNotBlank()) {
                    pushBookmarkToFirebase(bName, bUrl, bCode)
                } else {
                    Toast.makeText(this, "Bookmark name is required", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAdminDeletePanel() {
        if (bookmarks.isEmpty()) {
            Toast.makeText(this, "No bookmarks to delete", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Tap Bookmark to Delete")
            .setItems(bookmarks.map { it.name }.toTypedArray()) { _, which ->
                deleteBookmarkFromFirebase(bookmarks[which])
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pushBookmarkToFirebase(name: String, url: String, code: String) {
        if (dbUrl.isBlank()) { Toast.makeText(this, "Connect Firebase in Admin first", Toast.LENGTH_LONG).show(); return }
        status.text = "Publishing bookmark..."
        thread {
            try {
                val connection = URL(dbUrl.trimEnd('/') + "/bookmarks.json")
                    .openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connection.doOutput = true
                connection.connectTimeout = 8000
                connection.readTimeout = 8000

                val payload = JSONObject().apply {
                    put("name", name)
                    put("url", url)
                    put("code", code)
                }

                OutputStreamWriter(connection.outputStream, "UTF-8").use {
                    it.write(payload.toString())
                    it.flush()
                }

                val responseCode = connection.responseCode
                val responseBody = try {
                    val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
                    stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                } catch (_: Exception) { "" }
                connection.disconnect()

                runOnUiThread {
                    if (responseCode in 200..299) {
                        Toast.makeText(this, "Published for all users!", Toast.LENGTH_SHORT).show()
                        loadSharedBookmarks()
                    } else {
                        val detail = responseBody.take(220).ifBlank { "No error details returned" }
                        status.text = "Firebase HTTP $responseCode: $detail"
                        Toast.makeText(this, "Firebase HTTP $responseCode: $detail", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Failed to publish bookmark"
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun deleteBookmarkFromFirebase(bookmark: Bookmark) {
        if (dbUrl.isBlank()) { Toast.makeText(this, "Connect Firebase in Admin first", Toast.LENGTH_LONG).show(); return }
        if (bookmark.id.isBlank()) return
        status.text = "Deleting bookmark..."
        thread {
            try {
                val connection = URL(dbUrl.trimEnd('/') + "/bookmarks/${bookmark.id}.json")
                    .openConnection() as HttpURLConnection
                connection.requestMethod = "DELETE"
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                val responseCode = connection.responseCode
                connection.disconnect()

                runOnUiThread {
                    if (responseCode in 200..299) {
                        Toast.makeText(this, "Deleted for all users!", Toast.LENGTH_SHORT).show()
                        loadSharedBookmarks()
                    } else {
                        Toast.makeText(this, "Delete failed: HTTP $responseCode", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadSharedBookmarks() {
        if (dbUrl.isBlank()) return
        thread {
            try {
                val connection = URL(dbUrl.trimEnd('/') + "/bookmarks.json")
                    .openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                val raw = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()

                val loaded = mutableListOf<Bookmark>()
                if (raw.trim() != "null" && raw.trim().startsWith("{")) {
                    val parsed = JSONObject(raw)
                    val keys = parsed.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val obj = parsed.optJSONObject(key) ?: continue
                        loaded.add(
                            Bookmark(
                                id = key,
                                name = obj.optString("name"),
                                url = obj.optString("url"),
                                code = obj.optString("code")
                            )
                        )
                    }
                }
                runOnUiThread {
                    bookmarks.clear()
                    bookmarks.addAll(loaded)
                }
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val wv = currentWebView()
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            super.onBackPressed()
        }
    }
}

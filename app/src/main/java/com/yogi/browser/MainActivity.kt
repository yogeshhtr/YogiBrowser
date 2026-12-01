package com.yogi.browser

import android.app.Activity
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.app.SearchManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Rational
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlin.math.abs

/** Swiping sideways on the bottom bar switches tabs. */
class SwipeBar(ctx: Context, private val onSwipe: (Int) -> Unit) : LinearLayout(ctx) {
    private var x0 = 0f; private var y0 = 0f; private var fired = false
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; fired = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - x0; val dy = e.y - y0
                if (!fired && abs(dx) > context.dp(70) && abs(dx) > 2 * abs(dy)) { fired = true; onSwipe(if (dx < 0) 1 else -1); return true }
            }
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent): Boolean = true
}

class MainActivity : Activity() {
    val tabs = ArrayList<Tab>()
    var cur: Tab? = null
    val web: WebView? get() = cur?.web

    lateinit var root: FrameLayout
    lateinit var content: FrameLayout
    lateinit var topBar: LinearLayout
    lateinit var bottomBar: LinearLayout
    lateinit var urlField: EditText
    lateinit var shieldBtn: TextView
    lateinit var reloadBtn: TextView
    lateinit var backBtn: TextView
    lateinit var fwdBtn: TextView
    lateinit var tabsBtn: TextView
    lateinit var progress: ProgressBar
    lateinit var findBar: LinearLayout
    lateinit var findField: EditText
    lateinit var findCount: TextView
    lateinit var suggestScroll: ScrollView
    lateinit var suggestBox: LinearLayout
    lateinit var bannerBox: LinearLayout
    lateinit var warmView: View
    var appVisible = false
    fun bannerReady() = ::bannerBox.isInitialized
    fun warmReady() = ::warmView.isInitialized

    private var sheet: View? = null
    private var sheetRebuild: (() -> Unit)? = null
    private var sheetScroll: ScrollView? = null
    var onPanelClose: (() -> Unit)? = null

    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    val closed = ArrayList<Pair<String, String>>()
    var fileCb: ValueCallback<Array<Uri>>? = null
    var pendingWebPerm: PermissionRequest? = null
    var pendingGeo: Pair<String, GeolocationPermissions.Callback>? = null
    var pendingDownload: (() -> Unit)? = null
    val httpAllowed = HashSet<String>()
    var inPip = false
    private var lastBack = 0L
    var mobileUa = ""
    var desktopUa = ""

    companion object {
        const val REQ_FILE = 1; const val REQ_VOICE = 2; const val REQ_QR = 3; const val REQ_EXPORT = 4
        const val REQ_IMPORT = 5; const val REQ_SCRIPT = 6; const val REQ_PERM_WEB = 7; const val REQ_PERM_GEO = 8
        const val REQ_PERM_STORAGE = 9
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this); Db.init(this); Scripts.init(this); Blocker.init(this)
        Home.blockedTotal.set(Store.long("totalBlocked", 0))
        // "clear on exit": if the app was closed without the Exit button, clean up now
        if (Store.bool("clearExit", false) && Store.bool("needsClear", false)) clearData(history = true, cookies = true, cache = true)
        Store.setBool("needsClear", true)
        val def = try { WebSettings.getDefaultUserAgent(this) } catch (_: Exception) { "" }
        mobileUa = def.replace("; wv)", ")").replace(Regex(" Version/[\\d.]+"), "")
        // privacy: the same short user agent Chrome uses, so sites can't read your phone model
        if (Store.bool("reduceUa", true)) mobileUa = mobileUa.replace(Regex("\\(Linux; Android [^)]*\\)"), "(Linux; Android 10; K)")
        val chrome = Regex("Chrome/([\\d.]+)").find(def)?.groupValues?.get(1) ?: "120.0.0.0"
        desktopUa = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
        WebView.setWebContentsDebuggingEnabled(false)
        // speed: start Safe Browsing in the background so the first page doesn't wait for it
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.START_SAFE_BROWSING)) WebViewCompat.startSafeBrowsing(this, null) } catch (_: Exception) {}
        buildUi()
        Scripts.onChange = { for (t in tabs) if (t.web != null) ensureScripts(t) }
        MediaService.listener = { action -> mediaAction(action) }
        restoreTabs()
        autoCloseOldTabs()
        handleIntent(intent)
        Db.pruneHistory()
        startTicker()
        warmUp()
        checkWatchedPages(false)
    }

    // ------------------------------------------------------------ layout

    private fun iconBtn(s: String, size: Float = 24f, onLong: (() -> Unit)? = null, onClick: () -> Unit): TextView =
        label(s, size, C.TEXT, true).apply {
            gravity = Gravity.CENTER
            background = ripple(Color.TRANSPARENT, 24f)
            setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }

    fun buildUi() {
        C.apply(Store.bool("night", false))
        cur?.web?.let { (it.parent as? FrameLayout)?.removeView(it) }
        root = FrameLayout(this).apply { setBackgroundColor(C.BG) }
        val main = vbox()

        topBar = hbox().apply { setPadding(dp(8), dp(6), dp(6), dp(6)) }
        shieldBtn = label("🛡", 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { shieldsPanel() }
            setOnLongClickListener { toggleShieldHere(); true }
        }
        topBar.addView(shieldBtn.lin(WRAP, dp(44)))
        urlField = EditText(this).apply {
            hint = "Search or type a web address"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f * textScale)
            setTextColor(C.TEXT); setHintTextColor(C.SUB)
            background = rounded(C.CARD2, dpf(22f))
            setPadding(dp(16), dp(6), dp(12), dp(6))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, a, ev ->
                if (a == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                    go(text.toString()); true
                } else false
            }
            setOnFocusChangeListener { _, f ->
                if (f) { setText(cur?.url?.takeIf { !it.startsWith(Home.URL) } ?: ""); selectAll(); clipChip() }
                else { suggestScroll.visibility = View.GONE; updateBar() }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { if (hasFocus()) suggest(s?.toString() ?: "") }
            })
        }
        topBar.addView(urlField.lin(0, dp(44), 1f, l = dp(8), r = dp(4)))
        reloadBtn = iconBtn("↻", 24f, onLong = { web?.clearCache(false); web?.reload(); toast("Reloaded without cache") }) {
            val w = web ?: return@iconBtn
            if (cur?.loading == true) w.stopLoading() else w.reload()
        }
        topBar.addView(reloadBtn.lin(dp(48), dp(48)))
        main.addView(topBar.lin(MATCH, WRAP))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(C.ACCENT2)
            progressBackgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        }
        main.addView(progress.lin(MATCH, dp(3)))

        findBar = hbox().apply { setPadding(dp(8), dp(4), dp(4), dp(4)); visibility = View.GONE; setBackgroundColor(C.BAR) }
        findField = field("Find in page").apply {
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { web?.findAllAsync(s?.toString() ?: "") }
            })
        }
        findBar.addView(findField.lin(0, WRAP, 1f))
        findCount = label("", 15f, C.SUB).apply { setPadding(dp(8), 0, dp(4), 0) }
        findBar.addView(findCount)
        findBar.addView(iconBtn("▲", 20f) { web?.findNext(false) }.lin(dp(44), dp(44)))
        findBar.addView(iconBtn("▼", 20f) { web?.findNext(true) }.lin(dp(44), dp(44)))
        findBar.addView(iconBtn("✕", 20f) { closeFind() }.lin(dp(44), dp(44)))
        main.addView(findBar.lin(MATCH, WRAP))

        content = FrameLayout(this).apply { setBackgroundColor(if (C.night) 0xFF000000.toInt() else Color.WHITE) }
        suggestBox = vbox().apply { setBackgroundColor(C.CARD); setPadding(dp(8), dp(4), dp(8), dp(8)) }
        suggestScroll = ScrollView(this).apply { addView(suggestBox); visibility = View.GONE; setBackgroundColor(C.CARD); elevation = dpf(6f) }
        content.addView(suggestScroll, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        bannerBox = vbox()
        content.addView(bannerBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        main.addView(content.lin(MATCH, 0, 1f))

        bottomBar = SwipeBar(this) { d -> swipeTab(d) }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(C.BAR)
            elevation = dpf(8f)
        }
        backBtn = iconBtn("←", 26f, onLong = { backHistoryPanel() }) { goBack() }
        fwdBtn = iconBtn("→", 26f) { web?.goForward() }
        val homeBtn = iconBtn("⌂", 28f, onLong = { newTab(Home.URL, true) }) { cur?.let { loadIn(it, Home.URL) } }
        tabsBtn = label("1", 16f, C.TEXT, true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.TRANSPARENT, dpf(6f), dp(2), C.TEXT)
            setOnClickListener { tabsPanel() }
            setOnLongClickListener { newTab(Home.URL, cur?.incognito == true); true }
        }
        val tabsWrap = FrameLayout(this).apply {
            background = ripple(Color.TRANSPARENT, 24f)
            setOnClickListener { tabsPanel() }
            addView(tabsBtn, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        }
        val menuBtn = iconBtn("⋮", 28f, onLong = { settingsPanel() }) { menuPanel() }
        val plusBtn = iconBtn("＋", 28f, onLong = { newTab(Home.URL, true) }) { newTab(Home.URL, cur?.incognito == true) }
        for (v in listOf(backBtn, fwdBtn, homeBtn, plusBtn, tabsWrap, menuBtn)) bottomBar.addView(v.lin(0, dp(58), 1f))
        main.addView(bottomBar.lin(MATCH, WRAP))

        root.addView(main, FrameLayout.LayoutParams(MATCH, MATCH))
        warmView = View(this).apply { isClickable = false; isFocusable = false; visibility = View.GONE; setBackgroundColor(0x40FF8A00) }
        root.addView(warmView, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        updateWarm()
        cur?.web?.let { content.addView(it, 0, FrameLayout.LayoutParams(MATCH, MATCH)) }
        updateBar()
    }

    fun rebuildUi() { closePanel(); buildUi() }

    /** Refreshes the address bar, shield badge, buttons and colours for the current tab. */
    fun updateBar() {
        if (!::urlField.isInitialized) return
        val t = cur
        val incog = t?.incognito == true
        val barColor = if (incog) 0xFF3B0764.toInt() else C.BAR
        topBar.setBackgroundColor(barColor)
        window.statusBarColor = if (incog) 0xFF2E0556.toInt() else if (C.night) C.BAR else C.ACCENT
        if (!urlField.hasFocus()) {
            val u = t?.url ?: ""
            urlField.setText(Sites.display(u))
            urlField.setTextColor(if (u.startsWith("http://")) C.ORANGE else if (incog) Color.WHITE else C.TEXT)
            urlField.hint = if (incog) "Incognito: search or type address" else "Search or type a web address"
        }
        urlField.background = rounded(if (incog) 0xFF581C87.toInt() else C.CARD2, dpf(22f))
        urlField.setHintTextColor(if (incog) 0xFFD8B4FE.toInt() else C.SUB)
        reloadBtn.setTextColor(if (incog) Color.WHITE else C.TEXT)
        reloadBtn.text = if (t?.loading == true) "✕" else "↻"
        val on = t != null && t.shieldOn && !(t.url.startsWith(Home.URL))
        shieldBtn.text = if (t == null || t.url.startsWith(Home.URL)) "🛡" else if (!t.shieldOn) "🛡 off" else "🛡 ${t.blocked}"
        shieldBtn.background = rounded(if (on || t?.url?.startsWith(Home.URL) == true) C.ACCENT else 0xFF9CA3AF.toInt(), dpf(20f))
        val p = t?.progress ?: 100
        progress.progress = p
        progress.visibility = if (t?.loading == true && p < 100) View.VISIBLE else View.INVISIBLE
        backBtn.alpha = if (web?.canGoBack() == true) 1f else 0.35f
        fwdBtn.alpha = if (web?.canGoForward() == true) 1f else 0.35f
        val n = tabs.count { it.incognito == incog }
        tabsBtn.text = if (n > 99) ":D" else n.toString()
    }

    fun updateShield() {
        val t = cur ?: return
        if (::shieldBtn.isInitialized && t.shieldOn && !t.url.startsWith(Home.URL)) shieldBtn.text = "🛡 ${t.blocked}"
    }

    // ------------------------------------------------------------ address bar

    fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(urlField.windowToken, 0)
    }

    fun go(text: String) {
        hideKeyboard()
        urlField.clearFocus()
        suggestScroll.visibility = View.GONE
        val t = cur ?: newTab(null, false)
        loadIn(t, Sites.toUrl(text))
    }

    /** "Open copied link": offers a link you just copied in another app. */
    private fun clipChip() {
        val link = copiedLink() ?: return
        if (link == cur?.url) return
        suggestBox.removeAllViews()
        suggestBox.addView(row("📋  Open copied link", Sites.display(link)) { go(link) })
        suggestScroll.visibility = View.VISIBLE
    }

    private fun suggest(q: String) {
        val s = q.trim()
        if (s.length < 2) { suggestScroll.visibility = View.GONE; return }
        bg {
            val list = Db.suggest(s)
            ui {
                if (!urlField.hasFocus() || urlField.text.toString().trim() != s) return@ui
                suggestBox.removeAllViews()
                suggestBox.addView(row("🔍  $s", Sites.engine().first) { go(s) })
                for (e in list) suggestBox.addView(row(e.title.ifEmpty { e.url }, Sites.display(e.url)) { go(e.url) })
                suggestScroll.visibility = View.VISIBLE
            }
        }
    }

    fun openFind() {
        findBar.visibility = View.VISIBLE
        findField.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(findField, 0)
    }

    fun closeFind() {
        findBar.visibility = View.GONE
        web?.clearMatches()
        findCount.text = ""
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(findField.windowToken, 0)
    }

    private fun swipeTab(d: Int) {
        val t = cur ?: return
        val same = tabs.filter { it.incognito == t.incognito }
        val i = same.indexOf(t)
        val n = same.getOrNull(i + d) ?: return
        switchTo(n)
        toast(n.title.ifEmpty { Sites.display(n.url).ifEmpty { "New tab" } })
    }

    // ------------------------------------------------------------ panels

    /** Opens a full-screen panel with a big header; [build] fills its body. */
    fun panel(title: String, build: (LinearLayout) -> Unit) {
        val keepScroll = if (sheetRebuild != null && (sheet?.tag == title)) sheetScroll?.scrollY ?: 0 else 0
        sheet?.let { root.removeView(it) }
        val s = vbox().apply { setBackgroundColor(C.BG); isClickable = true; tag = title }
        val head = hbox().apply { setBackgroundColor(C.BAR); setPadding(dp(4), dp(6), dp(12), dp(6)) }
        head.addView(iconBtn("←", 26f) { closePanel() }.lin(dp(52), dp(52)))
        head.addView(label(title, 21f, C.TEXT, true).lin(0, WRAP, 1f, l = dp(4)))
        s.addView(head.lin(MATCH, WRAP))
        val sc = ScrollView(this)
        val body = vbox().apply { setPadding(0, dp(6), 0, dp(40)) }
        build(body)
        sc.addView(body)
        s.addView(sc.lin(MATCH, 0, 1f))
        root.addView(s, FrameLayout.LayoutParams(MATCH, MATCH))
        sheet = s; sheetScroll = sc
        sheetRebuild = { panel(title, build) }
        if (keepScroll > 0) sc.post { sc.scrollTo(0, keepScroll) }
        hideKeyboard()
    }

    fun refreshPanel() { sheetRebuild?.invoke() }

    fun closePanel() {
        sheet?.let { root.removeView(it) }
        sheet = null; sheetRebuild = null; sheetScroll = null
        onPanelClose?.invoke(); onPanelClose = null
        updateBar()
    }

    val panelOpen: Boolean get() = sheet != null

    // ------------------------------------------------------------ dialogs

    private fun dialogTheme() = if (C.night) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert

    fun confirm(title: String, msg: String, yes: String = "OK", onYes: () -> Unit) {
        AlertDialog.Builder(this, dialogTheme()).setTitle(title).setMessage(msg)
            .setPositiveButton(yes) { _, _ -> onYes() }.setNegativeButton("Cancel", null).show()
    }

    fun ask(title: String, hint: String, value: String = "", multi: Boolean = false, onOk: (String) -> Unit) {
        val f = field(hint, value, multi)
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(f) }
        AlertDialog.Builder(this, dialogTheme()).setTitle(title).setView(box)
            .setPositiveButton("OK") { _, _ -> onOk(f.text.toString()) }.setNegativeButton("Cancel", null).show()
        f.requestFocus()
        f.post { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(f, 0) }
    }

    fun choose(title: String, items: List<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this, dialogTheme()).setTitle(title)
            .setItems(items.toTypedArray()) { _, i -> onPick(i) }.setNegativeButton("Cancel", null).show()
    }

    fun info(title: String, msg: String) {
        AlertDialog.Builder(this, dialogTheme()).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show()
    }

    // ------------------------------------------------------------ fullscreen video and picture-in-picture

    @Suppress("DEPRECATION")
    fun showCustom(v: View, cb: WebChromeClient.CustomViewCallback) {
        if (customView != null) { cb.onCustomViewHidden(); return }
        customView = v; customCb = cb
        v.setBackgroundColor(Color.BLACK)
        root.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        when (Store.int("fsMode", 0)) {
            0 -> fitVideo(0)
            1 -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    /** Smart rotation: tall videos (shorts, vertical dramas) stay upright, wide ones turn sideways. */
    private fun fitVideo(attempt: Int) {
        if (customView == null) return
        val w = web ?: return
        w.evaluateJavascript(Scripts.VIDEO_DIMS_JS) { r ->
            if (customView == null) return@evaluateJavascript
            val m = Regex("([0-9]+)x([0-9]+)").find(r ?: "")
            if (m != null) {
                val vw = m.groupValues[1].toInt(); val vh = m.groupValues[2].toInt()
                requestedOrientation = if (vh > vw) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else if (attempt < 5) uiLater(400) { fitVideo(attempt + 1) }
            else requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    @Suppress("DEPRECATION")
    fun hideCustom() {
        val v = customView ?: return
        root.removeView(v)
        customView = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = 0
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        customCb?.onCustomViewHidden()
        customCb = null
    }

    fun canPip(): Boolean = Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    fun enterPip() {
        if (!canPip()) { toast("Picture-in-picture needs Android 8 or newer"); return }
        try {
            if (Build.VERSION.SDK_INT >= 26) enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
        } catch (_: Exception) { toast("Picture-in-picture is turned off for this app in Android settings") }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val t = cur ?: return
        if (Store.bool("pipAuto", true) && t.playing && t.video && canPip()) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        val vis = if (inPip) View.GONE else View.VISIBLE
        topBar.visibility = vis; bottomBar.visibility = vis; progress.visibility = if (inPip) View.GONE else View.INVISIBLE
        if (inPip) closePanel()
        if (customView == null) web?.evaluateJavascript(if (inPip) Scripts.PIP_ON else Scripts.PIP_OFF, null)
        if (!inPip) updateBar()
    }

    // ------------------------------------------------------------ media (background play)

    fun onMedia(t: Tab, playing: Boolean, video: Boolean) {
        t.playing = playing
        if (playing) t.video = video
        if (!playing && MediaService.running && tabs.none { it.playing }) MediaService.update(this, false, t.title)
    }

    private fun mediaAction(action: String) {
        val t = tabs.firstOrNull { it.playing } ?: cur ?: return
        when (action) {
            MediaService.PAUSE -> { t.web?.evaluateJavascript(Scripts.PAUSE_JS, null); t.playing = false; MediaService.update(this, false, t.title) }
            MediaService.PLAY -> { t.web?.evaluateJavascript(Scripts.PLAY_JS, null); t.playing = true; MediaService.update(this, true, t.title) }
            MediaService.STOP -> { t.web?.evaluateJavascript(Scripts.PAUSE_JS, null); t.playing = false; MediaService.stop(this) }
        }
    }

    // ------------------------------------------------------------ lifecycle

    override fun onPause() {
        super.onPause()
        appVisible = false
        saveTabs()
        Store.setLong("totalBlocked", Home.blockedTotal.get())
        CookieManager.getInstance().flush()
        val playing = tabs.firstOrNull { it.playing }
        if (playing != null && Store.bool("bgPlay", true) && !inPip) {
            MediaService.start(this, playing.title.ifEmpty { Sites.display(playing.url) })
        } else if (!inPip && !isChangingConfigurations) {
            for (t in tabs) t.web?.onPause()
            web?.pauseTimers()
        }
    }

    override fun onResume() {
        super.onResume()
        appVisible = true
        updateWarm()
        web?.resumeTimers()
        web?.onResume()
        if (MediaService.running) MediaService.stop(this)
    }

    override fun onStop() {
        super.onStop()
        // leaving picture-in-picture by closing it stops the video
        if (inPip) { web?.evaluateJavascript(Scripts.PAUSE_JS, null); cur?.playing = false }
    }

    override fun onDestroy() {
        if (isFinishing) {
            MediaService.stop(this)
            if (Store.bool("clearExit", false)) clearData(history = true, cookies = true, cache = true)
            Store.setBool("needsClear", false)
            for (t in tabs) t.web?.destroy()
        }
        Scripts.onChange = null
        MediaService.listener = null
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) for (t in tabs.toList()) if (t != cur && !t.playing) discard(t)
    }

    private fun volumeScrolls(keyCode: Int): Boolean =
        (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && Store.bool("volScroll", false) &&
            !panelOpen && customView == null && web != null && tabs.none { it.playing } && !Speaker.speaking

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (volumeScrolls(keyCode)) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) web?.pageDown(false) else web?.pageUp(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (volumeScrolls(keyCode)) true else super.onKeyUp(keyCode, event)

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            customView != null -> hideCustom()
            panelOpen -> closePanel()
            findBar.visibility == View.VISIBLE -> closeFind()
            urlField.hasFocus() -> { urlField.clearFocus(); hideKeyboard() }
            web?.canGoBack() == true -> goBack()
            cur?.fromApp == true -> { val t = cur!!; closeTab(t); moveTaskToBack(true) }
            System.currentTimeMillis() - lastBack < 2500 -> exitApp()
            else -> { lastBack = System.currentTimeMillis(); toast("Press back again to close Yogi Browser") }
        }
    }

    fun goBack() {
        val w = web ?: return
        if (w.canGoBack()) w.goBack()
    }

    fun exitApp() {
        saveTabs()
        if (Store.bool("clearExit", false)) { clearData(history = true, cookies = true, cache = true); Store.setBool("needsClear", false) }
        finishAndRemoveTask()
    }

    // ------------------------------------------------------------ intents

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        when (i.action) {
            Intent.ACTION_VIEW -> i.dataString?.let { u ->
                if (u.startsWith("http://") || u.startsWith("https://")) { newTab(u, false).fromApp = !i.getBooleanExtra("yogiShortcut", false) }
            }
            Intent.ACTION_WEB_SEARCH -> i.getStringExtra(SearchManager.QUERY)?.let { newTab(Sites.toUrl(it), false) }
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.let { s ->
                val link = Regex("https?://\\S+").find(s)?.value
                newTab(link ?: Sites.search(s), false)
            }
            Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.let { newTab(Sites.toUrl(it.toString()), false) }
        }
        setIntent(Intent())
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_FILE -> {
                val cb = fileCb; fileCb = null
                cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            }
            REQ_VOICE -> if (resultCode == RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { voiceCommand(it) }
            REQ_QR -> if (resultCode == RESULT_OK) data?.getStringExtra("SCAN_RESULT")?.let { qrResult(it) }
            REQ_EXPORT -> if (resultCode == RESULT_OK) data?.data?.let { exportTo(it) }
            REQ_IMPORT -> if (resultCode == RESULT_OK) data?.data?.let { importFrom(it) }
            REQ_SCRIPT -> if (resultCode == RESULT_OK) data?.data?.let { installScriptFile(it) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val ok = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        when (requestCode) {
            REQ_PERM_WEB -> {
                val r = pendingWebPerm; pendingWebPerm = null
                if (r != null) { if (ok) r.grant(r.resources) else r.deny() }
            }
            REQ_PERM_GEO -> {
                val g = pendingGeo; pendingGeo = null
                g?.second?.invoke(g.first, ok, false)
            }
            REQ_PERM_STORAGE -> {
                val d = pendingDownload; pendingDownload = null
                if (ok) d?.invoke() else toast("Storage permission is needed to save downloads")
            }
        }
    }

    fun voiceSearch() {
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a search, or a command like \"open YouTube\", \"read this\", \"news\""), REQ_VOICE)
        } catch (_: Exception) { info("Voice search", "No speech recognition app was found on this phone. Install or enable Google voice typing (or another voice input app) and try again.") }
    }

    fun scanQr() {
        startActivityForResult(Intent(this, QrActivity::class.java), REQ_QR)
    }

    /** Wi-Fi QR codes look like WIFI:T:WPA;S:name;P:password;; */
    private fun wifiField(s: String, k: String): String =
        Regex("(?:^|;|:)" + k + ":((?:\\\\.|[^;])*)").find(s.removePrefix("WIFI:"))?.groupValues?.get(1)?.replace(Regex("\\\\(.)"), "$1") ?: ""

    fun qrResult(s: String) {
        val lower = s.lowercase(java.util.Locale.US)
        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(s)) {
            val host = Uri.parse(s).host ?: ""
            val warn = scamReason(host)?.let { "\n\n⚠ $it" } ?: ""
            AlertDialog.Builder(this, dialogTheme()).setTitle("QR code link").setMessage(s + warn)
                .setPositiveButton("Open") { _, _ -> newTab(s, cur?.incognito == true) }
                .setNeutralButton("Link X-ray") { _, _ -> linkXray(s) }
                .setNegativeButton("Copy") { _, _ -> copy(s) }.show()
        } else if (lower.startsWith("wifi:")) {
            val name = wifiField(s, "S"); val pass = wifiField(s, "P"); val type = wifiField(s, "T").ifEmpty { "open" }
            AlertDialog.Builder(this, dialogTheme()).setTitle("Wi-Fi network")
                .setMessage("Network: $name\nSecurity: $type" + (if (pass.isNotEmpty()) "\nPassword: $pass" else "") + "\n\nCopy the password, then choose the network in Wi-Fi settings.")
                .setPositiveButton("Copy password") { _, _ -> copy(pass) }
                .setNeutralButton("Wi-Fi settings") { _, _ -> try { startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) } catch (_: Exception) {} }
                .setNegativeButton("Close", null).show()
        } else if (lower.startsWith("tel:") || lower.startsWith("mailto:") || lower.startsWith("geo:") || lower.startsWith("smsto:") || lower.startsWith("sms:")) {
            val what = when { lower.startsWith("tel:") -> "Call"; lower.startsWith("geo:") -> "Open map"; lower.startsWith("mailto:") -> "Write email"; else -> "Send SMS" }
            val uri = Uri.parse(if (lower.startsWith("smsto:")) "sms:" + s.substring(6).substringBefore(':') else s)
            AlertDialog.Builder(this, dialogTheme()).setTitle("QR code").setMessage(s)
                .setPositiveButton(what) { _, _ -> try { startActivity(Intent(if (lower.startsWith("tel:")) Intent.ACTION_DIAL else Intent.ACTION_VIEW, uri)) } catch (_: Exception) { toast("No app for this") } }
                .setNeutralButton("Copy") { _, _ -> copy(s) }
                .setNegativeButton("Close", null).show()
        } else {
            AlertDialog.Builder(this, dialogTheme()).setTitle("QR code").setMessage(s)
                .setPositiveButton("Search") { _, _ -> go(s) }
                .setNeutralButton("Copy") { _, _ -> copy(s) }
                .setNegativeButton("Close", null).show()
        }
    }
}

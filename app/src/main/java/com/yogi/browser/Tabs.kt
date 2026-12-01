package com.yogi.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
import android.widget.FrameLayout
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale

class Tab(val incognito: Boolean) {
    val id = nextId++
    var url = Home.URL
    var title = ""
    var group = ""
    var web: WebView? = null
    var state: Bundle? = null
    var lastUsed = System.currentTimeMillis()
    @Volatile var blocked = 0
    @Volatile var pageHost = ""
    @Volatile var shieldOn = true
    val blockedHosts = LinkedHashMap<String, Int>()
    var icon: Bitmap? = null
    var playing = false
    var video = false
    var startHandler: ScriptHandler? = null
    var scriptsVersion = -1
    var reader = false
    var readerPending = false
    var fromApp = false
    var loading = false
    var progress = 100
    val upgraded = HashSet<String>()
    var loadStart = 0L
    var loadMs = 0L

    companion object { private var nextId = 1L }
}

const val INCOG = "yogi_incognito"

fun docStartOk(): Boolean = try { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) } catch (_: Throwable) { false }
fun profilesOk(): Boolean = try { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } catch (_: Throwable) { false }

fun MainActivity.cookiesFor(t: Tab?): CookieManager =
    if (t?.incognito == true && profilesOk()) ProfileStore.getInstance().getOrCreateProfile(INCOG).cookieManager else CookieManager.getInstance()

/** Data saver applies on mobile data only. */
fun MainActivity.saverActive(): Boolean {
    if (!Store.bool("saver", false)) return false
    val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    return cm.isActiveNetworkMetered
}

// ------------------------------------------------------------ creating a WebView

@SuppressLint("SetJavaScriptEnabled")
fun MainActivity.createWeb(t: Tab): WebView {
    val useProfile = t.incognito && profilesOk()
    if (useProfile) ProfileStore.getInstance().getOrCreateProfile(INCOG)
    val w = WebView(this)
    if (useProfile) WebViewCompat.setProfile(w, INCOG)
    val s = w.settings
    s.javaScriptEnabled = true
    s.domStorageEnabled = true
    s.mediaPlaybackRequiresUserGesture = Store.bool("noAutoplay", true)
    s.setSupportZoom(true)
    s.builtInZoomControls = true
    s.displayZoomControls = false
    s.useWideViewPort = true
    s.loadWithOverviewMode = true
    s.setSupportMultipleWindows(true)
    s.javaScriptCanOpenWindowsAutomatically = false
    s.allowFileAccess = false
    s.allowContentAccess = false
    s.mixedContentMode = if (Store.bool("httpsOnly", true)) WebSettings.MIXED_CONTENT_NEVER_ALLOW else WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
    s.userAgentString = mobileUa
    s.textZoom = Store.int("zoom", 100)
    if (t.incognito) s.cacheMode = WebSettings.LOAD_NO_CACHE
    s.saveFormData = !t.incognito
    if (Build.VERSION.SDK_INT >= 26) s.safeBrowsingEnabled = Store.bool("safeBrowsing", true)
    cookiesFor(t).setAcceptThirdPartyCookies(w, !Store.bool("block3p", true))
    w.setBackgroundColor(if (C.night) 0xFF111111.toInt() else 0xFFFFFFFF.toInt())
    // speed: a hidden tab's page gets a low priority, so the visible one stays smooth
    if (Build.VERSION.SDK_INT >= 26) w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
    w.addJavascriptInterface(Bridge(this, t), "YogiBridge")
    w.webViewClient = Client(this, t)
    w.webChromeClient = Chrome(this, t)
    w.setDownloadListener { url, ua, cd, mime, len -> download(t, url, ua, cd, mime, len) }
    w.setFindListener { active, count, done -> if (done && t == cur) findCount.text = if (count == 0) "0" else "${active + 1}/$count" }
    w.setOnLongClickListener { longPress(t, w) }
    t.scriptsVersion = -1
    ensureScripts(t)
    return w
}

/** (Re)registers the document-start script when settings, lists or user scripts changed. */
fun MainActivity.ensureScripts(t: Tab) {
    val w = t.web ?: return
    if (!docStartOk() || t.scriptsVersion == Scripts.version) return
    try {
        t.startHandler?.remove()
        t.startHandler = WebViewCompat.addDocumentStartJavaScript(w, Scripts.startScript(), setOf("*"))
        t.scriptsVersion = Scripts.version
    } catch (_: Exception) {}
}

/** Applies per-site settings before a page loads. Returns true if something changed. */
fun MainActivity.applySite(t: Tab, w: WebView, host: String): Boolean {
    val s = w.settings
    var changed = false
    val js = Sites.js(host)
    if (s.javaScriptEnabled != js) { s.javaScriptEnabled = js; changed = true }
    val ua = if (Sites.desktop(host)) desktopUa else mobileUa
    if (s.userAgentString != ua) { s.userAgentString = ua; changed = true }
    val z = Sites.zoom(host)
    if (s.textZoom != z) s.textZoom = z
    val noImg = saverActive()
    if (s.blockNetworkImage != noImg) s.blockNetworkImage = noImg
    t.shieldOn = Sites.shield(host)
    return changed
}

fun MainActivity.loadIn(t: Tab, url: String) {
    t.url = url
    val w = t.web ?: run {
        if (t == cur) switchTo(t) else t.title = "" // a frozen tab loads when you open it
        return
    }
    ensureScripts(t)
    applySite(t, w, Uri.parse(url).host ?: "")
    val headers = HashMap<String, String>()
    if (Store.bool("gpc", true)) { headers["Sec-GPC"] = "1"; headers["DNT"] = "1" }
    w.loadUrl(url, headers)
}

// ------------------------------------------------------------ tabs

fun MainActivity.newTab(url: String?, incognito: Boolean, background: Boolean = false, load: Boolean = true): Tab {
    // the same page is already open: go to it instead of opening it twice
    if (url != null && load && !url.startsWith(Home.URL) && Store.bool("dupTabs", true)) {
        tabs.firstOrNull { it.incognito == incognito && sameUrl(it.web?.url ?: it.url, url) }?.let { same ->
            if (!background) { switchTo(same); toast("Already open, switched to that tab") }
            return same
        }
    }
    val t = Tab(incognito)
    if (!incognito) t.group = cur?.takeIf { !it.incognito }?.group ?: ""
    if (url != null) t.url = url
    val at = cur?.let { tabs.indexOf(it) + 1 } ?: tabs.size
    tabs.add(at.coerceIn(0, tabs.size), t)
    if (incognito && !profilesOk() && !Store.bool("incogWarned", false)) {
        Store.setBool("incogWarned", true)
        info("Incognito", "Incognito tabs keep no history or cache. This phone's Android System WebView is too old to keep their cookies separate, so update \"Android System WebView\" in the Play Store for full incognito.")
    }
    if (background) { t.title = Sites.display(t.url); updateBar() } else switchTo(t, load)
    return t
}

fun MainActivity.switchTo(t: Tab, load: Boolean = true) {
    val prev = cur
    if (prev != null && prev != t) prev.web?.let {
        content.removeView(it); it.onPause()
        if (Build.VERSION.SDK_INT >= 23) it.settings.offscreenPreRaster = false
    }
    if (findBar.visibility == android.view.View.VISIBLE) closeFind()
    cur = t
    t.lastUsed = System.currentTimeMillis()
    var w = t.web
    if (w == null) {
        w = createWeb(t)
        t.web = w
        if (load) {
            val st = t.state
            t.state = null
            applySite(t, w, Uri.parse(t.url).host ?: "")
            if (st == null || w.restoreState(st) == null) loadIn(t, t.url)
        }
    }
    if (w.parent == null) content.addView(w, 0, FrameLayout.LayoutParams(MATCH, MATCH))
    // speed: draw the visible tab a little beyond the screen for smoother scrolling
    if (Build.VERSION.SDK_INT >= 23) w.settings.offscreenPreRaster = true
    w.onResume()
    discardExtra()
    updateBar()
}

/** Keeps only a few tabs alive in memory; the others are frozen with their back history. */
fun MainActivity.discardExtra() {
    val max = Store.int("liveTabs", 3).coerceAtLeast(1)
    val live = tabs.filter { it.web != null && it != cur && !it.playing }.sortedBy { it.lastUsed }
    val extra = live.size - (max - 1)
    if (extra > 0) live.take(extra).forEach { discard(it) }
}

fun MainActivity.discard(t: Tab) {
    val w = t.web ?: return
    if (t == cur) return
    val b = Bundle()
    try { w.saveState(b); t.state = b } catch (_: Exception) {}
    t.url = w.url ?: t.url
    t.title = w.title ?: t.title
    content.removeView(w)
    t.startHandler = null
    w.destroy()
    t.web = null
}

fun MainActivity.closeTab(t: Tab) {
    val i = tabs.indexOf(t)
    if (i < 0) return
    if (!t.incognito && !t.url.startsWith(Home.URL)) {
        closed.add(0, t.url to t.title)
        while (closed.size > 25) closed.removeAt(closed.size - 1)
    }
    tabs.removeAt(i)
    t.web?.let { content.removeView(it); it.destroy() }
    t.web = null
    if (t.incognito && tabs.none { it.incognito }) endIncognito()
    if (cur == t) {
        cur = null
        val same = tabs.filter { it.incognito == t.incognito }
        val next = same.lastOrNull { tabs.indexOf(it) < i } ?: same.firstOrNull() ?: tabs.firstOrNull()
        if (next == null) newTab(Home.URL, false) else switchTo(next)
    }
    updateBar()
}

/** Last incognito tab closed: forget its cookies and storage. */
fun MainActivity.endIncognito() {
    if (!profilesOk()) return
    try {
        val p = ProfileStore.getInstance().getOrCreateProfile(INCOG)
        p.cookieManager.removeAllCookies(null)
        p.webStorage.deleteAllData()
    } catch (_: Exception) {}
    uiLater(1500) { try { if (tabs.none { it.incognito }) ProfileStore.getInstance().deleteProfile(INCOG) } catch (_: Exception) {} }
}

fun MainActivity.saveTabs() {
    val a = JSONArray()
    var curIx = 0
    for (t in tabs) {
        if (t.incognito) continue
        if (t == cur) curIx = a.length()
        a.put(JSONObject().put("u", t.web?.url ?: t.url).put("t", t.web?.title ?: t.title).put("g", t.group).put("l", t.lastUsed))
    }
    Store.setStr("tabs", a.toString())
    Store.setInt("curTab", curIx)
}

fun MainActivity.restoreTabs() {
    try {
        val a = JSONArray(Store.str("tabs", "[]"))
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val t = Tab(false)
            t.url = o.optString("u", Home.URL).ifEmpty { Home.URL }
            t.title = o.optString("t"); t.group = o.optString("g")
            t.lastUsed = o.optLong("l", System.currentTimeMillis())
            tabs.add(t)
        }
    } catch (_: Exception) {}
    if (tabs.isEmpty()) newTab(Home.URL, false)
    else switchTo(tabs[Store.int("curTab", 0).coerceIn(0, tabs.size - 1)])
}

// ------------------------------------------------------------ navigation rules

private fun isLocal(host: String) = host == "localhost" || host.endsWith(".local") || host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("127.")

fun MainActivity.handleNav(t: Tab, view: WebView, url: String, mainFrame: Boolean): Boolean {
    val uri = Uri.parse(url)
    val scheme = uri.scheme?.lowercase(Locale.US) ?: ""
    if (scheme !in setOf("http", "https", "about", "data", "blob", "file", "javascript")) { openExternal(url); return true }
    if (!mainFrame) return false
    val host = (uri.host ?: "").lowercase(Locale.US)
    if (host == Home.HOST) {
        val path = uri.path ?: ""
        when {
            path.startsWith("/search") -> { loadIn(t, Sites.toUrl(uri.getQueryParameter("q") ?: "")); return true }
            path.startsWith("/addfeed") -> {
                ask("Add a news feed", "Name | https://site.com/feed  (one per line)", Store.str("myFeeds"), true) { s ->
                    Store.setStr("myFeeds", s.trim())
                    loadIn(t, Home.URL + "discover?c=mine")
                }
                return true
            }
            path.startsWith("/allow") -> {
                val h = uri.getQueryParameter("host") ?: ""
                val back = uri.getQueryParameter("u") ?: ""
                if (h.isNotEmpty()) { Store.setStr("userAllow", (Store.str("userAllow") + "\n" + h).trim()); Blocker.loadUser(); Net.clearDnsCache() }
                if (back.startsWith("http")) loadIn(t, back)
                return true
            }
        }
        return false
    }
    val path = (uri.path ?: "").lowercase(Locale.US)
    if (path.endsWith(".user.js") || path.endsWith(".user.css")) { offerScript(url); return true }
    if (scheme == "http" && Store.bool("httpsOnly", true) && host !in httpAllowed && !isLocal(host)) {
        t.upgraded.add(host)
        loadIn(t, "https://" + url.substring(7))
        return true
    }
    if (Store.bool("debounce", true)) {
        val real = Sites.unwrap(url)
        if (real != null && real != url) { loadIn(t, real); return true }
    }
    if (Store.bool("family", false)) {
        val s = safeSearch(url)
        if (s != url) { loadIn(t, s); return true }
    }
    if (Store.bool("stripParams", true)) {
        val c = Sites.clean(url)
        if (c != url) { loadIn(t, c); return true }
    }
    if (applySite(t, view, host)) { loadIn(t, url); return true }
    return false
}

fun MainActivity.openExternal(url: String) {
    try {
        if (url.startsWith("intent:")) {
            val i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            i.addCategory(Intent.CATEGORY_BROWSABLE)
            i.component = null
            i.selector = null
            if (i.resolveActivity(packageManager) == null) {
                val fb = i.getStringExtra("browser_fallback_url")
                if (fb != null && (fb.startsWith("https://") || fb.startsWith("http://"))) cur?.let { loadIn(it, fb) }
                else toast("No app can open this link")
                return
            }
            confirm("Open app?", "This page wants to open another app.", "Open") { try { startActivity(i) } catch (_: Exception) { toast("Couldn't open it") } }
            return
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        if (url.startsWith("market:") || url.startsWith("tel:") || url.startsWith("mailto:") || url.startsWith("sms:") || url.startsWith("geo:") || url.startsWith("whatsapp:"))
            startActivity(i)
        else confirm("Open app?", "This link opens in another app:\n${url.take(80)}", "Open") { try { startActivity(i) } catch (_: Exception) { toast("No app can open this link") } }
    } catch (_: Exception) { toast("No app can open this link") }
}

private val EMPTY_BYTES = ByteArray(0)
private fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(EMPTY_BYTES))
private val FONT = Regex("\\.(woff2?|ttf|otf|eot)(\\?|$)")

private fun dnsBlockedPage(host: String, url: String): WebResourceResponse {
    val r = Net.resolver.name
    val html = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><body style='font:18px sans-serif;padding:24px;line-height:1.5'>" +
        "<h2 style='color:#0f766e'>&#x1F6E1; Site blocked</h2><p><b>${esc(host)}</b> was blocked by your private DNS (${esc(r)}). " +
        "It is on its list of ads, trackers or harmful sites &mdash; or the address doesn't exist.</p>" +
        "<p><a style='display:inline-block;background:#0f766e;color:#fff;padding:12px 18px;border-radius:12px;text-decoration:none' href='" +
        Home.URL + "allow?host=" + Uri.encode(host) + "&u=" + Uri.encode(url) + "'>Open anyway (always allow this site)</a></p></body>"
    return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(html.toByteArray()))
}

/** Called on a WebView thread for every request: the ad, tracker and DNS shield. */
fun MainActivity.intercept(t: Tab, url: String, main: Boolean): WebResourceResponse? {
    val uri = Uri.parse(url)
    val host = (uri.host ?: return null).lowercase(Locale.US)
    if (host == Home.HOST) return when (uri.path ?: "/") {
        "/" -> Home.response()
        "/discover" -> Discover.response(uri)
        else -> empty()
    }
    if (main) {
        t.pageHost = host
        t.shieldOn = Sites.shield(host)
        if (t.shieldOn && Store.bool("dnsShield", true) && Net.dnsBlocked(host)) return dnsBlockedPage(host, url)
        return null
    }
    if (!t.shieldOn) return null
    val lower = url.lowercase(Locale.US)
    if (Store.bool("saver", false) && Store.bool("saverFonts", true) && FONT.containsMatchIn(lower) && saverActive()) return empty()
    if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
    if (Blocker.blocks(lower, host, t.pageHost) || (Store.bool("dnsShield", true) && Net.dnsBlocked(host))) {
        t.blocked++
        synchronized(t.blockedHosts) {
            t.blockedHosts[host] = (t.blockedHosts[host] ?: 0) + 1
        }
        Home.blockedTotal.incrementAndGet()
        ui { if (t == cur) updateShield() }
        return empty()
    }
    return null
}

// ------------------------------------------------------------ WebView callbacks

class Bridge(private val a: MainActivity, private val t: Tab) {
    @JavascriptInterface
    fun segments(id: String) {
        if (!Store.bool("sponsor", true)) return
        bg {
            val j = YouTube.segments(id)
            ui { t.web?.evaluateJavascript("window.__yogiSeg&&__yogiSeg(" + jsStr(id) + "," + j + ")", null) }
        }
    }

    @JavascriptInterface
    fun media(playing: Boolean, video: Boolean) { ui { a.onMedia(t, playing, video) } }
}

class Client(private val a: MainActivity, private val t: Tab) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
        a.handleNav(t, view, request.url.toString(), request.isForMainFrame)

    @Deprecated("Deprecated in Java")
    override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = a.handleNav(t, view, url, true)

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
        try { a.intercept(t, request.url.toString(), request.isForMainFrame) } catch (_: Exception) { null }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        t.url = url
        t.loading = true
        t.blocked = 0
        synchronized(t.blockedHosts) { t.blockedHosts.clear() }
        t.reader = t.readerPending; t.readerPending = false
        t.loadStart = System.currentTimeMillis()
        if (t == a.cur) a.hideBanner()
        val host = Uri.parse(url).host ?: ""
        t.pageHost = host.lowercase(Locale.US)
        t.shieldOn = Sites.shield(host)
        if (favicon != null) t.icon = favicon
        if (!docStartOk()) view.evaluateJavascript(Scripts.startScript(), null)
        if (t == a.cur) a.updateBar()
    }

    override fun onPageCommitVisible(view: WebView, url: String) {
        siteCss(view, url)
    }

    private fun siteCss(view: WebView, url: String) {
        if (!t.shieldOn || !Store.bool("cosmetic", true)) return
        val host = Uri.parse(url).host ?: return
        val css = Blocker.siteCssFor(host.lowercase(Locale.US))
        if (css.isNotEmpty()) view.evaluateJavascript("window.__yogiCss&&__yogiCss(" + jsStr(css) + ",'yogi-site')", null)
    }

    override fun onPageFinished(view: WebView, url: String) {
        t.loading = false
        t.progress = 100
        val title = view.title ?: ""
        if (title.isNotEmpty() && !title.startsWith("http")) t.title = title
        if (!t.incognito && !t.reader && !url.startsWith(Home.URL)) Db.visit(url, t.title)
        if (Build.VERSION.SDK_INT < 23) siteCss(view, url)
        if (!t.reader) for (js in Scripts.endScripts(url)) view.evaluateJavascript(js, null)
        if (t.loadStart > 0) { t.loadMs = System.currentTimeMillis() - t.loadStart; t.loadStart = 0 }
        if (!t.reader && url.startsWith("http") && !url.startsWith(Home.URL)) { a.scamCheck(t, url); a.showNote(t, url); a.pageSettled(t, url) }
        if (t == a.cur) a.updateBar()
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        val u = request.url
        val host = u.host ?: return
        if (u.scheme == "https" && host in t.upgraded && host !in a.httpAllowed) {
            a.confirm("No secure version", "$host doesn't offer a secure (HTTPS) connection.\n\nOpen the insecure version? Others on your network could see what you do there.", "Open insecure") {
                a.httpAllowed.add(host)
                a.loadIn(t, "http://" + u.toString().removePrefix("https://"))
            }
        }
    }

    @SuppressLint("WebViewClientOnReceivedSslError")
    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        if (t == a.cur) a.toast("Blocked: this site's security certificate is not valid")
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        a.content.removeView(view)
        try { view.destroy() } catch (_: Exception) {}
        if (t.web == view) { t.web = null; t.startHandler = null }
        if (t == a.cur) { a.toast("The page crashed and was reloaded"); a.switchTo(t) }
        return true
    }
}

class Chrome(private val a: MainActivity, private val t: Tab) : WebChromeClient() {
    override fun onProgressChanged(view: WebView, newProgress: Int) {
        t.progress = newProgress
        if (t == a.cur) a.updateBar()
    }

    override fun onReceivedTitle(view: WebView, title: String?) {
        if (title.isNullOrEmpty()) return
        t.title = title
        if (!t.incognito && !t.reader) Db.setTitle(view.url ?: t.url, title)
    }

    override fun onReceivedIcon(view: WebView, icon: Bitmap?) { if (icon != null) t.icon = icon }

    override fun onShowCustomView(view: android.view.View, callback: CustomViewCallback) { a.showCustom(view, callback) }
    override fun onHideCustomView() { a.hideCustom() }

    override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        if (!isUserGesture && Store.bool("popups", true)) { a.toast("Pop-up blocked"); return false }
        val nt = a.newTab(null, t.incognito, background = false, load = false)
        val tr = resultMsg.obj as? WebView.WebViewTransport ?: return false
        tr.webView = nt.web
        resultMsg.sendToTarget()
        return true
    }

    override fun onCloseWindow(window: WebView) {
        a.tabs.firstOrNull { it.web == window }?.let { a.closeTab(it) }
    }

    override fun onPermissionRequest(request: PermissionRequest) { a.askWebPermission(request) }

    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) { a.askLocation(origin, callback) }

    override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<android.net.Uri>>, params: FileChooserParams): Boolean {
        a.fileCb?.onReceiveValue(null)
        a.fileCb = cb
        return try { a.startActivityForResult(params.createIntent(), MainActivity.REQ_FILE); true } catch (_: Exception) { a.fileCb = null; false }
    }
}

// ------------------------------------------------------------ long-press on links and images

fun MainActivity.longPress(t: Tab, w: WebView): Boolean {
    val h = w.hitTestResult
    when (h.type) {
        WebView.HitTestResult.SRC_ANCHOR_TYPE -> linkMenu(t, h.extra ?: return false, null)
        WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
            val msg = Handler(Looper.getMainLooper()).obtainMessage()
            w.requestFocusNodeHref(msg)
            val link = msg.data.getString("url")
            linkMenu(t, link ?: h.extra ?: return false, h.extra)
        }
        WebView.HitTestResult.IMAGE_TYPE -> linkMenu(t, null, h.extra ?: return false)
        else -> return false
    }
    return true
}

private fun MainActivity.linkMenu(t: Tab, link: String?, img: String?) {
    val items = ArrayList<Pair<String, () -> Unit>>()
    if (link != null) {
        items.add("Open in new tab" to { newTab(link, t.incognito); Unit })
        items.add("Open in background tab" to { newTab(link, t.incognito, background = true); toast("Opened in background") })
        if (!t.incognito) items.add("Open in incognito tab" to { newTab(link, true); Unit })
        items.add("Where does it go? (Link X-ray)" to { linkXray(link) })
        items.add("Copy link" to { copy(Sites.clean(link)) })
        items.add("Share link" to { shareText(Sites.clean(link)) })
        items.add("Bookmark link" to { Db.addBookmark(link, link); toast("Bookmarked") })
    }
    if (img != null && (img.startsWith("http://") || img.startsWith("https://"))) {
        items.add("Open image" to { newTab(img, t.incognito); Unit })
        items.add("Download image" to { download(t, img, mobileUa, "", "image/*", 0) })
        items.add("Copy image address" to { copy(img) })
    }
    if (items.isEmpty()) return
    choose((link ?: img ?: "").take(90), items.map { it.first }) { items[it].second() }
}

package com.yogi.browser

import android.Manifest
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
fun dayKey(ms: Long = System.currentTimeMillis()): String = synchronized(dayFmt) { dayFmt.format(Date(ms)) }

// ------------------------------------------------------------ banner (a strip above the bottom bar)

fun MainActivity.banner(text: String, color: Int, vararg actions: Pair<String, () -> Any?>) {
    bannerBox.removeAllViews()
    val r = hbox().apply { setBackgroundColor(color); setPadding(dp(14), dp(8), dp(6), dp(8)) }
    r.addView(label(text, 15f, Color.WHITE, true).apply { maxLines = 4 }.lin(0, WRAP, 1f))
    for ((s, f) in actions) r.addView(label(s, 15f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        background = rounded(0x33FFFFFF, dpf(16f))
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { f() }
    }.lin(WRAP, WRAP, l = dp(6)))
    r.addView(label("✕", 18f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; setPadding(dp(10), dp(6), dp(10), dp(6)); setOnClickListener { hideBanner() }
    })
    bannerBox.addView(r)
}

fun MainActivity.hideBanner() { if (::bannerBox.isInitialized) bannerBox.removeAllViews() }

// ------------------------------------------------------------ read aloud

object Speaker : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: List<String>? = null
    private var lang: Locale? = null
    @Volatile var speaking = false
    var finished: (() -> Unit)? = null

    fun speak(ctx: Context, chunks: List<String>, locale: Locale?) {
        lang = locale
        val t = tts
        if (t == null) { pending = chunks; tts = TextToSpeech(ctx.applicationContext, this) }
        else if (ready) go(chunks) else pending = chunks
    }

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (!ready) { pending = null; ui { finished?.invoke() }; return }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (utteranceId == "last") { speaking = false; ui { finished?.invoke() } } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { speaking = false }
        })
        pending?.let { go(it) }
        pending = null
    }

    private fun go(chunks: List<String>) {
        val t = tts ?: return
        lang?.let { l -> try { if (t.isLanguageAvailable(l) >= TextToSpeech.LANG_AVAILABLE) t.language = l } catch (_: Exception) {} }
        rate()
        speaking = true
        chunks.forEachIndexed { i, c ->
            t.speak(c, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == chunks.size - 1) "last" else "u$i")
        }
    }

    fun rate() { tts?.setSpeechRate(Store.int("ttsRate", 100) / 100f) }
    fun stop() { tts?.stop(); speaking = false }

    /** Splits text into sentence-sized pieces the speech engine accepts. */
    fun chunk(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (s in text.split(Regex("(?<=[.!?।])\\s+|\\n+"))) {
            if (sb.length + s.length > 1500) { out.add(sb.toString()); sb.setLength(0) }
            sb.append(s.take(3000)).append(' ')
        }
        if (sb.isNotBlank()) out.add(sb.toString())
        return out
    }
}

/** Gets the article's text (falls back to all visible text). */
fun MainActivity.pageText(done: (String, String) -> Unit) {
    val w = web ?: return
    w.evaluateJavascript(Scripts.READER_JS) { res ->
        val s = try { JSONTokener(res).nextValue() as? String } catch (_: Exception) { null }
        var text = ""
        var title = cur?.title ?: ""
        if (s != null) try {
            val o = JSONObject(s)
            title = o.optString("title", title)
            val b = o.getJSONArray("blocks")
            val sb = StringBuilder()
            for (i in 0 until b.length()) { val x = b.getJSONObject(i); if (x.optString("t") != "i") sb.append(x.optString("v")).append("\n\n") }
            text = sb.toString().trim()
        } catch (_: Exception) {}
        if (text.length > 200) { done(title, text); return@evaluateJavascript }
        w.evaluateJavascript("(document.body&&document.body.innerText)||''") { r2 ->
            val all = try { JSONTokener(r2).nextValue() as? String ?: "" } catch (_: Exception) { "" }
            done(title, all.trim())
        }
    }
}

fun MainActivity.readAloud() {
    if (Speaker.speaking) { Speaker.stop(); hideBanner(); return }
    val w = web ?: return
    if (!isSitePage()) { toast("Open an article first"); return }
    w.evaluateJavascript("document.documentElement.lang||''") { l ->
        val lang = try { JSONTokener(l).nextValue() as? String ?: "" } catch (_: Exception) { "" }
        pageText { title, text ->
            if (text.isBlank()) { toast("No text to read on this page"); return@pageText }
            Speaker.finished = { hideBanner() }
            Speaker.speak(this, Speaker.chunk(title + ".\n" + text), if (lang.isNotEmpty()) Locale.forLanguageTag(lang) else null)
            readBanner()
        }
    }
}

private fun MainActivity.readBanner() {
    banner("🔊 Reading aloud · " + Store.int("ttsRate", 100) + "%", C.ACCENT,
        "Slower" to { Store.setInt("ttsRate", (Store.int("ttsRate", 100) - 15).coerceAtLeast(40)); Speaker.rate(); readBanner() },
        "Faster" to { Store.setInt("ttsRate", (Store.int("ttsRate", 100) + 15).coerceAtMost(250)); Speaker.rate(); readBanner() },
        "Stop" to { Speaker.stop(); hideBanner() })
}

fun MainActivity.copyPageText() {
    pageText { title, text -> if (text.isBlank()) toast("No text on this page") else copy(title + "\n\n" + text + "\n\n" + (cur?.url ?: "")) }
}

// ------------------------------------------------------------ auto-scroll

private fun autoJs(speed: Int) = "(function(){if(window.__yogiAS)clearInterval(window.__yogiAS);window.__yogiAS=0;if($speed<=0)return;" +
    "window.__yogiAS=setInterval(function(){window.scrollBy(0,$speed);if(window.innerHeight+window.scrollY>=document.documentElement.scrollHeight-2){clearInterval(window.__yogiAS);window.__yogiAS=0}},50)})()"

fun MainActivity.autoScroll(start: Boolean = true) {
    val sp = Store.int("autoSpeed", 2)
    web?.evaluateJavascript(autoJs(if (start) sp else 0), null)
    if (!start) { hideBanner(); return }
    banner("📜 Auto-scroll · speed $sp", C.ACCENT,
        "−" to { Store.setInt("autoSpeed", (sp - 1).coerceAtLeast(1)); autoScroll() },
        "+" to { Store.setInt("autoSpeed", (sp + 1).coerceAtMost(12)); autoScroll() },
        "Stop" to { autoScroll(false) })
}

// ------------------------------------------------------------ link X-ray and scam guard

private val brands = listOf(
    "paypal", "apple", "icloud", "google", "gmail", "microsoft", "outlook", "office365", "facebook", "instagram", "whatsapp",
    "amazon", "netflix", "binance", "coinbase", "esewa", "khalti", "imepay", "fonepay", "nabilbank", "nicasia", "nepalbank",
    "globalime", "himalayanbank", "everestbank", "onlinesbi", "hdfcbank", "icicibank", "paytm", "phonepe", "linkedin", "telegram"
)

private fun isLocalHost(h: String) = h == "localhost" || h.startsWith("192.168.") || h.startsWith("10.") || h.startsWith("127.") || h.endsWith(".local")

/** A reason this address looks like a fake, or null. */
fun scamReason(host0: String): String? {
    val h = host0.lowercase(Locale.US)
    if (h.isEmpty() || isLocalHost(h)) return null
    if (h.split('.').any { it.startsWith("xn--") }) return "This address uses look-alike letters from another alphabet."
    val site = Blocker.site(h)
    val name = site.substringBefore('.')
    for (b in brands) if (h.contains(b) && !name.contains(b)) return "The address mentions \"$b\", but the real site is $site."
    if (Regex("^[0-9]+(\\.[0-9]+){3}$").matches(h)) return "This site has only a number address, no name."
    return null
}

/** After a page loads: warns if it asks for passwords or card numbers while looking fake or insecure. */
fun MainActivity.scamCheck(t: Tab, url: String) {
    if (!Store.bool("scamGuard", true) || t != cur) return
    val u = Uri.parse(url)
    val host = u.host ?: return
    val js = "!!document.querySelector('input[type=password],input[autocomplete^=cc-],input[autocomplete=one-time-code],input[name*=card i],input[name*=otp i],input[name*=pin i]')"
    t.web?.evaluateJavascript(js) { r ->
        val form = r == "true"
        val reason = scamReason(host)
        val msg = when {
            reason != null && form -> "⚠ Careful: $reason Don't type passwords, PINs or card numbers here."
            u.scheme == "http" && form -> "⚠ This page asks for private details over an insecure connection. Don't type passwords or card numbers."
            reason != null && reason.contains("look-alike") -> "⚠ $reason Check the address carefully."
            else -> null
        }
        if (msg != null && t == cur) banner(msg, C.RED, "Leave" to { hideBanner(); if (t.web?.canGoBack() == true) t.web?.goBack() else loadIn(t, Home.URL) })
    }
}

fun MainActivity.linkXray(url: String) {
    toast("Checking where this link goes…")
    bg {
        val chain = ArrayList<String>()
        var u = url
        var err: String? = null
        val c = Net.http().newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(12, TimeUnit.SECONDS).build()
        try {
            for (i in 0 until 8) {
                chain.add(u)
                var next: String? = null
                c.newCall(Request.Builder().url(u).build()).execute().use { r ->
                    if (r.isRedirect) r.header("Location")?.let { loc -> next = r.request.url.resolve(loc)?.toString() }
                }
                u = next ?: break
            }
        } catch (e: Exception) { err = e.message }
        val host = Uri.parse(u).host?.lowercase(Locale.US) ?: ""
        val warn = ArrayList<String>()
        scamReason(host)?.let { warn.add("⚠ $it") }
        if (Blocker.blocks(u.lowercase(Locale.US), host, "")) warn.add("⚠ It's on the ad / tracker block list.")
        if (Net.dnsBlocked(host)) warn.add("⚠ Your private DNS (" + Net.resolver.name + ") blocks it.")
        if (u.startsWith("http://")) warn.add("⚠ It isn't a secure (HTTPS) address.")
        if (u.lowercase(Locale.US).substringBefore('?').endsWith(".apk")) warn.add("⚠ It downloads an Android app file (APK).")
        val path = chain.map { Uri.parse(it).host ?: it }.distinct().joinToString("\n  → ")
        val msg = "Final site:\n" + host + "\n\nRoute:\n  " + path + "\n\n" +
            (if (warn.isEmpty()) "✓ No warnings found." else warn.joinToString("\n")) +
            (if (err != null) "\n\n(Couldn't finish checking: " + err + ")" else "") +
            "\n\nNote: pages that redirect with scripts can't be followed."
        val finalUrl = Sites.clean(u)
        ui {
            AlertDialog.Builder(this).setTitle("Link X-ray").setMessage(msg)
                .setPositiveButton("Open") { _, _ -> newTab(finalUrl, cur?.incognito == true) }
                .setNeutralButton("Copy link") { _, _ -> copy(finalUrl) }
                .setNegativeButton("Close", null).show()
        }
    }
}

// ------------------------------------------------------------ screen time and limits

private val limitWarned = HashMap<String, Long>()

fun MainActivity.startTicker() {
    val h = Handler(Looper.getMainLooper())
    val r = object : Runnable { override fun run() { tick(); h.postDelayed(this, 15_000) } }
    h.postDelayed(r, 15_000)
    // forget screen-time days older than 30 days
    bg {
        val cut = dayKey(System.currentTimeMillis() - 31L * 86_400_000)
        val ed = Store.prefs().edit()
        for (k in Store.prefs().all.keys) if (k.startsWith("time_") && k.substring(5) < cut) ed.remove(k)
        ed.apply()
    }
}

private fun MainActivity.tick() {
    updateWarm()
    val t = cur ?: return
    if (!appVisible || t.incognito || !isSitePage()) return
    val host = Sites.key(t.pageHost)
    val key = "time_" + dayKey()
    val o = Store.obj(key)
    val secs = o.optLong(host) + 15
    o.put(host, secs)
    Store.setObj(key, o)
    val lim = Store.obj("limits").optInt(host, 0)
    if (lim > 0 && secs >= lim * 60L && System.currentTimeMillis() - (limitWarned[host] ?: 0) > 10 * 60_000) {
        limitWarned[host] = System.currentTimeMillis()
        banner("⏰ " + secs / 60 + " min on " + host + " today (your limit: " + lim + " min)", C.ORANGE,
            "Close tab" to { hideBanner(); closeTab(t) })
    }
}

fun screenTime(days: Int): List<Pair<String, Long>> {
    val sum = HashMap<String, Long>()
    for (d in 0 until days) {
        val o = Store.obj("time_" + dayKey(System.currentTimeMillis() - d * 86_400_000L))
        for (k in o.keys()) sum[k] = (sum[k] ?: 0) + o.optLong(k)
    }
    return sum.entries.sortedByDescending { it.value }.map { it.key to it.value }
}

fun mins(secs: Long): String = if (secs < 3600) "${secs / 60} min" else "${secs / 3600} h ${(secs % 3600) / 60} min"

// ------------------------------------------------------------ page notes

fun noteKey(url: String): String { val u = Uri.parse(url); return Sites.key(u.host ?: "") + (u.path ?: "").trimEnd('/') }

fun MainActivity.showNote(t: Tab, url: String) {
    val n = Store.obj("notes").optJSONObject(noteKey(url)) ?: return
    if (t == cur) banner("📝 " + n.optString("text"), C.PURPLE, "Edit" to { editNote() })
}

fun MainActivity.editNote() {
    val t = cur ?: return
    if (!isSitePage()) { toast("Open a website first"); return }
    val k = noteKey(t.url)
    val all = Store.obj("notes")
    val old = all.optJSONObject(k)?.optString("text") ?: ""
    ask("Note for this page", "Only you can see it. It shows when you come back.", old, true) { s ->
        if (s.isBlank()) all.remove(k) else all.put(k, JSONObject().put("text", s.trim()).put("title", t.title).put("url", t.url).put("t", System.currentTimeMillis()))
        Store.setObj("notes", all)
        if (s.isBlank()) { hideBanner(); toast("Note removed") } else showNote(t, t.url)
    }
}

// ------------------------------------------------------------ watched pages

private fun visibleText(html: String): String =
    html.replace(Regex("(?is)<(script|style|noscript|svg|head|template)[^>]*>.*?</\\1>"), " ")
        .replace(Regex("<[^>]*>"), " ").replace(Regex("&[a-z#0-9]+;"), " ").replace(Regex("\\s+"), " ").trim()

fun MainActivity.watchPage() {
    val t = cur ?: return
    if (!isSitePage()) { toast("Open a website first"); return }
    ask("Watch this page", "Optional: a word or price to look for, e.g. In stock", "") { find ->
        val all = Store.obj("watch")
        all.put(t.url, JSONObject().put("title", t.title).put("find", find.trim()).put("changed", false).put("checked", 0))
        Store.setObj("watch", all)
        toast("Watching. Yogi checks it each time you open the app.")
        checkWatchedPages(true, onlyNew = true)
    }
}

/** Checks watched pages (at most every 3 hours unless [force]). */
fun MainActivity.checkWatchedPages(force: Boolean, onlyNew: Boolean = false) {
    if (!force && System.currentTimeMillis() - Store.long("watchChecked", 0) < 3 * 3600_000L) return
    val all = Store.obj("watch")
    if (all.length() == 0) return
    Store.setLong("watchChecked", System.currentTimeMillis())
    bg {
        var changed = 0
        for (url in all.keys().asSequence().toList()) {
            val o = all.optJSONObject(url) ?: continue
            if (onlyNew && o.optLong("checked") > 0) continue
            val text = try { visibleText(Net.get(url)) } catch (_: Exception) { continue }
            val find = o.optString("find")
            val first = o.optLong("checked") == 0L
            if (find.isNotEmpty()) {
                val present = text.contains(find, ignoreCase = true)
                if (!first && present != o.optBoolean("present")) { o.put("changed", true); o.put("what", if (present) "\"$find\" appeared" else "\"$find\" disappeared"); changed++ }
                o.put("present", present)
            } else {
                val h = text.hashCode()
                if (!first && h != o.optInt("hash")) { o.put("changed", true); o.put("what", "The page text changed"); changed++ }
                o.put("hash", h)
            }
            o.put("checked", System.currentTimeMillis())
        }
        Store.setObj("watch", all)
        if (changed > 0) ui { banner("🔔 $changed watched page" + (if (changed > 1) "s" else "") + " changed", C.ACCENT, "Show" to { hideBanner(); watchPanel() }) }
    }
}

// ------------------------------------------------------------ sessions, tab tidying, duplicates

fun MainActivity.saveSession(name: String) {
    val a = JSONArray()
    for (t in tabs) if (!t.incognito && !t.url.startsWith(Home.URL)) a.put(JSONObject().put("u", t.web?.url ?: t.url).put("t", t.title).put("g", t.group))
    if (a.length() == 0) { toast("No open websites to save"); return }
    val all = Store.obj("sessions")
    all.put(name, JSONObject().put("tabs", a).put("t", System.currentTimeMillis()))
    Store.setObj("sessions", all)
    toast("Saved " + a.length() + " tabs as \"" + name + "\"")
}

fun MainActivity.openSession(name: String) {
    val a = Store.obj("sessions").optJSONObject(name)?.optJSONArray("tabs") ?: return
    for (i in 0 until a.length()) {
        val o = a.getJSONObject(i)
        val t = newTab(o.optString("u"), false, background = true)
        t.title = o.optString("t"); t.group = o.optString("g")
    }
    toast("Opened " + a.length() + " tabs")
}

fun MainActivity.autoCloseOldTabs() {
    val days = Store.int("autoClose", 0)
    if (days <= 0) return
    val cut = System.currentTimeMillis() - days * 86_400_000L
    val old = tabs.filter { !it.incognito && it != cur && it.lastUsed < cut }
    for (t in old) closeTab(t)
    if (old.isNotEmpty()) uiLater(1200) { toast("Closed " + old.size + " tabs you hadn't used for $days days") }
}

fun sameUrl(a: String, b: String): Boolean = a.trimEnd('/').removePrefix("http://").removePrefix("https://") == b.trimEnd('/').removePrefix("http://").removePrefix("https://")

// ------------------------------------------------------------ family mode

/** Adds the "safe search" switch to search addresses when Family mode is on. */
fun safeSearch(url: String): String {
    val u = Uri.parse(url)
    val h = u.host ?: return url
    val q = u.query ?: return url
    fun add(k: String, v: String) = if (u.getQueryParameter(k) == v) url else u.buildUpon().appendQueryParameter(k, v).build().toString()
    return when {
        h.contains("google.") && u.path?.startsWith("/search") == true && q.contains("q=") -> add("safe", "active")
        h.endsWith("bing.com") && u.path?.startsWith("/search") == true -> add("adlt", "strict")
        h.endsWith("duckduckgo.com") && q.contains("q=") -> add("kp", "1")
        h.endsWith("search.yahoo.com") -> add("vm", "r")
        else -> url
    }
}

fun MainActivity.setFamily(on: Boolean) {
    Store.setBool("family", on)
    if (on) { Store.setInt("dnsBeforeFamily", Store.int("dns", 0)); Store.setInt("dns", 4); Store.setBool("dnsShield", true) }
    else Store.setInt("dns", Store.int("dnsBeforeFamily", 0))
    Net.clearDnsCache()
}

// ------------------------------------------------------------ screenshot, clipboard, warm screen

fun MainActivity.screenshot() {
    val w = web ?: return
    if (w.width == 0 || w.height == 0) return
    val bmp = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
    w.draw(Canvas(bmp))
    val save = {
        @Suppress("DEPRECATION")
        val uri = try { MediaStore.Images.Media.insertImage(contentResolver, bmp, "Yogi " + dateTime(System.currentTimeMillis()), cur?.url ?: "") } catch (_: Exception) { null }
        if (uri == null) toast("Couldn't save the screenshot")
        else banner("📸 Screenshot saved to your photos", C.ACCENT, "Share" to {
            hideBanner()
            try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, Uri.parse(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) }
            catch (_: Exception) { toast("No app to share with") }
        })
    }
    if (Build.VERSION.SDK_INT in 23..28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
        pendingDownload = save
        requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), MainActivity.REQ_PERM_STORAGE)
    } else save()
}

fun MainActivity.copiedLink(): String? = try {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val s = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim() ?: ""
    Regex("^https?://\\S+$").find(s)?.value
} catch (_: Exception) { null }

/** Warm screen: an amber layer that is kinder to the eyes at night (always, or 9 pm–6 am). */
fun MainActivity.updateWarm() {
    if (!::warmView.isInitialized) return
    val mode = Store.int("warm", 0)
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val on = mode == 1 || (mode == 2 && (hour >= 21 || hour < 6))
    warmView.visibility = if (on) View.VISIBLE else View.GONE
}

fun MainActivity.isSitePage(): Boolean { val u = cur?.url ?: ""; return u.startsWith("http") && !u.startsWith(Home.URL) }

/** Privacy grade for the page as it would be without Yogi's shields. */
fun privacyGrade(t: Tab): String {
    val n = synchronized(t.blockedHosts) { t.blockedHosts.size }
    var g = when { n == 0 -> 0; n <= 3 -> 1; n <= 8 -> 2; n <= 15 -> 3; else -> 4 }
    if (t.url.startsWith("http://")) g = minOf(4, g + 1)
    return listOf("A", "B", "C", "D", "F")[g]
}

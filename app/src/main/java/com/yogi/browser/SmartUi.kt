package com.yogi.browser

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONTokener
import java.util.Locale

/** Master switch for the smart features (like Firefox's single "turn AI off" switch). */
val smartOn: Boolean get() = Store.bool("smart", true)

// ------------------------------------------------------------ quick summary

fun MainActivity.summaryPanel() {
    if (!isSitePage()) { toast("Open an article first"); return }
    toast("Summarizing on your phone…")
    pageText { title, text ->
        if (text.length < 300) { toast("Not enough text on this page to summarize"); return@pageText }
        bg {
            val s = Ai.summarize(title, text)
            ui { showSummary(title, text, s) }
        }
    }
}

private fun MainActivity.showSummary(title: String, text: String, s: Ai.Summary): Unit = panel("Quick summary") { b ->
    val c = card()
    c.addView(label(title, 19f, C.TEXT, true))
    c.addView(label("⏱ " + s.minutes + " min read · " + String.format(Locale.US, "%,d", s.words) + " words · " + s.level, 15f, C.SUB).lin(t = dp(4)))
    b.addView(c)
    b.addView(section("Key points"))
    if (s.points.isEmpty()) b.addView(label("This page has no clear sentences to pick from.", 15f, C.SUB).lin(l = dp(16)))
    for (p in s.points) {
        val k = card()
        k.addView(label("• $p", 17f, C.TEXT))
        k.setOnClickListener { closePanel(); findOnPage(p) }
        b.addView(k)
    }
    b.addView(label("Picked on your phone from the page's own sentences (TextRank). Nothing is uploaded. Tap a point to find it on the page.", 13f, C.SUB).lin(l = dp(16), r = dp(16), t = dp(4)))
    b.addView(buttons(
        "🔊 Listen" to { Speaker.finished = { hideBanner() }; Speaker.speak(this, Speaker.chunk(s.points.joinToString("\n")), null); closePanel() },
        "🖍 Highlight" to { closePanel(); skim(s.points) },
        "📋 Copy" to { copy(title + "\n\n" + s.points.joinToString("\n") { "• $it" } + "\n\n" + (cur?.url ?: "")) }
    ).lin(l = dp(12), r = dp(12), t = dp(10)))
    b.addView(buttons(
        "❓ Ask this page" to { askPanel(text) },
        "🤖 Ask my AI app" to { askAiApp(title, text) }
    ).lin(l = dp(12), r = dp(12), t = dp(6)))
}

/** Jumps to a sentence on the page using the first few words. */
fun MainActivity.findOnPage(sentence: String) {
    val q = sentence.split(Regex("\\s+")).take(6).joinToString(" ").trimEnd(',', ';', ':')
    web?.findAllAsync(q)
    findBar.visibility = android.view.View.VISIBLE
    findField.setText(q)
}

/** Skim mode: marks the paragraphs that hold the key sentences, right on the page. */
fun MainActivity.skim(points: List<String>) {
    val keys = JSONArray(points.map { it.take(60) })
    web?.evaluateJavascript("(function(k){var n=0;document.querySelectorAll('p,li,blockquote').forEach(function(p){var t=p.innerText||'';" +
        "for(var i=0;i<k.length;i++)if(t.indexOf(k[i])>=0){p.style.setProperty('background','rgba(250,204,21,.35)','important');p.style.setProperty('border-radius','6px','important');" +
        "if(!n)p.scrollIntoView({behavior:'smooth',block:'center'});n++;break}});return n})($keys)") { r ->
        toast(if (r == "0") "Couldn't mark them on this page" else "Key parts highlighted in yellow")
    }
}

// ------------------------------------------------------------ ask this page

fun MainActivity.askPanel(text0: String? = null) {
    if (!isSitePage()) { toast("Open a page first"); return }
    if (text0 == null) { pageText { _, t -> askPanel(t) }; return }
    panel("Ask this page") { b ->
        note(b, "Type a question. Yogi finds the parts of this page that answer it, on your phone, without sending anything anywhere.")
        val f = field("e.g. When does it start? How much does it cost?")
        f.imeOptions = EditorInfo.IME_ACTION_SEARCH
        b.addView(f.lin(l = dp(16), r = dp(16), t = dp(6)))
        val res = vbox()
        fun run() {
            res.removeAllViews()
            val ans = Ai.ask(f.text.toString(), text0)
            if (ans.isEmpty()) res.addView(label("No part of the page matches those words. Try other words.", 15f, C.SUB).lin(l = dp(16), t = dp(10)))
            ans.forEachIndexed { i, a ->
                val c = card(if (i == 0) C.CARD2 else C.CARD)
                c.addView(label(if (i == 0) "Best match" else "Also relevant", 13f, C.ACCENT, true))
                c.addView(label(a, 17f, C.TEXT))
                c.setOnClickListener { closePanel(); findOnPage(a) }
                res.addView(c)
            }
            hideKeyboard()
        }
        f.setOnEditorActionListener { _, _, _ -> run(); true }
        b.addView(button("Find answer") { run() }.lin(l = dp(16), r = dp(16), t = dp(8)))
        b.addView(res)
    }
}

private fun MainActivity.note(b: LinearLayout, s: String) { val c = card(C.CARD2); c.addView(label(s, 15f, C.TEXT)); b.addView(c) }

/** Hands the page to the AI assistant app you choose (your decision, nothing automatic). */
fun MainActivity.askAiApp(title: String, text: String) {
    val body = "Please summarize and explain this web page simply.\n\n" + title + "\n" + (cur?.url ?: "") + "\n\n" + text.take(6000)
    try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), "Send to your AI app")) }
    catch (_: Exception) { toast("No app to share with") }
}

// ------------------------------------------------------------ tidy tabs

fun MainActivity.tidyTabs() {
    val loose = tabs.filter { !it.incognito && it.group.isEmpty() && !it.url.startsWith(Home.URL) }
    var n = 0
    // same site twice or more -> a group named after the site
    for ((site, list) in loose.groupBy { Blocker.site(Sites.key(android.net.Uri.parse(it.url).host ?: "")) }) {
        if (list.size < 2 || site.isEmpty()) continue
        val name = site.substringBefore('.').replaceFirstChar { it.titlecase(Locale.getDefault()) }
        for (t in list) { t.group = name; n++ }
    }
    // the rest by topic
    for (t in loose) if (t.group.isEmpty()) Ai.topicOf(t.url, t.title)?.let { t.group = it; n++ }
    val groups = tabs.filter { !it.incognito && it.group.isNotEmpty() }.map { it.group }.distinct().size
    toast(if (n == 0) "Nothing to tidy" else "Put $n tabs into $groups groups")
}

// ------------------------------------------------------------ voice commands

fun MainActivity.voiceCommand(said: String) {
    if (!Store.bool("voiceCmd", true)) { go(said); return }
    when (val c = Ai.command(said)) {
        is Ai.Cmd.Open -> {
            val hit = Db.bookmarks(c.what).firstOrNull() ?: Db.history(c.what, 1).firstOrNull()
            go(hit?.url ?: if (c.what.contains('.')) c.what.replace(" ", "") else c.what)
        }
        is Ai.Cmd.Search -> go(c.q)
        is Ai.Cmd.Do -> when (c.action) {
            "back" -> goBack(); "forward" -> web?.goForward(); "reload" -> web?.reload()
            "newtab" -> newTab(Home.URL, false); "close" -> cur?.let { closeTab(it) }
            "read" -> readAloud(); "stop" -> { Speaker.stop(); autoScroll(false) }
            "summary" -> summaryPanel(); "down" -> web?.pageDown(false); "up" -> web?.pageUp(false); "top" -> web?.pageUp(true)
            "bigger", "smaller" -> {
                val sizes = listOf(80, 90, 100, 115, 130, 150, 175, 200)
                val i = sizes.indexOfFirst { it >= Store.int("zoom", 100) }.coerceAtLeast(0)
                val z = sizes[(i + if (c.action == "bigger") 1 else -1).coerceIn(0, sizes.size - 1)]
                Store.setInt("zoom", z); applyAllSettings(); toast("Text size $z%")
            }
            "night" -> { Store.setBool("night", !C.night); rebuildUi() }
            "bookmark" -> cur?.let { if (isSitePage()) { Db.addBookmark(it.url, it.title); toast("Bookmarked") } }
            "news" -> cur?.let { loadIn(it, Home.URL + "discover") }
            "share" -> cur?.let { shareText(Sites.clean(it.url), it.title) }
            "reader" -> readerMode(); "home" -> cur?.let { loadIn(it, Home.URL) }; "translate" -> translatePage()
        }
    }
}

// ------------------------------------------------------------ after a page loads

private val translateOffered = HashSet<String>()

/** Runs a moment after each page finishes: remembers its text for search, and offers Reader / Translate when helpful. */
fun MainActivity.pageSettled(t: Tab, url: String) {
    if (!smartOn) return
    uiLater(1500) {
        val w = t.web ?: return@uiLater
        if (w.url != url) return@uiLater
        val js = "(function(){var b=document.body;if(!b)return null;var ps=document.querySelectorAll('article p, main p, p').length;" +
            "return JSON.stringify({lang:(document.documentElement.lang||'').toLowerCase(),ps:ps,text:(b.innerText||'').slice(0,20000)})})()"
        w.evaluateJavascript(js) { r ->
            val s = try { JSONTokener(r).nextValue() as? String } catch (_: Exception) { null } ?: return@evaluateJavascript
            val o = try { org.json.JSONObject(s) } catch (_: Exception) { return@evaluateJavascript }
            val text = o.optString("text")
            if (!t.incognito && Store.bool("remember", true) && text.length > 200) bg { Db.indexPage(url, t.title, text) }
            if (t != cur || bannerBox.childCount > 0) return@evaluateJavascript
            val lang = o.optString("lang").substringBefore('-')
            val mine = Locale.getDefault().language
            val host = Sites.key(t.pageHost)
            if (Store.bool("offerTranslate", true) && lang.length == 2 && lang != mine && host !in translateOffered && !(lang == "en" && Store.str("trLang", mine) == "en")) {
                translateOffered.add(host)
                val name = Locale(lang).getDisplayLanguage(Locale.getDefault()).ifEmpty { lang }
                banner("🌐 This page is in $name", C.ACCENT, "Translate" to { hideBanner(); translatePage() })
                uiLater(9000) { if (t == cur) hideBanner() }
            } else if (Store.bool("articleHint", true) && o.optInt("ps") >= 8 && text.length > 2500 && !t.reader) {
                val min = maxOf(1, text.split(Regex("\\s+")).size / 200)
                banner("📖 Article · $min min read", C.ACCENT, "Summary" to { hideBanner(); summaryPanel() }, "Reader" to { hideBanner(); readerMode() })
                uiLater(8000) { if (t == cur) hideBanner() }
            }
        }
    }
}

// ------------------------------------------------------------ search inside pages you read

fun MainActivity.searchPagesPanel(): Unit = panel("Search what I've read") { b ->
    note(b, "Find a page by any words that were on it, not just its title. The text is kept only on this phone (never for incognito tabs) and is erased with your history.")
    val f = field("e.g. pension rules, momo recipe, exam date")
    b.addView(f.lin(l = dp(16), r = dp(16), t = dp(6)))
    val res = vbox()
    b.addView(res)
    fun run() {
        res.removeAllViews()
        val hits = Db.searchPages(f.text.toString())
        if (hits.isEmpty()) res.addView(label("No pages found", 15f, C.SUB).lin(l = dp(16), t = dp(10)))
        for ((u, title, snip) in hits) res.addView(row(title.ifEmpty { u }, snip.replace("\n", " ")) { closePanel(); newTab(u, false) }.apply {
            (getChildAt(1) as? android.widget.TextView)?.maxLines = 3
        }.lin(l = dp(12), r = dp(12)))
        hideKeyboard()
    }
    f.imeOptions = EditorInfo.IME_ACTION_SEARCH
    f.setOnEditorActionListener { _, _, _ -> run(); true }
    b.addView(button("Search") { run() }.lin(l = dp(16), r = dp(16), t = dp(8)))
}

// ------------------------------------------------------------ speed: warm-ups

/** At start: checks your most-visited sites with the DNS shield in advance and fetches today's brief on Wi-Fi. */
fun MainActivity.warmUp() {
    bg {
        val hosts = (Db.dial() + Db.history("", 40)).mapNotNull { android.net.Uri.parse(it.url).host }.distinct().take(16)
        if (Store.bool("dnsShield", true)) for (h in hosts) Net.dnsBlocked(h)
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (smartOn && Store.bool("brief", true) && !cm.isActiveNetworkMetered) Discover.warm()
    }
}

@Suppress("unused")
private fun MainActivity.centered(s: String) = label(s, 15f, Color.WHITE).apply { gravity = Gravity.CENTER }

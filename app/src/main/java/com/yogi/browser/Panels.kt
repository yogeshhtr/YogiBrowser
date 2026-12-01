package com.yogi.browser

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.webkit.WebSettings
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import java.io.File
import java.util.Locale

// ------------------------------------------------------------ helpers

private class Tile(val icon: String, val text: String, val f: () -> Unit)

private fun MainActivity.tiles(b: LinearLayout, items: List<Tile>) {
    for (rowItems in items.chunked(3)) {
        val r = hbox().apply { setPadding(dp(8), 0, dp(8), 0) }
        for (it in rowItems) {
            val tile = vbox().apply {
                gravity = Gravity.CENTER
                background = ripple(C.CARD, 14f)
                setPadding(dp(4), dp(12), dp(4), dp(12))
                setOnClickListener { _ -> it.f() }
            }
            tile.addView(label(it.icon, 26f).apply { gravity = Gravity.CENTER }.lin(MATCH, WRAP))
            tile.addView(label(it.text, 14f, C.TEXT).apply { gravity = Gravity.CENTER; maxLines = 2 }.lin(MATCH, WRAP, t = dp(4)))
            r.addView(tile.lin(0, MATCH, 1f, l = dp(4), r = dp(4), t = dp(4), b = dp(4)))
        }
        repeat(3 - rowItems.size) { r.addView(View(this).lin(0, 1, 1f, l = dp(4), r = dp(4))) }
        b.addView(r.lin(MATCH, WRAP))
    }
}

private fun MainActivity.act(f: () -> Unit): () -> Unit = { closePanel(); f() }

private fun MainActivity.chipRow(b: LinearLayout, items: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    val sc = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
    val r = hbox().apply { setPadding(dp(16), dp(4), dp(16), dp(4)) }
    items.forEachIndexed { i, (s, sel) -> r.addView(chip(s, sel) { onPick(i) }) }
    sc.addView(r)
    b.addView(sc.lin(MATCH, WRAP))
}

/** A wrapping chip area (for long lists that elders shouldn't have to scroll sideways). */
private fun MainActivity.chipGrid(b: LinearLayout, items: List<Pair<String, Boolean>>, perRow: Int = 3, onPick: (Int) -> Unit) {
    items.chunked(perRow).forEachIndexed { ri, row ->
        val r = hbox().apply { setPadding(dp(16), 0, dp(16), 0) }
        row.forEachIndexed { ci, (s, sel) ->
            r.addView(chip(s, sel) { onPick(ri * perRow + ci) }.apply { (layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f } })
        }
        repeat(perRow - row.size) { r.addView(View(this).lin(0, 1, 1f, r = dp(8))) }
        b.addView(r.lin(MATCH, WRAP))
    }
}

private fun MainActivity.tog(c: LinearLayout, key: String, def: Boolean, title: String, sub: String = "", after: (() -> Unit)? = null) {
    c.addView(toggle(title, sub, Store.bool(key, def)) { v -> Store.setBool(key, v); after?.invoke() })
}

private fun MainActivity.note(b: LinearLayout, s: String) {
    val c = card(C.CARD2)
    c.addView(label(s, 15f, C.TEXT))
    b.addView(c)
}

fun MainActivity.applyAllSettings() {
    for (t in tabs) {
        val w = t.web ?: continue
        val s = w.settings
        s.mediaPlaybackRequiresUserGesture = Store.bool("noAutoplay", true)
        s.mixedContentMode = if (Store.bool("httpsOnly", true)) WebSettings.MIXED_CONTENT_NEVER_ALLOW else WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        if (Build.VERSION.SDK_INT >= 26) s.safeBrowsingEnabled = Store.bool("safeBrowsing", true)
        cookiesFor(t).setAcceptThirdPartyCookies(w, !Store.bool("block3p", true))
        s.textZoom = Sites.zoom(Uri.parse(t.url).host ?: "")
    }
}

private fun MainActivity.isSite(): Boolean { val u = cur?.url ?: ""; return u.startsWith("http") && !u.startsWith(Home.URL) }

// ------------------------------------------------------------ menu

fun MainActivity.menuPanel(): Unit = panel("Menu") { b ->
    val t = cur
    val site = isSite()
    if (site && t != null) {
        b.addView(section("This page"))
        val host = Sites.key(t.pageHost)
        val marked = Db.isBookmarked(t.url)
        tiles(b, listOf(
            Tile(if (marked) "★" else "☆", if (marked) "Bookmarked" else "Bookmark", act { toggleBookmark() }),
            Tile("✨", "Quick summary", act { summaryPanel() }),
            Tile("❓", "Ask this page", { askPanel() }),
            Tile("🔍", "Find in page", act { openFind() }),
            Tile("📖", if (t.reader) "Leave reader" else "Reader view", act { readerMode() }),
            Tile("🌐", "Translate", act { translatePage() }),
            Tile("🖥", if (Sites.desktop(host)) "Mobile site" else "Desktop site", act {
                Sites.set(host, "desktop", if (Sites.desktop(host)) null else true)
                t.web?.let { applySite(t, it, host); it.reload() }
            }),
            Tile("🔠", "Text size", { textSizePanel() }),
            Tile("⏩", "Video speed", { speedPanel() }),
            Tile("🖼", "Pop-out video", act { web?.evaluateJavascript(Scripts.PIP_ON, null); enterPip() }),
            Tile("📤", "Share", act { shareText(Sites.clean(t.url), t.title) }),
            Tile("🔗", "Copy clean link", act { copy(Sites.clean(t.url)) }),
            Tile("📄", "Save as PDF", act { savePdf() }),
            Tile("💾", "Save offline", act { saveOffline() }),
            Tile("🏠", "Add to Home screen", act { addToHome() }),
            Tile("⚙", "Site settings", { sitePanel() }),
            Tile("🛡", "Shields", { shieldsPanel() }),
            Tile("🤖", "Ask my AI app", act { pageText { title, text -> askAiApp(title, text) } }),
            Tile("🔊", if (Speaker.speaking) "Stop reading" else "Read aloud", act { readAloud() }),
            Tile("📜", "Auto-scroll", act { autoScroll() }),
            Tile("📝", "Page note", act { editNote() }),
            Tile("🔔", "Watch for changes", act { watchPage() }),
            Tile("📸", "Screenshot", act { screenshot() }),
            Tile("📋", "Copy page text", act { copyPageText() }),
            Tile("🔍", "Link X-ray", act { linkXray(t.url) }),
            Tile(if (Sites.get(host).optBoolean("mute")) "🔈" else "🔇", if (Sites.get(host).optBoolean("mute")) "Unmute site" else "Mute site", act {
                val m = Sites.get(host).optBoolean("mute")
                Sites.set(host, "mute", if (m) null else true)
                if (!m) web?.evaluateJavascript("document.querySelectorAll('video,audio').forEach(function(v){v.muted=true})", null)
                toast(if (m) "Sound allowed on $host" else "$host is muted")
            })
        ))
    }
    b.addView(section("Browser"))
    tiles(b, listOf(
        Tile("📰", "Discover news", act { cur?.let { loadIn(it, Home.URL + "discover") } }),
        Tile("➕", "New tab", act { newTab(Home.URL, false) }),
        Tile("🕶", "Incognito tab", act { newTab(Home.URL, true) }),
        Tile("🗂", "Tabs", { tabsPanel() }),
        Tile("⭐", "Bookmarks", { bookmarksPanel() }),
        Tile("🕘", "History", { historyPanel() }),
        Tile("⬇", "Downloads", { downloadsPanel() }),
        Tile("📚", "Saved pages", { offlinePanel() }),
        Tile("🧩", "Extensions", { extensionsPanel() }),
        Tile("🔒", "Private DNS", { dnsPanel() }),
        Tile("📷", "QR scanner", act { scanQr() }),
        Tile("🧾", "Recent scans", { scansPanel() }),
        Tile("🎤", "Voice control", act { voiceSearch() }),
        Tile("🧠", "Search what I've read", { searchPagesPanel() }),
        Tile(if (C.night) "☀" else "🌙", if (C.night) "Day mode" else "Night mode", {
            Store.setBool("night", !C.night); rebuildUi()
            if (cur?.url?.startsWith(Home.URL) == true) web?.reload()
        }),
        Tile("⏱", "Screen time", { screenTimePanel() }),
        Tile("🗃", "Sessions", { sessionsPanel() }),
        Tile("🔔", "Watched pages", { watchPanel() }),
        Tile("📝", "My notes", { notesPanel() }),
        Tile("🧹", "Clear data", { clearPanel() }),
        Tile("⚙", "Settings", { settingsPanel() }),
        Tile("⏻", "Exit", { exitApp() })
    ))
}

private fun MainActivity.toggleBookmark() {
    val t = cur ?: return
    if (Db.isBookmarked(t.url)) {
        confirm("Remove bookmark?", t.title.ifEmpty { t.url }, "Remove") { Db.removeBookmark(t.url); toast("Bookmark removed") }
    } else {
        Db.addBookmark(t.url, t.title.ifEmpty { t.url })
        toast("Bookmarked")
    }
}

// ------------------------------------------------------------ tabs

fun MainActivity.tabsPanel(): Unit = panel("Tabs") { b ->
    b.addView(buttons("+ New tab" to { closePanel(); newTab(Home.URL, false) }, "+ Incognito" to { closePanel(); newTab(Home.URL, true) }, "✨ Tidy" to { tidyTabs(); tabsPanel() }).lin(l = dp(16), r = dp(16), t = dp(6), b = dp(6)))
    val groups = tabs.filter { !it.incognito && it.group.isNotEmpty() }.map { it.group }.distinct().sorted()
    val filter = Store.str("tabFilter").takeIf { it in groups } ?: ""
    if (groups.isNotEmpty()) {
        val items = listOf("All" to (filter == "")) + groups.map { it to (it == filter) }
        chipRow(b, items) { i -> Store.setStr("tabFilter", if (i == 0) "" else groups[i - 1]); tabsPanel() }
    }
    fun tabRow(c: LinearLayout, t: Tab) {
        val r = hbox()
        r.background = ripple(if (t == cur) C.CARD2 else Color.TRANSPARENT, 10f)
        r.setPadding(dp(10), dp(6), dp(4), dp(6))
        val texts = vbox()
        texts.addView(label(t.title.ifEmpty { if (t.url.startsWith(Home.URL)) "New tab" else Sites.display(t.url) }, 17f, C.TEXT, t == cur).apply { maxLines = 1 })
        val sub = (if (t.group.isNotEmpty()) "[" + t.group + "]  " else "") + Sites.display(t.url) + (if (t.web == null) "  · resting" else "") + (if (t.playing) "  · ♪ playing" else "")
        texts.addView(label(sub, 13f, C.SUB).apply { maxLines = 1 })
        r.addView(texts.lin(0, WRAP, 1f))
        r.addView(label("✕", 22f, C.SUB).apply {
            gravity = Gravity.CENTER
            background = ripple(Color.TRANSPARENT, 20f)
            setOnClickListener { closeTab(t); if (tabs.isEmpty()) closePanel() else tabsPanel() }
        }.lin(dp(52), dp(52)))
        r.setOnClickListener { switchTo(t); closePanel() }
        r.setOnLongClickListener {
            val opts = arrayListOf("Move to group…", "Remove from group", "Duplicate", "Close other tabs", "Close")
            choose(t.title.ifEmpty { "Tab" }, opts) { i ->
                when (i) {
                    0 -> {
                        val names = groups + "New group…"
                        choose("Move to group", names) { g ->
                            if (g == groups.size) ask("New group", "Name, e.g. Shopping, Study, News") { s -> if (s.isNotBlank()) { t.group = s.trim(); tabsPanel() } }
                            else { t.group = groups[g]; tabsPanel() }
                        }
                    }
                    1 -> { t.group = ""; tabsPanel() }
                    2 -> { newTab(t.web?.url ?: t.url, t.incognito, background = true).group = t.group; tabsPanel() }
                    3 -> confirm("Close other tabs?", "All tabs except this one will close.", "Close") {
                        for (o in tabs.filter { it != t && it.incognito == t.incognito }) closeTab(o)
                        tabsPanel()
                    }
                    4 -> { closeTab(t); tabsPanel() }
                }
            }
            true
        }
        c.addView(r.lin(MATCH, WRAP, l = dp(8), r = dp(8), t = dp(2), b = dp(2)))
    }
    val normal = tabs.filter { !it.incognito && (filter.isEmpty() || it.group == filter) }
    b.addView(section("Tabs (" + normal.size + ")"))
    for (t in normal) tabRow(b, t)
    val inc = tabs.filter { it.incognito }
    if (inc.isNotEmpty()) {
        b.addView(section("Incognito (" + inc.size + ")"))
        for (t in inc) tabRow(b, t)
        b.addView(button("Close all incognito tabs", C.PURPLE) { for (t in inc) closeTab(t); tabsPanel() }.lin(l = dp(16), r = dp(16), t = dp(8)))
    }
    if (closed.isNotEmpty()) {
        b.addView(section("Recently closed"))
        for ((u, title) in closed.take(8)) b.addView(row(title.ifEmpty { u }, Sites.display(u)) {
            closed.remove(u to title); closePanel(); newTab(u, false)
        }.lin(l = dp(12), r = dp(12)))
    }
    b.addView(button("Close all tabs", C.RED) {
        confirm("Close all tabs?", "Every normal tab will close.", "Close all") {
            for (t in tabs.filter { !it.incognito }) closeTab(t)
            closePanel()
        }
    }.lin(l = dp(16), r = dp(16), t = dp(16)))
}

fun MainActivity.backHistoryPanel(): Unit = panel("Back history") { b ->
    val w = web ?: return@panel
    val list = w.copyBackForwardList()
    val now = list.currentIndex
    for (i in list.size - 1 downTo 0) {
        val it = list.getItemAtIndex(i)
        val here = i == now
        val u: String = it.url ?: ""
        val ti: String = it.title ?: ""
        b.addView(row((if (here) "● " else "") + ti.ifEmpty { u }, Sites.display(u)) {
            closePanel(); w.goBackOrForward(i - now)
        }.lin(l = dp(12), r = dp(12)))
    }
}

// ------------------------------------------------------------ shields

fun MainActivity.shieldsPanel(): Unit = panel("Shields") { b ->
    val t = cur
    if (t != null && isSite()) {
        val host = Sites.key(t.pageHost)
        val c = card()
        c.addView(label(host, 20f, C.TEXT, true))
        c.addView(toggle("Shields for this site", if (t.shieldOn) "Ads and trackers are blocked here" else "Everything is allowed on this site", t.shieldOn) {
            toggleShieldHere(); shieldsPanel()
        })
        c.addView(label(t.blocked.toString() + " ads and trackers blocked on this page", 16f, C.ACCENT, true).lin(t = dp(6)))
        c.addView(label("Privacy grade without Yogi: " + privacyGrade(t) + "   ·   with Yogi: A" + (if (t.loadMs > 0) "\nLoaded in " + String.format(Locale.US, "%.1f", t.loadMs / 1000.0) + " s" else ""), 15f, C.TEXT).lin(t = dp(4)))
        val top = synchronized(t.blockedHosts) { t.blockedHosts.entries.sortedByDescending { it.value }.take(12).map { it.key + "  ×" + it.value } }
        for (h in top) c.addView(label("  • $h", 14f, C.SUB))
        b.addView(c)
    }
    val total = Home.blockedTotal.get()
    note(b, String.format(Locale.US, "Total blocked: %,d\nAbout %.0f MB of data and %.0f minutes of loading saved (estimate).", total, total * 30 / 1024.0, total * 0.06 / 60.0))
    val c2 = card()
    c2.addView(label("Filter rules", 17f, C.TEXT, true))
    c2.addView(label(Blocker.status, 15f, C.SUB))
    c2.addView(label("Private DNS: " + Net.resolver.name + if (Store.bool("dnsShield", true)) " (shield on)" else " (shield off)", 15f, C.SUB).lin(t = dp(4)))
    b.addView(c2)
    val c3 = card()
    tog(c3, "shields", true, "Shields everywhere", "Main switch for ad and tracker blocking") { Scripts.invalidate(); for (x in tabs) x.shieldOn = Sites.shield(x.pageHost); updateBar() }
    tog(c3, "cosmetic", true, "Hide empty ad boxes", "Removes the gaps ads leave behind") { Scripts.invalidate() }
    tog(c3, "fingerprint", true, "Fingerprinting protection", "Adds tiny noise to canvas reads, hides battery and hardware details") { Scripts.invalidate() }
    tog(c3, "block3p", true, "Block third-party cookies", "Stops cross-site tracking cookies") { applyAllSettings() }
    tog(c3, "stripParams", true, "Remove tracking from links", "Strips utm_, fbclid, gclid and similar from addresses")
    tog(c3, "popups", true, "Block pop-ups", "Allows windows only when you tap something")
    b.addView(c3)
    b.addView(buttons("Filter lists" to { filtersPanel() }, "Private DNS" to { dnsPanel() }).lin(l = dp(12), r = dp(12), t = dp(6)))
}

fun MainActivity.filtersPanel(): Unit = panel("Filter lists") { b ->
    note(b, "Yogi Browser downloads open block lists and checks every request against them. A small built-in list works until the first download.")
    val st = label(Blocker.status, 15f, C.ACCENT, true).lin(l = dp(16), r = dp(16), t = dp(6))
    b.addView(st)
    val c = card()
    for (l in Blocker.lists) {
        c.addView(toggle(l.name, "Licence: " + l.license, Blocker.enabled(l)) { v -> Store.setBool("list_" + l.id, v) })
    }
    b.addView(c)
    b.addView(button("Update lists now") {
        toast("Updating… this can take a minute")
        bg {
            val tick = object : Runnable { override fun run() { st.text = Blocker.status; if (st.isAttachedToWindow) st.postDelayed(this, 700) } }
            ui { st.post(tick) }
            val msg = Blocker.update(this)
            ui { toast(msg); st.text = Blocker.status }
        }
    }.lin(l = dp(16), r = dp(16), t = dp(8)))
    val c2 = card()
    tog(c2, "updWifi", true, "Auto-update on Wi-Fi only", "Lists update weekly by themselves")
    b.addView(c2)
    b.addView(section("Your own rules"))
    b.addView(buttons(
        "My block list" to { ask("Always block these sites", "one per line, e.g. ads.example.com", Store.str("userBlock"), true) { s -> Store.setStr("userBlock", s); Blocker.loadUser() } },
        "My allow list" to { ask("Never block these sites", "one per line, e.g. mybank.com", Store.str("userAllow"), true) { s -> Store.setStr("userAllow", s); Blocker.loadUser() } }
    ).lin(l = dp(12), r = dp(12)))
}

// ------------------------------------------------------------ private DNS

fun MainActivity.dnsPanel(): Unit = panel("Private DNS") { b ->
    note(b, "DNS turns names like example.com into addresses. An ad-filtering DNS refuses ad and malware names.\n\n" +
        "Inside Yogi Browser: filter downloads, SponsorBlock and script installs use DNS-over-HTTPS to the resolver below, and the DNS shield asks it about every site a page contacts, blocking whatever it refuses.\n\n" +
        "Honest note: Android's WebView engine always looks up names with the phone's own DNS. To encrypt those lookups too (for every app), turn on Android's Private DNS with the button below.")
    b.addView(section("Resolver"))
    val sel = Store.int("dns", 0)
    Net.resolvers.forEachIndexed { i, r ->
        val c = card(if (i == sel) C.ACCENT else C.CARD)
        val col = if (i == sel) Color.WHITE else C.TEXT
        c.addView(label((if (i == sel) "✓ " else "") + r.name, 18f, col, true))
        c.addView(label(r.note + "\n" + r.dot, 14f, if (i == sel) Color.WHITE else C.SUB))
        c.setOnClickListener { Store.setInt("dns", i); Net.clearDnsCache(); dnsPanel() }
        b.addView(c)
    }
    val c = card()
    tog(c, "dnsShield", true, "DNS shield", "Block every site the resolver refuses (first visit to a new site waits for one quick lookup)") { Net.clearDnsCache() }
    b.addView(c)
    b.addView(button("Turn on Private DNS for the whole phone") { openPrivateDnsSettings() }.lin(l = dp(16), r = dp(16), t = dp(8)))
    b.addView(label("Opens Android settings and copies " + Net.resolver.dot + " so you can paste it under Private DNS → Private DNS provider hostname (Android 9 and newer).", 14f, C.SUB).lin(l = dp(16), r = dp(16), t = dp(6)))
    b.addView(button("Test the resolver", C.CARD2, C.ACCENT) {
        toast("Testing…")
        bg {
            val t0 = System.currentTimeMillis()
            val ad = Net.dnsBlocked("doubleclick.net")
            val ms = System.currentTimeMillis() - t0
            val ok = !Net.dnsBlocked("wikipedia.org")
            ui { info("DNS test", Net.resolver.name + "\n\ndoubleclick.net (an ad server): " + (if (ad) "blocked ✓" else "not blocked") +
                "\nwikipedia.org: " + (if (ok) "works ✓" else "blocked or no connection") + "\nFirst answer in " + ms + " ms") }
        }
    }.lin(l = dp(16), r = dp(16), t = dp(10)))
}

// ------------------------------------------------------------ site settings, text size, video speed

fun MainActivity.sitePanel(): Unit = panel("Site settings") { b ->
    val t = cur
    if (t != null && isSite()) {
        val host = Sites.key(t.pageHost)
        val c = card()
        c.addView(label(host, 20f, C.TEXT, true))
        c.addView(toggle("Shields", "Block ads and trackers", t.shieldOn) { toggleShieldHere(); sitePanel() })
        c.addView(toggle("JavaScript", "Turn off for faster, simpler pages (some sites break)", Sites.js(host)) { v ->
            Sites.set(host, "js", if (v == Store.bool("jsDefault", true)) null else v); t.web?.let { applySite(t, it, host); it.reload() }
        })
        c.addView(toggle("Desktop site", "Ask for the computer version of this site", Sites.desktop(host)) { v ->
            Sites.set(host, "desktop", if (v) true else null); t.web?.let { applySite(t, it, host); it.reload() }
        })
        c.addView(label("Text size here: " + Sites.zoom(host) + "%", 16f, C.TEXT).lin(t = dp(8)))
        b.addView(c)
        b.addView(buttons("Text size" to { textSizePanel() }, "Reset this site" to { Sites.reset(host); t.web?.let { applySite(t, it, host); it.reload() }; sitePanel() }).lin(l = dp(12), r = dp(12)))
    }
    val hosts = Sites.hosts()
    b.addView(section("Sites with their own settings (" + hosts.size + ")"))
    if (hosts.isEmpty()) b.addView(label("None yet", 15f, C.SUB).lin(l = dp(16)))
    for (h in hosts) {
        val o = Sites.get(h)
        val parts = ArrayList<String>()
        if (o.has("shield")) parts.add("shields off")
        if (o.has("js")) parts.add(if (o.optBoolean("js")) "JavaScript on" else "JavaScript off")
        if (o.has("desktop")) parts.add("desktop")
        if (o.has("zoom")) parts.add("text " + o.optInt("zoom") + "%")
        b.addView(row(h, parts.joinToString(" · "), onLong = { confirm("Reset $h?", "Its own settings will be removed.", "Reset") { Sites.reset(h); sitePanel() } }) {
            confirm("Reset $h?", "Its own settings will be removed.", "Reset") { Sites.reset(h); sitePanel() }
        }.lin(l = dp(12), r = dp(12)))
    }
}

fun MainActivity.textSizePanel(): Unit = panel("Text size") { b ->
    val sizes = listOf(80, 90, 100, 115, 130, 150, 175, 200)
    val def = Store.int("zoom", 100)
    b.addView(section("Web pages (all sites)"))
    chipGrid(b, sizes.map { "$it%" to (it == def) }, 4) { i ->
        Store.setInt("zoom", sizes[i]); applyAllSettings(); textSizePanel()
    }
    val t = cur
    if (t != null && isSite()) {
        val host = Sites.key(t.pageHost)
        val z = Sites.get(host).optInt("zoom", -1)
        b.addView(section("Only on $host"))
        chipGrid(b, listOf("Same as all" to (z < 0)) + sizes.map { "$it%" to (it == z) }, 3) { i ->
            Sites.set(host, "zoom", if (i == 0) null else sizes[i - 1]); applyAllSettings(); textSizePanel()
        }
    }
    b.addView(section("Yogi Browser's own buttons and menus"))
    val ui = Store.int("uitext", 1)
    chipRow(b, listOf("Normal" to (ui == 0), "Large" to (ui == 1), "Extra large" to (ui == 2))) { i ->
        Store.setInt("uitext", i); rebuildUi(); textSizePanel()
    }
    note(b, "Tip: pinch with two fingers to zoom any page. \"Allow zoom everywhere\" in Extensions makes this work even on sites that try to stop it.")
}

fun MainActivity.speedPanel(): Unit = panel("Video speed") { b ->
    val rates = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0)
    val now = Store.str("lastRate", "1.0").toDoubleOrNull() ?: 1.0
    note(b, "Changes the speed of every video and audio on this page.")
    chipGrid(b, rates.map { (if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()) + "×" to (it == now) }, 3) { i ->
        val r = rates[i]
        Store.setStr("lastRate", r.toString())
        web?.evaluateJavascript(Scripts.speedJs(r)) { n -> toast(if (n == "0") "No video found on this page" else "Speed " + r + "×") }
        speedPanel()
    }
    val c = card()
    c.addView(toggle("Use this speed for YouTube", "New YouTube videos start at " + now + "×", Store.str("ytRate", "1") == now.toString()) { v ->
        Store.setStr("ytRate", if (v) now.toString() else "1"); Scripts.invalidate()
    })
    b.addView(c)
}

// ------------------------------------------------------------ bookmarks, history, downloads, saved pages

private fun MainActivity.editBookmark(e: Entry?, url: String = "", title: String = "", after: () -> Unit) {
    val box = vbox().apply { setPadding(dp(20), dp(8), dp(20), 0) }
    val ft = field("Name", e?.title ?: title)
    val fu = field("Address", e?.url ?: url)
    val ff = field("Folder (optional)", e?.folder ?: "")
    val dial = CheckBox(this).apply { text = "Show on the new tab page"; isChecked = e?.dial == true; setTextColor(C.TEXT); textSize = 16f }
    box.addView(ft.lin(b = dp(8))); box.addView(fu.lin(b = dp(8))); box.addView(ff.lin(b = dp(8))); box.addView(dial)
    val th = if (C.night) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
    AlertDialog.Builder(this, th).setTitle(if (e == null) "Add bookmark" else "Edit bookmark").setView(box)
        .setPositiveButton("Save") { _, _ ->
            val u = Sites.toUrl(fu.text.toString())
            if (e == null) Db.addBookmark(u, ft.text.toString().ifBlank { u }, ff.text.toString().trim(), dial.isChecked)
            else Db.updateBookmark(e.id, u, ft.text.toString().ifBlank { u }, ff.text.toString().trim(), dial.isChecked)
            after()
        }.setNegativeButton("Cancel", null).show()
}

fun MainActivity.bookmarksPanel(): Unit = panel("Bookmarks") { b ->
    val search = field("Search bookmarks")
    b.addView(search.lin(l = dp(16), r = dp(16), t = dp(6), b = dp(6)))
    val folders = Db.folders()
    val filter = Store.str("bmFolder").takeIf { it in folders || it == "-" }
    chipRow(b, listOf("All" to (filter == null), "Unsorted" to (filter == "-")) + folders.map { it to (it == filter) }) { i ->
        Store.setStr("bmFolder", when (i) { 0 -> ""; 1 -> "-"; else -> folders[i - 2] }); bookmarksPanel()
    }
    val list = vbox()
    b.addView(list)
    fun fill() {
        list.removeAllViews()
        val q = search.text.toString()
        val items = Db.bookmarks(q, if (filter == null) null else if (filter == "-") "" else filter)
        var lastFolder: String? = null
        for (e in items) {
            if (filter == null && e.folder != lastFolder) { lastFolder = e.folder; list.addView(section(e.folder.ifEmpty { "Unsorted" })) }
            list.addView(row((if (e.dial) "⊞ " else "") + e.title, Sites.display(e.url), onLong = {
                choose(e.title, listOf("Open in new tab", "Open in incognito", "Edit", if (e.dial) "Remove from new tab page" else "Show on new tab page", "Delete")) { i ->
                    when (i) {
                        0 -> { closePanel(); newTab(e.url, false) }
                        1 -> { closePanel(); newTab(e.url, true) }
                        2 -> editBookmark(e) { bookmarksPanel() }
                        3 -> { Db.updateBookmark(e.id, e.url, e.title, e.folder, !e.dial); bookmarksPanel() }
                        4 -> confirm("Delete bookmark?", e.title, "Delete") { Db.deleteBookmark(e.id); bookmarksPanel() }
                    }
                }
            }) { closePanel(); cur?.let { loadIn(it, e.url) } }.lin(l = dp(12), r = dp(12)))
        }
        if (items.isEmpty()) list.addView(label("No bookmarks found", 15f, C.SUB).lin(l = dp(16), t = dp(10)))
    }
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b2: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b2: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) { fill() }
    })
    fill()
    b.addView(buttons(
        "+ Add" to { val t = cur; editBookmark(null, if (isSite()) t?.url ?: "" else "", if (isSite()) t?.title ?: "" else "") { bookmarksPanel() } },
        "Starter sites" to { Db.addCurated(); toast("Added the hand-picked sites"); bookmarksPanel() }
    ).lin(l = dp(12), r = dp(12), t = dp(12)))
}

fun MainActivity.historyPanel(): Unit = panel("History") { b ->
    val search = field("Search history")
    b.addView(search.lin(l = dp(16), r = dp(16), t = dp(6), b = dp(6)))
    val list = vbox()
    b.addView(list)
    fun fill() {
        list.removeAllViews()
        val items = Db.history(search.text.toString())
        var day = ""
        for (e in items) {
            val d = date(e.time)
            if (d != day) { day = d; list.addView(section(d)) }
            list.addView(row(e.title.ifEmpty { e.url }, time(e.time) + "  " + Sites.display(e.url), onLong = {
                choose(e.title.ifEmpty { e.url }, listOf("Open in new tab", "Copy link", "Delete")) { i ->
                    when (i) {
                        0 -> { closePanel(); newTab(e.url, false) }
                        1 -> copy(e.url)
                        2 -> { Db.deleteHistory(e.id); fill() }
                    }
                }
            }) { closePanel(); cur?.let { loadIn(it, e.url) } }.lin(l = dp(12), r = dp(12)))
        }
        if (items.isEmpty()) list.addView(label("Nothing here", 15f, C.SUB).lin(l = dp(16), t = dp(10)))
    }
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b2: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b2: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) { fill() }
    })
    fill()
    b.addView(button("🧠 Search inside pages I've read", C.CARD2, C.ACCENT) { searchPagesPanel() }.lin(l = dp(16), r = dp(16), t = dp(14)))
    b.addView(button("Clear all history", C.RED) {
        confirm("Clear all history?", "This can't be undone.", "Clear") { clearData(history = true, cookies = false, cache = false); historyPanel() }
    }.lin(l = dp(16), r = dp(16), t = dp(14)))
}

fun MainActivity.downloadsPanel(): Unit = panel("Downloads") { b ->
    val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val ids = Store.str("downloads").split(',').mapNotNull { it.toLongOrNull() }
    var any = false
    if (ids.isNotEmpty()) {
        try {
            dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray())).use { c ->
                val rows = ArrayList<Triple<Long, String, String>>()
                while (c.moveToNext()) {
                    val id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                    val title = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "File"
                    val st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val tot = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val s = when (st) {
                        DownloadManager.STATUS_SUCCESSFUL -> "Done · " + size(tot.coerceAtLeast(0))
                        DownloadManager.STATUS_FAILED -> "Failed"
                        DownloadManager.STATUS_PAUSED -> "Paused (waiting for network)"
                        DownloadManager.STATUS_PENDING -> "Waiting…"
                        else -> if (tot > 0) "Downloading " + (done * 100 / tot) + "% of " + size(tot) else "Downloading " + size(done)
                    }
                    rows.add(Triple(id, title, s))
                }
                for ((id, title, s) in rows.reversed()) {
                    any = true
                    b.addView(row(title, s, onLong = {
                        confirm("Delete download?", "$title\nThe file will be deleted too.", "Delete") { dm.remove(id); downloadsPanel() }
                    }) {
                        val uri = dm.getUriForDownloadedFile(id)
                        if (uri == null) toast("Not finished yet")
                        else try {
                            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, dm.getMimeTypeForDownloadedFile(id)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        } catch (_: Exception) { toast("No app can open this file") }
                    }.lin(l = dp(12), r = dp(12)))
                }
            }
        } catch (_: Exception) {}
    }
    if (!any) b.addView(label("No downloads yet", 16f, C.SUB).lin(l = dp(16), t = dp(12)))
    b.addView(buttons("Refresh" to { downloadsPanel() }, "Downloads folder" to {
        try { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } catch (_: Exception) { toast("Not available") }
    }).lin(l = dp(12), r = dp(12), t = dp(14)))
}

fun MainActivity.offlinePanel(): Unit = panel("Saved pages") { b ->
    val idx = Store.obj("offline")
    val dir = File(filesDir, "offline")
    val names = idx.keys().asSequence().toList().sortedByDescending { idx.optJSONObject(it)?.optLong("t") ?: 0 }
    if (names.isEmpty()) note(b, "Save any page with Menu → Save offline, then read it here without internet.")
    for (n in names) {
        val o = idx.optJSONObject(n) ?: continue
        val f = File(dir, n)
        b.addView(row(o.optString("title").ifEmpty { o.optString("url") }, dateTime(o.optLong("t")) + " · " + size(f.length()), onLong = {
            confirm("Delete saved page?", o.optString("title"), "Delete") { f.delete(); idx.remove(n); Store.setObj("offline", idx); offlinePanel() }
        }) {
            if (f.exists()) { closePanel(); openOffline(f) } else toast("File missing")
        }.lin(l = dp(12), r = dp(12)))
    }
}

// ------------------------------------------------------------ extensions

fun MainActivity.extensionsPanel(): Unit = panel("Extensions") { b ->
    note(b, "Android's web engine can't run Chrome or Firefox add-ons. Instead Yogi Browser has built-in extensions and runs user scripts and user styles (the kind made for Tampermonkey, Greasemonkey and Stylus).")
    b.addView(section("Built in"))
    val c = card()
    tog(c, "darkPages", false, "Dark mode for every site", "Turns bright pages dark") {
        Scripts.invalidate()
        val on = Store.bool("darkPages", false)
        for (t in tabs) t.web?.evaluateJavascript(Scripts.darkToggleJs(on), null)
    }
    tog(c, "forceZoom", true, "Allow zoom everywhere", "Pinch-zoom works even on sites that block it") { Scripts.invalidate() }
    tog(c, "ytAds", true, "YouTube without ads", "Removes ads from the player and skips any that slip through") { Scripts.invalidate() }
    tog(c, "sponsor", true, "Skip sponsors on YouTube", "Uses the open SponsorBlock database") { Scripts.invalidate() }
    tog(c, "bgPlay", true, "Background play", "Videos and music keep playing when you switch apps or lock the screen") { Scripts.invalidate() }
    tog(c, "pipAuto", true, "Pop-out video on Home", "Pressing Home while a video plays shows it in a small window")
    tog(c, "scamGuard", true, "Scam guard", "Warns when a page that asks for passwords, PINs or card numbers looks fake or insecure")
    tog(c, "easyTap", false, "Easy tap", "Bigger, better spaced links and buttons on every site") { Scripts.invalidate() }
    tog(c, "easyRead", false, "Easy read", "Calm spacing and a clear font on every site") { Scripts.invalidate() }
    tog(c, "calm", false, "Calm mode", "Stops animations and moving effects") { Scripts.invalidate() }
    tog(c, "gray", false, "Grayscale", "Black-and-white pages: less distracting, less tempting") { Scripts.invalidate() }
    tog(c, "copyUnlock", false, "Copy unlock", "Select and copy text on sites that block it") { Scripts.invalidate() }
    tog(c, "stickyOff", false, "No sticky bars", "Stops headers and banners from staying stuck on screen") { Scripts.invalidate() }
    tog(c, "volScroll", false, "Volume keys turn pages", "Volume down scrolls down, volume up scrolls up (not while media plays)")
    b.addView(c)
    b.addView(buttons("📖 Reader" to { closePanel(); readerMode() }, "🌐 Translate" to { closePanel(); translatePage() }, "⏩ Speed" to { speedPanel() }).lin(l = dp(12), r = dp(12), t = dp(4)))
    b.addView(section("SponsorBlock skips"))
    val cats = YouTube.enabledCats()
    chipGrid(b, YouTube.categories.map { it.second to (it.first in cats) }, 2) { i ->
        val k = YouTube.categories[i].first
        val n = if (k in cats) cats - k else cats + k
        Store.setStr("sbCats", n.joinToString(",")); extensionsPanel()
    }
    b.addView(section("User scripts and styles (" + Scripts.all.size + ")"))
    if (Scripts.all.isEmpty()) b.addView(label("None installed yet. Tap \"Find scripts\" or open any .user.js link to install one.", 15f, C.SUB).lin(l = dp(16), r = dp(16)))
    for (s in Scripts.all.toList()) {
        val cc = card()
        cc.addView(toggle((if (s.css) "🎨 " else "📜 ") + s.name, (if (s.desc.isNotEmpty()) s.desc + "\n" else "") + "Runs on: " + s.matches.take(3).joinToString(", ") + (if (s.matches.size > 3) " …" else ""), s.enabled) { v ->
            s.enabled = v; Scripts.save()
        })
        cc.addView(buttons("Edit" to { scriptEditor(s) }, "Update" to {
            if (!s.source.startsWith("http")) toast("This one wasn't installed from a link") else offerScript(s.source)
        }, "Delete" to { confirm("Delete " + s.name + "?", "", "Delete") { Scripts.all.remove(s); Scripts.save(); extensionsPanel() } }))
        b.addView(cc)
    }
    b.addView(buttons(
        "From link" to { ask("Install from link", "https://…/script.user.js") { u -> if (u.startsWith("http")) offerScript(u.trim()) else toast("Enter a full https:// link") } },
        "From file" to {
            try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), MainActivity.REQ_SCRIPT) }
            catch (_: Exception) { toast("No file picker found") }
        },
        "Write one" to { scriptEditor(null) }
    ).lin(l = dp(12), r = dp(12), t = dp(10)))
    b.addView(buttons(
        "Find scripts" to { closePanel(); newTab("https://greasyfork.org/", false) },
        "Find styles" to { closePanel(); newTab("https://userstyles.world/", false) }
    ).lin(l = dp(12), r = dp(12), t = dp(6)))
}

fun MainActivity.scriptEditor(s: UserScript?): Unit = panel(if (s == null) "New script" else "Edit " + s.name) { b ->
    var css = s?.css ?: false
    var runAt = s?.runAt ?: "document-end"
    val name = field("Name", s?.name ?: "")
    val sites = field("Sites, one per line (e.g. *://*.example.com/* or * for all)", s?.matches?.joinToString("\n") ?: "*", true)
    val code = field(if (css) "CSS" else "JavaScript", s?.code ?: "", true).apply { minLines = 8; typeface = android.graphics.Typeface.MONOSPACE }
    b.addView(name.lin(l = dp(16), r = dp(16), t = dp(8)))
    b.addView(sites.lin(l = dp(16), r = dp(16), t = dp(8)))
    val typeRow = vbox()
    fun chips() {
        typeRow.removeAllViews()
        chipRow(typeRow, listOf("Script" to !css, "Style (CSS)" to css)) { i -> css = i == 1; code.hint = if (css) "CSS" else "JavaScript"; chips() }
        if (!css) chipRow(typeRow, listOf("When loaded" to (runAt != "document-start"), "Before page scripts" to (runAt == "document-start"))) { i ->
            runAt = if (i == 1) "document-start" else "document-end"; chips()
        }
    }
    chips()
    b.addView(typeRow.lin(t = dp(6)))
    b.addView(code.lin(l = dp(16), r = dp(16), t = dp(6)))
    b.addView(button("Save") {
        val pats = sites.text.toString().split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("*") }
        val n = UserScript(s?.id ?: System.currentTimeMillis().toString(36), name.text.toString().ifBlank { "My script" }, code.text.toString(),
            pats, s?.excludes ?: emptyList(), if (css) "document-start" else runAt, s?.enabled ?: true, css, s?.source ?: "", s?.desc ?: "", s?.version ?: "")
        val i = if (s == null) -1 else Scripts.all.indexOf(s)
        if (i >= 0) Scripts.all[i] = n else Scripts.all.add(n)
        Scripts.save()
        toast("Saved. Reload a page to use it.")
        extensionsPanel()
    }.lin(l = dp(16), r = dp(16), t = dp(12)))
}

// ------------------------------------------------------------ clear data

fun MainActivity.clearPanel(): Unit = panel("Clear data") { b ->
    note(b, "Bookmarks, settings and saved pages are never removed here.")
    b.addView(button("Clear history") { confirm("Clear history?", "Pages you visited will be forgotten.", "Clear") { clearData(true, false, false); toast("History cleared") } }.lin(l = dp(16), r = dp(16), t = dp(8)))
    b.addView(button("Clear cookies and site data") { confirm("Clear cookies?", "You will be signed out of websites.", "Clear") { clearData(false, true, false); toast("Cookies cleared") } }.lin(l = dp(16), r = dp(16), t = dp(8)))
    b.addView(button("Clear cache (stored page files)") { clearData(false, false, true); toast("Cache cleared") }.lin(l = dp(16), r = dp(16), t = dp(8)))
    b.addView(button("Clear everything", C.RED) { confirm("Clear everything?", "History, cookies, site data and cache. You will be signed out of websites.", "Clear all") { clearData(true, true, true); toast("All cleared") } }.lin(l = dp(16), r = dp(16), t = dp(8)))
    val c = card()
    tog(c, "clearExit", false, "Clear when closing", "History, cookies and cache are cleared when you close Yogi Browser")
    b.addView(c)
}

// ------------------------------------------------------------ settings

fun MainActivity.settingsPanel(): Unit = panel("Settings") { b ->
    b.addView(section("Search engine"))
    val e = Store.int("engine", 0)
    chipGrid(b, Sites.engines.map { it.first to (Sites.engines.indexOf(it) == e) }, 3) { i -> Store.setInt("engine", i); settingsPanel() }

    b.addView(section("Look and reading"))
    b.addView(buttons("Text size" to { textSizePanel() }, if (C.night) "Day mode" to { Store.setBool("night", false); rebuildUi(); settingsPanel() } else "Night mode" to { Store.setBool("night", true); rebuildUi(); settingsPanel() }).lin(l = dp(12), r = dp(12)))
    val c0 = card()
    tog(c0, "readerSepia", false, "Warm paper colour in Reader view", "Easier on the eyes for long reading")
    b.addView(c0)
    b.addView(label("Full-screen video", 15f, C.SUB).lin(l = dp(16), r = dp(16), t = dp(6)))
    val fm = Store.int("fsMode", 0)
    chipRow(b, listOf("Match the video" to (fm == 0), "Always sideways" to (fm == 1), "Don't rotate" to (fm == 2))) { i -> Store.setInt("fsMode", i); settingsPanel() }
    b.addView(label("\"Match the video\" keeps tall videos (shorts, vertical dramas) upright and turns wide ones sideways.", 13f, C.SUB).lin(l = dp(16), r = dp(16)))
    b.addView(label("Warm screen (kinder to the eyes at night)", 15f, C.SUB).lin(l = dp(16), r = dp(16), t = dp(10)))
    val wm = Store.int("warm", 0)
    chipRow(b, listOf("Off" to (wm == 0), "Always" to (wm == 1), "9 pm – 6 am" to (wm == 2))) { i -> Store.setInt("warm", i); updateWarm(); settingsPanel() }
    b.addView(buttons("Translate to: " + Store.str("trLang", Locale.getDefault().language) to {
        ask("Translate pages to", "language code, e.g. en, ne, hi, es", Store.str("trLang", Locale.getDefault().language)) { s -> Store.setStr("trLang", s.trim().lowercase(Locale.US)); settingsPanel() }
    }).lin(l = dp(12), r = dp(12)))

    b.addView(section("Smart features (on your phone, no cloud)"))
    val cs = card()
    tog(cs, "smart", true, "Smart features", "Main switch: summaries, page memory, reading and translate hints, today's brief. Off = none of it runs")
    tog(cs, "remember", true, "Remember what I read", "Lets you search pages by their words. Kept only on this phone, never for incognito")
    tog(cs, "articleHint", true, "Article helper", "Offers Summary and Reader on long articles")
    tog(cs, "offerTranslate", true, "Offer to translate", "When a page is in another language")
    tog(cs, "brief", true, "Today's brief on new tab", "Top stories from several sources (fetched on Wi-Fi)")
    tog(cs, "voiceCmd", true, "Voice commands", "\"Open YouTube\", \"read this\", \"news\", \"bigger text\", \"go back\"…")
    b.addView(cs)

    b.addView(section("Privacy and security"))
    val c1 = card()
    tog(c1, "httpsOnly", true, "HTTPS-only mode", "Always use secure connections; asks before opening an insecure site") { applyAllSettings() }
    tog(c1, "gpc", true, "Ask sites not to sell or share my data", "Sends Global Privacy Control and Do Not Track") { Scripts.invalidate() }
    tog(c1, "safeBrowsing", true, "Warn about dangerous sites", "Google Safe Browsing built into Android's web engine") { applyAllSettings() }
    tog(c1, "jsDefault", true, "JavaScript on by default", "Turn off per site in Site settings")
    tog(c1, "debounce", true, "Skip tracking redirects", "Links through google.com/url, l.facebook.com and similar go straight to the real site")
    tog(c1, "reduceUa", true, "Hide my phone model", "Sends the same short browser name for every phone (applies after restarting the app)")
    c1.addView(toggle("Family mode", "Cloudflare family DNS (blocks adult and harmful sites) and SafeSearch on Google, Bing, DuckDuckGo and Yahoo", Store.bool("family", false)) { v -> setFamily(v) })
    b.addView(c1)
    b.addView(buttons("Shields" to { shieldsPanel() }, "Private DNS" to { dnsPanel() }, "Clear data" to { clearPanel() }).lin(l = dp(12), r = dp(12)))

    b.addView(section("Video and media"))
    val c2 = card()
    tog(c2, "noAutoplay", true, "Don't autoplay videos", "Videos start only when you tap play") { applyAllSettings() }
    b.addView(c2)
    b.addView(buttons("YouTube and more" to { extensionsPanel() }).lin(l = dp(12), r = dp(12)))

    b.addView(section("Speed and data"))
    val live = Store.int("liveTabs", 3)
    b.addView(label("Tabs kept awake in memory (others rest and reload when opened)", 15f, C.SUB).lin(l = dp(16), r = dp(16)))
    chipRow(b, listOf(1, 2, 3, 4, 6, 8).map { it.toString() to (it == live) }) { i -> Store.setInt("liveTabs", listOf(1, 2, 3, 4, 6, 8)[i]); discardExtra(); settingsPanel() }
    val c3 = card()
    tog(c3, "saver", false, "Data saver on mobile data", "No pictures or web fonts while on mobile data (Wi-Fi is normal)") { for (t in tabs) t.web?.let { w -> w.settings.blockNetworkImage = saverActive() } }
    tog(c3, "dupTabs", true, "No duplicate tabs", "Opening a page that's already open switches to its tab")
    tog(c3, "discoverNoImg", false, "Discover without pictures", "Faster news pages that use less data")
    b.addView(c3)
    b.addView(label("Close tabs I haven't used for…", 15f, C.SUB).lin(l = dp(16), r = dp(16), t = dp(6)))
    val ac = Store.int("autoClose", 0)
    val acs = listOf(0, 3, 7, 14, 30)
    chipRow(b, acs.map { (if (it == 0) "Never" else "$it days") to (it == ac) }) { i -> Store.setInt("autoClose", acs[i]); settingsPanel() }


    b.addView(section("Backup"))
    b.addView(buttons(
        "Save backup" to {
            try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "yogi-browser-backup.json"), MainActivity.REQ_EXPORT) }
            catch (_: Exception) { toast("No file picker found") }
        },
        "Restore backup" to {
            try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), MainActivity.REQ_IMPORT) }
            catch (_: Exception) { toast("No file picker found") }
        }
    ).lin(l = dp(12), r = dp(12)))
    b.addView(label("Settings, bookmarks and user scripts in one file.", 14f, C.SUB).lin(l = dp(16), t = dp(4)))

    b.addView(section("Default browser"))
    b.addView(button("Make Yogi Browser the default", C.CARD2, C.ACCENT) {
        try { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
        catch (_: Exception) { try { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (_: Exception) {} }
    }.lin(l = dp(16), r = dp(16)))

    b.addView(section("About"))
    b.addView(buttons("What's inside" to { featuresPanel() }, "Credits" to { aboutPanel() }).lin(l = dp(12), r = dp(12)))
}

fun MainActivity.aboutPanel(): Unit = panel("Credits") { b ->
    val v = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }
    note(b, "Yogi Browser $v\nA small, private, ad-free browser built on Android's own web engine.")
    val credits = listOf(
        "EasyList, EasyPrivacy" to "Ad and tracker filter lists by the EasyList authors (easylist.to). GPLv3 or CC BY-SA 3.0. Downloaded, not changed.",
        "Fanboy lists" to "Cookie-notice and annoyance lists (fanboy.co.nz). GPLv3 or CC BY-SA 3.0.",
        "Steven Black hosts" to "Unified hosts file (github.com/StevenBlack/hosts). MIT licence.",
        "SponsorBlock" to "Skip segments from sponsor.ajay.app by Ajay Ramachandran and contributors. Data under CC BY-NC-SA 4.0. Only a 4-character hash prefix of the video is sent.",
        "DNS resolvers" to "AdGuard DNS, Mullvad DNS, Quad9, Cloudflare 1.1.1.2/1.1.1.3: free public resolvers, each with its own privacy policy.",
        "OkHttp" to "Square, Apache 2.0 (HTTP and DNS-over-HTTPS).",
        "AndroidX" to "Google, Apache 2.0."
    )
    for ((t, s) in credits) { val c = card(); c.addView(label(t, 17f, C.TEXT, true)); c.addView(label(s, 14f, C.SUB)); b.addView(c) }
    note(b, "What it can't do: Android WebView can't run Chrome/Firefox extensions, can't send its own lookups through a custom DNS, and YouTube changes often, so an ad may occasionally slip through before it's skipped. Video downloading is left out on purpose (YouTube's terms).")
}

val FEATURES = listOf(
    "Ad blocking with EasyList", "Tracker blocking with EasyPrivacy", "Steven Black hosts list (ads + malware)",
    "Optional cookie-notice and annoyance lists", "Hides empty ad boxes (cosmetic filtering)", "Shields on/off per site",
    "Blocked count badge and totals", "Your own block and allow lists", "Built-in private DNS (DNS-over-HTTPS, 5 resolvers)",
    "DNS shield: blocks what the resolver refuses", "One-tap Android Private DNS setup", "HTTPS-only mode",
    "Removes tracking parameters from links", "Fingerprinting protection basics", "Third-party cookie blocking",
    "Global Privacy Control / Do Not Track", "Pop-up blocker", "Incognito tabs with their own cookies",
    "Clear data when closing", "Clear data panel", "Asks before sites use camera, mic or location",
    "YouTube without ads", "SponsorBlock: skip sponsor segments", "Background play with notification controls",
    "Picture-in-picture video", "Video speed control", "Full-screen video turns sideways", "No autoplay",
    "User scripts (Tampermonkey style)", "User styles (Stylus style)", "Dark mode for every site", "Reader view",
    "Translate page", "Pinch-zoom everywhere", "Tabs with groups", "Resting tabs: only a few kept in memory",
    "Reopen closed tabs", "Bookmarks with folders and search", "Hand-picked starter bookmarks",
    "History with search", "Speed dial new-tab page", "Private address bar suggestions", "8 search engines",
    "Voice search", "Built-in QR scanner (camera or photo, Wi-Fi codes, scam check)", "Find in page", "Desktop site per site",
    "Text size for all sites or one site", "Large-text menus for easy reading", "Night mode",
    "Download manager", "Save as PDF / print", "Save pages for offline reading", "Share and copy clean links",
    "Add any site to the Home screen", "Long-press menu for links and images", "Swipe the bottom bar to switch tabs",
    "JavaScript on/off per site", "Data saver on mobile data", "Backup and restore settings",
    "Can be your default browser", "Fast start: baseline profile and small APK",
    "NEW: Smart full-screen rotation (tall videos stay upright)", "NEW: Discover: world, Nepal, नेपाली, Asia, Americas, Europe news",
    "NEW: Discover: sports, cricket, football, tech, phones, science, health, business, entertainment", "NEW: Big-story ranking across sources",
    "NEW: Add your own news feeds", "NEW: Link X-ray: see where a link really goes", "NEW: Scam guard for fake login and payment pages",
    "NEW: APK download warning", "NEW: Read aloud with speed control", "NEW: Auto-scroll hands-free reading", "NEW: Volume keys turn pages",
    "NEW: Easy tap (bigger links and buttons)", "NEW: Easy read (clear font and spacing)", "NEW: Calm mode (no animations)", "NEW: Grayscale mode",
    "NEW: Copy unlock", "NEW: No sticky bars", "NEW: Mute a site", "NEW: Screen time per site and daily limits", "NEW: Private page notes",
    "NEW: Watch a page for changes or a word/price", "NEW: Tab sessions (save and reopen sets of tabs)", "NEW: Auto-close old tabs",
    "NEW: No duplicate tabs", "NEW: Open copied link from the address bar", "NEW: Family mode (safe DNS + SafeSearch)",
    "NEW: Privacy grade and load time per page", "NEW: Screenshot to photos", "NEW: Copy page text", "NEW: Warm screen / bedtime filter",
    "SMART: Quick summary on your phone (key points, reading time, difficulty)", "SMART: Ask this page (finds the answer on the page)",
    "SMART: Skim highlights of the key parts", "SMART: Search what I've read (full text, on this phone)", "SMART: Tidy tabs into topic groups",
    "SMART: Voice control (open, search, read, scroll, zoom, news…)", "SMART: Article helper (Summary / Reader on long reads)",
    "SMART: Offer to translate foreign pages", "SMART: Today's brief on the new-tab page", "SMART: Ask my AI app (your choice of assistant)",
    "SMART: One switch turns all smart features off", "PRIVACY: Skip tracking redirects (debouncing)", "PRIVACY: 30 more tracking parameters removed",
    "PRIVACY: Hide phone model (reduced user agent)", "PRIVACY: WebGL and audio fingerprint protection",
    "SPEED: Hidden tabs get low priority", "SPEED: Smoother scrolling on the visible tab", "SPEED: Safe Browsing starts in the background",
    "SPEED: DNS shield pre-checks your top sites"
)

fun MainActivity.featuresPanel(): Unit = panel("What's inside") { b ->
    note(b, FEATURES.size.toString() + " features, all built in, nothing to install.")
    FEATURES.forEachIndexed { i, f -> b.addView(label((i + 1).toString() + ".  " + f, 16f, C.TEXT).lin(l = dp(20), r = dp(16), t = dp(4), b = dp(4))) }
}


// ------------------------------------------------------------ new panels

fun MainActivity.screenTimePanel(): Unit = panel("Screen time") { b ->
    val today = screenTime(1)
    val week = screenTime(7)
    note(b, "Today: " + mins(today.sumOf { it.second }) + "\nLast 7 days: " + mins(week.sumOf { it.second }) + "\n\nTap a site to set a daily limit. Incognito tabs aren't counted.")
    val limits = Store.obj("limits")
    b.addView(section("Today"))
    if (today.isEmpty()) b.addView(label("Nothing yet today", 15f, C.SUB).lin(l = dp(16)))
    for ((h, sec) in today.take(30)) {
        val lim = limits.optInt(h, 0)
        b.addView(row(h, mins(sec) + if (lim > 0) "  ·  limit $lim min" else "") { limitPicker(h) }.lin(l = dp(12), r = dp(12)))
    }
    b.addView(section("This week"))
    for ((h, sec) in week.take(15)) b.addView(row(h, mins(sec)) { limitPicker(h) }.lin(l = dp(12), r = dp(12)))
}

private fun MainActivity.limitPicker(h: String) {
    val opts = listOf(0, 15, 30, 60, 90, 120)
    choose("Daily limit for $h", opts.map { if (it == 0) "No limit" else "$it minutes" }) { i ->
        val l = Store.obj("limits")
        if (opts[i] == 0) l.remove(h) else l.put(h, opts[i])
        Store.setObj("limits", l)
        screenTimePanel()
    }
}

fun MainActivity.sessionsPanel(): Unit = panel("Sessions") { b ->
    note(b, "Save the tabs you have open now as a set, for example \"Holiday planning\" or \"Bills\", and open them all again later.")
    b.addView(button("Save open tabs as a session") {
        ask("Session name", "e.g. Holiday planning", "") { n -> if (n.isNotBlank()) { saveSession(n.trim()); sessionsPanel() } }
    }.lin(l = dp(16), r = dp(16), t = dp(6)))
    val all = Store.obj("sessions")
    val names = all.keys().asSequence().toList().sortedByDescending { all.optJSONObject(it)?.optLong("t") ?: 0 }
    b.addView(section("Saved (" + names.size + ")"))
    for (n in names) {
        val o = all.optJSONObject(n) ?: continue
        val count = o.optJSONArray("tabs")?.length() ?: 0
        b.addView(row(n, "$count tabs · " + dateTime(o.optLong("t")), onLong = {
            confirm("Delete session $n?", "", "Delete") { all.remove(n); Store.setObj("sessions", all); sessionsPanel() }
        }) { closePanel(); openSession(n) }.lin(l = dp(12), r = dp(12)))
    }
}

fun MainActivity.watchPanel(): Unit = panel("Watched pages") { b ->
    note(b, "Yogi checks these pages each time you open the app (at most every 3 hours) and tells you when they change, for example a price, \"In stock\", or exam results.\nPages with changing ads or clocks may show as changed more often; add a word to watch for to avoid that.")
    val all = Store.obj("watch")
    for (u in all.keys().asSequence().toList()) {
        val o = all.optJSONObject(u) ?: continue
        val changed = o.optBoolean("changed")
        val find = o.optString("find")
        val sub = (if (changed) "🔔 " + o.optString("what") + " · " else "") + (if (find.isNotEmpty()) "watching \"" + find + "\" · " else "") +
            (if (o.optLong("checked") > 0) "checked " + dateTime(o.optLong("checked")) else "not checked yet")
        b.addView(row((if (changed) "● " else "") + o.optString("title").ifEmpty { u }, sub, onLong = {
            confirm("Stop watching?", o.optString("title"), "Stop") { all.remove(u); Store.setObj("watch", all); watchPanel() }
        }) {
            o.put("changed", false); Store.setObj("watch", all)
            closePanel(); newTab(u, false)
        }.lin(l = dp(12), r = dp(12)))
    }
    if (all.length() == 0) b.addView(label("Nothing watched yet. Open a page, then Menu → Watch for changes.", 15f, C.SUB).lin(l = dp(16), r = dp(16)))
    else b.addView(button("Check now") { checkWatchedPages(true); toast("Checking…") }.lin(l = dp(16), r = dp(16), t = dp(10)))
}

fun MainActivity.notesPanel(): Unit = panel("My notes") { b ->
    val all = Store.obj("notes")
    val keys = all.keys().asSequence().toList().sortedByDescending { all.optJSONObject(it)?.optLong("t") ?: 0 }
    if (keys.isEmpty()) note(b, "Add a private note to any page with Menu → Page note. It shows again when you come back to that page.")
    for (k in keys) {
        val o = all.optJSONObject(k) ?: continue
        b.addView(row(o.optString("text"), o.optString("title").ifEmpty { k } + " · " + date(o.optLong("t")), onLong = {
            confirm("Delete note?", o.optString("text"), "Delete") { all.remove(k); Store.setObj("notes", all); notesPanel() }
        }) { closePanel(); newTab(o.optString("url"), false) }.lin(l = dp(12), r = dp(12)))
    }
}

fun MainActivity.scansPanel(): Unit = panel("Recent QR scans") { b ->
    val list = Store.str("qrHistory").split('\u0001').filter { it.isNotEmpty() }
    b.addView(button("📷 Scan a QR code") { closePanel(); scanQr() }.lin(l = dp(16), r = dp(16), t = dp(8)))
    if (list.isEmpty()) b.addView(label("No scans yet", 15f, C.SUB).lin(l = dp(16), t = dp(12)))
    for (s in list) b.addView(row(s.take(120), "", onLong = {
        Store.setStr("qrHistory", list.filter { it != s }.joinToString("\u0001")); scansPanel()
    }) { closePanel(); qrResult(s) }.lin(l = dp(12), r = dp(12)))
    if (list.isNotEmpty()) b.addView(label("Long-press a scan to remove it.", 13f, C.SUB).lin(l = dp(16), t = dp(6)))
}

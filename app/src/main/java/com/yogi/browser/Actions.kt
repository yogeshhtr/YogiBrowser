package com.yogi.browser

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.Locale

// ------------------------------------------------------------ downloads

fun MainActivity.download(t: Tab, url: String, ua: String?, cd: String?, mime: String?, len: Long) {
    if (!url.startsWith("http://") && !url.startsWith("https://")) {
        info("Download", "This file is created by the page itself (a \"blob\" or \"data\" link), which Android's download manager can't save. Try the site's other download link.")
        return
    }
    val name = URLUtil.guessFileName(url, cd, mime)
    val host = Uri.parse(url).host ?: ""
    val apk = name.lowercase(Locale.US).endsWith(".apk") || mime == "application/vnd.android.package-archive"
    val warn = if (apk) "\n\n⚠ This is an app file (APK). Apps from websites can harm your phone or steal money. Only continue if you fully trust $host." else ""
    confirm(if (apk) "Download an app file?" else "Download this file?", name + (if (len > 0) "  (" + size(len) + ")" else "") + "\nfrom " + host + warn, "Download") {
        val go = {
            try {
                val r = DownloadManager.Request(Uri.parse(url))
                    .setTitle(name).setDescription(host)
                    .addRequestHeader("User-Agent", ua ?: mobileUa)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                if (!mime.isNullOrEmpty() && mime != "image/*") r.setMimeType(mime)
                cookiesFor(t).getCookie(url)?.let { r.addRequestHeader("Cookie", it) }
                val id = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
                val ids = Store.str("downloads").split(',').filter { it.isNotEmpty() }.takeLast(199) + id.toString()
                Store.setStr("downloads", ids.joinToString(","))
                toast("Downloading $name")
            } catch (e: Exception) { toast("Download failed: " + (e.message ?: "")) }
        }
        if (Build.VERSION.SDK_INT in 23..28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDownload = go
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), MainActivity.REQ_PERM_STORAGE)
        } else go()
    }
}

// ------------------------------------------------------------ website permissions

fun MainActivity.askWebPermission(req: PermissionRequest) {
    val what = ArrayList<String>()
    val need = ArrayList<String>()
    for (r in req.resources) when (r) {
        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> { what.add("camera"); need.add(Manifest.permission.CAMERA) }
        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> { what.add("microphone"); need.add(Manifest.permission.RECORD_AUDIO); need.add(Manifest.permission.MODIFY_AUDIO_SETTINGS) }
        PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> what.add("protected video playback (DRM)")
        else -> {}
    }
    if (what.isEmpty()) { req.deny(); return }
    val host = req.origin.host ?: req.origin.toString()
    android.app.AlertDialog.Builder(this).setTitle("Allow $host?")
        .setMessage("This site wants to use your " + what.joinToString(" and ") + ".")
        .setPositiveButton("Allow") { _, _ ->
            val missing = need.filter { Build.VERSION.SDK_INT >= 23 && checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isEmpty()) req.grant(req.resources)
            else { pendingWebPerm = req; requestPermissions(missing.toTypedArray(), MainActivity.REQ_PERM_WEB) }
        }
        .setNegativeButton("Block") { _, _ -> req.deny() }
        .setOnCancelListener { req.deny() }
        .show()
}

fun MainActivity.askLocation(origin: String, cb: GeolocationPermissions.Callback) {
    val host = Uri.parse(origin).host ?: origin
    android.app.AlertDialog.Builder(this).setTitle("Share your location with $host?")
        .setPositiveButton("Allow") { _, _ ->
            if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                pendingGeo = origin to cb
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), MainActivity.REQ_PERM_GEO)
            } else cb.invoke(origin, true, false)
        }
        .setNegativeButton("Block") { _, _ -> cb.invoke(origin, false, false) }
        .setOnCancelListener { cb.invoke(origin, false, false) }
        .show()
}

// ------------------------------------------------------------ user scripts

fun MainActivity.confirmScript(s: UserScript) {
    val sites = s.matches.joinToString("\n") { "  • $it" }
    confirm(
        "Install " + (if (s.css) "user style" else "user script") + "?",
        s.name + (if (s.version.isNotEmpty()) " (v" + s.version + ")" else "") + "\n" + s.desc + "\n\nRuns on:\n" + sites +
            "\n\nOnly install scripts you trust: a script can read and change the pages it runs on.",
        "Install"
    ) { Scripts.install(s); toast("Installed: " + s.name); refreshPanel() }
}

fun MainActivity.offerScript(url: String) {
    toast("Reading script…")
    bg {
        val text = try { Net.get(url) } catch (_: Exception) { null }
        val s = text?.let { Scripts.parse(it, url) }
        ui { if (s == null) toast("That isn't a user script or style") else confirmScript(s) }
    }
}

fun MainActivity.installScriptFile(uri: Uri) {
    try {
        var name = uri.lastPathSegment ?: "script"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
        val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
        val s = Scripts.parse(text, name)
        if (s == null) toast("No ==UserScript== header found") else confirmScript(s)
    } catch (_: Exception) { toast("Couldn't read that file") }
}

// ------------------------------------------------------------ backup

private val skipKeys = setOf("tabs", "curTab", "needsClear")

fun MainActivity.exportTo(uri: Uri) {
    try {
        val prefs = JSONObject()
        for ((k, v) in Store.prefs().all) {
            if (k in skipKeys || v == null) continue
            val type = when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; is String -> "s"; else -> continue }
            prefs.put(k, JSONObject().put("t", type).put("v", v))
        }
        val bm = JSONArray()
        for (e in Db.bookmarks()) bm.put(JSONObject().put("url", e.url).put("title", e.title).put("folder", e.folder).put("dial", e.dial))
        val o = JSONObject().put("app", "Yogi Browser").put("version", 1).put("prefs", prefs).put("bookmarks", bm).put("scripts", Scripts.toJson())
        contentResolver.openOutputStream(uri)?.use { it.write(o.toString(1).toByteArray()) }
        toast("Settings, bookmarks and scripts saved")
    } catch (_: Exception) { toast("Couldn't save the backup") }
}

fun MainActivity.importFrom(uri: Uri) {
    try {
        val o = JSONObject(contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: "")
        val prefs = o.optJSONObject("prefs")
        if (prefs != null) {
            val ed = Store.prefs().edit()
            for (k in prefs.keys()) {
                if (k in skipKeys) continue
                val p = prefs.getJSONObject(k)
                when (p.optString("t")) {
                    "b" -> ed.putBoolean(k, p.getBoolean("v"))
                    "i" -> ed.putInt(k, p.getInt("v"))
                    "l" -> ed.putLong(k, p.getLong("v"))
                    "f" -> ed.putFloat(k, p.getDouble("v").toFloat())
                    "s" -> ed.putString(k, p.getString("v"))
                }
            }
            ed.apply()
        }
        val bm = o.optJSONArray("bookmarks") ?: JSONArray()
        for (i in 0 until bm.length()) {
            val b = bm.getJSONObject(i)
            val u = b.optString("url")
            if (u.isNotEmpty() && !Db.isBookmarked(u)) Db.addBookmark(u, b.optString("title"), b.optString("folder"), b.optBoolean("dial"))
        }
        val sc = o.optJSONArray("scripts") ?: JSONArray()
        for (i in 0 until sc.length()) Scripts.install(UserScript.fromJson(sc.getJSONObject(i)))
        Sites.reload(); Blocker.loadUser(); Scripts.invalidate()
        rebuildUi()
        toast("Backup restored")
    } catch (_: Exception) { toast("That file isn't a Yogi Browser backup") }
}

// ------------------------------------------------------------ clearing data

fun MainActivity.clearData(history: Boolean, cookies: Boolean, cache: Boolean) {
    if (history) {
        Db.clearHistory()
        for (t in tabs) t.web?.clearHistory()
        closed.clear()
    }
    if (cookies) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        try { WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword() } catch (_: Exception) {}
        try { WebViewDatabase.getInstance(this).clearFormData() } catch (_: Exception) {}
    }
    if (cache) {
        val w = tabs.firstNotNullOfOrNull { it.web }
        if (w != null) w.clearCache(true) else try { WebView(this).apply { clearCache(true); destroy() } } catch (_: Exception) {}
        Net.clearDnsCache()
    }
}

// ------------------------------------------------------------ page tools

fun MainActivity.toggleShieldHere() {
    val t = cur ?: return
    val host = Sites.key(t.pageHost)
    if (host.isEmpty() || t.url.startsWith(Home.URL)) { toast("Open a website first"); return }
    val on = Sites.get(host).optBoolean("shield", true)
    Sites.set(host, "shield", if (on) false else null)
    toast(if (on) "Shields down for $host" else "Shields up for $host")
    t.shieldOn = !on
    web?.reload()
    updateBar()
}

fun MainActivity.readerMode() {
    val t = cur ?: return
    val w = t.web ?: return
    if (t.reader) { if (w.canGoBack()) w.goBack() else w.reload(); return }
    if (t.url.startsWith(Home.URL)) { toast("Open an article first"); return }
    w.evaluateJavascript(Scripts.READER_JS) { res ->
        val s = try { JSONTokener(res).nextValue() as? String } catch (_: Exception) { null }
        if (s == null) { toast("No article found on this page"); return@evaluateJavascript }
        try {
            val o = JSONObject(s)
            val blocks = o.getJSONArray("blocks")
            if (blocks.length() < 2) { toast("No article found on this page"); return@evaluateJavascript }
            val dark = C.night
            val sepia = Store.bool("readerSepia", false)
            val bg = if (dark) "#121212" else if (sepia) "#f4ecd8" else "#ffffff"
            val fg = if (dark) "#e6e6e6" else if (sepia) "#3b2f1e" else "#1a1a1a"
            val sb = StringBuilder()
            sb.append("<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>")
                .append(esc(o.optString("title"))).append("</title><style>body{margin:0;background:").append(bg).append(";color:").append(fg)
                .append(";font-family:Georgia,serif;font-size:21px;line-height:1.7}.w{max-width:42em;margin:0 auto;padding:20px 18px 80px}")
                .append("h1{font-family:sans-serif;font-size:1.5em;line-height:1.3}h2{font-family:sans-serif;font-size:1.2em;margin-top:1.4em}")
                .append("img{max-width:100%;height:auto;border-radius:8px;margin:10px 0}.s{color:#0f766e;font:600 .8em sans-serif}")
                .append("blockquote{border-left:4px solid #0f766e;margin:1em 0;padding-left:14px;font-style:italic}pre{white-space:pre-wrap;font-size:.8em}")
                .append("a{color:#0f766e}</style></head><body><div class=w><div class=s>").append(esc(o.optString("site")))
                .append(" · Reader view</div><h1>").append(esc(o.optString("title"))).append("</h1>")
            for (i in 0 until blocks.length()) {
                val b = blocks.getJSONObject(i)
                val v = b.optString("v")
                when (b.optString("t")) {
                    "h" -> sb.append("<h2>").append(esc(v)).append("</h2>")
                    "l" -> sb.append("<p>• ").append(esc(v)).append("</p>")
                    "q" -> sb.append("<blockquote>").append(esc(v)).append("</blockquote>")
                    "c" -> sb.append("<pre>").append(esc(v)).append("</pre>")
                    "i" -> if (v.startsWith("https://") || v.startsWith("http://")) sb.append("<img loading=lazy src=\"").append(esc(v)).append("\" alt=\"").append(esc(b.optString("a"))).append("\">")
                    else -> sb.append("<p>").append(esc(v).replace("\n", "<br>")).append("</p>")
                }
            }
            sb.append("</div></body></html>")
            t.readerPending = true
            w.loadDataWithBaseURL(t.url, sb.toString(), "text/html", "utf-8", t.url)
        } catch (_: Exception) { toast("No article found on this page") }
    }
}

fun MainActivity.translatePage() {
    val t = cur ?: return
    if (!t.url.startsWith("http") || t.url.startsWith(Home.URL)) { toast("Open a website first"); return }
    val lang = Store.str("trLang", Locale.getDefault().language).ifEmpty { "en" }
    loadIn(t, "https://translate.google.com/translate?sl=auto&tl=" + lang + "&u=" + Uri.encode(t.url))
}

fun MainActivity.savePdf() {
    val t = cur ?: return
    val w = t.web ?: return
    val name = t.title.ifEmpty { "Web page" }.take(60)
    try {
        (getSystemService(Context.PRINT_SERVICE) as PrintManager).print(name, w.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
    } catch (_: Exception) { toast("Printing isn't available on this phone") }
}

fun MainActivity.saveOffline() {
    val t = cur ?: return
    val w = t.web ?: return
    if (t.url.startsWith(Home.URL)) { toast("Open a website first"); return }
    val dir = File(filesDir, "offline").apply { mkdirs() }
    val f = File(dir, System.currentTimeMillis().toString() + ".mht")
    w.saveWebArchive(f.path, false) { path ->
        if (path == null) { toast("Couldn't save this page"); return@saveWebArchive }
        val idx = Store.obj("offline")
        idx.put(f.name, JSONObject().put("title", t.title).put("url", t.url).put("t", System.currentTimeMillis()))
        Store.setObj("offline", idx)
        toast("Saved for offline reading")
    }
}

fun MainActivity.openOffline(file: File) {
    val t = newTab(null, false, load = false)
    t.web?.settings?.allowFileAccess = true
    loadIn(t, Uri.fromFile(file).toString())
}

fun MainActivity.addToHome() {
    val t = cur ?: return
    if (t.url.startsWith(Home.URL) || !t.url.startsWith("http")) { toast("Open a website first"); return }
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) { toast("Your home screen doesn't support shortcuts"); return }
    val title = t.title.ifEmpty { Uri.parse(t.url).host ?: "Site" }.take(24)
    val icon = t.icon?.let { IconCompat.createWithBitmap(Bitmap.createScaledBitmap(it, 128, 128, true)) }
        ?: IconCompat.createWithResource(this, R.mipmap.ic_launcher)
    val i = Intent(Intent.ACTION_VIEW, Uri.parse(t.url)).setPackage(packageName).putExtra("yogiShortcut", true)
    val info = ShortcutInfoCompat.Builder(this, "s" + t.url.hashCode()).setShortLabel(title).setIcon(icon).setIntent(i).build()
    ShortcutManagerCompat.requestPinShortcut(this, info, null)
}

fun MainActivity.openPrivateDnsSettings() {
    val r = Net.resolver
    copy(r.dot)
    val tries = listOf(Intent("android.settings.PRIVATE_DNS_SETTINGS"), Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS), Intent(android.provider.Settings.ACTION_SETTINGS))
    for (i in tries) {
        try { startActivity(i); toast("Copied " + r.dot + " — choose Private DNS, then paste it"); return } catch (_: Exception) {}
    }
}

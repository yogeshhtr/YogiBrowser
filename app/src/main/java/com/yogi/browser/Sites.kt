package com.yogi.browser

import android.net.Uri
import android.webkit.WebResourceResponse
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** Per-site settings: shield, JavaScript, desktop mode, text zoom. Stored by host without "www.". */
object Sites {
    private var cache: JSONObject? = null
    private fun all(): JSONObject = cache ?: Store.obj("sites").also { cache = it }

    fun key(host: String) = host.lowercase(Locale.US).removePrefix("www.")
    fun get(host: String): JSONObject = all().optJSONObject(key(host)) ?: JSONObject()

    fun set(host: String, k: String, v: Any?) {
        if (host.isEmpty()) return
        val a = all()
        val o = a.optJSONObject(key(host)) ?: JSONObject()
        if (v == null) o.remove(k) else o.put(k, v)
        if (o.length() == 0) a.remove(key(host)) else a.put(key(host), o)
        Store.setObj("sites", a)
        if (k == "shield" || k == "mute") Scripts.invalidate()
    }

    fun reset(host: String) { val a = all(); a.remove(key(host)); Store.setObj("sites", a); Scripts.invalidate() }
    fun reload() { cache = null }

    fun hosts(): List<String> { val a = all(); return a.keys().asSequence().toList().sorted() }

    fun shield(host: String): Boolean = Store.bool("shields", true) && get(host).optBoolean("shield", true) && !Blocker.userAllowed(key(host))
    fun js(host: String): Boolean = get(host).optBoolean("js", Store.bool("jsDefault", true))
    fun desktop(host: String): Boolean = get(host).optBoolean("desktop", false)
    fun zoom(host: String): Int = get(host).optInt("zoom", Store.int("zoom", 100))

    fun mutedHosts(): List<String> { val a = all(); return a.keys().asSequence().filter { a.optJSONObject(it)?.optBoolean("mute") == true }.toList() }

    fun shieldOffHosts(): List<String> {
        val out = ArrayList<String>()
        val a = all()
        for (k in a.keys()) if (a.optJSONObject(k)?.optBoolean("shield", true) == false) { out.add(k); out.add("www.$k") }
        return out
    }

    // ------------------------------------------------------------ links

    private val trackers = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id", "utm_name", "utm_reader", "utm_brand", "utm_social",
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "mc_cid", "mc_eid", "igshid", "igsh", "yclid", "_hsenc", "_hsmi",
        "mkt_tok", "oly_anon_id", "oly_enc_id", "vero_id", "wickedid", "twclid", "ttclid", "srsltid", "_openstat", "rb_clickid", "s_cid",
        "gad_source", "gclsrc", "_gl", "epik", "pk_campaign", "pk_kwd", "pk_source", "pk_medium", "mtm_campaign", "mtm_source", "mtm_medium",
        "mtm_keyword", "ncid", "sr_share", "fb_action_ids", "fb_action_types", "fb_source", "fb_ref", "action_object_map", "action_type_map",
        "__hssc", "__hstc", "__hsfp", "hsctatracking", "_branch_match_id", "_branch_referrer", "spm", "scm", "trk", "trkcampaign", "li_fat_id"
    )

    /** Removes known tracking parameters (utm_*, fbclid, gclid, YouTube's share "si", ...). */
    fun clean(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val hash = url.indexOf('#', q)
        val query = if (hash < 0) url.substring(q + 1) else url.substring(q + 1, hash)
        val host = try { Uri.parse(url).host ?: "" } catch (_: Exception) { "" }
        val yt = host.endsWith("youtube.com") || host == "youtu.be"
        val kept = query.split('&').filter { p ->
            val k = p.substringBefore('=').lowercase(Locale.US)
            k.isNotEmpty() && k !in trackers && !(yt && (k == "si" || k == "pp" || k == "feature"))
        }
        if (kept.size == query.split('&').size) return url
        val base = url.substring(0, q)
        return base + (if (kept.isEmpty()) "" else "?" + kept.joinToString("&")) + (if (hash < 0) "" else url.substring(hash))
    }

    /** Known "bounce" redirectors and the parameter that holds the real destination. */
    private val bouncers = listOf(
        "google." to listOf("q", "url"), "l.facebook.com" to listOf("u"), "lm.facebook.com" to listOf("u"), "l.messenger.com" to listOf("u"),
        "l.instagram.com" to listOf("u"), "l.threads.net" to listOf("u"), "youtube.com" to listOf("q"), "out.reddit.com" to listOf("url"),
        "steamcommunity.com" to listOf("url"), "slack-redir.net" to listOf("url"), "duckduckgo.com" to listOf("uddg"),
        "t.umblr.com" to listOf("z"), "href.li" to listOf(), "click.linksynergy.com" to listOf("murl"), "linkedin.com" to listOf("url"),
        "vk.com" to listOf("to"), "exit.sc" to listOf("url"), "away.vk.com" to listOf("to"), "deviantart.com" to listOf("url")
    )
    private val bouncePaths = listOf("/url", "/l.php", "/redirect", "/linkfilter", "/l/", "/away", "/leave", "/out", "/safety/go", "/redir", "/r/")

    /**
     * Debouncing: when a link goes through a tracking redirect (google.com/url?q=…, l.facebook.com/l.php?u=…),
     * skip straight to the real site so the tracker never sees the click.
     */
    fun unwrap(url: String): String? {
        val u = try { Uri.parse(url) } catch (_: Exception) { return null }
        val host = u.host?.lowercase(Locale.US) ?: return null
        val path = u.path ?: ""
        if (host == "href.li") return url.substringAfter("href.li/?", "").takeIf { it.startsWith("http") }
        for ((h, keys) in bouncers) {
            if (!host.contains(h)) continue
            if (bouncePaths.none { path.startsWith(it) }) continue
            for (k in keys) {
                val v = try { u.getQueryParameter(k) } catch (_: Exception) { null } ?: continue
                if (v.startsWith("http://") || v.startsWith("https://")) return v
            }
        }
        return null
    }

    val engines = listOf(
        "DuckDuckGo" to "https://duckduckgo.com/?q=%s",
        "Startpage" to "https://www.startpage.com/do/search?query=%s",
        "Mojeek" to "https://www.mojeek.com/search?q=%s",
        "Qwant" to "https://www.qwant.com/?q=%s",
        "Ecosia" to "https://www.ecosia.org/search?q=%s",
        "Google" to "https://www.google.com/search?q=%s",
        "Bing" to "https://www.bing.com/search?q=%s",
        "Wikipedia" to "https://en.wikipedia.org/wiki/Special:Search?search=%s"
    )

    fun engine(): Pair<String, String> = engines[Store.int("engine", 0).coerceIn(0, engines.size - 1)]
    fun search(q: String): String = engine().second.replace("%s", Uri.encode(q))

    /** What the user typed -> a URL (web address or a search). */
    fun toUrl(s0: String): String {
        val s = s0.trim()
        if (s.isEmpty()) return Home.URL
        val lower = s.lowercase(Locale.US)
        if (!s.contains(' ') && (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("file://") || lower.startsWith("about:"))) return s
        if (!s.contains(' ') && Regex("^[\\w.-]+\\.[a-z]{2,}(:\\d+)?([/?#].*)?$", RegexOption.IGNORE_CASE).matches(s)) return "https://$s"
        if (!s.contains(' ') && (lower.startsWith("localhost") || Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?$").matches(s))) return "http://$s"
        return search(s)
    }

    fun display(url: String): String = when {
        url.startsWith(Home.URL) || url.isEmpty() -> ""
        else -> url.removePrefix("https://").removeSuffix("/")
    }
}

/** The new-tab page: big speed dial tiles, a search box and what the shields saved you. */
object Home {
    const val HOST = "yogi.home"
    const val URL = "https://yogi.home/"
    val blockedTotal = AtomicLong(0)

    fun response(): WebResourceResponse {
        val html = page()
        return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(html.toByteArray()))
    }

    private fun page(): String {
        val dark = C.night
        val bg = if (dark) "#0b1214" else "#f4f6f8"
        val card = if (dark) "#162024" else "#ffffff"
        val text = if (dark) "#eff5f4" else "#111827"
        val sub = if (dark) "#9db0ae" else "#5b6470"
        val zoom = (100 * textScale).toInt()
        val tiles = StringBuilder()
        val colors = listOf("#0f766e", "#2563eb", "#7c3aed", "#db2777", "#ea580c", "#16a34a", "#0891b2", "#4f46e5")
        for ((i, e) in Db.dial().withIndex()) {
            val name = e.title.ifEmpty { Uri.parse(e.url).host ?: e.url }
            val letter = name.trim().take(1).uppercase(Locale.getDefault())
            tiles.append("<a class=t href=\"").append(esc(e.url)).append("\"><span class=l style=\"background:")
                .append(colors[i % colors.size]).append("\">").append(esc(letter)).append("</span><span class=n>")
                .append(esc(name)).append("</span></a>")
        }
        val n = blockedTotal.get()
        val mb = n * 30 / 1024.0
        val min = n * 0.06 / 60.0
        val disc = StringBuilder()
        for (c in Discover.all()) disc.append("<a class=d href='").append(URL).append("discover?c=").append(c.id).append("'>").append(c.icon).append(' ').append(esc(c.name)).append("</a>")
        val brief = StringBuilder()
        if (smartOn && Store.bool("brief", true)) {
            val top = Discover.brief()
            if (top.isNotEmpty()) {
                brief.append("<div class=br><div class=bh>Today's brief</div>")
                for ((it, src) in top) brief.append("<a class=bi href=\"").append(esc(it.link)).append("\">").append(esc(it.title))
                    .append("<span>").append(esc(it.source)).append(if (src >= 2) " · $src sources" else "").append("</span></a>")
                brief.append("<a class=bm href='").append(URL).append("discover'>More news →</a></div>")
            }
        }
        val stats = if (n > 0) String.format(Locale.US, "<b>%,d</b> ads &amp; trackers blocked · about <b>%.0f MB</b> and <b>%.0f min</b> saved", n, mb, min)
        else "Shields are up. Ads and trackers will be blocked."
        return """<!doctype html><html><head><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1">
<title>New tab</title><style>
body{margin:0;background:$bg;color:$text;font-family:sans-serif;font-size:$zoom%}
.w{max-width:640px;margin:0 auto;padding:28px 16px}
h1{font-size:1.6em;margin:8px 4px 18px;color:#0f766e}
form{display:flex;background:$card;border-radius:28px;box-shadow:0 1px 4px rgba(0,0,0,.15);overflow:hidden}
input{flex:1;border:0;background:transparent;color:$text;font-size:1.2em;padding:16px 20px;outline:none}
button{border:0;background:#0f766e;color:#fff;font-size:1.1em;padding:0 22px}
.g{display:grid;grid-template-columns:repeat(3,1fr);gap:14px;margin:26px 0}
.t{display:flex;flex-direction:column;align-items:center;text-decoration:none;color:$text;background:$card;border-radius:18px;padding:16px 6px}
.l{width:54px;height:54px;border-radius:27px;color:#fff;font-size:1.6em;font-weight:bold;display:flex;align-items:center;justify-content:center}
.n{margin-top:8px;font-size:1em;text-align:center;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;max-width:100%}
.s{color:$sub;font-size:1em;line-height:1.5;text-align:center;background:$card;border-radius:16px;padding:14px}
.s b{color:#0f766e}
.br{background:$card;border-radius:16px;padding:14px 16px;margin:18px 0 4px}.bh{font-weight:bold;color:#0f766e;font-size:1.1em;margin-bottom:6px}
.bi{display:block;color:$text;text-decoration:none;font-size:1.05em;line-height:1.35;padding:8px 0;border-bottom:1px solid rgba(128,128,128,.2)}
.bi span{display:block;color:$sub;font-size:.85em;margin-top:2px}.bm{display:block;color:#0f766e;text-decoration:none;margin-top:8px}
.dr{display:flex;flex-wrap:wrap;gap:10px;margin:22px 0 4px}
.d{text-decoration:none;color:$text;background:$card;border-radius:22px;padding:11px 16px;font-size:1.05em}
</style></head><body><div class=w><h1>&#x1F6E1; Yogi Browser</h1>
<form action="${URL}search" method=get><input name=q placeholder="Search or type a web address" autocomplete=off><button>Go</button></form>
$brief<div class=dr>$disc</div><div class=g>$tiles</div><div class=s>$stats</div></div></body></html>"""
    }
}

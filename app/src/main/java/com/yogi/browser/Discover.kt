package com.yogi.browser

import android.net.Uri
import android.util.Xml
import android.webkit.WebResourceResponse
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Discover: headlines from public RSS feeds, grouped by topic and region.
 * Stories covered by several sources rise to the top ("Big story"). Articles open on the publisher's site.
 */
object Discover {
    class Feed(val name: String, val url: String)
    class Section(val id: String, val name: String, val feeds: List<Feed>)
    class Category(val id: String, val icon: String, val name: String, val sections: List<Section>)

    class Item(val title: String, val link: String, val source: String, val time: Long, val text: String, val image: String) {
        val words: Set<String> by lazy {
            title.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 4 && it !in stop }.toSet()
        }
    }

    private val stop = setOf("with", "from", "that", "this", "have", "will", "after", "over", "into", "about", "says", "said", "their",
        "they", "what", "when", "where", "which", "while", "more", "than", "were", "been", "being", "could", "would", "should",
        "news", "live", "video", "watch", "latest", "update", "updates", "today", "year", "years", "first", "amid", "against")

    private fun f(n: String, u: String) = Feed(n, u)

    val categories = listOf(
        Category("news", "📰", "News", listOf(
            Section("world", "World", listOf(
                f("BBC", "https://feeds.bbci.co.uk/news/world/rss.xml"),
                f("Al Jazeera", "https://www.aljazeera.com/xml/rss/all.xml"),
                f("The Guardian", "https://www.theguardian.com/world/rss"),
                f("NPR", "https://feeds.npr.org/1004/rss.xml"),
                f("DW", "https://rss.dw.com/rdf/rss-en-world"),
                f("France 24", "https://www.france24.com/en/rss"))),
            Section("nepal", "Nepal", listOf(
                f("Kathmandu Post", "https://kathmandupost.com/rss"),
                f("Onlinekhabar English", "https://english.onlinekhabar.com/feed"),
                f("The Himalayan Times", "https://thehimalayantimes.com/rssFeed/15"),
                f("Nepali Times", "https://nepalitimes.com/feed"),
                f("Republica", "https://myrepublica.nagariknetwork.com/rss"))),
            Section("nepali", "नेपाली", listOf(
                f("BBC नेपाली", "https://feeds.bbci.co.uk/nepali/rss.xml"),
                f("अनलाइनखबर", "https://www.onlinekhabar.com/feed"),
                f("सेतोपाटी", "https://www.setopati.com/feed"),
                f("रातोपाटी", "https://ratopati.com/feed"))),
            Section("asia", "South Asia", listOf(
                f("BBC Asia", "https://feeds.bbci.co.uk/news/world/asia/rss.xml"),
                f("The Hindu", "https://www.thehindu.com/news/international/feeder/default.rss"),
                f("Times of India", "https://timesofindia.indiatimes.com/rssfeedstopstories.cms"),
                f("Dawn", "https://www.dawn.com/feeds/home"))),
            Section("us", "Americas", listOf(
                f("NPR", "https://feeds.npr.org/1001/rss.xml"),
                f("New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/HomePage.xml"),
                f("BBC US & Canada", "https://feeds.bbci.co.uk/news/world/us_and_canada/rss.xml"))),
            Section("europe", "Europe", listOf(
                f("BBC Europe", "https://feeds.bbci.co.uk/news/world/europe/rss.xml"),
                f("DW", "https://rss.dw.com/rdf/rss-en-eu"),
                f("The Guardian Europe", "https://www.theguardian.com/world/europe-news/rss"))))),
        Category("sports", "⚽", "Sports", listOf(
            Section("all", "All sports", listOf(
                f("BBC Sport", "https://feeds.bbci.co.uk/sport/rss.xml"),
                f("ESPN", "https://www.espn.com/espn/rss/news"),
                f("The Guardian Sport", "https://www.theguardian.com/sport/rss"),
                f("Sky Sports", "https://www.skysports.com/rss/12040"))),
            Section("cricket", "Cricket", listOf(
                f("ESPNcricinfo", "https://www.espncricinfo.com/rss/content/story/feeds/0.xml"),
                f("BBC Cricket", "https://feeds.bbci.co.uk/sport/cricket/rss.xml"))),
            Section("football", "Football", listOf(
                f("BBC Football", "https://feeds.bbci.co.uk/sport/football/rss.xml"),
                f("The Guardian Football", "https://www.theguardian.com/football/rss"))))),
        Category("tech", "📱", "Tech & Gadgets", listOf(
            Section("all", "Tech", listOf(
                f("The Verge", "https://www.theverge.com/rss/index.xml"),
                f("Ars Technica", "https://feeds.arstechnica.com/arstechnica/index"),
                f("Engadget", "https://www.engadget.com/rss.xml"),
                f("TechCrunch", "https://techcrunch.com/feed/"),
                f("BBC Technology", "https://feeds.bbci.co.uk/news/technology/rss.xml"))),
            Section("phones", "Phones", listOf(
                f("GSMArena", "https://www.gsmarena.com/rss-news-reviews.php3"),
                f("Android Authority", "https://www.androidauthority.com/feed/"))))),
        Category("science", "🔬", "Science & Learning", listOf(
            Section("all", "Science", listOf(
                f("ScienceDaily", "https://www.sciencedaily.com/rss/all.xml"),
                f("NASA", "https://www.nasa.gov/feed/"),
                f("BBC Science", "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml"),
                f("Phys.org", "https://phys.org/rss-feed/"))))),
        Category("health", "🩺", "Health", listOf(
            Section("all", "Health", listOf(
                f("BBC Health", "https://feeds.bbci.co.uk/news/health/rss.xml"),
                f("WHO", "https://www.who.int/rss-feeds/news-english.xml"),
                f("NPR Health", "https://feeds.npr.org/1128/rss.xml"))))),
        Category("business", "💼", "Business", listOf(
            Section("all", "Business", listOf(
                f("BBC Business", "https://feeds.bbci.co.uk/news/business/rss.xml"),
                f("The Guardian Business", "https://www.theguardian.com/business/rss"),
                f("CNBC", "https://www.cnbc.com/id/100003114/device/rss/rss.html"))))),
        Category("fun", "🎬", "Entertainment", listOf(
            Section("all", "Entertainment", listOf(
                f("BBC Entertainment", "https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml"),
                f("Variety", "https://variety.com/feed/"),
                f("The Guardian Film", "https://www.theguardian.com/film/rss"),
                f("The Guardian Music", "https://www.theguardian.com/music/rss")))))
    )

    /** Your own feeds ("name|url" per line) as an extra category. */
    private fun mine(): Category? {
        val feeds = Store.str("myFeeds").lines().mapNotNull { l ->
            val p = l.split('|', limit = 2)
            if (p.size == 2 && p[1].trim().startsWith("http")) Feed(p[0].trim(), p[1].trim()) else null
        }
        return if (feeds.isEmpty()) null else Category("mine", "⭐", "My feeds", listOf(Section("all", "My feeds", feeds)))
    }

    fun all(): List<Category> = categories + listOfNotNull(mine())

    // ------------------------------------------------------------ fetching

    private class Cached(val t: Long, val items: List<Item>)
    private val cache = ConcurrentHashMap<String, Cached>()
    private val pool = Executors.newFixedThreadPool(6)

    private fun fetch(feed: Feed, force: Boolean): List<Item> {
        val c = cache[feed.url]
        if (!force && c != null && System.currentTimeMillis() - c.t < 15 * 60_000) return c.items
        return try {
            val items = parse(Net.get(feed.url), feed.name)
            cache[feed.url] = Cached(System.currentTimeMillis(), items)
            items
        } catch (_: Exception) { c?.items ?: emptyList() }
    }

    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss zzz",
        "dd MMM yyyy HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'", "EEE, dd MMM yyyy HH:mm Z"
    )

    private fun date(s: String): Long {
        val v = s.trim()
        for (p in dateFormats) {
            try {
                val f = SimpleDateFormat(p, Locale.US)
                if (p.endsWith("'Z'")) f.timeZone = java.util.TimeZone.getTimeZone("UTC")
                return f.parse(v)?.time ?: continue
            } catch (_: Exception) {}
        }
        return 0
    }

    private fun clean(html: String): String =
        html.replace(Regex("<[^>]*>"), " ").replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&#039;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&#8217;", "’").replace("&#8216;", "‘")
            .replace("&#8220;", "“").replace("&#8221;", "”").replace("&#8211;", "–").replace("&#8230;", "…").replace(Regex("\\s+"), " ").trim()

    /** RSS 2.0, RSS 1.0 (RDF) and Atom. */
    fun parse(xml: String, source: String): List<Item> {
        val out = ArrayList<Item>()
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(StringReader(xml))
        var inItem = false
        var title = ""; var link = ""; var time = 0L; var text = ""; var image = ""
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT && out.size < 40) {
            val name = p.name?.lowercase(Locale.US) ?: ""
            if (ev == XmlPullParser.START_TAG) {
                if (name == "item" || name == "entry") { inItem = true; title = ""; link = ""; time = 0; text = ""; image = "" }
                else if (inItem) try { when (name) {
                    "title" -> title = clean(p.nextText())
                    "link" -> { val h = p.getAttributeValue(null, "href"); val rel = p.getAttributeValue(null, "rel")
                        if (h != null) { if (link.isEmpty() && (rel == null || rel == "alternate")) link = h } else link = p.nextText().trim() }
                    "pubdate", "published", "updated", "dc:date" -> if (time == 0L) time = date(p.nextText())
                    "description", "summary", "content:encoded", "content" -> {
                        val raw = p.nextText()
                        if (image.isEmpty()) Regex("<img[^>]+src=[\"']([^\"']+)[\"']").find(raw)?.let { image = it.groupValues[1] }
                        if (text.isEmpty() || name == "description") text = clean(raw).take(220)
                    }
                    "media:thumbnail", "media:content", "enclosure" -> {
                        val u = p.getAttributeValue(null, "url") ?: ""
                        val type = (p.getAttributeValue(null, "type") ?: p.getAttributeValue(null, "medium") ?: "image").lowercase(Locale.US)
                        if (u.isNotEmpty() && image.isEmpty() && type.startsWith("image")) image = u
                    }
                } } catch (_: Exception) {}
            } else if (ev == XmlPullParser.END_TAG && (name == "item" || name == "entry")) {
                inItem = false
                if (title.isNotEmpty() && link.startsWith("http")) out.add(Item(title, link, source, time, text, image.replace("&amp;", "&")))
            }
            ev = try { p.next() } catch (_: Exception) { XmlPullParser.END_DOCUMENT }
        }
        return out
    }

    // ------------------------------------------------------------ ranking

    private class Story(val main: Item, val others: List<Item>) {
        val sources get() = 1 + others.map { it.source }.distinct().count { it != main.source }
    }

    /** Groups the same story told by different sources; the more sources, the higher it ranks. */
    private fun rank(items: List<Item>): List<Story> {
        val sorted = items.sortedByDescending { it.time }
        val used = BooleanArray(sorted.size)
        val out = ArrayList<Story>()
        for (i in sorted.indices) {
            if (used[i]) continue
            used[i] = true
            val a = sorted[i]
            val same = ArrayList<Item>()
            for (j in i + 1 until sorted.size) {
                if (used[j]) continue
                val b = sorted[j]
                if (b.source == a.source || a.words.isEmpty()) continue
                val common = a.words.intersect(b.words).size
                val union = (a.words + b.words).size
                if (common >= 3 || (union > 0 && common.toDouble() / union >= 0.34)) { same.add(b); used[j] = true }
            }
            out.add(Story(a, same))
        }
        val now = System.currentTimeMillis()
        // big stories first, then newest; anything older than 2 days sinks
        return out.sortedWith(compareByDescending<Story> { if (now - it.main.time < 48 * 3600_000L) minOf(it.sources, 4) else 0 }.thenByDescending { it.main.time })
    }

    // ------------------------------------------------------------ today's brief (new-tab page)

    private fun briefFeeds(): List<Feed> = categories[0].sections.filter { it.id == "world" || it.id == "nepal" }.flatMap { it.feeds }

    /** Fetches the brief's feeds in the background so the new-tab page can show them instantly. */
    fun warm() { for (f in briefFeeds()) pool.execute { fetch(f, false) } }

    /** Top stories from cached headlines only (never waits for the network). */
    fun brief(n: Int = 4): List<Pair<Item, Int>> {
        val items = briefFeeds().flatMap { cache[it.url]?.items ?: emptyList() }
        if (items.isEmpty()) return emptyList()
        return rank(items).take(n).map { it.main to it.sources }
    }

    // ------------------------------------------------------------ page

    fun response(uri: Uri): WebResourceResponse {
        val cats = all()
        val cat = cats.firstOrNull { it.id == uri.getQueryParameter("c") } ?: cats[0]
        val sec = cat.sections.firstOrNull { it.id == uri.getQueryParameter("s") } ?: cat.sections[0]
        val force = uri.getQueryParameter("refresh") == "1"
        val futures = sec.feeds.map { fd -> pool.submit(Callable { fetch(fd, force) }) }
        val items = ArrayList<Item>()
        var ok = 0
        for (fu in futures) try { val l = fu.get(10, TimeUnit.SECONDS); if (l.isNotEmpty()) ok++; items.addAll(l) } catch (_: Exception) {}
        val html = page(cats, cat, sec, rank(items), ok, sec.feeds.size)
        return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(html.toByteArray()))
    }

    private fun ago(t: Long): String {
        if (t <= 0) return ""
        val m = (System.currentTimeMillis() - t) / 60_000
        return when { m < 1 -> "just now"; m < 60 -> "$m min ago"; m < 1440 -> "${m / 60} h ago"; else -> "${m / 1440} d ago" }
    }

    private fun page(cats: List<Category>, cat: Category, sec: Section, stories: List<Story>, ok: Int, total: Int): String {
        val dark = C.night
        val bg = if (dark) "#0b1214" else "#f4f6f8"
        val card = if (dark) "#162024" else "#ffffff"
        val text = if (dark) "#eff5f4" else "#111827"
        val sub = if (dark) "#9db0ae" else "#5b6470"
        val chip = if (dark) "#22302f" else "#e6eceb"
        val zoom = (100 * textScale).toInt()
        val noImg = Store.bool("discoverNoImg", false)
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>")
            .append(esc(cat.name)).append(" · Discover</title><style>")
            .append("body{margin:0;background:").append(bg).append(";color:").append(text).append(";font-family:sans-serif;font-size:").append(zoom).append("%}")
            .append(".bar{position:sticky;top:0;background:").append(bg).append(";padding:10px 8px 4px;z-index:9}")
            .append(".row{display:flex;overflow-x:auto;gap:8px;padding:4px 4px 8px;scrollbar-width:none}.row::-webkit-scrollbar{display:none}")
            .append(".c{flex:none;text-decoration:none;color:").append(text).append(";background:").append(chip).append(";border-radius:20px;padding:9px 15px;font-size:1em;white-space:nowrap}")
            .append(".c.on{background:#0f766e;color:#fff;font-weight:bold}.s{font-size:.95em;padding:7px 13px}")
            .append(".w{max-width:720px;margin:0 auto;padding:0 10px 40px}")
            .append(".it{display:block;background:").append(card).append(";border-radius:16px;margin:10px 0;overflow:hidden;text-decoration:none;color:").append(text).append("}")
            .append(".im{width:100%;max-height:220px;object-fit:cover;display:block;background:").append(chip).append("}")
            .append(".b{padding:12px 14px}.t{font-size:1.18em;font-weight:bold;line-height:1.35}.m{color:").append(sub).append(";font-size:.88em;margin-top:6px}")
            .append(".x{color:").append(sub).append(";font-size:.95em;line-height:1.45;margin-top:6px}")
            .append(".big{display:inline-block;background:#dc2626;color:#fff;font-size:.78em;font-weight:bold;border-radius:10px;padding:2px 8px;margin-bottom:6px}")
            .append(".al{font-size:.88em;margin-top:8px;color:").append(sub).append("}.al a{color:#0f766e}")
            .append(".ft{color:").append(sub).append(";text-align:center;font-size:.9em;line-height:1.6;margin:20px 0}.ft a{color:#0f766e}")
            .append("</style></head><body><div class=bar><div class=row>")
        for (c in cats) sb.append("<a class='c").append(if (c == cat) " on" else "").append("' href='").append(Home.URL).append("discover?c=").append(c.id).append("'>")
            .append(c.icon).append(' ').append(esc(c.name)).append("</a>")
        sb.append("</div>")
        if (cat.sections.size > 1) {
            sb.append("<div class=row>")
            for (s in cat.sections) sb.append("<a class='c s").append(if (s == sec) " on" else "").append("' href='").append(Home.URL).append("discover?c=").append(cat.id).append("&s=").append(s.id).append("'>").append(esc(s.name)).append("</a>")
            sb.append("</div>")
        }
        sb.append("</div><div class=w>")
        if (stories.isEmpty()) sb.append("<p class=ft>No headlines right now. Check your internet connection and tap Refresh.</p>")
        for (st in stories.take(60)) {
            val it = st.main
            sb.append("<div class=it><a style='text-decoration:none;color:inherit' href=\"").append(esc(it.link)).append("\">")
            if (!noImg && it.image.startsWith("http")) sb.append("<img class=im loading=lazy src=\"").append(esc(it.image)).append("\" onerror=\"this.remove()\">")
            sb.append("<div class=b>")
            if (st.sources >= 2) sb.append("<span class=big>Big story · ").append(st.sources).append(" sources</span><br>")
            sb.append("<div class=t>").append(esc(it.title)).append("</div><div class=m>").append(esc(it.source)).append(" · ").append(ago(it.time)).append("</div>")
            if (it.text.isNotEmpty() && it.text != it.title) sb.append("<div class=x>").append(esc(it.text.take(180))).append(if (it.text.length > 180) "…" else "").append("</div>")
            sb.append("</div></a>")
            if (st.others.isNotEmpty()) {
                sb.append("<div class='b al'>Also: ")
                sb.append(st.others.distinctBy { o -> o.source }.take(4).joinToString(" · ") { o -> "<a href=\"" + esc(o.link) + "\">" + esc(o.source) + "</a>" })
                sb.append("</div>")
            }
            sb.append("</div>")
        }
        sb.append("<div class=ft>").append(ok).append(" of ").append(total).append(" sources loaded · headlines from public RSS feeds; stories open on each publisher's site<br>")
            .append("<a href='").append(Home.URL).append("discover?c=").append(cat.id).append("&s=").append(sec.id).append("&refresh=1'>↻ Refresh</a> &nbsp; · &nbsp; ")
            .append("<a href='").append(Home.URL).append("addfeed'>+ Add your own feed</a></div></div></body></html>")
        return sb.toString()
    }
}

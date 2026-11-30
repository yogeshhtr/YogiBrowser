package com.yogi.browser

import android.content.Context
import android.net.ConnectivityManager
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.regex.Pattern

/**
 * Ad and tracker blocking.
 *  - Domain rules (hosts files and "||domain^" filters) live in sorted arrays of 64-bit hashes: tiny and
 *    a binary search per parent domain.
 *  - Other network filters (EasyList syntax: *, ^, |, ||, @@, $third-party) are indexed by a token,
 *    so each request is only tested against the few rules that share a word with its URL.
 *  - Element-hiding rules (##) become CSS injected at document start.
 */
object Blocker {
    class FilterList(val id: String, val name: String, val url: String, val license: String, val defaultOn: Boolean, val hosts: Boolean)

    val lists = listOf(
        FilterList("easylist", "EasyList (ads)", "https://easylist.to/easylist/easylist.txt", "GPLv3 or CC BY-SA 3.0, easylist.to", true, false),
        FilterList("easyprivacy", "EasyPrivacy (trackers)", "https://easylist.to/easylist/easyprivacy.txt", "GPLv3 or CC BY-SA 3.0, easylist.to", true, false),
        FilterList("stevenblack", "Steven Black hosts (ads + malware)", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", "MIT, github.com/StevenBlack/hosts", true, true),
        FilterList("cookies", "Cookie notices (Fanboy)", "https://secure.fanboy.co.nz/fanboy-cookiemonster.txt", "GPLv3 or CC BY-SA 3.0, fanboy.co.nz", false, false),
        FilterList("annoy", "Annoyances: pop-ups, social widgets (Fanboy)", "https://secure.fanboy.co.nz/fanboy-annoyance.txt", "GPLv3 or CC BY-SA 3.0, fanboy.co.nz", false, false)
    )

    fun enabled(l: FilterList) = Store.bool("list_" + l.id, l.defaultOn)

    private class Rule(val src: String, val allow: Boolean, val thirdParty: Boolean) {
        @Volatile private var re: Pattern? = null
        fun matches(url: String): Boolean {
            var p = re
            if (p == null) { p = toRegex(src); re = p }
            return p.matcher(url).find()
        }
    }

    private class Index {
        val byToken = HashMap<Int, ArrayList<Rule>>()
        val loose = ArrayList<Rule>()
        var count = 0
    }

    @Volatile private var block = LongArray(0)
    @Volatile private var block3p = LongArray(0)
    @Volatile private var allow = LongArray(0)
    @Volatile private var index = Index()
    @Volatile var genericCss = ""; private set
    @Volatile private var siteCss = HashMap<String, String>()
    @Volatile var ruleCount = 0; private set
    @Volatile var status = "Loading…"

    // your own lists (small, kept as plain sets)
    @Volatile var userBlock: Set<String> = emptySet(); private set
    @Volatile var userAllow: Set<String> = emptySet(); private set

    private lateinit var dir: File

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "lists").apply { mkdirs() }
        loadUser()
        bg {
            if (!File(dir, "domains.bin").exists()) compile(ctx) else load()
            val age = System.currentTimeMillis() - Store.long("listsUpdated", 0)
            val wifi = !(ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
            if (age > 7L * 86_400_000 && (wifi || !Store.bool("updWifi", true))) update(ctx)
        }
    }

    fun loadUser() {
        fun set(k: String) = Store.str(k).split('\n', ',', ' ').map { it.trim().lowercase(Locale.US).removePrefix("*.") }.filter { it.contains('.') }.toHashSet()
        userBlock = set("userBlock"); userAllow = set("userAllow")
    }

    // ------------------------------------------------------------ matching

    private fun hash(s: String, from: Int = 0): Long {
        var h = -0x340d631b7bdddcdbL // FNV-1a 64
        for (i in from until s.length) { h = h xor s[i].code.toLong(); h *= 0x100000001b3L }
        return h
    }

    private fun inSet(arr: LongArray, host: String): Boolean {
        if (arr.isEmpty()) return false
        var i = 0
        while (true) {
            if (java.util.Arrays.binarySearch(arr, hash(host, i)) >= 0) return true
            val dot = host.indexOf('.', i)
            if (dot < 0) return false
            i = dot + 1
            if (host.indexOf('.', i) < 0) return false // don't test the bare TLD
        }
    }

    private fun inUser(set: Set<String>, host: String): Boolean {
        if (set.isEmpty()) return false
        var h = host
        while (true) {
            if (h in set) return true
            val d = h.indexOf('.')
            if (d < 0) return false
            h = h.substring(d + 1)
        }
    }

    /** "news.bbc.co.uk" -> "bbc.co.uk", "a.b.example.com" -> "example.com" (good enough for third-party checks). */
    fun site(host: String): String {
        val p = host.split('.')
        if (p.size <= 2) return host
        val tld = p[p.size - 1]; val sld = p[p.size - 2]
        val n = if (tld.length == 2 && sld.length <= 3 && p.size >= 3) 3 else 2
        return p.takeLast(n).joinToString(".")
    }

    fun userAllowed(host: String) = inUser(userAllow, host)

    /** Should this sub-request be blocked? [url] is lower-case. */
    fun blocks(url: String, host: String, pageHost: String): Boolean {
        if (inUser(userAllow, host)) return false
        if (inUser(userBlock, host)) return true
        val third = pageHost.isNotEmpty() && site(host) != site(pageHost)
        if (inSet(allow, host)) return false
        var hit = inSet(block, host) || (third && inSet(block3p, host))
        val ix = index
        if (ix.count == 0) return hit
        var allowed = false
        fun test(r: Rule) {
            if (r.thirdParty && !third) return
            if (r.allow) { if (!allowed && r.matches(url)) allowed = true }
            else if (!hit && r.matches(url)) hit = true
        }
        // tokens of the URL
        var i = 0
        val n = url.length
        while (i < n) {
            while (i < n && !tokenChar(url[i])) i++
            val s = i
            while (i < n && tokenChar(url[i])) i++
            if (i - s >= 3) {
                var h = 0
                for (k in s until i) h = 31 * h + url[k].code
                ix.byToken[h]?.let { for (r in it) test(r) }
            }
        }
        if (!hit || ix.loose.isNotEmpty()) for (r in ix.loose) test(r)
        return hit && !allowed
    }

    private fun tokenChar(c: Char) = c in 'a'..'z' || c in '0'..'9' || c == '%'

    fun siteSelectors(host: String): List<String> {
        val m = siteCss
        val out = ArrayList<String>()
        var h = host
        while (h.contains('.')) {
            m[h]?.let { out.addAll(it.split('\n')) }
            h = h.substring(h.indexOf('.') + 1)
        }
        return out
    }

    // ------------------------------------------------------------ compiling

    private fun toRegex(p0: String): Pattern {
        var p = p0
        val sb = StringBuilder()
        when {
            p.startsWith("||") -> { sb.append("^[a-z][a-z0-9+.-]*://(?:[^/?#]*\\.)?"); p = p.substring(2) }
            p.startsWith("|") -> { sb.append('^'); p = p.substring(1) }
        }
        var end = false
        if (p.endsWith("|")) { end = true; p = p.dropLast(1) }
        for (c in p) when (c) {
            '*' -> sb.append(".*")
            '^' -> sb.append("(?:[^a-z0-9_.%-]|$)")
            else -> if (c.isLetterOrDigit()) sb.append(c) else sb.append('\\').append(c)
        }
        if (end) sb.append('$')
        return Pattern.compile(sb.toString())
    }

    /** Picks the longest word in the rule that must appear whole in a matching URL. */
    private fun token(p: String): Int? {
        var best: String? = null
        var i = 0
        val n = p.length
        while (i < n) {
            while (i < n && !tokenChar(p[i])) i++
            val s = i
            while (i < n && tokenChar(p[i])) i++
            if (i - s < 3) continue
            // the word must be fenced on both sides by a literal separator (not a wildcard or the rule's edge)
            val leftOk = s > 0 && p[s - 1] != '*'
            val rightOk = i < n && p[i] != '*'
            if (leftOk && rightOk) {
                val t = p.substring(s, i)
                if (best == null || t.length > best.length) best = t
            }
        }
        if (best == null) return null
        var h = 0
        for (c in best) h = 31 * h + c.code
        return h
    }

    private val okOptions = setOf(
        "third-party", "3p", "script", "image", "stylesheet", "object", "xmlhttprequest", "xhr", "subdocument", "frame",
        "media", "font", "ping", "other", "websocket", "match-case", "important", "all"
    )
    private val badSelector = listOf(":-abp-", ":has-text", ":contains", ":xpath", ":upward", ":style", ":matches-", ":remove", ":min-text", ":watch-attr", ":others", ":if", ":nth-ancestor", ":matches-path", ":has(")

    private class Builder {
        val block = HashSet<Long>(); val block3p = HashSet<Long>(); val allow = HashSet<Long>()
        val rules = StringBuilder(); var ruleN = 0
        val generic = LinkedHashSet<String>(); val genericAllow = HashSet<String>()
        val site = HashMap<String, StringBuilder>()
    }

    private val domainRule = Regex("^\\|\\|([a-z0-9.-]+\\.[a-z0-9-]+)\\^?$")

    private fun parseAbp(text: String, b: Builder) {
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line[0] == '!' || line[0] == '[') continue
            val hh = line.indexOf("##")
            if (hh >= 0) { cosmetic(line.substring(0, hh), line.substring(hh + 2), b); continue }
            val ex = line.indexOf("#@#")
            if (ex >= 0) { if (ex == 0) b.genericAllow.add(line.substring(3)); continue }
            if (line.contains("#?#") || line.contains("#$#") || line.contains("#%#")) continue
            var allowRule = false
            var p = line
            if (p.startsWith("@@")) { allowRule = true; p = p.substring(2) }
            if (p.startsWith("/") && p.endsWith("/") && p.length > 2) continue // regex rules: skipped
            var third = false
            val d = p.lastIndexOf('$')
            if (d >= 0) {
                val opts = p.substring(d + 1).split(',')
                var ok = true
                for (o in opts) {
                    val k = o.trim().lowercase(Locale.US)
                    if (k == "third-party" || k == "3p") third = true
                    else if (k !in okOptions) { ok = false; break }
                }
                if (!ok) continue
                p = p.substring(0, d)
            }
            p = p.lowercase(Locale.US)
            if (p.isEmpty() || p == "*" || p.length < 4) continue
            val m = domainRule.matchEntire(p)
            if (m != null) {
                val h = hash(m.groupValues[1])
                when { allowRule -> b.allow.add(h); third -> b.block3p.add(h); else -> b.block.add(h) }
                continue
            }
            if (p.contains('\t')) continue
            b.rules.append(if (allowRule) 'a' else 'b').append(if (third) 't' else '-').append('\t').append(p).append('\n')
            b.ruleN++
        }
    }

    private fun cosmetic(domains: String, sel: String, b: Builder) {
        if (sel.isEmpty() || badSelector.any { sel.contains(it) } || sel.contains('{') || sel.contains('\n')) return
        if (domains.isEmpty()) { if (b.generic.size < 9000) b.generic.add(sel); return }
        for (d0 in domains.split(',')) {
            val d = d0.trim().lowercase(Locale.US)
            if (d.isEmpty() || d.startsWith("~") || d.contains('*') || d.contains('/')) continue
            val sb = b.site.getOrPut(d) { StringBuilder() }
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(sel)
        }
    }

    private fun parseHosts(text: String, b: Builder) {
        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val parts = line.split(' ', '\t').filter { it.isNotEmpty() }
            val host = (if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1")) parts[1] else if (parts.size == 1) parts[0] else continue).lowercase(Locale.US)
            if (!host.contains('.') || host == "0.0.0.0" || host == "localhost" || host.endsWith(".localdomain")) continue
            b.block.add(hash(host))
        }
    }

    /** Rebuilds the compiled block data from the seed list and every enabled, downloaded list. */
    @Synchronized
    fun compile(ctx: Context) {
        status = "Preparing filters…"
        val b = Builder()
        try { parseAbp(ctx.assets.open("seed.txt").bufferedReader().readText(), b) } catch (_: Exception) {}
        for (l in lists) {
            if (!enabled(l)) continue
            val f = File(dir, l.id + ".txt")
            if (!f.exists()) continue
            try { if (l.hosts) parseHosts(f.readText(), b) else parseAbp(f.readText(), b) } catch (_: Throwable) {}
        }
        // domains.bin: three sorted hash arrays
        fun arr(s: HashSet<Long>): LongArray { val a = s.toLongArray(); a.sort(); return a }
        val a1 = arr(b.block); val a2 = arr(b.block3p); val a3 = arr(b.allow)
        val bo = ByteArrayOutputStream()
        DataOutputStream(bo).use { o ->
            for (a in listOf(a1, a2, a3)) { o.writeInt(a.size); for (v in a) o.writeLong(v) }
        }
        File(dir, "domains.tmp").writeBytes(bo.toByteArray())
        File(dir, "domains.tmp").renameTo(File(dir, "domains.bin"))
        File(dir, "rules.txt").writeText(b.rules.toString())
        val css = b.generic.filter { it !in b.genericAllow }
        File(dir, "generic.txt").writeText(css.joinToString("\n"))
        val site = StringBuilder()
        for ((k, v) in b.site) site.append(k).append('\t').append(v.toString().replace("\n", "\u0001")).append('\n')
        File(dir, "site.txt").writeText(site.toString())
        load()
    }

    private fun cssFrom(sels: List<String>): String {
        val sb = StringBuilder()
        // in groups of 40: one selector this WebView doesn't know only drops its own group
        sels.chunked(40).forEach { g -> sb.append(g.joinToString(",")).append("{display:none!important}\n") }
        return sb.toString()
    }

    fun siteCssFor(host: String): String = cssFrom(siteSelectors(host))

    private fun load() {
        try {
            val bytes = File(dir, "domains.bin").readBytes()
            val bb = ByteBuffer.wrap(bytes)
            val out = ArrayList<LongArray>()
            repeat(3) {
                val n = bb.int
                val a = LongArray(n)
                bb.asLongBuffer().get(a)
                bb.position(bb.position() + n * 8)
                out.add(a)
            }
            block = out[0]; block3p = out[1]; allow = out[2]
        } catch (_: Exception) {}
        try {
            val ix = Index()
            File(dir, "rules.txt").forEachLine { line ->
                if (line.length < 4) return@forEachLine
                val r = Rule(line.substring(3), line[0] == 'a', line[1] == 't')
                val t = token(r.src)
                if (t == null) ix.loose.add(r) else ix.byToken.getOrPut(t) { ArrayList(2) }.add(r)
                ix.count++
            }
            index = ix
        } catch (_: Exception) {}
        try { genericCss = cssFrom(File(dir, "generic.txt").readText().split('\n').filter { it.isNotEmpty() }) } catch (_: Exception) {}
        try {
            val m = HashMap<String, String>()
            File(dir, "site.txt").forEachLine { line ->
                val t = line.indexOf('\t')
                if (t > 0) m[line.substring(0, t)] = line.substring(t + 1).replace('\u0001', '\n')
            }
            siteCss = m
        } catch (_: Exception) {}
        ruleCount = block.size + block3p.size + index.count
        val upd = Store.long("listsUpdated", 0)
        status = String.format(Locale.US, "%,d rules ready", ruleCount) + if (upd > 0) " · updated " + date(upd) else " · built-in list only, tap Update"
        Scripts.invalidate()
    }

    /** Downloads every enabled list (over the private-DNS client), then recompiles. */
    fun update(ctx: Context): String {
        var ok = 0; var fail = 0
        for (l in lists) {
            if (!enabled(l)) continue
            status = "Downloading " + l.name + "…"
            try {
                val t = Net.get(l.url)
                if (t.length > 1000) { File(dir, l.id + ".txt").writeText(t); ok++ } else fail++
            } catch (_: Exception) { fail++ }
        }
        if (ok > 0) Store.setLong("listsUpdated", System.currentTimeMillis())
        compile(ctx)
        return if (fail == 0) "Filter lists updated" else "$ok updated, $fail failed (no internet?)"
    }
}

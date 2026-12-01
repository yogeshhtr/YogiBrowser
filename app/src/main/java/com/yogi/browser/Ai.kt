package com.yogi.browser

import java.util.Locale
import kotlin.math.ln

/**
 * Yogi's "smart" features run entirely on the phone: no cloud AI, no account, nothing uploaded.
 * Summary = TextRank (sentences voted important by the sentences that resemble them);
 * Ask the page = BM25 passage ranking (the method behind classic search engines).
 */
object Ai {
    private val stop = setOf(
        "the", "a", "an", "and", "or", "but", "if", "of", "to", "in", "on", "at", "for", "by", "with", "from", "as", "is", "are", "was",
        "were", "be", "been", "being", "it", "its", "this", "that", "these", "those", "he", "she", "they", "we", "you", "i", "his", "her",
        "their", "our", "your", "my", "me", "him", "them", "us", "not", "no", "so", "than", "then", "there", "here", "what", "which",
        "who", "whom", "when", "where", "why", "how", "all", "any", "both", "each", "more", "most", "other", "some", "such", "only",
        "own", "same", "too", "very", "can", "will", "just", "do", "does", "did", "has", "have", "had", "would", "could", "should",
        "may", "might", "also", "about", "into", "over", "after", "before", "said", "says", "one", "two", "new", "like", "up", "out"
    )

    fun words(s: String): List<String> =
        s.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 && it !in stop }.map { stem(it) }

    /** A tiny English stemmer: "elections" -> "election", "voting" -> "vot". */
    private fun stem(w: String): String = when {
        w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && w.endsWith("ed") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }

    fun sentences(text: String): List<String> =
        text.split(Regex("(?<=[.!?।])\\s+|\\n+")).map { it.trim() }.filter { it.length in 40..500 }

    class Summary(val points: List<String>, val minutes: Int, val level: String, val words: Int)

    fun summarize(title: String, text: String): Summary {
        val all = sentences(text)
        val wc = text.split(Regex("\\s+")).count { it.isNotBlank() }
        val minutes = maxOf(1, wc / 200)
        val level = level(all)
        if (all.isEmpty()) return Summary(emptyList(), minutes, level, wc)
        val sents = all.take(160)
        val toks = sents.map { words(it).toSet() }
        val n = sents.size
        // similarity graph
        val sim = Array(n) { DoubleArray(n) }
        for (i in 0 until n) for (j in i + 1 until n) {
            val a = toks[i]; val b = toks[j]
            if (a.size < 2 || b.size < 2) continue
            val common = a.count { it in b }
            if (common == 0) continue
            val s = common / (ln(a.size.toDouble()) + ln(b.size.toDouble()) + 1e-6)
            sim[i][j] = s; sim[j][i] = s
        }
        val out = DoubleArray(n) { r -> sim[r].sum() }
        var score = DoubleArray(n) { 1.0 }
        repeat(25) {
            val next = DoubleArray(n)
            for (i in 0 until n) {
                var s = 0.0
                for (j in 0 until n) if (sim[j][i] > 0 && out[j] > 0) s += sim[j][i] / out[j] * score[j]
                next[i] = 0.15 + 0.85 * s
            }
            score = next
        }
        // small boosts: early sentences and words from the title
        val tw = words(title).toSet()
        for (i in 0 until n) {
            if (i < 3) score[i] *= 1.25
            if (tw.isNotEmpty()) score[i] *= 1 + 0.15 * toks[i].count { it in tw }
        }
        val k = when { wc < 400 -> 2; wc < 1200 -> 3; wc < 3000 -> 4; else -> 5 }
        val pick = score.indices.sortedByDescending { score[it] }.take(k).sorted()
        return Summary(pick.map { sents[it] }, minutes, level, wc)
    }

    private fun level(sents: List<String>): String {
        if (sents.isEmpty()) return "—"
        val w = sents.flatMap { it.split(Regex("\\s+")) }
        val avgSent = w.size.toDouble() / sents.size
        val avgWord = w.sumOf { it.length }.toDouble() / maxOf(1, w.size)
        val hard = avgSent / 20 + avgWord / 5.2
        return when { hard < 1.8 -> "Easy to read"; hard < 2.25 -> "Medium"; else -> "Hard (long sentences)" }
    }

    /** Ranks the page's passages for a question (BM25) and returns the best few. */
    fun ask(question: String, text: String, top: Int = 3): List<String> {
        val q = words(question).distinct()
        if (q.isEmpty()) return emptyList()
        // passages: groups of up to 3 sentences
        val s = text.split(Regex("(?<=[.!?।])\\s+|\\n+")).map { it.trim() }.filter { it.length > 15 }
        val passages = ArrayList<String>()
        var i = 0
        while (i < s.size) { passages.add(s.subList(i, minOf(s.size, i + 3)).joinToString(" ")); i += 2 }
        if (passages.isEmpty()) return emptyList()
        val docs = passages.map { words(it) }
        val avg = docs.sumOf { it.size }.toDouble() / docs.size
        val df = HashMap<String, Int>()
        for (d in docs) for (w in d.toSet()) df[w] = (df[w] ?: 0) + 1
        val N = docs.size.toDouble()
        val scores = docs.map { d ->
            val tf = d.groupingBy { it }.eachCount()
            var sc = 0.0
            for (w in q) {
                val f = tf[w] ?: continue
                val idf = ln(1 + (N - (df[w] ?: 0) + 0.5) / ((df[w] ?: 0) + 0.5))
                sc += idf * (f * 2.2) / (f + 1.2 * (0.25 + 0.75 * d.size / avg))
            }
            sc
        }
        return scores.indices.filter { scores[it] > 0 }.sortedByDescending { scores[it] }.take(top).map { passages[it] }
    }

    // ------------------------------------------------------------ tab tidy

    private val topics = listOf(
        "Video" to listOf("youtube", "vimeo", "netflix", "tiktok", "dailymotion", "video", "watch", "movie", "film", "trailer"),
        "News" to listOf("news", "bbc", "cnn", "aljazeera", "reuters", "guardian", "kathmandupost", "onlinekhabar", "setopati", "ratopati", "times", "post", "khabar"),
        "Shopping" to listOf("daraz", "amazon", "flipkart", "ebay", "aliexpress", "shop", "store", "cart", "price", "buy", "sale", "deal"),
        "Sports" to listOf("espn", "cricinfo", "cricket", "football", "fifa", "sport", "score", "match", "league"),
        "Learning" to listOf("wikipedia", "khanacademy", "coursera", "edx", "learn", "course", "tutorial", "lesson", "study", "exam", "how to"),
        "Tech" to listOf("gsmarena", "verge", "arstechnica", "engadget", "android", "iphone", "phone", "laptop", "review", "github", "stackoverflow"),
        "Money" to listOf("bank", "esewa", "khalti", "finance", "stock", "nepse", "invest", "loan", "tax", "insurance", "crypto"),
        "Travel" to listOf("booking", "airbnb", "flight", "hotel", "trip", "travel", "tripadvisor", "map", "visa", "airline"),
        "Health" to listOf("health", "who.int", "mayoclinic", "medicine", "doctor", "hospital", "symptom", "diet", "fitness"),
        "Social" to listOf("facebook", "instagram", "twitter", "x.com", "reddit", "linkedin", "whatsapp", "telegram", "threads")
    )

    /** Suggests a group name for a tab from its address and title. */
    fun topicOf(url: String, title: String): String? {
        val s = (url + " " + title).lowercase(Locale.ROOT)
        var best: String? = null; var bestN = 0
        for ((name, keys) in topics) {
            val n = keys.count { s.contains(it) }
            if (n > bestN) { best = name; bestN = n }
        }
        return best
    }

    // ------------------------------------------------------------ voice commands

    sealed class Cmd {
        class Open(val what: String) : Cmd()
        class Search(val q: String) : Cmd()
        class Do(val action: String) : Cmd()
    }

    fun command(said: String): Cmd {
        val s = said.trim().lowercase(Locale.getDefault()).removeSuffix(".")
        fun after(vararg p: String): String? { for (x in p) if (s.startsWith("$x ")) return s.removePrefix("$x ").trim(); return null }
        after("open", "go to", "show me", "visit")?.let { return Cmd.Open(it) }
        after("search for", "search", "find", "look up", "google")?.let { return Cmd.Search(it) }
        val actions = listOf(
            "back" to listOf("go back", "back", "previous page"), "forward" to listOf("go forward", "forward"),
            "reload" to listOf("reload", "refresh"), "newtab" to listOf("new tab"), "close" to listOf("close tab", "close this tab"),
            "read" to listOf("read this", "read aloud", "read the page", "read it", "read page"), "stop" to listOf("stop", "stop reading", "be quiet", "pause"),
            "summary" to listOf("summarize", "summarise", "summary", "short version", "key points"), "down" to listOf("scroll down", "down", "next page"),
            "up" to listOf("scroll up", "up"), "top" to listOf("top", "go to top", "scroll to top"), "bigger" to listOf("bigger text", "zoom in", "larger text", "bigger"),
            "smaller" to listOf("smaller text", "zoom out", "smaller"), "night" to listOf("night mode", "dark mode", "day mode", "light mode"),
            "bookmark" to listOf("bookmark", "bookmark this", "save this page"), "news" to listOf("news", "show news", "headlines", "today's news"),
            "share" to listOf("share", "share this"), "reader" to listOf("reader", "reader mode", "reader view"), "home" to listOf("home", "go home"),
            "translate" to listOf("translate", "translate this", "translate page")
        )
        for ((a, ps) in actions) if (s in ps) return Cmd.Do(a)
        return Cmd.Search(said.trim())
    }
}

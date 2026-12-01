package com.yogi.browser

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Entry(val id: Long, val url: String, val title: String, val time: Long, val folder: String = "", val dial: Boolean = false)

/** History and bookmarks in a small SQLite file. */
object Db {
    /** Starter bookmarks: well-known, mostly free and ad-light sites. */
    val curated = listOf(
        "Learning" to listOf(
            "Khan Academy" to "https://www.khanacademy.org/",
            "Wikipedia" to "https://en.wikipedia.org/",
            "Coursera" to "https://www.coursera.org/",
            "edX" to "https://www.edx.org/",
            "MIT OpenCourseWare" to "https://ocw.mit.edu/",
            "Duolingo" to "https://www.duolingo.com/",
            "Project Gutenberg (free books)" to "https://www.gutenberg.org/",
            "Wolfram Alpha" to "https://www.wolframalpha.com/",
            "freeCodeCamp" to "https://www.freecodecamp.org/",
            "TED Talks" to "https://www.ted.com/talks"
        ),
        "Entertainment" to listOf(
            "YouTube" to "https://m.youtube.com/",
            "Internet Archive (films, music, books)" to "https://archive.org/",
            "IMDb" to "https://m.imdb.com/",
            "Spotify" to "https://open.spotify.com/",
            "Radio Garden (world radio)" to "https://radio.garden/",
            "Lichess (free chess)" to "https://lichess.org/",
            "Rotten Tomatoes" to "https://www.rottentomatoes.com/"
        ),
        "News" to listOf(
            "BBC News" to "https://www.bbc.com/news",
            "Reuters" to "https://www.reuters.com/",
            "AP News" to "https://apnews.com/",
            "Al Jazeera" to "https://www.aljazeera.com/",
            "The Guardian" to "https://www.theguardian.com/",
            "NPR" to "https://text.npr.org/",
            "The Kathmandu Post" to "https://kathmandupost.com/",
            "Google News" to "https://news.google.com/"
        ),
        "Sports" to listOf(
            "ESPN" to "https://www.espn.com/",
            "ESPNcricinfo" to "https://www.espncricinfo.com/",
            "BBC Sport" to "https://www.bbc.com/sport",
            "FIFA" to "https://www.fifa.com/",
            "Olympics" to "https://olympics.com/",
            "FlashScore (live scores)" to "https://www.flashscore.com/"
        ),
        "Gadgets" to listOf(
            "GSMArena (phones)" to "https://www.gsmarena.com/",
            "The Verge" to "https://www.theverge.com/",
            "Ars Technica" to "https://arstechnica.com/",
            "Engadget" to "https://www.engadget.com/",
            "Android Authority" to "https://www.androidauthority.com/",
            "iFixit (repair guides)" to "https://www.ifixit.com/",
            "Notebookcheck" to "https://www.notebookcheck.net/"
        )
    )

    /** Adds any curated bookmark that is missing (used by "Restore starter bookmarks"). */
    fun addCurated() {
        for ((folder, sites) in curated) for ((t, u) in sites) if (!isBookmarked(u)) addBookmark(u, t, folder)
    }

    private lateinit var h: SQLiteOpenHelper
    private val db: SQLiteDatabase get() = h.writableDatabase

    fun init(ctx: Context) {
        if (::h.isInitialized) return
        h = object : SQLiteOpenHelper(ctx.applicationContext, "yogi.db", null, 2) {
            override fun onCreate(d: SQLiteDatabase) {
                d.execSQL("CREATE TABLE history(id INTEGER PRIMARY KEY, url TEXT UNIQUE, title TEXT, t INTEGER)")
                d.execSQL("CREATE INDEX hist_t ON history(t)")
                d.execSQL("CREATE VIRTUAL TABLE pages USING fts4(url, title, body)")
                d.execSQL("CREATE TABLE bookmarks(id INTEGER PRIMARY KEY, url TEXT, title TEXT, folder TEXT, dial INTEGER, t INTEGER)")
                // a friendly speed dial to start with
                val start = listOf(
                    "Wikipedia" to "https://www.wikipedia.org/",
                    "YouTube" to "https://m.youtube.com/",
                    "News" to "https://www.bbc.com/news",
                    "Weather" to "https://www.yr.no/en",
                    "Maps" to "https://www.openstreetmap.org/",
                    "Search" to "https://duckduckgo.com/"
                )
                start.forEachIndexed { i, (t, u) ->
                    d.insert("bookmarks", null, ContentValues().apply {
                        put("url", u); put("title", t); put("folder", ""); put("dial", 1); put("t", i.toLong())
                    })
                }
                // hand-picked good websites, in folders
                for ((folder, sites) in curated) for ((t, u) in sites) {
                    d.insert("bookmarks", null, ContentValues().apply {
                        put("url", u); put("title", t); put("folder", folder); put("dial", 0); put("t", System.currentTimeMillis())
                    })
                }
            }
            override fun onUpgrade(d: SQLiteDatabase, o: Int, n: Int) {
                if (o < 2) d.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS pages USING fts4(url, title, body)")
            }
        }
    }

    // ---- history ----
    fun visit(url: String, title: String) {
        if (url.isEmpty() || url.startsWith(Home.URL) || url.startsWith("data:") || url.startsWith("about:")) return
        bg {
            val cv = ContentValues().apply { put("url", url); put("title", title); put("t", System.currentTimeMillis()) }
            db.insertWithOnConflict("history", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun setTitle(url: String, title: String) {
        if (title.isEmpty()) return
        bg { db.update("history", ContentValues().apply { put("title", title) }, "url=?", arrayOf(url)) }
    }

    fun history(q: String = "", limit: Int = 300): List<Entry> {
        val out = ArrayList<Entry>()
        val c = if (q.isBlank()) db.rawQuery("SELECT id,url,title,t FROM history ORDER BY t DESC LIMIT $limit", null)
        else db.rawQuery("SELECT id,url,title,t FROM history WHERE url LIKE ? OR title LIKE ? ORDER BY t DESC LIMIT $limit", arrayOf("%$q%", "%$q%"))
        c.use { while (it.moveToNext()) out.add(Entry(it.getLong(0), it.getString(1), it.getString(2) ?: "", it.getLong(3))) }
        return out
    }

    fun deleteHistory(id: Long) { db.delete("history", "id=?", arrayOf(id.toString())) }
    fun clearHistory() { db.delete("history", null, null); try { db.execSQL("DELETE FROM pages") } catch (_: Exception) {} }

    // ---- text of pages you read, for "search what I've read" (on this phone only) ----
    fun indexPage(url: String, title: String, body: String) {
        try {
            db.delete("pages", "url=?", arrayOf(url))
            db.insert("pages", null, ContentValues().apply { put("url", url); put("title", title); put("body", body) })
            if (Math.random() < 0.02) db.execSQL("DELETE FROM pages WHERE rowid NOT IN (SELECT rowid FROM pages ORDER BY rowid DESC LIMIT 3000)")
        } catch (_: Exception) {}
    }

    fun searchPages(q: String): List<Triple<String, String, String>> {
        val terms = q.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.joinToString(" ") { it + "*" }
        if (terms.isEmpty()) return emptyList()
        val out = ArrayList<Triple<String, String, String>>()
        try {
            db.rawQuery("SELECT url, title, snippet(pages, '«', '»', '…', 2, 14) FROM pages WHERE pages MATCH ? LIMIT 60", arrayOf(terms)).use {
                while (it.moveToNext()) out.add(Triple(it.getString(0) ?: "", it.getString(1) ?: "", it.getString(2) ?: ""))
            }
        } catch (_: Exception) {}
        return out
    }
    fun pruneHistory() { bg { db.execSQL("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY t DESC LIMIT 5000)") } }

    // ---- bookmarks ----
    fun bookmarks(q: String = "", folder: String? = null): List<Entry> {
        val out = ArrayList<Entry>()
        val where = ArrayList<String>(); val args = ArrayList<String>()
        if (q.isNotBlank()) { where.add("(url LIKE ? OR title LIKE ?)"); args.add("%$q%"); args.add("%$q%") }
        if (folder != null) { where.add("folder=?"); args.add(folder) }
        val w = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
        db.rawQuery("SELECT id,url,title,t,folder,dial FROM bookmarks $w ORDER BY folder, title COLLATE NOCASE", args.toTypedArray()).use {
            while (it.moveToNext()) out.add(Entry(it.getLong(0), it.getString(1), it.getString(2) ?: "", it.getLong(3), it.getString(4) ?: "", it.getInt(5) == 1))
        }
        return out
    }

    fun dial(): List<Entry> {
        val out = ArrayList<Entry>()
        db.rawQuery("SELECT id,url,title,t,folder,dial FROM bookmarks WHERE dial=1 ORDER BY t", null).use {
            while (it.moveToNext()) out.add(Entry(it.getLong(0), it.getString(1), it.getString(2) ?: "", it.getLong(3), it.getString(4) ?: "", true))
        }
        return out
    }

    fun folders(): List<String> {
        val out = ArrayList<String>()
        db.rawQuery("SELECT DISTINCT folder FROM bookmarks WHERE folder<>'' ORDER BY folder", null).use { while (it.moveToNext()) out.add(it.getString(0)) }
        return out
    }

    fun isBookmarked(url: String): Boolean =
        db.rawQuery("SELECT 1 FROM bookmarks WHERE url=? LIMIT 1", arrayOf(url)).use { it.moveToFirst() }

    fun addBookmark(url: String, title: String, folder: String = "", dial: Boolean = false) {
        db.insert("bookmarks", null, ContentValues().apply {
            put("url", url); put("title", title); put("folder", folder); put("dial", if (dial) 1 else 0); put("t", System.currentTimeMillis())
        })
    }

    fun updateBookmark(id: Long, url: String, title: String, folder: String, dial: Boolean) {
        db.update("bookmarks", ContentValues().apply {
            put("url", url); put("title", title); put("folder", folder); put("dial", if (dial) 1 else 0)
        }, "id=?", arrayOf(id.toString()))
    }

    fun removeBookmark(url: String) { db.delete("bookmarks", "url=?", arrayOf(url)) }
    fun deleteBookmark(id: Long) { db.delete("bookmarks", "id=?", arrayOf(id.toString())) }

    /** Address bar suggestions: bookmarks first, then most recent history. */
    fun suggest(q: String, limit: Int = 6): List<Entry> {
        if (q.length < 2) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<Entry>()
        for (e in bookmarks(q)) if (seen.add(e.url)) out.add(e)
        for (e in history(q, 20)) if (seen.add(e.url)) out.add(e)
        return out.take(limit)
    }
}

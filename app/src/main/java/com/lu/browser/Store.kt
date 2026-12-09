package com.lu.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Entry(val url: String, val title: String, val time: Long)

/** Favoritos e histórico guardados em arquivos JSON. */
class Store(ctx: Context) {
    private val bookmarkFile = File(ctx.filesDir, "bookmarks.json")
    private val historyFile = File(ctx.filesDir, "history.json")
    private val handler = Handler(Looper.getMainLooper())

    val bookmarks: MutableList<Entry> = load(bookmarkFile)
    val history: MutableList<Entry> = load(historyFile)

    private val saveHistoryRunnable = Runnable { save(historyFile, history) }

    private fun load(f: File): MutableList<Entry> {
        val out = mutableListOf<Entry>()
        try {
            if (!f.exists()) return out
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Entry(o.getString("u"), o.optString("t"), o.optLong("d")))
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun save(f: File, list: List<Entry>) {
        try {
            val arr = JSONArray()
            list.forEach { arr.put(JSONObject().put("u", it.url).put("t", it.title).put("d", it.time)) }
            f.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    fun isBookmarked(url: String) = bookmarks.any { it.url == url }

    fun toggleBookmark(url: String, title: String): Boolean {
        val existing = bookmarks.firstOrNull { it.url == url }
        val added = existing == null
        if (existing != null) bookmarks.remove(existing)
        else bookmarks.add(0, Entry(url, title.ifBlank { url }, System.currentTimeMillis()))
        save(bookmarkFile, bookmarks)
        return added
    }

    fun removeBookmark(e: Entry) {
        bookmarks.remove(e)
        save(bookmarkFile, bookmarks)
    }

    fun addHistory(url: String, title: String) {
        if (history.firstOrNull()?.url == url) {
            history[0] = Entry(url, title.ifBlank { history[0].title }, System.currentTimeMillis())
        } else {
            history.add(0, Entry(url, title.ifBlank { url }, System.currentTimeMillis()))
        }
        while (history.size > 3000) history.removeAt(history.size - 1)
        handler.removeCallbacks(saveHistoryRunnable)
        handler.postDelayed(saveHistoryRunnable, 2000)
    }

    fun removeHistory(e: Entry) {
        history.remove(e)
        save(historyFile, history)
    }

    fun clearHistory() {
        history.clear()
        save(historyFile, history)
    }

    companion object {
        fun searchUrl(engine: String, query: String): String {
            val q = java.net.URLEncoder.encode(query, "UTF-8")
            return when (engine) {
                "google" -> "https://www.google.com/search?q=$q"
                "brave" -> "https://search.brave.com/search?q=$q"
                "bing" -> "https://www.bing.com/search?q=$q"
                "startpage" -> "https://www.startpage.com/do/search?q=$q"
                "ecosia" -> "https://www.ecosia.org/search?q=$q"
                else -> "https://duckduckgo.com/?q=$q"
            }
        }
    }
}

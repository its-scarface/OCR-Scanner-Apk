package dev.quickocr

import android.content.*
import org.json.JSONArray
import java.io.File

object Store {
    private fun file(c: Context): File {
        val f = File(c.filesDir, "history.json")
        val old = File(c.cacheDir, "history.json")
        if (old.exists()) { if (!f.exists()) old.copyTo(f); old.delete() }
        return f
    }
    fun replaceLatest(c: Context, t: String) =
        file(c).writeText(JSONArray(listOf(t) + history(c).drop(1)).toString())
    private fun prefs(c: Context) = c.getSharedPreferences("s", 0)
    fun autoCopy(c: Context) = prefs(c).getBoolean("auto", true)
    fun setAutoCopy(c: Context, v: Boolean) = prefs(c).edit().putBoolean("auto", v).apply()
    fun history(c: Context): List<String> = runCatching {
        val a = JSONArray(file(c).readText())
        List(a.length()) { a.getString(it) }
    }.getOrDefault(emptyList())
    fun add(c: Context, t: String) =
        file(c).writeText(JSONArray((listOf(t) + history(c)).take(maxHistory(c))).toString())
    fun maxHistory(c: Context) = prefs(c).getInt("max", Int.MAX_VALUE)
    fun setMaxHistory(c: Context, n: Int) {
        prefs(c).edit().putInt("max", n).apply()
        val h = history(c)
        if (h.size > n) file(c).writeText(JSONArray(h.take(n)).toString())
    }
    fun delete(c: Context, index: Int) =
        file(c).writeText(JSONArray(history(c).filterIndexed { i, _ -> i != index }).toString())
    fun size(c: Context) = file(c).length()
    fun clear(c: Context) { file(c).delete() }
    fun copy(c: Context, t: String) =
        c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ocr", t))
}

package dev.quickocr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class Lang(val code: String, val label: String, val script: String = "LATIN") {
    val builtIn get() = code == "eng"
}

object Langs {
    val all = """eng:English chi_sim:Chinese_(Simplified):HAN hin:Hindi:DEVANAGARI spa:Spanish ara:Arabic:ARABIC
        fra:French ben:Bengali:BENGALI por:Portuguese rus:Russian:CYRILLIC urd:Urdu:ARABIC ind:Indonesian deu:German
        jpn:Japanese:HAN,HIRAGANA,KATAKANA mar:Marathi:DEVANAGARI tel:Telugu:TELUGU tur:Turkish tam:Tamil:TAMIL
        vie:Vietnamese kor:Korean:HANGUL ita:Italian guj:Gujarati:GUJARATI fas:Persian:ARABIC pol:Polish
        kan:Kannada:KANNADA mal:Malayalam:MALAYALAM pan:Punjabi:GURMUKHI ori:Odia:ORIYA tha:Thai:THAI
        mya:Burmese:MYANMAR ukr:Ukrainian:CYRILLIC nld:Dutch nep:Nepali:DEVANAGARI sin:Sinhala:SINHALA
        ell:Greek:GREEK heb:Hebrew:HEBREW swe:Swedish msa:Malay chi_tra:Chinese_(Traditional):HAN"""
        .trim().split(Regex("\\s+")).map { val p = it.split(":"); Lang(p[0], p[1].replace('_', ' '), p.getOrElse(2) { "LATIN" }) }

    fun known(c: Context) = all + dir(c).list().orEmpty().filter { it.endsWith(".traineddata") }
        .map { it.removeSuffix(".traineddata") }.filter { n -> all.none { it.code == n } }.map { Lang(it, it, "") }

    fun active(c: Context) = known(c).filter { it.code in selected(c) && ready(c, it) }

    private fun prefs(c: Context) = c.getSharedPreferences("s", 0)
    fun selected(c: Context): Set<String> = prefs(c).getStringSet("langs", setOf("eng"))!!.toSet()
    fun select(c: Context, s: Set<String>) = prefs(c).edit().putStringSet("langs", s).apply()
    fun dir(c: Context) = File(c.filesDir, "tessdata").apply { mkdirs() }
    fun file(c: Context, code: String) = File(dir(c), "$code.traineddata")
    fun ready(c: Context, l: Lang) = l.builtIn || file(c, l.code).exists()

    fun download(c: Context, code: String, progress: (String) -> Unit) {
        for (name in listOf("eng", code).distinct()) {
            val out = file(c, name)
            if (out.exists()) continue
            val tmp = File(out.path + ".part")
            val con = URL("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/$name.traineddata")
                .openConnection() as HttpURLConnection
            con.setRequestProperty("Accept-Encoding", "identity")
            con.connectTimeout = 15000
            con.readTimeout = 30000
            try {
                val total = con.contentLengthLong
                val start = System.currentTimeMillis()
                var size = 0L
                var shown = 0L
                fun text(bytes: Long) = Formatter.formatShortFileSize(c, bytes)
                con.inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            size += n
                            val now = System.currentTimeMillis()
                            if (now - shown < 300) continue
                            shown = now
                            val speed = text(size * 1000 / (now - start).coerceAtLeast(1)) + "/s"
                            val part = if (name == code) "" else "English helper: "
                            progress(if (total > 0) "$part${size * 100 / total}% • ${text(size)} of ${text(total)} • $speed"
                                else "$part${text(size)} • $speed")
                        }
                    }
                }
                check(con.contentLengthLong <= 0 || size == con.contentLengthLong) { "Incomplete download" }
                check(tmp.renameTo(out))
            } finally { tmp.delete(); con.disconnect() }
        }
    }

    fun delete(c: Context, code: String) {
        file(c, code).delete()
        if (known(c).none { !it.builtIn && file(c, it.code).exists() }) file(c, "eng").delete()
    }

    fun importModel(c: Context, uri: Uri) {
        val shown = c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        require(shown.matches(Regex("[A-Za-z0-9_]+\\.traineddata"))) { "Choose a .traineddata file" }
        val code = shown.removeSuffix(".traineddata")
        val out = file(c, code)
        require(!out.exists()) { "That language is already installed" }
        val tmp = File(out.path + ".part")
        c.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
        check(tmp.renameTo(out))
        val api = TessBaseAPI()
        val ok = api.init(c.filesDir.absolutePath, code)
        api.recycle()
        if (!ok) { out.delete(); error("Invalid language file") }
    }
}

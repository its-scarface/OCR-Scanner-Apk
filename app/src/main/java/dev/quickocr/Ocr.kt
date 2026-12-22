package dev.quickocr

import android.content.Context
import android.graphics.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI

class Ocr(private val c: Context) {
    private val kit = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var tess: TessBaseAPI? = null
    private var loaded = ""
    private var lastWinner = ""
    private val GROUP = 3

    private fun extras() = Langs.active(c).filter { !it.builtIn }

    private fun engine(list: List<Lang>): TessBaseAPI {
        val names = (list.map { it.code } + listOfNotNull("eng".takeIf { Langs.file(c, it).exists() })).joinToString("+")
        tess?.let { if (names == loaded) return it else it.recycle() }
        tess = null
        return TessBaseAPI().apply {
            check(init(c.filesDir.absolutePath, names))
            pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            tess = this
            loaded = names
        }
    }

    fun warmUp() {
        extras().let { if (it.isNotEmpty()) engine(it.take(GROUP)) }
        Tasks.await(kit.process(InputImage.fromBitmap(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888), 0)))
    }

    fun read(src: Bitmap): String {
        val img = prepare(src)
        val r = Tasks.await(kit.process(InputImage.fromBitmap(img, 0)))
        val kitText = r.text.trim()
        val list = extras()
        if (list.isEmpty()) return kitText
        val lines = r.textBlocks.flatMap { it.lines }
        val conf = if (lines.isEmpty()) 0f else lines.map { it.confidence }.average().toFloat()
        val english = "eng" in Langs.selected(c)
        if (conf >= 0.8f && (english || list.any { it.script == "LATIN" })) return kitText
        var best = ""
        var bestScore = 0
        for (group in list.chunked(GROUP).sortedByDescending { it.first().code == lastWinner }) {
            val t = runCatching { engine(group) }.getOrNull() ?: continue
            t.setImage(img)
            val text = t.utF8Text.orEmpty().trim()
            val score = t.meanConfidence()
            t.clear()
            val scripts = group.flatMap { it.script.split(",") }.toSet()
            val letters = text.filter { it.isLetter() }
            val matched = letters.count { Character.UnicodeScript.of(it.code).name in scripts }
            val good = "" in scripts || (matched >= 2 && matched > letters.length / 3)
            if (good && score > bestScore) {
                best = text
                bestScore = score
                lastWinner = group.first().code
            }
            if (bestScore >= 80) break
        }
        return if (best.isNotEmpty() && (!english || bestScore / 100f > conf - 0.2f)) best
            else if (english) kitText else ""
    }

    private fun prepare(b: Bitmap): Bitmap {
        val s = if (b.height < 120) 2.5f else minOf(1f, 1280f / maxOf(b.width, b.height))
        val w = (b.width * s).toInt()
        val h = (b.height * s).toInt()
        val out = Bitmap.createBitmap(w + 32, h + 32, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(b.getPixel(0, 0))
            drawBitmap(b, null, Rect(16, 16, w + 16, h + 16), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return out
    }
}

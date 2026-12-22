package dev.quickocr

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.*
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import java.util.concurrent.Executors
import kotlin.math.*

class ScanService : AccessibilityService() {
    companion object { var instance: ScanService? = null }
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val ocr by lazy { Ocr(applicationContext) }
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private var overlay: View? = null
    private var busy = false

    override fun onServiceConnected() {
        instance = this
        io.execute { runCatching { ocr.warmUp() } }
    }
    override fun onDestroy() { instance = null; close(); io.shutdown(); super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun scan(delay: Long = 600) {
        if (busy || overlay != null) return
        busy = true
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        main.postDelayed({
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    busy = false
                    val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                    val bmp = hw?.copy(Bitmap.Config.ARGB_8888, false)
                    r.hardwareBuffer.close()
                    if (bmp != null) show(bmp)
                }
                override fun onFailure(code: Int) { busy = false; toast("Can't capture this screen ($code)") }
            })
        }, delay)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    fun close() { overlay?.let { wm.removeView(it) }; overlay = null }

    private fun show(shot: Bitmap) {
        val root = object : FrameLayout(this) {
            override fun dispatchKeyEvent(e: KeyEvent): Boolean {
                if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) close(); return true }
                return super.dispatchKeyEvent(e)
            }
        }
        root.addView(Selector(this, shot) { view, crop ->
            view.isEnabled = false
            view.post { recognize(crop, view) }
        })
        root.addView(Button(this).apply { text = "✕"; setOnClickListener { close() } },
            FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
        val lp = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        lp.fitInsetsTypes = 0
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        wm.addView(root, lp)
        overlay = root
    }

    private fun recognize(crop: Bitmap, selector: View) {
        val target = overlay
        val auto = Store.autoCopy(this)
        if (auto) close()
        io.execute {
            val result = runCatching { ocr.read(crop) }
            main.post {
                if (!auto && overlay !== target) return@post
                val text = result.getOrNull()
                if (text.isNullOrEmpty()) {
                    selector.isEnabled = true
                    toast(if (result.isFailure) "OCR error: ${result.exceptionOrNull()?.message}" else "No text found, try again")
                    return@post
                }
                Store.add(this, text)
                if (auto) { Store.copy(this, text); toast("Copied ✓") }
                else showResult(text)
            }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun color(id: Int, fallback: Long) = if (Build.VERSION.SDK_INT >= 31) getColor(id) else fallback.toInt()

    private fun shape(fill: Int, radius: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }

    private fun showResult(text: String) {
        val root = overlay as? FrameLayout ?: return
        val ui = ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault)
        val surface = color(android.R.color.system_neutral1_900, 0xFF1C1B1F)
        val field = color(android.R.color.system_neutral1_800, 0xFF2B2930)
        val accent = color(android.R.color.system_accent1_200, 0xFFD0BCFF)
        fun label(value: String, size: Float, tint: Int) = TextView(ui).apply {
            this.text = value
            textSize = size
            setTextColor(tint)
        }
        val panel = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(16))
            isClickable = true
            background = shape(surface, 28)
        }
        panel.addView(label("Scanned text", 20f, Color.WHITE))
        val edit = EditText(ui).apply {
            setText(text)
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.TOP
            background = shape(field, 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        panel.addView(edit, LinearLayout.LayoutParams(-1, dp(180)).apply { topMargin = dp(12); bottomMargin = dp(12) })
        fun pill(value: String, fill: Int, tint: Int, click: () -> Unit) = label(value, 15f, tint).apply {
            gravity = Gravity.CENTER
            background = shape(fill, 24)
            setOnClickListener { click() }
        }
        val row = LinearLayout(ui)
        row.addView(pill("Close", field, Color.WHITE) { close() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(pill("Copy", accent, Color.BLACK) {
            val value = edit.text.toString()
            Store.copy(this, value)
            Store.replaceLatest(this, value)
            close()
            toast("Copied ✓")
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(12) })
        panel.addView(row)
        val scrim = FrameLayout(ui).apply {
            setBackgroundColor(0x99000000.toInt())
            isClickable = true
        }
        scrim.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(24), 0, dp(24), 0) })
        scrim.setOnApplyWindowInsetsListener { _, insets ->
            panel.translationY = -insets.getInsets(WindowInsets.Type.ime()).bottom / 2f
            insets
        }
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        scrim.requestApplyInsets()
    }
}

class Selector(c: Context, private val shot: Bitmap, private val done: (View, Bitmap) -> Unit) : View(c) {
    private val d = resources.displayMetrics.density
    private val area = RectF()
    private val box = RectF()
    private var x0 = 0f
    private var y0 = 0f
    private var scale = 1f
    private val dim = Paint().apply { color = 0x66000000 }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (Build.VERSION.SDK_INT >= 31) c.getColor(android.R.color.system_accent1_200) else 0xFFB9A5FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        scale = min((w - 64 * d) / shot.width, (h - 144 * d) / shot.height)
        val iw = shot.width * scale
        val ih = shot.height * scale
        area.set((w - iw) / 2, (h - ih) / 2, (w + iw) / 2, (h + ih) / 2)
        systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }

    override fun onDraw(cv: Canvas) {
        cv.drawColor(Color.BLACK)
        cv.drawBitmap(shot, null, area, image)
        cv.save()
        if (!box.isEmpty) cv.clipOutRect(box)
        cv.drawRect(area, dim)
        cv.restore()
        if (!box.isEmpty) cv.drawRoundRect(box, 8 * d, 8 * d, line)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return true
        val x = e.x.coerceIn(area.left, area.right)
        val y = e.y.coerceIn(area.top, area.bottom)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = x; y0 = y; box.setEmpty() }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> box.set(min(x0, x), min(y0, y), max(x0, x), max(y0, y))
        }
        invalidate()
        val ended = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        if (ended && box.width() > 12 * d && box.height() > 8 * d) {
            val l = ((box.left - area.left) / scale).toInt().coerceIn(0, shot.width - 1)
            val t = ((box.top - area.top) / scale).toInt().coerceIn(0, shot.height - 1)
            done(this, Bitmap.createBitmap(shot, l, t,
                (box.width() / scale).toInt().coerceIn(1, shot.width - l),
                (box.height() / scale).toInt().coerceIn(1, shot.height - t)))
        }
        return true
    }
}

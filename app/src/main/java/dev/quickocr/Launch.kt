package dev.quickocr

import android.app.*
import android.content.Intent
import android.os.*
import android.provider.Settings
import android.service.quicksettings.TileService

class EntryActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val home = packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        val from = referrer?.host
        val opensApp = setOf(home, packageName, "com.android.settings", "com.android.vending",
            "com.google.android.packageinstaller", "com.android.packageinstaller")
        val scan = intent.getBooleanExtra("scan", false) || (from != null && from !in opensApp)
        val service = ScanService.instance
        finish()
        overridePendingTransition(0, 0)
        when {
            scan && service != null -> service.scan(400)
            else -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

class ScanTile : TileService() {
    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val s = ScanService.instance
        if (s != null && Build.VERSION.SDK_INT >= 31) { s.scan(); return }
        val i = Intent(this, EntryActivity::class.java).putExtra("scan", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        else startActivityAndCollapse(i)
    }
}

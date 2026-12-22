@file:OptIn(ExperimentalMaterial3Api::class)
package dev.quickocr

import android.app.StatusBarManager
import android.content.*
import androidx.compose.material3.Icon
import android.os.*
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private var tick by mutableIntStateOf(0)
    private var languages by mutableStateOf(false)
    override fun onResume() { super.onResume(); tick++ }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        setContent {
            val c = LocalContext.current
            val dark = isSystemInDarkTheme()
            val colors = if (Build.VERSION.SDK_INT >= 31) { if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c) }
            else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colors) {
                BackHandler(languages) { languages = false }
                Scaffold(topBar = {
                    TopAppBar(title = { Text(if (languages) "Languages" else "OCR Scanner") },
                        navigationIcon = { if (languages) TextButton({ languages = false }) { Text("Back") } })
                }) { pad -> if (languages) LanguageScreen(Modifier.padding(pad)) else Home(Modifier.padding(pad)) }
            }
        }
    }

    @Composable
    private fun Home(modifier: Modifier) {
        var auto by remember { mutableStateOf(Store.autoCopy(this)) }
        var items by remember(tick) { mutableStateOf(Store.history(this)) }
        var limit by remember { mutableIntStateOf(Store.maxHistory(this)) }
        val on = remember(tick) { ScanService.instance != null }
        val names = remember(tick) { Langs.active(this).joinToString { it.label }.ifEmpty { "None" } }
        val card = RoundedCornerShape(20.dp)
        val links = LocalUriHandler.current
        var help by remember { mutableStateOf(false) }
        if (help) AlertDialog(
            onDismissRequest = { help = false },
            confirmButton = { TextButton({ help = false }) { Text("Got it") } },
            title = { Text("How to use") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(
                        "First step" to "Turn on OCR Scanner in Accessibility settings. If it is blocked, open App info, tap ⋮ and choose Allow restricted settings.",
                        "Quick Settings tile" to "1. Swipe down twice from the top.\n2. Tap the edit (pencil) button.\n3. Drag Scan Text into your tiles.",
                        "Side panel" to "1. Open your phone's side panel (or turn it on in Settings).\n2. Tap edit or +.\n3. Add OCR Scanner. Tapping it there starts a scan.",
                        "Scanning" to "Tap the tile or side panel icon, then drag a box over the text."
                    ).forEach { (title, body) ->
                        Column {
                            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text(body)
                        }
                    }
                    HorizontalDivider()
                    Text("This app is 100% open source and free for lifetime without any limitations.",
                        style = MaterialTheme.typography.bodySmall)
                    Text("Privacy: scanning happens on your phone. Your screenshots and text are never uploaded, and there is no backup. " +
                            "Google’s ML Kit may send basic usage data.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton({ runCatching { links.openUri("https://github.com/its-scarface") } },
                        contentPadding = PaddingValues(0.dp)) {
                        Icon(painterResource(R.drawable.ic_source), contentDescription = null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("github.com/its-scarface")
                    }
                }
            })
        LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(Modifier.fillMaxWidth(), shape = card, colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (on) "Scanner is ready" else "Scanner is off", style = MaterialTheme.typography.titleMedium)
                        if (!on) Button({ startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, Modifier.fillMaxWidth()) {
                            Text("Enable scanner")
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { runCatching { links.openUri("https://cdn.thehappyhour.org/ocr-tutorial.mp4") } },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Tutorial")
                            }
                            OutlinedButton(
                                onClick = { help = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("How to use")
                            }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = card) {
                    ListItem(headlineContent = { Text("Languages") }, supportingContent = { Text(names, maxLines = 2) },
                        trailingContent = {
                            Text("›", fontSize = 36.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }, modifier = Modifier.clickable { languages = true })
                    ListItem(headlineContent = { Text("Auto copy") }, supportingContent = {
                        if (auto) Text("Copies as soon as you select")
                        else Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(8.dp)) {
                            Text("Recommended: turn on", Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    },
                        trailingContent = { Switch(auto, { auto = it; Store.setAutoCopy(this@MainActivity, it) }) })
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = card) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Max copy history", style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(100, 500, 1000, Int.MAX_VALUE).forEach { n ->
                                Surface(onClick = {
                                    limit = n
                                    Store.setMaxHistory(this@MainActivity, n)
                                    items = Store.history(this@MainActivity)
                                }, modifier = Modifier.weight(if (n == Int.MAX_VALUE) 1.5f else 1f).height(40.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (limit == n) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(if (n == Int.MAX_VALUE) "Unlimited" else n.toString(), maxLines = 1,
                                            style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                        Text(if (limit == Int.MAX_VALUE) "No limit" else "After $limit, oldest entries are deleted",
                            style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("History", style = MaterialTheme.typography.titleMedium)
                        Text("${items.size} scans • " + Formatter.formatShortFileSize(this@MainActivity, Store.size(this@MainActivity)),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton({ Store.clear(this@MainActivity); items = emptyList() }) { Text("Clear all") }
                }
            }
            itemsIndexed(items) { i, t ->
                Card(onClick = { Store.copy(this@MainActivity, t) }, modifier = Modifier.fillMaxWidth(), shape = card) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t, Modifier.weight(1f).padding(16.dp), maxLines = 4)
                        TextButton({ Store.delete(this@MainActivity, i); items = Store.history(this@MainActivity) }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

package dev.quickocr

import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.concurrent.thread

private val downloading = mutableStateMapOf<String, String>()
private var changes by mutableIntStateOf(0)

@Composable
fun LanguageScreen(modifier: Modifier) {
    val c = LocalContext.current.applicationContext
    var selected by remember { mutableStateOf(Langs.selected(c)) }
    var query by remember { mutableStateOf("") }
    var alert by remember { mutableStateOf(false) }
    fun save(s: Set<String>) { selected = s; Langs.select(c, s) }
    fun work(done: () -> Unit = {}, task: () -> Unit) = thread {
        val result = runCatching(task)
        Handler(Looper.getMainLooper()).post {
            done()
            changes++
            result.exceptionOrNull()?.let { Toast.makeText(c, "Failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work { Langs.importModel(c, uri) }
    }
    val known = remember(changes) { Langs.known(c) }
    val shown = known.filter { it.label.contains(query.trim(), true) || it.code.contains(query.trim(), true) }
    val (downloaded, others) = shown.partition { changes >= 0 && Langs.ready(c, it) }
    if (alert) AlertDialog(onDismissRequest = { alert = false },
        confirmButton = { TextButton({ alert = false }) { Text("OK") } },
        title = { Text("Scanning may be slower") },
        text = { Text("For fast processing, select minimum languages.") })

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Search languages") })
        Text("${selected.size} selected • Less languages selected = faster scanning", Modifier.padding(vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f)) {
            listOf("Downloaded" to downloaded, "Not downloaded" to others).forEach { (title, list) ->
                if (list.isNotEmpty()) item(key = title) {
                    Text(title, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                items(list, key = { it.code }) { l ->
                val busy = l.code in downloading
                val ready = changes >= 0 && Langs.ready(c, l)
                ListItem(
                    leadingContent = {
                        Checkbox(l.code in selected && ready, { on ->
                            if (on) { save(selected + l.code); if (selected.size == 4) alert = true }
                            else if (selected.size > 1) save(selected - l.code)
                        }, enabled = ready)
                    },
                    headlineContent = { Text(l.label) },
                    supportingContent = {
                        Text(when {
                            l.builtIn -> "Built in"
                            busy -> downloading[l.code].orEmpty()
                            ready -> Formatter.formatShortFileSize(c, Langs.file(c, l.code).length())
                            else -> "Not downloaded"
                        })
                    },
                    trailingContent = {
                        if (!l.builtIn) TextButton({
                            if (ready) {
                                save((selected - l.code).ifEmpty { setOf("eng") })
                                Langs.delete(c, l.code)
                                changes++
                            } else {
                                downloading[l.code] = "Connecting…"
                                work({ downloading.remove(l.code) }) { Langs.download(c, l.code) { downloading[l.code] = it } }
                            }
                        }, enabled = !busy) { Text(if (ready) "Delete" else "Download") }
                    })
                }
            }
        }
        OutlinedButton({ picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text("Upload .traineddata file")
        }
    }
}

package com.eta.recovery

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class FoundFile(val name: String, val mime: String, val size: Long, val uri: Uri)

class MainActivity : ComponentActivity() {
    private var sourceTree by mutableStateOf<Uri?>(null)
    private var targetTree by mutableStateOf<Uri?>(null)

    private val sourcePicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        sourceTree = uri
        uri?.let { runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
    }
    private val targetPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        targetTree = uri
        uri?.let { runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF28C779), background = Color(0xFF090B0A), surface = Color(0xFF151917))) {
                RecoveryScreen(
                    sourceName = sourceTree?.lastPathSegment ?: "لم يتم اختيار موقع الفحص",
                    targetName = targetTree?.lastPathSegment ?: "لم يتم اختيار مجلد الاستعادة",
                    chooseSource = { sourcePicker.launch(null) },
                    chooseTarget = { targetPicker.launch(null) },
                    source = { sourceTree?.let { DocumentFile.fromTreeUri(this, it) } },
                    target = { targetTree?.let { DocumentFile.fromTreeUri(this, it) } },
                    resolver = contentResolver
                )
            }
        }
    }
}

@Composable
private fun RecoveryScreen(
    sourceName: String,
    targetName: String,
    chooseSource: () -> Unit,
    chooseTarget: () -> Unit,
    source: () -> DocumentFile?,
    target: () -> DocumentFile?,
    resolver: android.content.ContentResolver
) {
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<FoundFile>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var status by remember { mutableStateOf("اختر مجلدًا لفحص الملفات الموجودة بداخله.") }
    var scanning by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ETA", style = MaterialTheme.typography.headlineLarge, color = Color(0xFF28C779))
        Text("RECOVERY & SECURITY", style = MaterialTheme.typography.labelMedium)
        Text("ماسح الملفات", style = MaterialTheme.typography.titleLarge)
        Text("يفحص الملفات الموجودة التي يسمح Android بالوصول إليها، بمختلف امتداداتها.")
        OutlinedButton(onClick = chooseSource, modifier = Modifier.fillMaxWidth()) { Text("اختيار مجلد للفحص") }
        Text(sourceName, style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = {
                val root = source()
                if (root == null) {
                    status = "اختر مجلدًا أولًا."
                } else if (!scanning) {
                    scanning = true
                    files = emptyList()
                    selected = emptySet()
                    status = "جارٍ فحص المجلد ومجلداته الفرعية..."
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { scanTree(root) }
                        files = result.first
                        status = result.second
                        scanning = false
                    }
                }
            },
            enabled = !scanning,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (scanning) "جارٍ الفحص..." else "ابدأ الفحص الشامل") }
        if (scanning || copying) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(status, color = Color(0xFF28C779), style = MaterialTheme.typography.bodyMedium)
        Text("النتائج: ${files.size} ملف", style = MaterialTheme.typography.titleMedium)
        if (files.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { selected = files.map { it.uri.toString() }.toSet() }) { Text("تحديد الكل") }
                TextButton(onClick = { selected = emptySet() }) { Text("إلغاء التحديد") }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(files, key = { it.uri.toString() }) { file ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Checkbox(
                            checked = selected.contains(file.uri.toString()),
                            onCheckedChange = { checked ->
                                selected = if (checked) selected + file.uri.toString() else selected - file.uri.toString()
                            }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.bodyMedium)
                            Text("${file.mime} • ${file.size / 1024} KB", style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                        }
                    }
                    HorizontalDivider()
                }
            }
            OutlinedButton(onClick = chooseTarget, modifier = Modifier.fillMaxWidth()) { Text("اختيار مجلد لحفظ النسخ") }
            Text(targetName, style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = {
                    val destination = target()
                    if (destination == null) {
                        status = "اختر مجلد حفظ أولًا."
                    } else if (selected.isEmpty()) {
                        status = "حدد الملفات التي تريد نسخها."
                    } else if (!copying) {
                        copying = true
                        val chosen = files.filter { selected.contains(it.uri.toString()) }
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                copySelected(chosen, destination, resolver)
                            }
                            status = result
                            copying = false
                        }
                    }
                },
                enabled = !copying,
                modifier = Modifier.fillMaxWidth()
            ) { Text("نسخ الملفات المحددة إلى مجلد الاستعادة") }
        } else {
            Spacer(Modifier.weight(1f))
        }
        Text(
            "مهم: هذا الفحص يعثر على الملفات الموجودة والمتاحة فقط، ولا يستعيد وحده الملفات المحذوفة نهائيًا من ذاكرة الهاتف. لا يقرأ قطاعات التخزين الخام ولا يتجاوز تشفير Android.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.LightGray
        )
    }
}

private fun scanTree(root: DocumentFile): Pair<List<FoundFile>, String> {
    val found = mutableListOf<FoundFile>()
    val pending = ArrayDeque<DocumentFile>()
    pending.add(root)
    var visited = 0
    val maxVisited = 20000
    while (pending.isNotEmpty() && visited < maxVisited) {
        val dir = pending.removeFirst()
        val children = try { dir.listFiles() } catch (_: Exception) { emptyArray() }
        for (child in children) {
            visited++
            if (visited >= maxVisited) break
            try {
                if (child.isDirectory) {
                    pending.add(child)
                } else if (child.isFile) {
                    found.add(
                        FoundFile(
                            name = child.name ?: "ملف بلا اسم",
                            mime = child.type ?: "نوع غير معروف",
                            size = child.length(),
                            uri = child.uri
                        )
                    )
                }
            } catch (_: Exception) { }
        }
    }
    val message = when {
        found.isEmpty() -> "لم يُعثر على ملفات يمكن الوصول إليها في هذا المجلد."
        visited >= maxVisited -> "انتهى الفحص عند حد الأمان البالغ 20,000 عنصر. عُثر على ${found.size} ملف."
        else -> "اكتمل الفحص: عُثر على ${found.size} ملف ضمن ${visited} عنصرًا."
    }
    return found.sortedBy { it.name.lowercase() } to message
}

private fun copySelected(
    files: List<FoundFile>,
    destination: DocumentFile,
    resolver: android.content.ContentResolver
): String {
    var copied = 0
    var failed = 0
    for (item in files) {
        try {
            val name = uniqueName(destination, item.name)
            val output = destination.createFile(item.mime, name) ?: error("تعذر إنشاء الملف")
            resolver.openInputStream(item.uri).use { input ->
                if (input == null) error("تعذر قراءة المصدر")
                resolver.openOutputStream(output.uri, "w").use { out ->
                    if (out == null) error("تعذرت الكتابة")
                    input.copyTo(out)
                }
            }
            copied++
        } catch (_: Exception) {
            failed++
        }
    }
    return "انتهى النسخ: نجح نسخ ${copied} ملف، وتعذر نسخ ${failed} ملف."
}

private fun uniqueName(folder: DocumentFile, original: String): String {
    if (folder.findFile(original) == null) return original
    val dot = original.lastIndexOf('.')
    val base = if (dot > 0) original.substring(0, dot) else original
    val ext = if (dot > 0) original.substring(dot) else ""
    var index = 1
    while (true) {
        val candidate = "$base ($index)$ext"
        if (folder.findFile(candidate) == null) return candidate
        index++
    }
}

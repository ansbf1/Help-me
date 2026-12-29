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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipInputStream

class MainActivity : ComponentActivity() {
    private var archiveUri by mutableStateOf<Uri?>(null)
    private var targetUri by mutableStateOf<Uri?>(null)

    private val archivePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        archiveUri = uri
        uri?.let { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        targetUri = uri
        uri?.let { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF78C99A),
                background = Color(0xFF101412),
                surface = Color(0xFF1A211D)
            )) {
                RecoveryScreen(
                    archiveName = archiveUri?.lastPathSegment ?: "لم يتم اختيار أرشيف",
                    folderName = targetUri?.lastPathSegment ?: "لم يتم اختيار مجلد",
                    onPickArchive = { archivePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    onPickFolder = { folderPicker.launch(null) },
                    openInput = { archiveUri?.let { contentResolver.openInputStream(it) } },
                    outputRoot = { targetUri?.let { DocumentFile.fromTreeUri(this, it) } },
                    resolver = contentResolver
                )
            }
        }
    }
}

@Composable
private fun RecoveryScreen(
    archiveName: String,
    folderName: String,
    onPickArchive: () -> Unit,
    onPickFolder: () -> Unit,
    openInput: () -> java.io.InputStream?,
    outputRoot: () -> DocumentFile?,
    resolver: android.content.ContentResolver
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("اختر ملف ZIP لفحصه بأمان.") }
    var busy by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<String>>(emptyList()) }

    fun runArchive(extract: Boolean) {
        if (busy) return
        if (extract && outputRoot() == null) { status = "اختر مجلدًا لاستخراج الملفات إليه أولًا."; return }
        busy = true
        status = if (extract) "جارٍ الاستخراج..." else "جارٍ فحص الأرشيف..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val input = openInput() ?: error("تعذر فتح الأرشيف")
                    val root = if (extract) outputRoot() else null
                    val names = mutableListOf<String>()
                    input.use { raw ->
                        ZipInputStream(raw).use { zip ->
                            while (true) {
                                val entry = zip.nextEntry ?: break
                                val safeName = safeEntryName(entry.name)
                                if (safeName != null && !entry.isDirectory) {
                                    if (extract) writeEntry(root!!, safeName, zip, resolver)
                                    else drainEntry(zip)
                                    names.add(safeName)
                                } else {
                                    drainEntry(zip)
                                }
                                zip.closeEntry()
                            }
                        }
                    }
                    Pair<List<String>, String>(names, if (extract) "اكتمل الاستخراج: " + names.size + " ملف." else "اكتمل فحص القراءة: " + names.size + " ملف.")
                } catch (e: Exception) {
                    Pair(emptyList(), "تعذرت العملية: " + (e.message ?: "أرشيف غير صالح أو مشفر أو تالف") + ".")
                }
            }
            entries = result.first
            status = result.second
            busy = false
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Security, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
                Column {
                    Text("ETA Recovery", style = MaterialTheme.typography.headlineSmall)
                    Text("استعادة آمنة للملفات المتاحة", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Card {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. الأرشيف", style = MaterialTheme.typography.titleMedium)
                    Text(archiveName, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onPickArchive, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Archive, null); Spacer(Modifier.width(8.dp)); Text("اختيار ملف ZIP")
                    }
                    HorizontalDivider()
                    Text("2. مجلد الحفظ", style = MaterialTheme.typography.titleMedium)
                    Text(folderName, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onPickFolder, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("اختيار مجلد")
                    }
                }
            }
            Button(onClick = { runArchive(false) }, enabled = !busy && archiveName != "لم يتم اختيار أرشيف", modifier = Modifier.fillMaxWidth()) {
                Text("فحص سلامة الأرشيف")
            }
            OutlinedButton(onClick = { runArchive(true) }, enabled = !busy && archiveName != "لم يتم اختيار أرشيف" && folderName != "لم يتم اختيار مجلد", modifier = Modifier.fillMaxWidth()) {
                Text("استخراج آمن دون استبدال")
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(status, style = MaterialTheme.typography.bodyMedium)
            if (entries.isNotEmpty()) {
                Text("الملفات (" + entries.size + ")", style = MaterialTheme.typography.titleMedium)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items<String>(entries) { name -> Text("• " + name, style = MaterialTheme.typography.bodySmall) }
                }
            } else Spacer(Modifier.weight(1f))
            Text(
                "تنبيه: لا يستطيع التطبيق استعادة بيانات حُذفت نهائيًا من الذاكرة الداخلية. يفحص فقط الأرشيفات والملفات التي ما زال Android يسمح بالوصول إليها.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun drainEntry(zip: ZipInputStream) {
    val buffer = ByteArray(8192)
    while (zip.read(buffer) != -1) { }
}

private fun safeEntryName(name: String): String? {
    val normalized = name.replace('\\', '/')
    if (normalized.startsWith("/") || normalized.contains(":")) return null
    val parts = normalized.split('/')
    if (parts.any { it == ".." || it.isBlank() }) return null
    return parts.joinToString("/")
}

private fun writeEntry(root: DocumentFile, path: String, input: ZipInputStream, resolver: android.content.ContentResolver) {
    val parts = path.split('/')
    var parent = root
    for (segment in parts.dropLast(1)) {
        parent = parent.findFile(segment) ?: parent.createDirectory(segment)
            ?: error("تعذر إنشاء مجلد: " + segment)
    }
    val original = parts.last()
    val dot = original.lastIndexOf('.')
    val base = if (dot > 0) original.substring(0, dot) else original
    val ext = if (dot > 0) original.substring(dot) else ""
    var candidate = original
    var suffix = 1
    while (parent.findFile(candidate) != null) {
        candidate = base + " (" + suffix + ")" + ext
        suffix++
    }
    val file = parent.createFile("application/octet-stream", candidate) ?: error("تعذر إنشاء الملف: " + candidate)
    resolver.openOutputStream(file.uri, "w")?.use { out ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
    } ?: error("تعذرت الكتابة إلى: " + candidate)
}

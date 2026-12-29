package com.eta.recovery

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.lingala.zip4j.io.inputstream.ZipInputStream

private data class FoundFile(val uri: Uri, val name: String, val size: Long, val mime: String?)

class MainActivity : ComponentActivity() {
    private var sourceUri by mutableStateOf<Uri?>(null)
    private var outputUri by mutableStateOf<Uri?>(null)
    private var archiveUri by mutableStateOf<Uri?>(null)
    private val sourcePicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { sourceUri = persistTree(it) }
    private val outputPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { outputUri = persistTree(it) }
    private val archivePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { archiveUri = it }

    private fun persistTree(uri: Uri?): Uri? {
        uri?.let { runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        return uri
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF35D18A), background = Color(0xFF080D0A), surface = Color(0xFF141D18))) {
                EtaRecoveryScreen(
                    sourceLabel = sourceUri?.lastPathSegment ?: "لم يتم اختيار مصدر",
                    outputLabel = outputUri?.lastPathSegment ?: "لم يتم اختيار مجلد الحفظ",
                    archiveLabel = archiveUri?.lastPathSegment ?: "لم يتم اختيار أرشيف",
                    chooseSource = { sourcePicker.launch(null) },
                    chooseOutput = { outputPicker.launch(null) },
                    chooseArchive = { archivePicker.launch(arrayOf("*/*")) },
                    scanSource = { scanFolder(sourceUri) },
                    recoverFile = { copyFile(it, outputUri) },
                    extractArchive = { extractZip(archiveUri, outputUri, it) }
                )
            }
        }
    }

    private suspend fun scanFolder(uri: Uri?): List<FoundFile> = withContext(Dispatchers.IO) {
        val root = uri?.let { DocumentFile.fromTreeUri(this@MainActivity, it) }
            ?: throw IllegalStateException("اختر مجلد المصدر أولًا.")
        val results = mutableListOf<FoundFile>()
        val queue = ArrayDeque<DocumentFile>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty()) {
            for (child in queue.removeFirst().listFiles()) {
                visited++
                if (visited > 20000) throw IllegalStateException("توقف الفحص عند 20,000 عنصر. اختر مجلدًا أصغر.")
                if (child.isDirectory) queue.add(child)
                else if (child.isFile) results.add(FoundFile(child.uri, child.name ?: "ملف بلا اسم", child.length(), child.type))
            }
        }
        results.sortedByDescending { it.size }
    }

    private suspend fun copyFile(item: FoundFile, destination: Uri?): String = withContext(Dispatchers.IO) {
        val root = destination?.let { DocumentFile.fromTreeUri(this@MainActivity, it) }
            ?: return@withContext "اختر مجلد حفظ منفصلًا أولًا."
        val target = root.createFile(item.mime ?: "application/octet-stream", uniqueName(root, item.name))
            ?: return@withContext "تعذر إنشاء الملف في مجلد الحفظ."
        try {
            contentResolver.openInputStream(item.uri).use { input ->
                if (input == null) throw IllegalStateException("تعذرت قراءة الملف الأصلي.")
                contentResolver.openOutputStream(target.uri, "w").use { output ->
                    if (output == null) throw IllegalStateException("تعذرت الكتابة.")
                    input.copyTo(output, 64 * 1024)
                }
            }
            "تم نسخ الملف إلى مجلد الاستعادة: " + (target.name ?: item.name) + ". لم يتم تعديل المصدر."
        } catch (e: Exception) {
            runCatching { target.delete() }
            "فشل النسخ: " + (e.message ?: "خطأ غير معروف")
        }
    }

    private suspend fun extractZip(archive: Uri?, destination: Uri?, password: String): String = withContext(Dispatchers.IO) {
        if (archive == null) return@withContext "اختر الأرشيف أولًا."
        val root = destination?.let { DocumentFile.fromTreeUri(this@MainActivity, it) }
            ?: return@withContext "اختر مجلد حفظ منفصلًا أولًا."
        var count = 0
        var total = 0L
        try {
            contentResolver.openInputStream(archive).use { raw ->
                if (raw == null) return@withContext "تعذر قراءة الأرشيف."
                ZipInputStream(raw, password.takeIf { it.isNotEmpty() }?.toCharArray()).use { zip ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val parts = entry.fileName.replace('\\\\', '/').split('/').filter { it.isNotBlank() && it != "." && it != ".." }
                        if (parts.isEmpty()) continue
                        var folder = root
                        for (part in parts.dropLast(1)) {
                            folder = folder.findFile(part) ?: folder.createDirectory(part)
                                ?: throw IllegalStateException("تعذر إنشاء مجلد: " + part)
                        }
                        if (entry.isDirectory) {
                            folder.findFile(parts.last()) ?: folder.createDirectory(parts.last())
                        } else {
                            val name = uniqueName(folder, parts.last())
                            val file = folder.createFile("application/octet-stream", name)
                                ?: throw IllegalStateException("تعذر إنشاء: " + name)
                            contentResolver.openOutputStream(file.uri, "w").use { out ->
                                if (out == null) throw IllegalStateException("تعذرت الكتابة.")
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n <= 0) break
                                    out.write(buffer, 0, n)
                                    total += n
                                }
                            }
                            count++
                        }
                    }
                }
            }
            "اكتملت العملية: استُخرج " + count + " ملفًا (" + (total / 1024) + " KB)."
        } catch (e: Exception) {
            if (count > 0) "توقف الأرشيف بسبب تلف أو كلمة مرور أو خطأ قراءة. أُنقذ " + count + " ملفًا."
            else "تعذر فتح الأرشيف: " + (e.message ?: "خطأ غير معروف")
        }
    }
}

private fun uniqueName(folder: DocumentFile, original: String): String {
    if (folder.findFile(original) == null) return original
    val dot = original.lastIndexOf('.')
    val base = if (dot > 0) original.substring(0, dot) else original
    val ext = if (dot > 0) original.substring(dot) else ""
    var i = 1
    while (true) {
        val candidate = base + "-recovered-" + i + ext
        if (folder.findFile(candidate) == null) return candidate
        i++
    }
}

@Composable
private fun EtaRecoveryScreen(
    sourceLabel: String, outputLabel: String, archiveLabel: String,
    chooseSource: () -> Unit, chooseOutput: () -> Unit, chooseArchive: () -> Unit,
    scanSource: suspend () -> List<FoundFile>,
    recoverFile: suspend (FoundFile) -> String,
    extractArchive: suspend (String) -> String
) {
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf("الرئيسية") }
    var password by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("اختر وظيفة للبدء. جميع العمليات محلية.") }
    var busy by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<FoundFile>>(emptyList()) }
    var selected by remember { mutableStateOf<FoundFile?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("ETA", style = MaterialTheme.typography.displaySmall, color = Color(0xFF35D18A))
        Text("RECOVERY & SECURITY", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("الرئيسية", "الاستعادة", "الأرشيف").forEach { label ->
                FilterChip(selected = page == label, onClick = { page = label }, label = { Text(label) })
            }
        }
        Spacer(Modifier.height(12.dp))
        when (page) {
            "الاستعادة" -> {
                Text("فحص الملفات المتاحة", style = MaterialTheme.typography.titleLarge)
                Text("يفحص المجلدات التي تمنح التطبيق إذن الوصول إليها. لا يدّعي استعادة قطاعات محذوفة من ذاكرة الهاتف.")
                OutlinedButton(onClick = chooseSource, modifier = Modifier.fillMaxWidth()) { Text("اختيار مجلد أو وحدة تخزين") }
                Text(sourceLabel, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = chooseOutput, modifier = Modifier.fillMaxWidth()) { Text("اختيار مجلد استعادة منفصل") }
                Text(outputLabel, style = MaterialTheme.typography.bodySmall)
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            files = scanSource()
                            selected = files.firstOrNull()
                            status = "انتهى الفحص. عُثر على " + files.size + " ملف متاح."
                        } catch (e: Exception) { status = e.message ?: "تعذر إكمال الفحص." }
                        busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("ابدأ الفحص") }
                Text("النتائج: " + files.size + " ملف", style = MaterialTheme.typography.titleMedium)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(files.take(500)) { item ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { selected = item },
                            colors = CardDefaults.cardColors(containerColor = if (selected?.uri == item.uri) Color(0xFF244333) else MaterialTheme.colorScheme.surface)
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(item.name)
                                Text(item.size.toString() + " bytes • " + (item.mime ?: "نوع غير معروف"), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                Button(enabled = !busy && selected != null, onClick = {
                    val item = selected ?: return@Button
                    busy = true
                    scope.launch { status = recoverFile(item); busy = false }
                }, modifier = Modifier.fillMaxWidth()) { Text("استعادة نسخة من الملف المحدد") }
            }
            "الأرشيف" -> {
                Text("إنقاذ الأرشيفات ZIP", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = chooseArchive, modifier = Modifier.fillMaxWidth()) { Text("اختيار الأرشيف") }
                Text(archiveLabel, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = chooseOutput, modifier = Modifier.fillMaxWidth()) { Text("اختيار مجلد الحفظ") }
                Text(outputLabel, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("كلمة مرور الأرشيف إن وجدت") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch { status = extractArchive(password); busy = false }
                }, modifier = Modifier.fillMaxWidth()) { Text("استخراج وإنقاذ الملفات") }
            }
            else -> {
                Text("مركز إنقاذ البيانات وحمايتها", style = MaterialTheme.typography.titleLarge)
                Text("نسخة محلية تعمل دون حسابات أو خوادم أو رفع ملفات.")
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("استعادة الملفات", style = MaterialTheme.typography.titleMedium)
                        Text("فحص المجلدات المصرح بها ونسخ الملفات إلى وجهة منفصلة.")
                        Button(onClick = { page = "الاستعادة" }, modifier = Modifier.fillMaxWidth()) { Text("فتح الاستعادة") }
                    }
                }
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("إنقاذ الأرشيفات", style = MaterialTheme.typography.titleMedium)
                        Text("استخراج ZIP بكلمة المرور الصحيحة مع الاحتفاظ بالأصل.")
                        Button(onClick = { page = "الأرشيف" }, modifier = Modifier.fillMaxWidth()) { Text("فتح الأرشيف") }
                    }
                }
                Text("التشفير المتكامل ومحرك الفحص الجنائي منخفض المستوى لم يُفعّلا في هذه النسخة.")
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(status, color = Color(0xFF35D18A), style = MaterialTheme.typography.bodySmall)
    }
}

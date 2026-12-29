package com.eta.recovery

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.lingala.zip4j.io.inputstream.ZipInputStream
import androidx.documentfile.provider.DocumentFile

class MainActivity : ComponentActivity() {
    private var archiveUri by mutableStateOf<Uri?>(null)
    private var outputUri by mutableStateOf<Uri?>(null)
    private val archivePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { archiveUri = it }
    private val outputPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        outputUri = uri
        uri?.let { runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF35D18A), background = Color(0xFF080D0A), surface = Color(0xFF141D18))) {
                EtaRecoveryScreen(
                    archiveLabel = archiveUri?.lastPathSegment ?: "لم يتم اختيار أرشيف",
                    outputLabel = outputUri?.lastPathSegment ?: "لم يتم اختيار مجلد للحفظ",
                    chooseArchive = { archivePicker.launch(arrayOf("*/*")) },
                    chooseOutput = { outputPicker.launch(null) },
                    runExtract = { password -> extractArchive(archiveUri, outputUri, password) }
                )
            }
        }
    }
    private suspend fun extractArchive(archive: Uri?, output: Uri?, password: String): String = withContext(Dispatchers.IO) {
        if (archive == null) return@withContext "اختر الأرشيف أولًا."
        if (output == null) return@withContext "اختر مجلد حفظ منفصلًا أولًا."
        val root = DocumentFile.fromTreeUri(this@MainActivity, output) ?: return@withContext "تعذر فتح مجلد الحفظ."
        var count = 0
        var total = 0L
        try {
            contentResolver.openInputStream(archive).use { raw ->
                if (raw == null) return@withContext "تعذر قراءة الأرشيف."
                ZipInputStream(raw, password.takeIf { it.isNotEmpty() }?.toCharArray()).use { zip ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val safeName = entry.fileName.replace('\\', '/')
                        val parts = safeName.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
                        if (parts.isEmpty()) { zip.closeEntry(); continue }
                        var folder = root
                        for (part in parts.dropLast(1)) {
                            folder = folder.findFile(part) ?: folder.createDirectory(part) ?: throw IllegalStateException("تعذر إنشاء مجلد: $part")
                        }
                        if (entry.isDirectory) {
                            folder.findFile(parts.last()) ?: folder.createDirectory(parts.last())
                        } else {
                            val name = uniqueName(folder, parts.last())
                            val file = folder.createFile("application/octet-stream", name) ?: throw IllegalStateException("تعذر إنشاء: $name")
                            contentResolver.openOutputStream(file.uri, "w").use { out ->
                                if (out == null) throw IllegalStateException("تعذرت الكتابة إلى مجلد الحفظ.")
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n <= 0) break
                                    out.write(buffer, 0, n)
                                    total += n
                                }
                            }
                            count++
                        }
                        zip.closeEntry()
                    }
                }
            }
            "اكتملت العملية: استُخرج $count ملفًا بنجاح (${total / 1024} KB)."
        } catch (e: Exception) {
            if (count > 0) "توقفت العملية بسبب تلف أو خطأ في كلمة المرور أو القراءة. تم إنقاذ $count ملفًا جزئيًا (${total / 1024} KB). احتفظ بالمجلد الناتج."
            else "تعذّر فتح الأرشيف: كلمة المرور قد تكون خاطئة، أو الأرشيف تالف/غير مدعوم. التفاصيل: ${e.message ?: "خطأ غير معروف"}"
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
        val candidate = "$base-recovered-$i$ext"
        if (folder.findFile(candidate) == null) return candidate
        i++
    }
}
@Composable
private fun EtaRecoveryScreen(archiveLabel: String, outputLabel: String, chooseArchive: () -> Unit, chooseOutput: () -> Unit, runExtract: suspend (String) -> String) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("اختر أرشيفك ومجلدًا منفصلًا لحفظ الملفات المستخرجة.") }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("ETA", style = MaterialTheme.typography.displaySmall, color = Color(0xFF35D18A))
        Text("RECOVERY & SECURITY", style = MaterialTheme.typography.titleMedium)
        Text("استعادة • فك تشفير • إنقاذ الأرشيفات", style = MaterialTheme.typography.titleLarge)
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("01  إنقاذ الأرشيفات", style = MaterialTheme.typography.titleMedium)
                Text("استخراج ZIP المشفّر بكلمة المرور، مع الاحتفاظ بالملفات التي أمكن استخراجها إذا حدث خطأ لاحق.")
                OutlinedButton(onClick = chooseArchive, modifier = Modifier.fillMaxWidth()) { Text("اختيار الأرشيف") }
                Text(archiveLabel, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("كلمة مرور الأرشيف (إن وجدت)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = chooseOutput, modifier = Modifier.fillMaxWidth()) { Text("اختيار مجلد حفظ الملفات") }
                Text(outputLabel, style = MaterialTheme.typography.bodySmall)
                Button(onClick = {
                    if (!busy) {
                        busy = true
                        status = "جارٍ محاولة فتح الأرشيف واستخراج محتوياته..."
                        scope.launch { status = runExtract(password); busy = false }
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "جارٍ الإنقاذ..." else "ابدأ استخراج وإنقاذ الملفات") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(status, color = Color(0xFF35D18A))
            }
        }
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("02  استعادة الملفات المحذوفة", style = MaterialTheme.typography.titleMedium)
                Text("سيبحث هذا القسم في سلال المحذوفات والنسخ الاحتياطية والمصادر المتصلة. لا يمكن لتطبيق عادي تجاوز تشفير Android أو استرجاع كتل محذوفة نهائيًا من الذاكرة الداخلية.")
            }
        }
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("03  إصلاح الملفات التالفة", style = MaterialTheme.typography.titleMedium)
                Text("محاولة الإنقاذ الجزئي متاحة أثناء استخراج ZIP إذا أمكن قراءة بعض الإدخالات. إصلاح كل أنواع الملفات التالفة ليس مدعومًا بعد.")
            }
        }
        Text("تنبيه: لا يحذف التطبيق الأرشيف الأصلي ولا يستبدل الملفات الموجودة؛ احفظ النتائج في مجلد منفصل.", style = MaterialTheme.typography.bodySmall)
    }
}
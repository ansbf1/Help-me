package com.eta.recovery

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.zip.ZipInputStream

private val EtaGreen = Color(0xFF28C779)
private val EtaBackground = Color(0xFF090B0A)
private val EtaCard = Color(0xFF151917)

class MainActivity : ComponentActivity() {
    private var archiveUri by mutableStateOf<Uri?>(null)
    private var targetUri by mutableStateOf<Uri?>(null)

    private val archivePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        archiveUri = uri
        uri?.let {
            runCatching {
                contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        targetUri = uri
        uri?.let {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = EtaGreen,
                    background = EtaBackground,
                    surface = EtaCard,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                EtaApp(
                    archiveName = archiveUri?.lastPathSegment ?: "لم يتم اختيار أرشيف",
                    folderName = targetUri?.lastPathSegment ?: "لم يتم اختيار مجلد",
                    onPickArchive = {
                        archivePicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
                    },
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
private fun EtaApp(
    archiveName: String,
    folderName: String,
    onPickArchive: () -> Unit,
    onPickFolder: () -> Unit,
    openInput: () -> InputStream?,
    outputRoot: () -> DocumentFile?,
    resolver: android.content.ContentResolver
) {
    var page by remember { mutableStateOf("home") }
    var lastResult by remember { mutableStateOf("لا توجد عمليات مسجلة بعد.") }

    Scaffold(
        containerColor = EtaBackground,
        bottomBar = {
            NavigationBar(containerColor = EtaCard, contentColor = Color.White) {
                NavigationBarItem(
                    selected = page == "home",
                    onClick = { page = "home" },
                    icon = { Icon(Icons.Default.Home, contentDescription = "الرئيسية") },
                    label = { Text("الرئيسية") }
                )
                NavigationBarItem(
                    selected = page == "recover",
                    onClick = { page = "recover" },
                    icon = { Icon(Icons.Default.Archive, contentDescription = "الاستعادة") },
                    label = { Text("الاستعادة") }
                )
                NavigationBarItem(
                    selected = page == "activity",
                    onClick = { page = "activity" },
                    icon = { Icon(Icons.Default.History, contentDescription = "النشاط") },
                    label = { Text("النشاط") }
                )
                NavigationBarItem(
                    selected = page == "settings",
                    onClick = { page = "settings" },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "الإعدادات") },
                    label = { Text("الإعدادات") }
                )
            }
        }
    ) { padding ->
        when (page) {
            "home" -> HomePage(
                padding = padding,
                archiveName = archiveName,
                onRecover = { page = "recover" },
                onPickArchive = onPickArchive,
                onEncryptInfo = { page = "settings" }
            )
            "recover" -> RecoverPage(
                padding = padding,
                archiveName = archiveName,
                folderName = folderName,
                onPickArchive = onPickArchive,
                onPickFolder = onPickFolder,
                openInput = openInput,
                outputRoot = outputRoot,
                resolver = resolver,
                onResult = { lastResult = it }
            )
            "activity" -> SimpleInfoPage(padding, "النشاط الأخير", lastResult)
            else -> SimpleInfoPage(
                padding,
                "الإعدادات",
                "الإصدار التجريبي 0.2\n\nيدعم هذا الإصدار أرشيفات ZIP القياسية غير المشفّرة. دعم RAR و7Z وZIP المحمي بكلمة مرور والتشفير الآمن ما زال قيد التطوير."
            )
        }
    }
}

@Composable
private fun HomePage(
    padding: PaddingValues,
    archiveName: String,
    onRecover: () -> Unit,
    onPickArchive: () -> Unit,
    onEncryptInfo: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ETA", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text("RECOVERY & SECURITY", style = MaterialTheme.typography.labelMedium, color = Color.LightGray)
            }
            Icon(Icons.Default.Security, contentDescription = null, tint = EtaGreen, modifier = Modifier.size(32.dp))
        }
        Card(colors = CardDefaults.cardColors(containerColor = EtaCard), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("حالة الحماية", color = Color.LightGray)
                Text("النظام جاهز", style = MaterialTheme.typography.titleLarge, color = EtaGreen, fontWeight = FontWeight.SemiBold)
                Text("لا توجد عمليات تعمل في الخلفية.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionCard(
                modifier = Modifier.weight(1f),
                title = "استعادة الملفات",
                subtitle = "فحص ZIP واستخراج محتوياته",
                icon = { Icon(Icons.Default.Archive, contentDescription = null) },
                onClick = onRecover
            )
            ActionCard(
                modifier = Modifier.weight(1f),
                title = "تشفير الملفات",
                subtitle = "ميزة قيد التطوير",
                icon = { Icon(Icons.Default.Security, contentDescription = null) },
                onClick = onEncryptInfo
            )
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = EtaCard),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الأرشيف المحدد", style = MaterialTheme.typography.titleMedium)
                Text(archiveName, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onPickArchive, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("اختيار أرشيف ZIP")
                }
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = EtaCard),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("الأجهزة المتصلة", style = MaterialTheme.typography.titleMedium)
                Text("لا توجد وحدة تخزين خارجية محددة.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            "تنبيه: يفحص التطبيق الملفات التي يسمح Android بالوصول إليها. لا يستطيع استعادة الملفات المحذوفة نهائيًا من ذاكرة الهاتف.",
            color = Color.LightGray,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ActionCard(
    modifier: Modifier,
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier,
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = EtaCard),
        border = BorderStroke(1.dp, Color(0xFF303733)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            icon()
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RecoverPage(
    padding: PaddingValues,
    archiveName: String,
    folderName: String,
    onPickArchive: () -> Unit,
    onPickFolder: () -> Unit,
    openInput: () -> InputStream?,
    outputRoot: () -> DocumentFile?,
    resolver: android.content.ContentResolver,
    onResult: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("اختر أرشيف ZIP لعرض محتوياته وفحصه.") }
    var busy by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<String>>(emptyList()) }

    fun runArchive(extract: Boolean) {
        if (busy) return
        if (extract && outputRoot() == null) {
            status = "اختر مجلدًا لحفظ الملفات المستخرجة أولًا."
            return
        }
        busy = true
        status = if (extract) "جارٍ استخراج الملفات..." else "جارٍ قراءة الأرشيف..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val input = openInput() ?: error("تعذر فتح الملف. أعد اختياره.")
                    val root = if (extract) outputRoot() else null
                    val names = mutableListOf<String>()
                    var totalBytes = 0L
                    input.use { raw ->
                        ZipInputStream(raw).use { zip ->
                            while (true) {
                                val entry = zip.nextEntry ?: break
                                val safeName = safeEntryName(entry.name)
                                if (safeName != null && !entry.isDirectory) {
                                    if (extract) {
                                        totalBytes += writeEntry(root!!, safeName, zip, resolver)
                                    } else {
                                        totalBytes += drainEntry(zip)
                                    }
                                    names.add(safeName)
                                } else {
                                    drainEntry(zip)
                                }
                                zip.closeEntry()
                            }
                        }
                    }
                    if (names.isEmpty()) {
                        error("لم يُعثر على ملفات قابلة للقراءة. قد لا يكون الملف ZIP قياسيًا أو قد يكون محميًا بكلمة مرور أو تالفًا.")
                    }
                    val message = if (extract) {
                        "اكتمل استخراج ${names.size} ملفًا (حوالي ${totalBytes / 1024} KB)."
                    } else {
                        "تم العثور على ${names.size} ملف داخل الأرشيف."
                    }
                    Triple(names, message, true)
                } catch (e: Exception) {
                    Triple(emptyList(), "تعذرت العملية: ${e.message ?: "ملف غير صالح أو غير مدعوم"}.", false)
                }
            }
            entries = result.first
            status = result.second
            onResult(result.second)
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().padding(padding).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("استعادة الملفات", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("افتح أرشيف ZIP، اعرض الملفات الموجودة داخله، ثم استخرجها إلى مجلد تختاره.", color = Color.LightGray)
        Card(colors = CardDefaults.cardColors(containerColor = EtaCard)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("ملف الأرشيف", fontWeight = FontWeight.SemiBold)
                Text(archiveName, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                Button(onClick = onPickArchive, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Archive, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("اختيار ملف ZIP")
                }
                HorizontalDivider(color = Color(0xFF343A36))
                Text("مجلد الحفظ", fontWeight = FontWeight.SemiBold)
                Text(folderName, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onPickFolder, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("اختيار مجلد")
                }
            }
        }
        Button(
            onClick = { runArchive(false) },
            enabled = !busy && archiveName != "لم يتم اختيار أرشيف",
            modifier = Modifier.fillMaxWidth()
        ) { Text("عرض محتويات الأرشيف") }
        OutlinedButton(
            onClick = { runArchive(true) },
            enabled = !busy && archiveName != "لم يتم اختيار أرشيف" && folderName != "لم يتم اختيار مجلد",
            modifier = Modifier.fillMaxWidth()
        ) { Text("استخراج الملفات إلى المجلد") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(status, color = if (status.startsWith("تعذرت")) Color(0xFFFFB4AB) else EtaGreen)
        if (entries.isNotEmpty()) {
            Text("محتويات الأرشيف (${entries.size})", style = MaterialTheme.typography.titleMedium)
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                items(entries) { name -> Text("• $name", style = MaterialTheme.typography.bodySmall) }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        Text(
            "يدعم هذا الإصدار ZIP القياسي غير المشفّر فقط. لا يدعم RAR أو 7Z أو ZIP المحمي بكلمة مرور. فحص الأرشيف لا يسترجع ملفات حُذفت نهائيًا من الهاتف.",
            color = Color.LightGray,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun SimpleInfoPage(padding: PaddingValues, title: String, body: String) {
    Column(
        Modifier.fillMaxSize().padding(padding).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(body, color = Color.LightGray)
    }
}

private fun drainEntry(zip: ZipInputStream): Long {
    val buffer = ByteArray(8192)
    var total = 0L
    while (true) {
        val count = zip.read(buffer)
        if (count < 0) break
        total += count
    }
    return total
}

private fun safeEntryName(name: String): String? {
    val normalized = name.replace('\\\\', '/')
    if (normalized.startsWith("/") || normalized.contains(":")) return null
    val parts = normalized.split('/')
    if (parts.any { it == ".." || it.isBlank() }) return null
    return parts.joinToString("/")
}

private fun writeEntry(
    root: DocumentFile,
    path: String,
    input: ZipInputStream,
    resolver: android.content.ContentResolver
): Long {
    val parts = path.split('/')
    var parent = root
    for (segment in parts.dropLast(1)) {
        parent = parent.findFile(segment) ?: parent.createDirectory(segment)
            ?: error("تعذر إنشاء مجلد: $segment")
    }
    val original = parts.last()
    val dot = original.lastIndexOf('.')
    val base = if (dot > 0) original.substring(0, dot) else original
    val ext = if (dot > 0) original.substring(dot) else ""
    var candidate = original
    var suffix = 1
    while (parent.findFile(candidate) != null) {
        candidate = "$base ($suffix)$ext"
        suffix++
    }
    val file = parent.createFile("application/octet-stream", candidate)
        ?: error("تعذر إنشاء الملف: $candidate")
    var total = 0L
    resolver.openOutputStream(file.uri, "w")?.use { out ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            out.write(buffer, 0, count)
            total += count
        }
    } ?: error("تعذرت الكتابة إلى: $candidate")
    return total
}

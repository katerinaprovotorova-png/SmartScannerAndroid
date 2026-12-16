package ru.cloudnode.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CloudNodeScannerApp() }
    }
}

private enum class AppTab { SCANNER, HISTORY, SETTINGS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CloudNodeScannerApp() {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(AppTab.SCANNER) }
    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var latestFile by remember { mutableStateOf<File?>(null) }
    var recognizedText by remember { mutableStateOf("") }
    var barcodeText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Готов к сканированию") }
    var busy by remember { mutableStateOf(false) }
    var refreshHistory by remember { mutableStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasCamera = it
        if (!it) status = "Для сканирования необходимо разрешить доступ к камере"
    }

    MaterialTheme(colorScheme = lightColorScheme(
        primary = Color(0xFF2457D6),
        secondary = Color(0xFF16A085),
        background = Color(0xFFF5F7FB),
        surface = Color.White
    )) {
        Scaffold(
            topBar = {
                TopAppBar(title = {
                    Column {
                        Text("CloudNodeScanner", style = MaterialTheme.typography.titleLarge)
                        Text("Умный сканер документов", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                })
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(selected = tab == AppTab.SCANNER, onClick = { tab = AppTab.SCANNER }, icon = { Icon(Icons.Default.Description, null) }, label = { Text("Сканер") })
                    NavigationBarItem(selected = tab == AppTab.HISTORY, onClick = { tab = AppTab.HISTORY; refreshHistory++ }, icon = { Icon(Icons.Default.FolderOpen, null) }, label = { Text("История") })
                    NavigationBarItem(selected = tab == AppTab.SETTINGS, onClick = { tab = AppTab.SETTINGS }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Настройки") })
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            when (tab) {
                AppTab.SCANNER -> ScannerScreen(
                    modifier = Modifier.padding(padding),
                    hasCamera = hasCamera,
                    onRequestCamera = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    latestFile = latestFile,
                    recognizedText = recognizedText,
                    barcodeText = barcodeText,
                    status = status,
                    busy = busy,
                    onCapture = { capture -> 
                        latestFile = capture
                        recognizedText = ""
                        barcodeText = ""
                        status = "Обрабатываем изображение…"
                        busy = true
                        processImage(context, capture,
                            onText = { recognizedText = it },
                            onBarcode = { barcodeText = it },
                            onComplete = {
                                busy = false
                                status = "Сканирование сохранено"
                                refreshHistory++
                            })
                    },
                    onCreatePdf = { source, name ->
                        val pdf = createPdf(context.getExternalFilesDir("Документы") ?: context.filesDir, source, name)
                        status = if (pdf != null) "Документ сохранён: ${pdf.name}" else "Не удалось создать PDF"
                        refreshHistory++
                    },
                    onOpenHistory = { tab = AppTab.HISTORY; refreshHistory++ },
                    onCaptureError = { error -> busy = false; status = error }
                )
                AppTab.HISTORY -> HistoryScreen(
                    modifier = Modifier.padding(padding),
                    refreshKey = refreshHistory,
                    onRefresh = { refreshHistory++ }
                )
                AppTab.SETTINGS -> SettingsScreen(Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun ScannerScreen(
    modifier: Modifier,
    hasCamera: Boolean,
    onRequestCamera: () -> Unit,
    latestFile: File?,
    recognizedText: String,
    barcodeText: String,
    status: String,
    busy: Boolean,
    onCapture: (File) -> Unit,
    onCreatePdf: (File, String) -> Unit,
    onOpenHistory: () -> Unit,
    onCaptureError: (String) -> Unit
) {
    val context = LocalContext.current
    var showPdfNameDialog by remember { mutableStateOf(false) }
    var pdfDocumentName by remember { mutableStateOf("") }
    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Сканирование документа", style = MaterialTheme.typography.titleMedium)
                Text("Разместите документ в рамке и нажмите кнопку съёмки.", style = MaterialTheme.typography.bodyMedium, color = Color.DarkGray)
            }
        }
        if (hasCamera) {
            CameraPreview(imageCapture, Modifier.fillMaxWidth().weight(1f).height(260.dp))
            Button(
                enabled = !busy,
                onClick = {
                    val dir = context.getExternalFilesDir("Сканирования") ?: context.filesDir
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, "Скан_${System.currentTimeMillis()}.jpg")
                    val options = ImageCapture.OutputFileOptions.Builder(file).build()
                    imageCapture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) { onCapture(file) }
                        override fun onError(exception: ImageCaptureException) {
                            file.delete()
                            onCaptureError("Не удалось сделать снимок. Проверьте камеру и попробуйте ещё раз.")
                        }
                    })
                },
                modifier = Modifier.fillMaxWidth().height(54.dp)
            ) { Icon(Icons.Default.Description, null); Spacer(Modifier.size(8.dp)); Text("Сканировать") }
        } else {
            Box(Modifier.fillMaxWidth().weight(1f).background(Color(0xFFE8EDF7), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.Description, null, Modifier.size(52.dp), tint = Color(0xFF2457D6))
                    Text("Камера пока не подключена")
                    Button(onClick = onRequestCamera) { Text("Разрешить доступ к камере") }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(status, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (latestFile != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { pdfDocumentName = latestFile.nameWithoutExtension; showPdfNameDialog = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Description, null); Text("Создать PDF")
                }
                OutlinedButton(onClick = onOpenHistory, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.FolderOpen, null); Text("Сохранено")
                }
            }
            if (recognizedText.isNotBlank()) ResultCard("Распознанный текст", recognizedText, Icons.Default.TextFields)
            if (barcodeText.isNotBlank()) ResultCard("QR-код / штрихкод", barcodeText, Icons.Default.QrCodeScanner)
        }
    }
    if (showPdfNameDialog && latestFile != null) {
        AlertDialog(
            onDismissRequest = { showPdfNameDialog = false },
            title = { Text("Название документа") },
            text = {
                TextField(value = pdfDocumentName, onValueChange = { pdfDocumentName = it }, singleLine = true, label = { Text("Имя PDF-файла") })
            },
            confirmButton = {
                TextButton(onClick = {
                    val cleanName = pdfDocumentName.trim().replace(Regex("[\\\\/:*?\\\"<>|]"), "_").ifBlank { "Документ" }
                    latestFile?.let { onCreatePdf(it, cleanName) }
                    showPdfNameDialog = false
                }) { Text("Создать документ") }
            },
            dismissButton = { TextButton(onClick = { showPdfNameDialog = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun CameraPreview(imageCapture: ImageCapture, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var disposed = false
        cameraProviderFuture.addListener({
            if (!disposed) {
                val provider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                try {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                } catch (_: Exception) {
                    // Camera errors are surfaced when the user attempts to capture.
                }
            }
        }, mainExecutor)
        onDispose {
            disposed = true
            if (cameraProviderFuture.isDone) {
                try { cameraProviderFuture.get().unbindAll() } catch (_: Exception) { }
            } else {
                cameraProviderFuture.addListener({
                    try { cameraProviderFuture.get().unbindAll() } catch (_: Exception) { }
                }, mainExecutor)
            }
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier.background(Color.Black, RoundedCornerShape(18.dp)))
}

private fun processImage(
    context: android.content.Context,
    file: File,
    onText: (String) -> Unit,
    onBarcode: (String) -> Unit,
    onComplete: () -> Unit
) {
    val image = try { InputImage.fromFilePath(context, android.net.Uri.fromFile(file)) } catch (_: Exception) { null }
    if (image == null) { onComplete(); return }
    val scanner = BarcodeScanning.getClient()
    val executor = Executors.newSingleThreadExecutor()
    var pendingTasks = 2
    val finishLock = Any()
    fun finishOne() {
        val allDone = synchronized(finishLock) {
            pendingTasks -= 1
            pendingTasks == 0
        }
        if (allDone) onComplete()
    }
    executor.execute {
        val text = try {
            recognizeRussianText(context, file)
        } catch (_: Exception) {
            "Не удалось распознать текст. При первом запуске проверьте подключение к интернету для загрузки русской модели."
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            onText(text)
            finishOne()
        }
        executor.shutdown()
    }
    scanner.process(image)
        .addOnSuccessListener { codes -> onBarcode(codes.mapNotNull { it.rawValue }.distinct().joinToString("\n")) }
        .addOnFailureListener { onBarcode("") }
        .addOnCompleteListener { scanner.close(); finishOne() }
}



private fun recognizeRussianText(context: android.content.Context, imageFile: File): String {
    val root = File(context.filesDir, "tesseract")
    val tessdata = File(root, "tessdata")
    if (!tessdata.exists() && !tessdata.mkdirs()) {
        throw IllegalStateException("Не удалось создать каталог языковой модели")
    }
    val trainedData = File(tessdata, "rus.traineddata")
    if (!trainedData.exists() || trainedData.length() < 1_000_000L) {
        val temporary = File(tessdata, "rus.traineddata.download")
        val connection = java.net.URL("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/rus.traineddata")
            .openConnection() as java.net.HttpURLConnection
        try {
            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.instanceFollowRedirects = true
            connection.connect()
            if (connection.responseCode != java.net.HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("Не удалось загрузить русскую языковую модель")
            }
            connection.inputStream.use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
        } finally {
            connection.disconnect()
        }
        if (temporary.length() < 1_000_000L) {
            temporary.delete()
            throw IllegalStateException("Файл русской языковой модели повреждён")
        }
        if (trainedData.exists()) trainedData.delete()
        if (!temporary.renameTo(trainedData)) {
            temporary.delete()
            throw IllegalStateException("Не удалось сохранить русскую языковую модель")
        }
    }

    val tess = TessBaseAPI()
    return try {
        if (!tess.init(root.absolutePath, "rus")) {
            throw IllegalStateException("Не удалось запустить русское распознавание")
        }
        val bitmap = android.graphics.BitmapFactory.decodeFile(imageFile.absolutePath)
            ?: throw IllegalStateException("Не удалось открыть изображение")
        try {
            tess.setImage(bitmap)
            tess.getUTF8Text()?.trim().orEmpty().ifBlank { "Текст на изображении не найден" }
        } finally {
            bitmap.recycle()
        }
    } finally {
        tess.recycle()
    }
}

private fun createPdf(directory: File, source: File, documentName: String): File? {
    var bitmap: android.graphics.Bitmap? = null
    val document = PdfDocument()
    var output: File? = null
    return try {
        bitmap = BitmapFactory.decodeFile(source.absolutePath) ?: return null
        val pageInfo = PdfDocument.PageInfo.Builder(
            bitmap.width.coerceAtLeast(1),
            bitmap.height.coerceAtLeast(1),
            1
        ).create()
        val page = document.startPage(pageInfo)
        page.canvas.drawBitmap(bitmap, 0f, 0f, null)
        document.finishPage(page)

        if (!directory.exists() && !directory.mkdirs()) return null
        val safeName = documentName.trim().removeSuffix(".pdf")
            .replace(Regex("[\\\\/:*?\\\"<>|]"), "_")
            .ifBlank { "Документ" }
        var candidate = File(directory, "$safeName.pdf")
        var suffix = 2
        while (candidate.exists()) {
            candidate = File(directory, "$safeName ($suffix).pdf")
            suffix++
        }
        if (!candidate.createNewFile()) return null
        output = candidate
        java.io.FileOutputStream(candidate).use { document.writeTo(it) }
        candidate
    } catch (_: Exception) {
        output?.delete()
        null
    } finally {
        try { document.close() } catch (_: Exception) { }
        bitmap?.recycle()
    }
}

@Composable
private fun ResultCard(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, tint = Color(0xFF2457D6)); Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall) }
            Text(value, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun HistoryScreen(modifier: Modifier, refreshKey: Int, onRefresh: () -> Unit) {
    val context = LocalContext.current
    var fileToRename by remember { mutableStateOf<File?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val files = remember(refreshKey) {
        val scans = (context.getExternalFilesDir("Сканирования") ?: context.filesDir).listFiles()?.toList().orEmpty()
        val pdfs = (context.getExternalFilesDir("Документы") ?: context.filesDir).listFiles()?.toList().orEmpty()
        (scans + pdfs).sortedByDescending { it.lastModified() }
    }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("История сканирований", style = MaterialTheme.typography.titleLarge)
        if (files.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Здесь появятся ваши документы после первого сканирования.", color = Color.Gray)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(files) { file ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (file.extension.equals("pdf", true)) Icons.Default.Description else Icons.Default.FolderOpen, null, tint = Color(0xFF2457D6))
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(file.name, style = MaterialTheme.typography.bodyMedium)
                                Text(SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("ru")).format(Date(file.lastModified())), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                            }
                            androidx.compose.material3.IconButton(onClick = { fileToRename = file; renameValue = file.nameWithoutExtension }) {
                                Icon(Icons.Default.Edit, contentDescription = "Переименовать документ")
                            }
                        }
                    }
                }
            }
        }
    }
    if (fileToRename != null) {
        AlertDialog(
            onDismissRequest = { fileToRename = null },
            title = { Text("Переименовать документ") },
            text = { TextField(value = renameValue, onValueChange = { renameValue = it }, singleLine = true, label = { Text("Новое название") }) },
            confirmButton = {
                TextButton(onClick = {
                    val old = fileToRename
                    val clean = renameValue.trim().replace(Regex("[\\\\/:*?\\\"<>|]"), "_").ifBlank { "Документ" }
                    if (old != null) {
                        val newFile = File(old.parentFile, clean + if (old.extension.isNotBlank()) ".${old.extension}" else "")
                        if (newFile == old || (!newFile.exists() && old.renameTo(newFile))) {
                            fileToRename = null
                            onRefresh()
                        } else message = "Не удалось переименовать. Возможно, такое имя уже занято."
                    }
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { fileToRename = null }) { Text("Отмена") } }
        )
    }
    message?.let { msg ->
        AlertDialog(onDismissRequest = { message = null }, title = { Text("Переименование") }, text = { Text(msg) }, confirmButton = { TextButton(onClick = { message = null }) { Text("Понятно") } })
    }
}

@Composable
private fun SettingsScreen(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Настройки", style = MaterialTheme.typography.titleLarge)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("CloudNodeScanner", style = MaterialTheme.typography.titleMedium)
                Text("Версия 1.0.0")
                Text("Язык приложения: русский")
                Text("Ваши сканы хранятся на устройстве.")
            }
        }
        Text("Дополнительные функции и настройки будут добавляться в следующих версиях.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
    }
}

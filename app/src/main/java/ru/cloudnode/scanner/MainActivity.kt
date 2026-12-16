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
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TextFields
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
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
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
                        processImage(capture,
                            onText = { recognizedText = it },
                            onBarcode = { barcodeText = it },
                            onComplete = {
                                busy = false
                                status = "Сканирование сохранено"
                                refreshHistory++
                            })
                    },
                    onCreatePdf = {
                        latestFile?.let { source ->
                            val pdf = createPdf(context.getExternalFilesDir("Документы") ?: context.filesDir, source)
                            status = if (pdf != null) "PDF сохранён: ${pdf.name}" else "Не удалось создать PDF"
                            refreshHistory++
                        }
                    }
                )
                AppTab.HISTORY -> HistoryScreen(
                    modifier = Modifier.padding(padding),
                    refreshKey = refreshHistory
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
    onCreatePdf: () -> Unit
) {
    val context = LocalContext.current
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
                onClick = {
                    val dir = context.getExternalFilesDir("Сканирования") ?: context.filesDir
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, "Скан_${System.currentTimeMillis()}.jpg")
                    val options = ImageCapture.OutputFileOptions.Builder(file).build()
                    imageCapture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) { onCapture(file) }
                        override fun onError(exception: ImageCaptureException) { }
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
                OutlinedButton(onClick = onCreatePdf, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Description, null); Text("Создать PDF")
                }
                OutlinedButton(onClick = { }) {
                    Icon(Icons.Default.FolderOpen, null); Text("Сохранено")
                }
            }
            if (recognizedText.isNotBlank()) ResultCard("Распознанный текст", recognizedText, Icons.Default.TextFields)
            if (barcodeText.isNotBlank()) ResultCard("QR-код / штрихкод", barcodeText, Icons.Default.QrCodeScanner)
        }
    }
}

@Composable
private fun CameraPreview(imageCapture: ImageCapture, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = Executors.newSingleThreadExecutor()
        cameraProviderFuture.addListener({
            val provider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            } catch (_: Exception) { }
        }, ContextCompat.getMainExecutor(context))
        onDispose { cameraProviderFuture.get()?.unbindAll(); executor.shutdown() }
    }
    AndroidView(factory = { previewView }, modifier = modifier.background(Color.Black, RoundedCornerShape(18.dp)))
}

private fun processImage(
    file: File,
    onText: (String) -> Unit,
    onBarcode: (String) -> Unit,
    onComplete: () -> Unit
) {
    val image = try { InputImage.fromFilePath(AppContextHolder.context, android.net.Uri.fromFile(file)) } catch (_: Exception) { null }
    if (image == null) { onComplete(); return }
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val scanner = BarcodeScanning.getClient()
    var tasks = 2
    fun finishOne() { tasks--; if (tasks == 0) { recognizer.close(); scanner.close(); onComplete() } }
    recognizer.process(image)
        .addOnSuccessListener { result -> onText(result.text) }
        .addOnFailureListener { onText("Не удалось распознать текст") }
        .addOnCompleteListener { finishOne() }
    scanner.process(image)
        .addOnSuccessListener { codes -> onBarcode(codes.mapNotNull { it.rawValue }.distinct().joinToString("\n")) }
        .addOnFailureListener { onBarcode("") }
        .addOnCompleteListener { finishOne() }
}

private object AppContextHolder {
    lateinit var context: android.content.Context
}

private fun createPdf(directory: File, source: File): File? {
    return try {
        val bitmap = BitmapFactory.decodeFile(source.absolutePath) ?: return null
        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(bitmap.width.coerceAtLeast(1), bitmap.height.coerceAtLeast(1), 1).create()
        val page = document.startPage(pageInfo)
        page.canvas.drawBitmap(bitmap, 0f, 0f, null)
        document.finishPage(page)
        if (!directory.exists()) directory.mkdirs()
        val output = File(directory, source.nameWithoutExtension + ".pdf")
        output.outputStream().use { document.writeTo(it) }
        document.close()
        bitmap.recycle()
        output
    } catch (_: Exception) { null }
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
private fun HistoryScreen(modifier: Modifier, refreshKey: Int) {
    val context = LocalContext.current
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
                        }
                    }
                }
            }
        }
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

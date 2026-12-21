package dev.local.filamenttagmanager.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import dev.local.filamenttagmanager.data.QrResolveResult
import dev.local.filamenttagmanager.data.QrResolver
import dev.local.filamenttagmanager.data.ScanMode
import dev.local.filamenttagmanager.model.FilamentProfile
import java.util.concurrent.Executors

@Composable
fun QrScannerScreen(
    scanMode: ScanMode,
    qrResolver: QrResolver,
    onScanModeChange: (ScanMode) -> Unit,
    onSingleDetected: (QrResolveResult) -> Unit,
    onSelectBatchProfile: (FilamentProfile, String) -> Unit,
    onOpenLibrary: () -> Unit
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        FilterChip(
            selected = scanMode == ScanMode.SINGLE,
            onClick = { onScanModeChange(ScanMode.SINGLE) },
            label = { Text("単体スキャン") },
            modifier = Modifier.weight(1f)
        )
        FilterChip(
            selected = scanMode == ScanMode.MULTI,
            onClick = { onScanModeChange(ScanMode.MULTI) },
            label = { Text("複数まとめ撮り") },
            modifier = Modifier.weight(1f)
        )
    }

    if (!hasCameraPermission) {
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("カメラ権限が必要です", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "QR／バーコードをオフラインで読み取るためにカメラを使用します（画像は外部送信されません）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF475569)
                )
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("カメラを許可する")
                }
                OutlinedButton(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) {
                    Text("保存済み・履歴から選ぶ")
                }
            }
        }
        return
    }

    CameraScanContent(
        scanMode = scanMode,
        qrResolver = qrResolver,
        onSingleDetected = onSingleDetected,
        onSelectBatchProfile = onSelectBatchProfile,
        onOpenLibrary = onOpenLibrary
    )
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraScanContent(
    scanMode: ScanMode,
    qrResolver: QrResolver,
    onSingleDetected: (QrResolveResult) -> Unit,
    onSelectBatchProfile: (FilamentProfile, String) -> Unit,
    onOpenLibrary: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var isCapturing by remember { mutableStateOf(false) }
    var singleHandled by remember(scanMode) { mutableStateOf(false) }
    var ignoredHint by remember(scanMode) { mutableStateOf<String?>(null) }
    var batchError by remember(scanMode) { mutableStateOf<String?>(null) }
    var batchResults by remember(scanMode) { mutableStateOf<List<QrResolveResult>>(emptyList()) }
    var batchIgnored by remember(scanMode) { mutableStateOf<List<QrResolveResult.Ignored>>(emptyList()) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            }
            scanner.close()
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(scanMode, lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val cameraProvider = providerFuture.get()
            cameraProvider.unbindAll()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            if (scanMode == ScanMode.SINGLE) {
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    processAnalysisFrame(
                        imageProxy = imageProxy,
                        scanner = scanner,
                        qrResolver = qrResolver,
                        alreadyHandled = singleHandled,
                        onIgnored = { msg ->
                            mainExecutor.execute { ignoredHint = msg }
                        },
                        onValidResult = { result ->
                            singleHandled = true
                            mainExecutor.execute { onSingleDetected(result) }
                        }
                    )
                }
                imageCapture = null
                runCatching {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                    )
                }
            } else {
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .build()
                imageCapture = capture
                runCatching {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture
                    )
                }
            }
        }, mainExecutor)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(10.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (scanMode == ScanMode.SINGLE) "QR／バーコードを枠内に収めてください"
                else "複数のスプールラベルが入るよう引いて撮影",
                color = Color.White,
                fontSize = 12.sp
            )
        }
    }

    if (scanMode == ScanMode.SINGLE && ignoredHint != null) {
        StatusBanner("ノイズQRをスキップ：$ignoredHint", isError = false)
    }

    if (scanMode == ScanMode.MULTI) {
        Button(
            enabled = !isCapturing && imageCapture != null,
            onClick = {
                val capture = imageCapture ?: return@Button
                isCapturing = true
                batchError = null
                capture.takePicture(
                    analysisExecutor,
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val mediaImage = image.image
                            if (mediaImage == null) {
                                image.close()
                                mainExecutor.execute {
                                    isCapturing = false
                                    batchError = "画像を取得できませんでした。"
                                }
                                return
                            }
                            val inputImage = InputImage.fromMediaImage(
                                mediaImage,
                                image.imageInfo.rotationDegrees
                            )
                            scanner.process(inputImage)
                                .addOnSuccessListener { barcodes ->
                                    val rawCodes = barcodes.mapNotNull { it.rawValue?.trim() }.filter { it.isNotEmpty() }
                                    val (deduped, ignored) = qrResolver.deduplicateBatch(rawCodes)
                                    mainExecutor.execute {
                                        batchResults = deduped
                                        batchIgnored = ignored
                                        if (rawCodes.isEmpty()) {
                                            batchError = "QR／バーコードが見つかりませんでした。少し近づけて明るい場所で撮り直してください。"
                                        }
                                    }
                                }
                                .addOnFailureListener { err ->
                                    mainExecutor.execute {
                                        batchError = "解析エラー: ${err.message}"
                                    }
                                }
                                .addOnCompleteListener {
                                    image.close()
                                    mainExecutor.execute { isCapturing = false }
                                }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            mainExecutor.execute {
                                isCapturing = false
                                batchError = "撮影エラー: ${exception.message}"
                            }
                        }
                    }
                )
            },
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            if (isCapturing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
            } else {
                Text("高解像度で撮影して一括解析", fontWeight = FontWeight.Bold)
            }
        }

        if (batchError != null) {
            StatusBanner(batchError!!, isError = true)
        }

        if (batchResults.isNotEmpty()) {
            Text(
                "検出結果（同一スプール重複排除後 ${batchResults.size} 件）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            batchResults.forEach { res ->
                val (profile, badge, badgeColor) = when (res) {
                    is QrResolveResult.Matched -> Triple(
                        res.profile,
                        res.matchLevel,
                        if (res.fromUserCache) Color(0xFF15803D) else Color(0xFF1D4ED8)
                    )
                    is QrResolveResult.Unknown -> Triple(res.profile, "未登録", Color(0xFFB45309))
                    is QrResolveResult.Ignored -> return@forEach
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectBatchProfile(profile, badge) },
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(Color(profile.colorArgb), RoundedCornerShape(8.dp))
                                .border(1.dp, Color.Gray.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${profile.brand} · ${if (profile.isMaterialMissing()) "素材未確定" else (profile.materialDetail ?: profile.material)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                profile.sourceRef ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF64748B)
                            )
                        }
                        Text(badge, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = badgeColor)
                    }
                }
            }
        }

        if (batchIgnored.isNotEmpty()) {
            Text(
                "除外した案内・ノイズQR (${batchIgnored.size} 件)：${batchIgnored.joinToString { it.reason }}",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF64748B)
            )
        }
    }

    OutlinedButton(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) {
        Text("保存済み・履歴から選ぶ")
    }
}

@OptIn(ExperimentalGetImage::class)
private fun processAnalysisFrame(
    imageProxy: ImageProxy,
    scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    qrResolver: QrResolver,
    alreadyHandled: Boolean,
    onIgnored: (String) -> Unit,
    onValidResult: (QrResolveResult) -> Unit
) {
    if (alreadyHandled) {
        imageProxy.close()
        return
    }
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }
    val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
    scanner.process(inputImage)
        .addOnSuccessListener { barcodes ->
            for (barcode in barcodes) {
                val raw = barcode.rawValue?.trim().orEmpty()
                if (raw.isEmpty()) continue
                when (val resolved = qrResolver.resolve(raw)) {
                    is QrResolveResult.Ignored -> onIgnored(resolved.reason)
                    is QrResolveResult.Matched,
                    is QrResolveResult.Unknown -> {
                        onValidResult(resolved)
                        return@addOnSuccessListener
                    }
                }
            }
        }
        .addOnCompleteListener {
            imageProxy.close()
        }
}

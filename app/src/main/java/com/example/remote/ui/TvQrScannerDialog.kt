package com.example.remote.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.ZoomState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.remote.TvQrCodec
import com.example.remote.TvQrPairingPayload
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Full-screen offline QR code scanner backed by CameraX + ZXing for instant first-time TV pairing.
 */
@Composable
fun TvQrScannerDialog(
    onPayloadScanned: (TvQrPairingPayload) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var invalidQrMessage by remember { mutableStateOf<String?>(null) }
    val alreadyDelivered = remember { AtomicBoolean(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasCameraPermission = granted
            permissionRequested = true
        }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequested) {
            permissionRequested = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("tv_qr_scanner_dialog")
        ) {
            if (hasCameraPermission) {
                val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
                val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
                val reader = remember {
                    MultiFormatReader().apply {
                        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
                    }
                }
                val invalidText = stringResource(R.string.tv_qr_invalid)
                var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
                var boundCamera by remember { mutableStateOf<Camera?>(null) }
                var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
                var minZoom by remember { mutableFloatStateOf(1f) }
                var maxZoom by remember { mutableFloatStateOf(1f) }
                var currentZoom by remember { mutableFloatStateOf(1f) }

                val applyZoom: (Float) -> Unit = { desired ->
                    val clamped = desired.coerceIn(minZoom, maxZoom)
                    currentZoom = clamped
                    boundCamera?.cameraControl?.setZoomRatio(clamped)
                }

                DisposableEffect(boundCamera, lifecycleOwner) {
                    val camera = boundCamera
                    if (camera != null) {
                        val observer = Observer<ZoomState> { state ->
                            val newMin = state.minZoomRatio.coerceAtLeast(0.5f)
                            val newMax = state.maxZoomRatio.coerceAtLeast(newMin)
                            minZoom = newMin
                            maxZoom = newMax
                            currentZoom = state.zoomRatio.coerceIn(newMin, newMax)
                        }
                        camera.cameraInfo.zoomState.observe(lifecycleOwner, observer)
                        onDispose {
                            camera.cameraInfo.zoomState.removeObserver(observer)
                        }
                    } else {
                        onDispose {}
                    }
                }

                DisposableEffect(cameraExecutor) {
                    onDispose {
                        runCatching { boundProvider?.unbindAll() }
                        boundCamera = null
                        boundProvider = null
                        previewViewRef = null
                        cameraExecutor.shutdown()
                    }
                }

                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(boundCamera, minZoom, maxZoom) {
                            detectTransformGestures { _, _, zoomChange, _ ->
                                val cam = boundCamera ?: return@detectTransformGestures
                                if (zoomChange != 1f && maxZoom > minZoom) {
                                    val target = (currentZoom * zoomChange).coerceIn(minZoom, maxZoom)
                                    currentZoom = target
                                    cam.cameraControl.setZoomRatio(target)
                                }
                            }
                        }
                        .pointerInput(boundCamera, previewViewRef) {
                            detectTapGestures { offset ->
                                val cam = boundCamera ?: return@detectTapGestures
                                val pv = previewViewRef ?: return@detectTapGestures
                                val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                                val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                    .build()
                                runCatching { cam.cameraControl.startFocusAndMetering(action) }
                            }
                        },
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                        previewViewRef = previewView
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener({
                            runCatching {
                                val provider = cameraProviderFuture.get()
                                boundProvider = provider
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                    if (alreadyDelivered.get()) {
                                        imageProxy.close()
                                        return@setAnalyzer
                                    }
                                    val text = decodeQrFromImageProxy(reader, imageProxy)
                                    imageProxy.close()
                                    if (text != null) {
                                        val payload = TvQrCodec.decode(text)
                                        if (payload != null) {
                                            if (alreadyDelivered.compareAndSet(false, true)) {
                                                mainExecutor.execute { onPayloadScanned(payload) }
                                            }
                                        } else {
                                            mainExecutor.execute { invalidQrMessage = invalidText }
                                        }
                                    }
                                }
                                provider.unbindAll()
                                val camera = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis
                                )
                                boundCamera = camera
                                camera.cameraInfo.zoomState.value?.let { state ->
                                    val newMin = state.minZoomRatio.coerceAtLeast(0.5f)
                                    val newMax = state.maxZoomRatio.coerceAtLeast(newMin)
                                    minZoom = newMin
                                    maxZoom = newMax
                                    currentZoom = state.zoomRatio.coerceIn(newMin, newMax)
                                }
                            }.onFailure { err ->
                                mainExecutor.execute {
                                    invalidQrMessage = "Camera unavailable: ${err.message ?: "enter the 6-digit code instead"}"
                                }
                            }
                        }, mainExecutor)
                        previewView
                    }
                )

                // Viewfinder corner guides
                val frameColor = MaterialTheme.colorScheme.primary
                Canvas(
                    modifier = Modifier
                        .size(236.dp)
                        .align(Alignment.Center)
                ) {
                    val stroke = 4.dp.toPx()
                    val corner = 30.dp.toPx()
                    val w = size.width
                    val h = size.height
                    // Top-left
                    drawLine(frameColor, Offset(0f, 0f), Offset(corner, 0f), stroke, StrokeCap.Round)
                    drawLine(frameColor, Offset(0f, 0f), Offset(0f, corner), stroke, StrokeCap.Round)
                    // Top-right
                    drawLine(frameColor, Offset(w, 0f), Offset(w - corner, 0f), stroke, StrokeCap.Round)
                    drawLine(frameColor, Offset(w, 0f), Offset(w, corner), stroke, StrokeCap.Round)
                    // Bottom-left
                    drawLine(frameColor, Offset(0f, h), Offset(corner, h), stroke, StrokeCap.Round)
                    drawLine(frameColor, Offset(0f, h), Offset(0f, h - corner), stroke, StrokeCap.Round)
                    // Bottom-right
                    drawLine(frameColor, Offset(w, h), Offset(w - corner, h), stroke, StrokeCap.Round)
                    drawLine(frameColor, Offset(w, h), Offset(w, h - corner), stroke, StrokeCap.Round)
                }

                // Bottom zoom controls and instruction pill
                val zoomSupported = maxZoom > minZoom + 0.05f
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp)
                ) {
                    if (zoomSupported) {
                        val presets = remember(minZoom, maxZoom) {
                            listOf(1f, 2f, 3f, 5f)
                                .filter { it in (minZoom - 0.05f)..(maxZoom + 0.05f) }
                                .map { it.coerceIn(minZoom, maxZoom) }
                                .distinctBy { (it * 10f).toInt() }
                        }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tv_qr_zoom_controls")
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    presets.forEach { preset ->
                                        val isActive = abs(currentZoom - preset) < 0.2f
                                        val label = if (preset == preset.toInt().toFloat()) {
                                            "${preset.toInt()}x"
                                        } else {
                                            String.format(Locale.US, "%.1fx", preset)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isActive) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.White.copy(alpha = 0.14f)
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable { applyZoom(preset) }
                                                .testTag("tv_qr_zoom_chip_${label}")
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isActive) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    Color.White
                                                },
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        text = String.format(Locale.US, "%.1fx", currentZoom),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier.testTag("tv_qr_zoom_readout")
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    IconButton(
                                        onClick = { applyZoom(currentZoom - 0.5f) },
                                        enabled = currentZoom > minZoom + 0.01f,
                                        modifier = Modifier.testTag("tv_qr_zoom_out_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ZoomOut,
                                            contentDescription = stringResource(R.string.tv_qr_zoom_out),
                                            tint = if (currentZoom > minZoom + 0.01f) Color.White else Color.White.copy(alpha = 0.35f)
                                        )
                                    }
                                    Slider(
                                        value = currentZoom.coerceIn(minZoom, maxZoom),
                                        onValueChange = applyZoom,
                                        valueRange = minZoom..maxZoom,
                                        colors = SliderDefaults.colors(
                                            thumbColor = MaterialTheme.colorScheme.primary,
                                            activeTrackColor = MaterialTheme.colorScheme.primary,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tv_qr_zoom_slider")
                                    )
                                    IconButton(
                                        onClick = { applyZoom(currentZoom + 0.5f) },
                                        enabled = currentZoom < maxZoom - 0.01f,
                                        modifier = Modifier.testTag("tv_qr_zoom_in_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ZoomIn,
                                            contentDescription = stringResource(R.string.tv_qr_zoom_in),
                                            tint = if (currentZoom < maxZoom - 0.01f) Color.White else Color.White.copy(alpha = 0.35f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = invalidQrMessage ?: stringResource(R.string.tv_qr_scan_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (invalidQrMessage != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    Color.White
                                },
                                textAlign = TextAlign.Center
                            )
                            if (invalidQrMessage == null && zoomSupported) {
                                Text(
                                    text = stringResource(R.string.tv_qr_zoom_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.72f),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            } else {
                // Permission denied or awaiting grant UI
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = stringResource(R.string.tv_qr_scan_title),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = stringResource(R.string.tv_qr_scan_permission_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.tv_qr_scan_permission_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tv_qr_allow_camera_button")
                    ) {
                        Text(stringResource(R.string.tv_qr_scan_permission_button))
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tv_qr_fallback_cancel_button")
                    ) {
                        Text(stringResource(R.string.tv_button_cancel), color = Color.White)
                    }
                }
            }

            // Top bar with title and close button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 20.dp)
            ) {
                Text(
                    text = stringResource(R.string.tv_qr_scan_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("tv_qr_scanner_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.tv_button_cancel),
                        tint = Color.White
                    )
                }
            }
        }
    }
}

private fun decodeQrFromImageProxy(
    reader: MultiFormatReader,
    imageProxy: ImageProxy
): String? {
    val yPlane = imageProxy.planes.firstOrNull() ?: return null
    val buffer = yPlane.buffer
    val rowStride = yPlane.rowStride
    val pixelStride = yPlane.pixelStride
    val width = imageProxy.width
    val height = imageProxy.height
    if (width <= 0 || height <= 0) return null

    // Copy Y-plane luminance into a tightly packed byte array respecting row/pixel stride
    val data = ByteArray(width * height)
    val dup = buffer.duplicate()
    if (pixelStride == 1 && rowStride == width && dup.remaining() >= width * height) {
        dup.get(data, 0, width * height)
    } else {
        val rowBuf = ByteArray(rowStride)
        for (row in 0 until height) {
            dup.position(row * rowStride)
            val toRead = minOf(rowStride, dup.remaining())
            dup.get(rowBuf, 0, toRead)
            val dstOffset = row * width
            for (col in 0 until width) {
                val srcIdx = col * pixelStride
                if (srcIdx < toRead) {
                    data[dstOffset + col] = rowBuf[srcIdx]
                }
            }
        }
    }

    val source = PlanarYUVLuminanceSource(
        data, width, height, 0, 0, width, height, false
    )
    return try {
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        reader.decodeWithState(bitmap).text
    } catch (_: NotFoundException) {
        null
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}

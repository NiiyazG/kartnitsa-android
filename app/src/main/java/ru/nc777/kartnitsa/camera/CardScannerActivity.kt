package ru.nc777.kartnitsa.camera

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import org.opencv.core.Point
import ru.nc777.kartnitsa.ui.theme.KartnitsaTheme
import kotlin.math.abs

/**
 * Экран съёмки карточки: встроенная камера, авто-детекция границ после снимка,
 * ручная корректировка углов и обрезка по рамке.
 * Результат (обрезанное фото) записывается в URI из [EXTRA_TARGET_URI].
 */
class CardScannerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TARGET_URI = "target_uri"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        val targetUri = intent.getStringExtra(EXTRA_TARGET_URI)?.let(Uri::parse)
        setContent {
            KartnitsaTheme {
                CardScannerScreen(
                    onCaptured = { bitmap -> writeResult(targetUri, bitmap) },
                    onCancel = { setResult(RESULT_CANCELED); finish() },
                )
            }
        }
    }

    private fun writeResult(targetUri: Uri?, bitmap: Bitmap) {
        val written = targetUri != null && runCatching {
            contentResolver.openOutputStream(targetUri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            } != null
        }.getOrDefault(false)
        setResult(if (written) RESULT_OK else RESULT_CANCELED)
        finish()
    }
}

@Composable
private fun CardScannerScreen(onCaptured: (Bitmap) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    var captured by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    val imageCapture = remember { mutableStateOf<ImageCapture?>(null) }

    DisposableEffect(Unit) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val rotation = (context as? Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setTargetRotation(rotation)
                .build()
            imageCapture.value = capture
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() } }
    }

    fun capture() {
        val capture = imageCapture.value ?: return
        if (busy) return
        busy = true
        capture.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val bitmap = image.toJpegBitmap()
                    image.close()
                    busy = false
                    if (bitmap != null) captured = bitmap else onCancel()
                }

                override fun onError(exception: ImageCaptureException) {
                    busy = false
                    onCancel()
                }
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { previewView })
        val current = captured
        if (current == null) {
            Text(
                "Наведите на карточку и нажмите «Снять»",
                Modifier.align(Alignment.TopCenter).padding(top = 48.dp),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                OutlinedButton(onClick = onCancel, Modifier.weight(1f)) { Text("Отмена", color = Color.White) }
                Button(onClick = ::capture, Modifier.weight(1f), enabled = !busy) {
                    if (busy) CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp) else Text("Снять")
                }
            }
        } else {
            CropOverlay(
                bitmap = current,
                onDone = onCaptured,
                onRetake = { captured = null },
            )
        }
    }
}

@Composable
private fun CropOverlay(bitmap: Bitmap, onDone: (Bitmap) -> Unit, onRetake: () -> Unit) {
    var corners by remember(bitmap) {
        mutableStateOf(
            CardEdgeDetector.detectCorners(bitmap)?.map { p ->
                Offset((p.x / bitmap.width).toFloat(), (p.y / bitmap.height).toFloat())
            },
        )
    }
    var cropping by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Снимок карточки",
            modifier = Modifier.fillMaxSize(),
        )
        val currentCorners = corners
        if (currentCorners != null && currentCorners.size == 4) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(currentCorners) {
                        detectDragGestures { change, _ ->
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            val touch = change.position
                            val nearest = currentCorners.indices.minBy { i ->
                                val c = Offset(currentCorners[i].x * w, currentCorners[i].y * h)
                                (c - touch).getDistance()
                            }
                            corners = currentCorners.toMutableList().also { list ->
                                list[nearest] = Offset(
                                    (touch.x / w).coerceIn(0f, 1f),
                                    (touch.y / h).coerceIn(0f, 1f),
                                )
                            }
                        }
                    },
            ) {
                val pts = currentCorners.map { Offset(it.x * size.width, it.y * size.height) }
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    lineTo(pts[1].x, pts[1].y)
                    lineTo(pts[2].x, pts[2].y)
                    lineTo(pts[3].x, pts[3].y)
                    close()
                }
                drawPath(path, Color.White, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                pts.forEach { p ->
                    drawCircle(Color(0xFF4CAF50), radius = 16.dp.toPx(), center = p)
                    drawCircle(Color.White, radius = 16.dp.toPx(), center = p, style = Stroke(width = 3.dp.toPx()))
                }
            }
        }
        Text(
            "Перетащите углы, чтобы ровно охватить карточку",
            Modifier.align(Alignment.TopCenter).padding(top = 32.dp),
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedButton(onClick = onRetake, Modifier.weight(1f)) { Text("Переснять", color = Color.White) }
            Button(
                onClick = {
                    if (cropping) return@Button
                    cropping = true
                    val pts = corners?.map { o ->
                        Point((o.x * bitmap.width).toDouble(), (o.y * bitmap.height).toDouble())
                    }
                    val result = if (pts != null && pts.size == 4) {
                        CardEdgeDetector.crop(bitmap, pts)
                    } else {
                        bitmap
                    }
                    onDone(result)
                },
                Modifier.weight(1f),
                enabled = !cropping,
            ) {
                Text("Готово")
            }
        }
    }
}

private fun ImageProxy.toJpegBitmap(): Bitmap? {
    val buffer = planes[0].buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}

private fun Offset.getDistance(): Float = abs(x) + abs(y)

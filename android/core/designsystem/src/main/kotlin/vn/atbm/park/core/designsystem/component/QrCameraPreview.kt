package vn.atbm.park.core.designsystem.component

import android.content.Context
import android.net.Uri
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/** Giải mã QR trực tiếp từ ảnh trong thư viện bằng ML Kit (xử lý hoàn toàn trên máy). */
fun decodeQrFromImageUri(
    context: Context,
    uri: Uri,
    onResult: (Result<String>) -> Unit,
) {
    val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrElse {
        onResult(Result.failure(IllegalArgumentException("Không mở được ảnh đã chọn.")))
        return
    }
    val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
    )
    scanner.process(image)
        .addOnSuccessListener { codes ->
            val raw = codes.firstNotNullOfOrNull { it.rawValue }
            if (raw.isNullOrBlank()) {
                onResult(Result.failure(IllegalArgumentException("Không tìm thấy mã QR trong ảnh đã chọn.")))
            } else {
                onResult(Result.success(raw))
            }
        }
        .addOnFailureListener {
            onResult(Result.failure(IllegalArgumentException("Không thể đọc mã QR từ ảnh này.")))
        }
        .addOnCompleteListener { scanner.close() }
}

/** Xem trước camera và giải mã QR bằng ML Kit (xử lý hoàn toàn trên máy, không gửi ảnh ra ngoài). */
@Composable
fun QrCameraPreview(onQr: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnQr by rememberUpdatedState(onQr)
    val previewView = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
        )
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var disposed = false

        providerFuture.addListener({
            if (disposed) return@addListener
            val cameraProvider = providerFuture.get().also { provider = it }
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null || disposed) {
                    proxy.close()
                    return@setAnalyzer
                }
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes ->
                        codes.firstNotNullOfOrNull { it.rawValue }?.let { value ->
                            mainExecutor.execute { if (!disposed) currentOnQr(value) }
                        }
                    }
                    .addOnCompleteListener { proxy.close() }
            }
            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, mainExecutor)

        onDispose {
            disposed = true
            provider?.unbindAll()
            scanner.close()
            executor.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}

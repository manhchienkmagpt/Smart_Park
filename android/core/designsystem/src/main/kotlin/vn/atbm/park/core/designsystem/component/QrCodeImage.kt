package vn.atbm.park.core.designsystem.component

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.IOException

@Composable
fun QrCodeImage(token: String, modifier: Modifier = Modifier, size: Dp = 260.dp) {
    val bitmap = remember(token) { encodeQrBitmap(token, 720, margin = 1).asImageBitmap() }
    Image(
        bitmap = bitmap,
        contentDescription = "Mã QR",
        filterQuality = FilterQuality.None,
        modifier = modifier.size(size).background(Color.White).padding(8.dp),
    )
}

internal fun encodeQrBitmap(content: String, px: Int, margin: Int = 2): Bitmap {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to margin,
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, px, px, hints)
    val pixels = IntArray(px * px) { i ->
        if (matrix[i % px, i / px]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, px, px, Bitmap.Config.ARGB_8888)
}

/**
 * Lưu trực tiếp ảnh mã QR PNG vào Thư viện ảnh của điện thoại (`Pictures/SmartPark`)
 * qua [MediaStore], không bật hộp thoại chia sẻ (Share Sheet).
 */
fun saveQrToGallery(
    context: Context,
    payload: String,
    fileNamePrefix: String = "SmartPark-QR",
): Result<String> = runCatching {
    val safeName = fileNamePrefix.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "SmartPark-QR" }
    val displayName = if (safeName.endsWith(".png", ignoreCase = true)) safeName else "$safeName.png"
    val bitmap = encodeQrBitmap(payload, px = 900, margin = 4)
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SmartPark")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("Không tạo được tệp ảnh trong thư viện.")
    try {
        resolver.openOutputStream(uri)?.use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("Không ghi được dữ liệu ảnh PNG.")
            }
        } ?: throw IOException("Không mở được luồng ghi ảnh.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, ready, null, null)
        }
        displayName
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    } finally {
        bitmap.recycle()
    }
}

/**
 * Chặn chụp/ghi màn hình và ẩn nội dung trong danh sách ứng dụng gần đây khi đang hiển thị QR
 * (MASVS-PLATFORM-3) — giảm nguy cơ QR bị chụp lại để phát lại.
 */
@Composable
fun SecureScreen() {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

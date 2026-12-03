package io.ymusic.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Image as SkiaImage

@Composable
internal actual fun DynamicQrisCode(qrString: String, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, qrString) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val size = 512
                val matrix = QRCodeWriter().encode(
                    qrString,
                    BarcodeFormat.QR_CODE,
                    size,
                    size,
                    mapOf(
                        EncodeHintType.MARGIN to 1,
                        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                        EncodeHintType.CHARACTER_SET to "UTF-8",
                    ),
                )
                val bytes = ByteArray(size * size * 4) { 0xFF.toByte() }
                for (y in 0 until matrix.height) {
                    val rowOffset = y * size * 4
                    for (x in 0 until matrix.width) {
                        if (matrix.get(x, y)) {
                            val idx = rowOffset + x * 4
                            bytes[idx] = 0x00
                            bytes[idx + 1] = 0x00
                            bytes[idx + 2] = 0x00
                            bytes[idx + 3] = 0xFF.toByte()
                        }
                    }
                }
                SkiaImage.makeRaster(ImageInfo.makeN32Premul(size, size), bytes, size * 4).toComposeImageBitmap()
            }.getOrNull()
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = "QRIS Dinamis",
            filterQuality = FilterQuality.None,
            modifier = modifier.background(Color.White),
        )
    } else {
        Box(modifier.background(Color.White))
    }
}
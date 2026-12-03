package io.ymusic.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import io.ymusic.ui.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@Composable
internal actual fun rememberDownloadQrisAction(dynamicQrString: String?): (() -> Unit)? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, dynamicQrString) {
        {
            scope.launch {
                val savedLocation = withContext(Dispatchers.IO) {
                    saveQrisImageToGallery(context, dynamicQrString)
                }
                val msg = if (savedLocation != null) {
                    "QRIS tersimpan di $savedLocation"
                } else {
                    "Gagal menyimpan gambar QRIS"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

private fun renderDynamicQrPngBytes(qrString: String): ByteArray {
    val qrSize = 768
    val quietZone = 36
    val totalSize = qrSize + (quietZone * 2)
    val matrix = QRCodeWriter().encode(
        qrString,
        BarcodeFormat.QR_CODE,
        qrSize,
        qrSize,
        mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        ),
    )
    val pixels = IntArray(totalSize * totalSize) { android.graphics.Color.WHITE }
    for (y in 0 until matrix.height) {
        val rowOffset = (y + quietZone) * totalSize + quietZone
        for (x in 0 until matrix.width) {
            if (matrix.get(x, y)) {
                pixels[rowOffset + x] = android.graphics.Color.BLACK
            }
        }
    }
    val bmp = Bitmap.createBitmap(totalSize, totalSize, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, totalSize, 0, 0, totalSize, totalSize)
    return ByteArrayOutputStream().use { baos ->
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        bmp.recycle()
        baos.toByteArray()
    }
}

@OptIn(ExperimentalResourceApi::class)
private suspend fun loadQrisBytes(context: Context, dynamicQrString: String?): ByteArray {
    if (!dynamicQrString.isNullOrBlank()) {
        return renderDynamicQrPngBytes(dynamicQrString)
    }
    return runCatching {
        context.assets.open("composeResources/io.ymusic.ui.resources/drawable/qris_donasi.png").use { it.readBytes() }
    }.getOrElse {
        Res.readBytes("drawable/qris_donasi.png")
    }
}

private suspend fun saveQrisImageToGallery(context: Context, dynamicQrString: String?): String? = runCatching {
    val bytes = loadQrisBytes(context, dynamicQrString)
    val prefix = if (!dynamicQrString.isNullOrBlank()) "QRIS_Dinamis_KaneMusic" else "QRIS_KaneMusic"
    val fileName = "${prefix}_${System.currentTimeMillis()}.png"

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/KaneMusic")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: return@runCatching null
        resolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: return@runCatching null
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        "Galeri (Pictures/KaneMusic)"
    } else {
        val hasWritePerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
        val baseDir = if (hasWritePerm) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        } else {
            context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
        }
        val targetDir = File(baseDir, "KaneMusic").apply { mkdirs() }
        val outFile = File(targetDir, fileName)
        FileOutputStream(outFile).use { out ->
            out.write(bytes)
            out.flush()
        }
        MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf("image/png"), null)
        "Pictures/KaneMusic"
    }
}.getOrNull()
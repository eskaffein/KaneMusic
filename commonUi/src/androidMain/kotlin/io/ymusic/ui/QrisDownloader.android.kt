package io.ymusic.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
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
import io.ymusic.ui.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import java.io.File
import java.io.FileOutputStream

@Composable
internal actual fun rememberDownloadQrisAction(): (() -> Unit)? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context) {
        {
            scope.launch {
                val savedLocation = withContext(Dispatchers.IO) {
                    saveQrisImageToGallery(context)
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

@OptIn(ExperimentalResourceApi::class)
private suspend fun loadQrisBytes(context: Context): ByteArray =
    runCatching {
        context.assets.open("composeResources/io.ymusic.ui.resources/drawable/qris_donasi.png").use { it.readBytes() }
    }.getOrElse {
        Res.readBytes("drawable/qris_donasi.png")
    }

private suspend fun saveQrisImageToGallery(context: Context): String? = runCatching {
    val bytes = loadQrisBytes(context)
    val fileName = "QRIS_KaneMusic_${System.currentTimeMillis()}.png"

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
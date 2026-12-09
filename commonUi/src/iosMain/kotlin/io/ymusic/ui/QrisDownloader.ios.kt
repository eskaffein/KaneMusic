package io.ymusic.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

@Composable
internal actual fun rememberDownloadQrisAction(
    qrisBitmap: ImageBitmap?,
    onResult: (Boolean) -> Unit,
): (() -> Unit)? = null
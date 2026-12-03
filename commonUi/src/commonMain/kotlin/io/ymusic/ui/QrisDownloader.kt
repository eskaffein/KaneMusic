package io.ymusic.ui

import androidx.compose.runtime.Composable

@Composable
internal expect fun rememberDownloadQrisAction(dynamicQrString: String? = null): (() -> Unit)?
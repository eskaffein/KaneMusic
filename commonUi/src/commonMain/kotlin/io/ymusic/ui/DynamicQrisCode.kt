package io.ymusic.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal expect fun DynamicQrisCode(qrString: String, modifier: Modifier = Modifier)
package io.ymusic.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.donation_action_donate
import io.ymusic.ui.resources.donation_already_donated
import io.ymusic.ui.resources.donation_amount_label
import io.ymusic.ui.resources.donation_close
import io.ymusic.ui.resources.donation_copied
import io.ymusic.ui.resources.donation_copy
import io.ymusic.ui.resources.donation_default_donor
import io.ymusic.ui.resources.donation_methods_title
import io.ymusic.ui.resources.donation_name_label
import io.ymusic.ui.resources.donation_name_placeholder
import io.ymusic.ui.resources.donation_popup_subtext
import io.ymusic.ui.resources.donation_popup_title
import io.ymusic.ui.resources.donation_qris_download
import io.ymusic.ui.resources.donation_qris_hint
import io.ymusic.ui.resources.donation_qris_saved
import io.ymusic.ui.resources.donation_qris_title
import io.ymusic.ui.resources.donation_thanks_body_amount
import io.ymusic.ui.resources.donation_thanks_body_plain
import io.ymusic.ui.resources.donation_thanks_heading
import io.ymusic.ui.resources.donation_thanks_title
import io.ymusic.ui.resources.qris_donasi
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Nomor rekening / e-wallet donasi. */
object DonationInfo {
    const val DANA_NUMBER = "082279423739"
    const val SHOPEEPAY_NUMBER = "082279423739"
}

private val SquareCorner = RoundedCornerShape(4.dp)

/** Tahap 1: Popup ringkas bergaya persegi saat lagu/video mulai diputar. */
@Composable
internal fun DonationPromptPopup(
    onDismiss: () -> Unit,
    onDonateClick: () -> Unit,
) {
    val palette = LocalDesignColors.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        YMusicTheme(palette) {
            val barColor = if (DesignColors.isDark) DesignColors.SurfaceDim else DesignColors.SurfaceElevated
            Surface(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 310.dp)
                    .fillMaxWidth(),
                shape = SquareCorner,
                color = DesignColors.Surface,
                border = BorderStroke(1.dp, DesignColors.Divider),
                shadowElevation = 12.dp,
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(barColor)
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(SquareCorner)
                                .background(DesignColors.Accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = DesignColors.Accent,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(Res.string.donation_popup_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = DesignColors.InkStrong,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(Res.string.donation_close),
                                tint = DesignColors.InkSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    HorizontalDivider(color = DesignColors.Divider)

                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.donation_popup_subtext),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = DesignColors.Ink,
                        )

                        Button(
                            onClick = onDonateClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp),
                            shape = SquareCorner,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DesignColors.Accent,
                                contentColor = DesignColors.OnAccent,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(Res.string.donation_action_donate),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Tahap 2: Halaman Metode Donasi lengkap bergaya persegi (Nominal, Nama, QRIS + Download QRIS, DANA, ShopeePay, Sudah Donasi). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DonationMethodsDialog(
    onDismiss: () -> Unit,
    onAlreadyDonated: () -> Unit,
) {
    val palette = LocalDesignColors.current
    val clipboard = LocalClipboardManager.current
    val downloadQrisAction = rememberDownloadQrisAction()
    var donorName by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("25000") }
    var copiedTarget by remember { mutableStateOf<String?>(null) }
    var qrisDownloaded by remember { mutableStateOf(false) }
    var thanked by remember { mutableStateOf(false) }

    LaunchedEffect(copiedTarget) {
        if (copiedTarget != null) {
            delay(2_000)
            copiedTarget = null
        }
    }

    LaunchedEffect(qrisDownloaded) {
        if (qrisDownloaded) {
            delay(2_500)
            qrisDownloaded = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        YMusicTheme(palette) {
            val barColor = if (DesignColors.isDark) DesignColors.SurfaceDim else DesignColors.SurfaceElevated
            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = DesignColors.Accent,
                unfocusedBorderColor = DesignColors.Outline,
                focusedLabelColor = DesignColors.Accent,
                unfocusedLabelColor = DesignColors.InkSecondary,
                focusedTextColor = DesignColors.InkStrong,
                unfocusedTextColor = DesignColors.InkStrong,
                cursorColor = DesignColors.Accent,
            )

            Surface(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 20.dp)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth(),
                shape = SquareCorner,
                color = DesignColors.Surface,
                border = BorderStroke(1.dp, DesignColors.Divider),
                shadowElevation = 14.dp,
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(barColor)
                            .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                if (thanked) Res.string.donation_thanks_title else Res.string.donation_methods_title
                            ),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = DesignColors.InkStrong,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(Res.string.donation_close),
                                tint = DesignColors.InkSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }

                    HorizontalDivider(color = DesignColors.Divider)

                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (thanked) {
                            val displayName = donorName.trim().ifEmpty {
                                stringResource(Res.string.donation_default_donor)
                            }
                            val cleanDigits = amountText.filter { it.isDigit() }
                            val formattedAmount = formatRupiahDigits(cleanDigits)

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(SquareCorner)
                                        .background(DesignColors.Accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Favorite,
                                        contentDescription = null,
                                        tint = DesignColors.Accent,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(Res.string.donation_thanks_heading, displayName),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    color = DesignColors.InkStrong,
                                )
                                Text(
                                    text = if (formattedAmount.isNotEmpty()) {
                                        stringResource(Res.string.donation_thanks_body_amount, formattedAmount)
                                    } else {
                                        stringResource(Res.string.donation_thanks_body_plain)
                                    },
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    textAlign = TextAlign.Center,
                                    color = DesignColors.InkSecondary,
                                )
                                Spacer(Modifier.height(6.dp))
                                Button(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(42.dp),
                                    shape = SquareCorner,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DesignColors.Accent,
                                        contentColor = DesignColors.OnAccent,
                                    ),
                                ) {
                                    Text(
                                        text = stringResource(Res.string.donation_close),
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = stringResource(Res.string.donation_popup_subtext),
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = DesignColors.InkMuted,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SquareCorner)
                                    .background(DesignColors.SurfaceElevated)
                                    .border(1.dp, DesignColors.Divider, SquareCorner)
                                    .padding(12.dp),
                            )

                            OutlinedTextField(
                                value = donorName,
                                onValueChange = { donorName = it },
                                singleLine = true,
                                label = { Text(stringResource(Res.string.donation_name_label), fontSize = 12.sp) },
                                placeholder = {
                                    Text(
                                        stringResource(Res.string.donation_name_placeholder),
                                        fontSize = 13.sp,
                                        color = DesignColors.InkFaint,
                                    )
                                },
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth(),
                                shape = SquareCorner,
                            )

                            OutlinedTextField(
                                value = amountText,
                                onValueChange = { input -> amountText = input.filter { it.isDigit() } },
                                singleLine = true,
                                label = { Text(stringResource(Res.string.donation_amount_label), fontSize = 12.sp) },
                                placeholder = { Text("25000", fontSize = 13.sp, color = DesignColors.InkFaint) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth(),
                                shape = SquareCorner,
                            )

                            val quickAmounts = listOf(
                                "10rb" to "10000",
                                "25rb" to "25000",
                                "50rb" to "50000",
                                "100rb" to "100000",
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                quickAmounts.forEach { (label, raw) ->
                                    val selected = amountText == raw
                                    Box(
                                        modifier = Modifier
                                            .clip(SquareCorner)
                                            .background(
                                                if (selected) DesignColors.Accent.copy(alpha = 0.2f)
                                                else DesignColors.SurfaceElevated
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = if (selected) DesignColors.Accent else DesignColors.Divider,
                                                shape = SquareCorner,
                                            )
                                            .clickable { amountText = raw }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) DesignColors.Accent else DesignColors.Ink,
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = DesignColors.Divider)

                            // QRIS Merchant ShopeePay
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SquareCorner)
                                    .background(Color.White)
                                    .border(1.dp, DesignColors.Divider, SquareCorner)
                                    .padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(Res.string.donation_qris_title),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1A1A1A),
                                )
                                Image(
                                    painter = painterResource(Res.drawable.qris_donasi),
                                    contentDescription = stringResource(Res.string.donation_qris_title),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 200.dp),
                                )
                                if (downloadQrisAction != null) {
                                    OutlinedButton(
                                        onClick = {
                                            downloadQrisAction()
                                            qrisDownloaded = true
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(38.dp),
                                        shape = SquareCorner,
                                        border = BorderStroke(1.dp, DesignColors.Accent),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = DesignColors.Accent,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = if (qrisDownloaded) Icons.Outlined.Check else Icons.Outlined.Download,
                                            contentDescription = stringResource(Res.string.donation_qris_download),
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(
                                                if (qrisDownloaded) Res.string.donation_qris_saved
                                                else Res.string.donation_qris_download
                                            ),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(Res.string.donation_qris_hint),
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center,
                                    color = Color(0xFF555555),
                                )
                            }

                            // DANA
                            EwalletCopyCard(
                                provider = "DANA",
                                number = DonationInfo.DANA_NUMBER,
                                copied = copiedTarget == "DANA",
                                onCopy = {
                                    clipboard.setText(AnnotatedString(DonationInfo.DANA_NUMBER))
                                    copiedTarget = "DANA"
                                },
                            )

                            // ShopeePay
                            EwalletCopyCard(
                                provider = "ShopeePay",
                                number = DonationInfo.SHOPEEPAY_NUMBER,
                                copied = copiedTarget == "ShopeePay",
                                onCopy = {
                                    clipboard.setText(AnnotatedString(DonationInfo.SHOPEEPAY_NUMBER))
                                    copiedTarget = "ShopeePay"
                                },
                            )

                            Spacer(Modifier.height(2.dp))

                            Button(
                                onClick = {
                                    onAlreadyDonated()
                                    thanked = true
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                                shape = SquareCorner,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DesignColors.Accent,
                                    contentColor = DesignColors.OnAccent,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(Res.string.donation_already_donated),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EwalletCopyCard(
    provider: String,
    number: String,
    copied: Boolean,
    onCopy: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SquareCorner)
            .background(DesignColors.SurfaceElevated)
            .border(1.dp, DesignColors.Divider, SquareCorner)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = provider,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = DesignColors.Accent,
            )
            Text(
                text = number,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = DesignColors.InkStrong,
            )
        }
        OutlinedButton(
            onClick = onCopy,
            shape = SquareCorner,
            border = BorderStroke(1.dp, if (copied) DesignColors.Accent else DesignColors.Outline),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = if (copied) DesignColors.Accent else DesignColors.Ink,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                contentDescription = stringResource(Res.string.donation_copy),
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = stringResource(if (copied) Res.string.donation_copied else Res.string.donation_copy),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun formatRupiahDigits(digits: String): String {
    if (digits.isEmpty()) return ""
    val sb = StringBuilder()
    var count = 0
    for (i in digits.length - 1 downTo 0) {
        sb.append(digits[i])
        count++
        if (count % 3 == 0 && i != 0) {
            sb.append('.')
        }
    }
    return sb.reverse().toString()
}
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import io.ymusic.settings.AppSettings
import io.ymusic.settings.SettingsStore
import io.ymusic.settings.put
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.donation_action_donate
import io.ymusic.ui.resources.donation_already_donated
import io.ymusic.ui.resources.donation_amount_label
import io.ymusic.ui.resources.donation_close
import io.ymusic.ui.resources.donation_copied
import io.ymusic.ui.resources.donation_copy
import io.ymusic.ui.resources.donation_default_donor
import io.ymusic.ui.resources.donation_error_invalid_amount
import io.ymusic.ui.resources.donation_methods_title
import io.ymusic.ui.resources.donation_popup_subtext
import io.ymusic.ui.resources.donation_popup_title
import io.ymusic.ui.resources.donation_qris_change_amount
import io.ymusic.ui.resources.donation_qris_download
import io.ymusic.ui.resources.donation_qris_hint
import io.ymusic.ui.resources.donation_qris_payment_title
import io.ymusic.ui.resources.donation_qris_saved
import io.ymusic.ui.resources.donation_quick_amount_k
import io.ymusic.ui.resources.donation_thanks_body_amount
import io.ymusic.ui.resources.donation_thanks_body_plain
import io.ymusic.ui.resources.donation_thanks_heading
import io.ymusic.ui.resources.donation_thanks_title
import io.ymusic.ui.resources.qris_donasi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.imageResource
import org.jetbrains.compose.resources.stringResource

private val SquareCorner = RoundedCornerShape(4.dp)

private enum class DonationStep {
    Amount,
    Qris,
    ThankYou,
}

/** Tahap 1: Popup Ajakan Donasi ringkas bergaya persegi saat lagu diputar. */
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

/**
 * Tahap 2 & 3:
 * - Halaman "Nominal Donasi": pilih/isi nominal + tombol "Donasi".
 * - Halaman "Pembayaran QRIS": gambar QRIS statis, tombol Download QRIS,
 *   kolom nominal + tombol Salin, tombol Ubah Nominal, dan tombol Sudah Donasi.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DonationMethodsDialog(
    onDismiss: () -> Unit,
    onAlreadyDonated: () -> Unit,
    settings: SettingsStore? = null,
) {
    val palette = LocalDesignColors.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    var step by remember { mutableStateOf(DonationStep.Amount) }
    var amountText by remember { mutableStateOf("25000") }
    var amountError by remember { mutableStateOf<String?>(null) }
    var qrisDownloaded by remember { mutableStateOf(false) }
    var amountCopied by remember { mutableStateOf(false) }
    var downloadTick by remember { mutableIntStateOf(0) }
    var copyTick by remember { mutableIntStateOf(0) }

    val qrisBitmap = imageResource(Res.drawable.qris_donasi)
    val downloadQrisAction = rememberDownloadQrisAction(
        qrisBitmap = qrisBitmap,
        onResult = { success ->
            if (success) {
                qrisDownloaded = true
                downloadTick++
            } else {
                qrisDownloaded = false
            }
        },
    )

    fun markDonationComplete() {
        scope.launch {
            withContext(NonCancellable) {
                settings?.put(AppSettings.hasDonated, true)
                settings?.put(AppSettings.donationCompleted, true)
            }
        }
        onAlreadyDonated()
        step = DonationStep.ThankYou
    }

    fun proceedToQrisPage() {
        val cleanAsciiDigits = amountText.filter { it in '0'..'9' }
        val parsedAmount = cleanAsciiDigits.toIntOrNull()
        if (parsedAmount == null || parsedAmount !in 1_000..10_000_000) {
            scope.launch {
                amountError = getString(Res.string.donation_error_invalid_amount)
            }
            return
        }
        amountText = parsedAmount.toString()
        amountError = null
        qrisDownloaded = false
        amountCopied = false
        downloadTick = 0
        copyTick = 0
        step = DonationStep.Qris
    }

    LaunchedEffect(downloadTick) {
        if (downloadTick > 0) {
            delay(2_500)
            qrisDownloaded = false
        }
    }

    LaunchedEffect(copyTick) {
        if (copyTick > 0) {
            delay(2_500)
            amountCopied = false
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
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 20.dp)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth(),
                shape = SquareCorner,
                color = DesignColors.Surface,
                border = BorderStroke(1.dp, DesignColors.Divider),
                shadowElevation = 14.dp,
            ) {
                Column {
                    val headerTitle = when (step) {
                        DonationStep.Amount -> stringResource(Res.string.donation_methods_title)
                        DonationStep.Qris -> stringResource(Res.string.donation_qris_payment_title)
                        DonationStep.ThankYou -> stringResource(Res.string.donation_thanks_title)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(barColor)
                            .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = headerTitle,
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
                        when (step) {
                            DonationStep.Amount -> {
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
                                    value = amountText,
                                    onValueChange = { input ->
                                        amountText = input.filter { it in '0'..'9' }
                                        amountError = null
                                    },
                                    singleLine = true,
                                    label = { Text(stringResource(Res.string.donation_amount_label), fontSize = 12.sp) },
                                    placeholder = { Text("25000", fontSize = 13.sp, color = DesignColors.InkFaint) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = SquareCorner,
                                )

                                val quickAmounts = listOf(
                                    stringResource(Res.string.donation_quick_amount_k, 10) to "10000",
                                    stringResource(Res.string.donation_quick_amount_k, 25) to "25000",
                                    stringResource(Res.string.donation_quick_amount_k, 50) to "50000",
                                    stringResource(Res.string.donation_quick_amount_k, 100) to "100000",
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
                                                .clickable {
                                                    amountText = raw
                                                    amountError = null
                                                }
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

                                if (amountError != null) {
                                    Text(
                                        text = amountError.orEmpty(),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        color = Color(0xFFFF6E6E),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(SquareCorner)
                                            .background(Color(0x33FF1744))
                                            .border(1.dp, Color(0x66FF1744), SquareCorner)
                                            .padding(10.dp),
                                    )
                                }

                                Spacer(Modifier.height(2.dp))

                                Button(
                                    onClick = { proceedToQrisPage() },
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
                                        imageVector = Icons.Default.Favorite,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(Res.string.donation_action_donate),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }

                            DonationStep.Qris -> {
                                val cleanDigits = amountText.filter { it in '0'..'9' }
                                val formattedNominal = formatRupiahDigits(cleanDigits)

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(SquareCorner)
                                        .background(Color.White)
                                        .border(1.dp, DesignColors.Divider, SquareCorner)
                                        .padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (formattedNominal.isNotEmpty()) {
                                        Text(
                                            text = "QRIS · Rp $formattedNominal",
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF1A1A1A),
                                        )
                                    }

                                    Image(
                                        bitmap = qrisBitmap,
                                        contentDescription = stringResource(Res.string.donation_qris_payment_title),
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 320.dp),
                                    )

                                    if (downloadQrisAction != null) {
                                        OutlinedButton(
                                            onClick = { downloadQrisAction() },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(40.dp),
                                            shape = SquareCorner,
                                            border = BorderStroke(1.dp, DesignColors.Accent),
                                        ) {
                                            Icon(
                                                imageVector = if (qrisDownloaded) Icons.Outlined.Check else Icons.Outlined.Download,
                                                contentDescription = stringResource(Res.string.donation_qris_download),
                                                tint = DesignColors.Accent,
                                                modifier = Modifier.size(17.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(
                                                    if (qrisDownloaded) Res.string.donation_qris_saved
                                                    else Res.string.donation_qris_download
                                                ),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = DesignColors.Accent,
                                            )
                                        }
                                    }

                                    Text(
                                        text = stringResource(Res.string.donation_qris_hint),
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        textAlign = TextAlign.Center,
                                        color = Color(0xFF444444),
                                    )
                                }

                                if (formattedNominal.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(SquareCorner)
                                            .background(DesignColors.SurfaceElevated)
                                            .border(1.dp, DesignColors.Divider, SquareCorner)
                                            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(Res.string.donation_amount_label),
                                                fontSize = 11.sp,
                                                color = DesignColors.InkSecondary,
                                            )
                                            Text(
                                                text = formattedNominal,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = DesignColors.InkStrong,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(cleanDigits))
                                                amountCopied = true
                                                copyTick++
                                            },
                                            modifier = Modifier.height(34.dp),
                                            shape = SquareCorner,
                                            contentPadding = PaddingValues(horizontal = 10.dp),
                                            border = BorderStroke(1.dp, DesignColors.Accent),
                                        ) {
                                            Icon(
                                                imageVector = if (amountCopied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                                contentDescription = stringResource(Res.string.donation_copy),
                                                tint = DesignColors.Accent,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = stringResource(
                                                    if (amountCopied) Res.string.donation_copied
                                                    else Res.string.donation_copy
                                                ),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = DesignColors.Accent,
                                            )
                                        }
                                    }
                                }

                                OutlinedButton(
                                    onClick = { step = DonationStep.Amount },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp),
                                    shape = SquareCorner,
                                    border = BorderStroke(1.dp, DesignColors.Divider),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DesignColors.Ink),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(Res.string.donation_qris_change_amount),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }

                                Button(
                                    onClick = { markDonationComplete() },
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
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(Res.string.donation_already_donated),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }

                            DonationStep.ThankYou -> {
                                val displayName = stringResource(Res.string.donation_default_donor)
                                val cleanDigits = amountText.filter { it in '0'..'9' }
                                val formattedAmount = formatRupiahDigits(cleanDigits)

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(SquareCorner)
                                            .background(DesignColors.Accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Favorite,
                                            contentDescription = null,
                                            tint = DesignColors.Accent,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                    Text(
                                        text = stringResource(Res.string.donation_thanks_heading, displayName),
                                        fontSize = 17.sp,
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
                                        fontSize = 13.5.sp,
                                        lineHeight = 20.sp,
                                        textAlign = TextAlign.Center,
                                        color = DesignColors.InkSecondary,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Button(
                                        onClick = onDismiss,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp),
                                        shape = SquareCorner,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = DesignColors.Accent,
                                            contentColor = DesignColors.OnAccent,
                                        ),
                                    ) {
                                        Text(
                                            text = stringResource(Res.string.donation_close),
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
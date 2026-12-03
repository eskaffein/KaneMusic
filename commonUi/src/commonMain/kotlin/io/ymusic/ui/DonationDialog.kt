package io.ymusic.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.ymusic.settings.AppSettings
import io.ymusic.settings.SettingsStore
import io.ymusic.settings.anonymousDeviceId
import io.ymusic.settings.put
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.donation_action_donate
import io.ymusic.ui.resources.donation_amount_label
import io.ymusic.ui.resources.donation_close
import io.ymusic.ui.resources.donation_default_donor
import io.ymusic.ui.resources.donation_error_device_not_ready
import io.ymusic.ui.resources.donation_error_invalid_amount
import io.ymusic.ui.resources.donation_error_qris_connection
import io.ymusic.ui.resources.donation_error_rate_limit_wait
import io.ymusic.ui.resources.donation_methods_title
import io.ymusic.ui.resources.donation_popup_subtext
import io.ymusic.ui.resources.donation_popup_title
import io.ymusic.ui.resources.donation_qris_change_amount
import io.ymusic.ui.resources.donation_qris_expired
import io.ymusic.ui.resources.donation_qris_expires_at
import io.ymusic.ui.resources.donation_qris_hint
import io.ymusic.ui.resources.donation_qris_load_failed
import io.ymusic.ui.resources.donation_qris_payment_title
import io.ymusic.ui.resources.donation_qris_preparing
import io.ymusic.ui.resources.donation_qris_regenerate
import io.ymusic.ui.resources.donation_qris_retry
import io.ymusic.ui.resources.donation_qris_waiting_payment
import io.ymusic.ui.resources.donation_quick_amount_k
import io.ymusic.ui.resources.donation_qris_download
import io.ymusic.ui.resources.donation_qris_saved
import io.ymusic.ui.resources.donation_thanks_body_amount
import io.ymusic.ui.resources.donation_thanks_body_plain
import io.ymusic.ui.resources.donation_thanks_heading
import io.ymusic.ui.resources.donation_thanks_title
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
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
 * - Halaman "Nominal Donasi": khusus input & pilihan nominal + tombol "Donasi".
 * - Halaman "Pembayaran QRIS": membuat & menampilkan QRIS dinamis hanya setelah tombol "Donasi" ditekan,
 *   lengkap dengan Download QRIS, keterangan e-wallet/m-Banking, dan polling otomatis ke ucapan terima kasih.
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

    val deviceId by produceState("", settings) {
        value = settings?.anonymousDeviceId().orEmpty()
    }

    var step by remember { mutableStateOf(DonationStep.Amount) }
    var amountText by remember { mutableStateOf("25000") }
    var amountError by remember { mutableStateOf<String?>(null) }
    var qrisDownloaded by remember { mutableStateOf(false) }

    var isGeneratingQris by remember { mutableStateOf(false) }
    var activeQris by remember { mutableStateOf<DynamicQrisTransaction?>(null) }
    var qrisError by remember { mutableStateOf<String?>(null) }
    var generateJob by remember { mutableStateOf<Job?>(null) }

    val downloadQrisAction = rememberDownloadQrisAction(
        dynamicQrString = activeQris?.takeIf { it.status.equals("pending", ignoreCase = true) }?.qrString
    )

    fun markDonationComplete() {
        scope.launch {
            settings?.put(AppSettings.hasDonated, true)
            settings?.put(AppSettings.donationCompleted, true)
        }
        onAlreadyDonated()
        step = DonationStep.ThankYou
    }

    fun requestDynamicQris(targetAmount: Int) {
        val resolvedDeviceId = deviceId.trim()
        if (resolvedDeviceId.isEmpty()) {
            scope.launch {
                qrisError = getString(Res.string.donation_error_device_not_ready)
            }
            return
        }

        generateJob?.cancel()
        generateJob = scope.launch {
            isGeneratingQris = true
            qrisError = null
            try {
                val tx = DonationApi.createQris(
                    deviceId = resolvedDeviceId,
                    amount = targetAmount,
                )
                activeQris = tx
                if (tx.status.equals("paid", ignoreCase = true)) {
                    markDonationComplete()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: DonationApiException) {
                qrisError = if (e.statusCode == 429 && e.retryAfterSeconds != null) {
                    getString(Res.string.donation_error_rate_limit_wait, e.message, e.retryAfterSeconds)
                } else {
                    e.message
                }
            } catch (_: Throwable) {
                qrisError = getString(Res.string.donation_error_qris_connection)
            } finally {
                isGeneratingQris = false
            }
        }
    }

    fun proceedToQrisPage() {
        val parsedAmount = amountText.filter { it.isDigit() }.toIntOrNull()
        if (parsedAmount == null || parsedAmount !in 1_000..1_000_000) {
            scope.launch {
                amountError = getString(Res.string.donation_error_invalid_amount)
            }
            return
        }
        amountError = null
        qrisDownloaded = false
        step = DonationStep.Qris

        // Gunakan ulang QRIS aktif jika nominal sama & masih pending agar tidak spam API
        val existing = activeQris
        if (existing != null &&
            existing.amount == parsedAmount &&
            existing.status.equals("pending", ignoreCase = true)
        ) {
            qrisError = null
            return
        }

        activeQris = null
        requestDynamicQris(parsedAmount)
    }

    // Polling setiap 4 detik hanya saat berada di halaman QRIS dan status masih "pending"
    val pollingTxId = activeQris
        ?.takeIf { step == DonationStep.Qris && it.status.equals("pending", ignoreCase = true) }
        ?.id
    LaunchedEffect(pollingTxId) {
        val txId = pollingTxId ?: return@LaunchedEffect
        while (isActive) {
            delay(4_000L)
            val result = runCatching { DonationApi.checkQrisStatus(txId) }.getOrNull() ?: continue
            when (result.status.lowercase()) {
                "paid" -> {
                    activeQris = activeQris?.copy(status = "paid")
                    markDonationComplete()
                    break
                }
                "expired", "failed", "cancelled" -> {
                    activeQris = activeQris?.copy(status = "expired")
                    break
                }
            }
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
                                        amountText = input.filter { it.isDigit() }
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
                                val dynamicTx = activeQris
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(SquareCorner)
                                        .background(Color.White)
                                        .border(1.dp, DesignColors.Divider, SquareCorner)
                                        .padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (dynamicTx != null) {
                                        val formattedNominal = formatRupiahDigits(dynamicTx.amount.toString())
                                        Text(
                                            text = "QRIS · Rp $formattedNominal",
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF1A1A1A),
                                        )

                                        if (dynamicTx.status.equals("expired", ignoreCase = true)) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(SquareCorner)
                                                    .background(Color(0xFFFFEBEE))
                                                    .border(1.dp, Color(0xFFEF5350), SquareCorner)
                                                    .padding(12.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Text(
                                                        text = stringResource(Res.string.donation_qris_expired),
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Color(0xFFC62828),
                                                        textAlign = TextAlign.Center,
                                                    )
                                                    OutlinedButton(
                                                        onClick = { requestDynamicQris(dynamicTx.amount) },
                                                        shape = SquareCorner,
                                                        border = BorderStroke(1.dp, Color(0xFFC62828)),
                                                        colors = ButtonDefaults.outlinedButtonColors(
                                                            contentColor = Color(0xFFC62828),
                                                        ),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.Refresh,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(stringResource(Res.string.donation_qris_regenerate), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        } else {
                                            DynamicQrisCode(
                                                qrString = dynamicTx.qrString,
                                                modifier = Modifier
                                                    .size(220.dp)
                                                    .padding(4.dp),
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(13.dp),
                                                    strokeWidth = 2.dp,
                                                    color = DesignColors.Accent,
                                                )
                                                Text(
                                                    text = stringResource(Res.string.donation_qris_waiting_payment),
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Color(0xFF2E7D32),
                                                )
                                            }
                                            if (dynamicTx.expiresAtIso.isNotBlank()) {
                                                Text(
                                                    text = stringResource(Res.string.donation_qris_expires_at, dynamicTx.expiresAtIso),
                                                    fontSize = 11.sp,
                                                    textAlign = TextAlign.Center,
                                                    color = Color(0xFF555555),
                                                )
                                            }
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
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.sp,
                                                textAlign = TextAlign.Center,
                                                color = Color(0xFF444444),
                                            )
                                        }
                                    } else if (isGeneratingQris) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(210.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(28.dp),
                                                    strokeWidth = 2.5.dp,
                                                    color = DesignColors.Accent,
                                                )
                                                Text(
                                                    text = stringResource(Res.string.donation_qris_preparing),
                                                    fontSize = 12.5.sp,
                                                    color = Color(0xFF444444),
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 18.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Text(
                                                    text = qrisError ?: stringResource(Res.string.donation_qris_load_failed),
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 18.sp,
                                                    textAlign = TextAlign.Center,
                                                    color = Color(0xFFC62828),
                                                )
                                                OutlinedButton(
                                                    onClick = {
                                                        val amt = amountText.filter { it.isDigit() }.toIntOrNull() ?: 25000
                                                        requestDynamicQris(amt)
                                                    },
                                                    shape = SquareCorner,
                                                    border = BorderStroke(1.dp, DesignColors.Accent),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        contentColor = DesignColors.Accent,
                                                    ),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Refresh,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(Res.string.donation_qris_retry), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        qrisError = null
                                        step = DonationStep.Amount
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp),
                                    shape = SquareCorner,
                                    border = BorderStroke(1.dp, DesignColors.Outline),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = DesignColors.Ink,
                                    ),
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
                            }

                            DonationStep.ThankYou -> {
                                val displayName = stringResource(Res.string.donation_default_donor)
                                val cleanDigits = (activeQris?.amount?.toString() ?: amountText).filter { it.isDigit() }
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
package io.ymusic.ui

import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.donation_error_create_http
import io.ymusic.ui.resources.donation_error_empty_response
import io.ymusic.ui.resources.donation_error_incomplete_data
import io.ymusic.ui.resources.donation_error_rate_limit
import io.ymusic.ui.resources.donation_error_status_empty
import io.ymusic.ui.resources.donation_error_status_http
import kmpcommon.io.buffer
import org.jetbrains.compose.resources.getString
import kmphttp.KmpHttpClient
import kmphttp.MediaTypeX.toMediaType
import kmphttp.RequestBodyX.toRequestBody
import kmphttp.RequestBuilder
import kmphttp.asyncSource
import kmphttp.create
import kmphttp.json.JsonReader
import kmphttp.json.JsonWriter
import kmphttp.toHttpUrlOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.use
import projectcommon.json.boolOrNull
import projectcommon.json.intOrNull
import projectcommon.json.objectOrNull
import projectcommon.json.stringOrNull
import kotlin.time.Duration.Companion.seconds

/** Ganti dengan URL Cloudflare Worker Anda setelah deploy worker.js */
internal const val DONATION_API_BASE_URL = "https://donasi-kane.eskawidodo-id.workers.dev"
internal data class DynamicQrisTransaction(
    val id: String,
    val amount: Int,
    val status: String,
    val qrString: String,
    val qrUrl: String,
    val expiresAtIso: String,
)

internal data class DynamicQrisPollResult(
    val id: String,
    val status: String,
    val paidAt: String?,
)

internal class DonationApiException(
    val statusCode: Int,
    override val message: String,
    val retryAfterSeconds: Int? = null,
) : Exception(message)

internal object DonationApi {
    private val client: KmpHttpClient by lazy {
        KmpHttpClient.create {
            defaultExecuteTimeout = 15.seconds
        }
    }

    private fun baseUrlBuilder() =
        DONATION_API_BASE_URL.trimEnd('/').toHttpUrlOrNull()?.newBuilder()
            ?: error("DONATION_API_BASE_URL tidak valid: $DONATION_API_BASE_URL")

    suspend fun createQris(
        deviceId: String,
        amount: Int,
        donorName: String = "",
    ): DynamicQrisTransaction = withContext(Dispatchers.IO) {
        val writer = JsonWriter.Sync()
        with(writer) {
            beginObject()
            name("device_id").value(deviceId)
            name("amount").value(amount)
            if (donorName.isNotBlank()) {
                name("donor_name").value(donorName.trim())
            }
            endObject()
        }
        val payload = writer.buffer.readUtf8()
        val url = baseUrlBuilder()
            .addPathSegment("donation")
            .addPathSegment("qris")
            .build()

        val request = RequestBuilder()
            .url(url)
            .header("Accept", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.execute(request).use { response ->
            val obj = runCatching {
                JsonReader(response.body.asyncSource().buffer()).readObject()
            }.getOrNull()

            if (!response.isSuccessful) {
                val errMsg = obj?.stringOrNull("error")
                    ?: obj?.stringOrNull("message")
                    ?: if (response.code == 429) {
                        getString(Res.string.donation_error_rate_limit)
                    } else {
                        getString(Res.string.donation_error_create_http, response.code)
                    }
                val retryAfter = response.header("Retry-After")?.toIntOrNull()
                    ?: obj?.intOrNull("retry_after")
                throw DonationApiException(response.code, errMsg, retryAfter)
            }

            val data = obj?.objectOrNull("data") ?: obj
                ?: throw DonationApiException(502, getString(Res.string.donation_error_empty_response))

            val id = data.stringOrNull("id").orEmpty()
            val qrString = data.stringOrNull("qr_string")
                ?: data.stringOrNull("qris_string")
                ?: ""
            if (id.isBlank() || qrString.isBlank()) {
                throw DonationApiException(502, getString(Res.string.donation_error_incomplete_data))
            }

            DynamicQrisTransaction(
                id = id,
                amount = data.intOrNull("amount") ?: amount,
                status = data.stringOrNull("status") ?: "pending",
                qrString = qrString,
                qrUrl = data.stringOrNull("qr_url").orEmpty(),
                expiresAtIso = data.stringOrNull("expires_at_iso")
                    ?: data.stringOrNull("expires_at")
                    ?: "",
            )
        }
    }

    suspend fun checkQrisStatus(transactionId: String): DynamicQrisPollResult = withContext(Dispatchers.IO) {
        val url = baseUrlBuilder()
            .addPathSegment("donation")
            .addPathSegment("qris")
            .addPathSegment(transactionId)
            .build()

        val request = RequestBuilder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        client.execute(request).use { response ->
            val obj = runCatching {
                JsonReader(response.body.asyncSource().buffer()).readObject()
            }.getOrNull()

            if (!response.isSuccessful) {
                val errMsg = obj?.stringOrNull("error")
                    ?: getString(Res.string.donation_error_status_http, response.code)
                val retryAfter = response.header("Retry-After")?.toIntOrNull()
                throw DonationApiException(response.code, errMsg, retryAfter)
            }

            val data = obj?.objectOrNull("data") ?: obj
                ?: throw DonationApiException(502, getString(Res.string.donation_error_status_empty))

            DynamicQrisPollResult(
                id = data.stringOrNull("id") ?: transactionId,
                status = data.stringOrNull("status") ?: "pending",
                paidAt = data.stringOrNull("paid_at"),
            )
        }
    }

    suspend fun checkDeviceHasDonated(deviceId: String): Boolean = withContext(Dispatchers.IO) {
        if (deviceId.isBlank()) return@withContext false
        val url = baseUrlBuilder()
            .addPathSegment("donation")
            .addPathSegment("status")
            .addPathSegment(deviceId)
            .build()

        val request = RequestBuilder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        client.execute(request).use { response ->
            if (!response.isSuccessful) return@use false
            val obj = runCatching {
                JsonReader(response.body.asyncSource().buffer()).readObject()
            }.getOrNull()
            obj?.boolOrNull("has_donated") == true
        }
    }
}
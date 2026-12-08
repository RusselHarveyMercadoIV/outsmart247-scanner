package com.outsmart247.scanner.data.remote

import com.outsmart247.scanner.domain.SettleItem
import com.outsmart247.scanner.domain.SettleLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Connection details for the Apps Script web app. */
data class Endpoint(val url: String, val key: String) {
    val isConfigured get() = url.isNotBlank() && key.isNotBlank()
}

/** The backend answered with ok=false. [code] is e.g. UNAUTHORIZED, BAD_REQUEST, BARCODE_IN_USE. */
class ApiException(val code: String, message: String, val body: JsonObject? = null) : Exception(message) {
    /** Errors that will never succeed on retry (a wrong key is fixable in Settings, so it isn't one; as opposed to BUSY / network trouble). */
    val isPermanent get() = code in setOf("BAD_REQUEST", "NOT_FOUND", "UNKNOWN_ACTION", "BARCODE_IN_USE")
}

@Serializable
data class ProductDto(
    val category: String,
    val row: Int,
    val product: String,
    val brand: String = "",
    val size: String = "",
    val qty: Double? = null,
    val price: Double? = null,
    val notes: String = "",
    val barcodes: List<String> = emptyList(),
)

@Serializable
data class ProductsResult(val categories: List<String> = emptyList(), val products: List<ProductDto> = emptyList())

@Serializable
data class PingResult(val sheetTitle: String = "", val timeZone: String = "")

@Serializable
data class SaleItem(
    val product: String, val brand: String, val size: String, val qty: Double, val price: Double,
    val category: String = "", val row: Int = 0,
)

@Serializable
data class SaleRequest(
    val saleId: String,
    val date: String, // yyyy-MM-dd (store's local date)
    val time: String, // HH:mm:ss
    val cash: Double?,
    val items: List<SaleItem>,
)

/** A sale paid on the GCash terminal. [charged] is the total plus the convenience fee. */
@Serializable
data class TerminalSaleRequest(
    val saleId: String,
    val date: String,
    val time: String,
    val items: List<SaleItem>,
    val charged: Double,
    val refNo: String = "",
)

@Serializable
data class SettlementResult(val balance: Double, val other: Double = 0.0, val items: List<SettleItem> = emptyList())

@Serializable
data class SettlementRequest(val settlementId: String, val date: String, val lines: List<SettleLine>)

@Serializable
data class GcashRequest(
    val txnId: String,
    val date: String,
    val time: String,
    val type: String,
    val amount: Double,
    val fee: Double,
    val feePaid: String,
    val refNo: String = "",
    val customerNo: String = "",
    val notes: String = "",
)

/** Prepaid load sent from the GCash holder's account. [charge] is the store's, collected in cash; [gcashFee] is 0 or 1. */
@Serializable
data class LoadRequest(
    val loadId: String,
    val date: String,
    val time: String,
    val amount: Double,
    val charge: Double,
    val gcashFee: Double,
    val customerNo: String = "",
    val notes: String = "",
)

@Serializable
data class LinkBarcodeRequest(
    val category: String,
    val row: Int,
    val product: String,
    val brand: String,
    val size: String,
    val barcode: String,
    val force: Boolean = false,
)

@Serializable
data class WriteResult(val duplicate: Boolean = false, val row: Int = 0)

class SheetApi(private val client: OkHttpClient = defaultClient()) {

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    suspend fun ping(ep: Endpoint): PingResult = call(ep, "ping", null, PingResult.serializer())

    suspend fun products(ep: Endpoint): ProductsResult = call(ep, "products", null, ProductsResult.serializer())

    suspend fun recordSale(ep: Endpoint, req: SaleRequest): WriteResult =
        call(ep, "recordSale", json.encodeToJsonElement(req).jsonObject, WriteResult.serializer())

    suspend fun recordGcash(ep: Endpoint, req: GcashRequest): WriteResult =
        call(ep, "recordGcash", json.encodeToJsonElement(req).jsonObject, WriteResult.serializer())

    suspend fun settlement(ep: Endpoint): SettlementResult = call(ep, "settlement", null, SettlementResult.serializer())

    suspend fun recordSettlement(ep: Endpoint, req: SettlementRequest): WriteResult =
        call(ep, "recordSettlement", json.encodeToJsonElement(req).jsonObject, WriteResult.serializer())

    /** Sends a raw outbox payload (already-encoded request JSON) for [action]. */
    suspend fun send(ep: Endpoint, action: String, payload: JsonObject): WriteResult =
        call(ep, action, payload, WriteResult.serializer())

    private suspend fun <T> call(ep: Endpoint, action: String, params: JsonObject?, serializer: KSerializer<T>): T =
        withContext(Dispatchers.IO) {
            if (!ep.isConfigured) throw ApiException("NOT_CONFIGURED", "Set the web app URL and API key in Settings.")
            val body = buildJsonObject {
                params?.forEach { (k, v) -> put(k, v) }
                put("action", action)
                put("key", ep.key)
            }
            // text/plain keeps Apps Script from rejecting the request; the body is still JSON.
            val request = Request.Builder()
                .url(ep.url.trim())
                .post(body.toString().toRequestBody("text/plain; charset=utf-8".toMediaType()))
                .build()
            val text = client.newCall(request).execute().use { resp ->
                val s = resp.body?.string().orEmpty()
                when (resp.code) {
                    401, 403 -> throw ApiException(
                        "ACCESS_DENIED",
                        "Google refused the connection (HTTP ${resp.code}). In Apps Script: Deploy → Manage deployments → " +
                            "edit → Who has access: Anyone → Version: New version → Deploy.",
                    )
                    404 -> throw ApiException("NOT_FOUND_URL", "Web app URL not found (HTTP 404). It must end in /exec.")
                }
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                s
            }
            val obj = try {
                json.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                // Apps Script returns an HTML page when the URL is wrong or the deployment isn't public.
                throw ApiException("BAD_RESPONSE", "The web app didn't return JSON. Check the URL and that access is set to \"Anyone\".")
            }
            if ((obj["ok"] as? JsonPrimitive)?.booleanOrNull != true) {
                val code = (obj["error"] as? JsonPrimitive)?.contentOrNull ?: "SERVER_ERROR"
                val msg = (obj["message"] as? JsonPrimitive)?.contentOrNull ?: code
                throw ApiException(code, msg, obj)
            }
            json.decodeFromJsonElement(serializer, obj)
        }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS) // reading every category tab can take a while
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true) // Apps Script answers via a 302 to googleusercontent.com
            .followSslRedirects(true)
            .build()
    }
}

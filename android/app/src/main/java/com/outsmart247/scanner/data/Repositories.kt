package com.outsmart247.scanner.data

import com.outsmart247.scanner.data.local.AppDatabase
import com.outsmart247.scanner.data.local.BarcodeEntity
import com.outsmart247.scanner.data.local.OutboxEntity
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.data.remote.ApiException
import com.outsmart247.scanner.data.remote.GcashRequest
import com.outsmart247.scanner.data.remote.LinkBarcodeRequest
import com.outsmart247.scanner.data.remote.LinkBarcodeResult
import com.outsmart247.scanner.data.remote.ProductDto
import com.outsmart247.scanner.data.remote.SaleRequest
import com.outsmart247.scanner.data.remote.SettlementRequest
import com.outsmart247.scanner.data.remote.SettlementResult
import com.outsmart247.scanner.data.remote.SheetApi
import com.outsmart247.scanner.data.remote.TerminalSaleRequest
import com.outsmart247.scanner.data.settings.SettingsStore
import com.outsmart247.scanner.domain.Cart
import com.outsmart247.scanner.domain.PriceChange
import com.outsmart247.scanner.domain.barcodeVariants
import com.outsmart247.scanner.domain.normalizeBarcode
import com.outsmart247.scanner.domain.searchKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

fun ProductDto.toEntity(): ProductEntity {
    val id = "$category#$row"
    return ProductEntity(
        id = id, category = category, row = row, product = product, brand = brand, size = size,
        qty = qty, price = price, notes = notes,
        barcodes = barcodes.joinToString(", "),
        searchKey = searchKey("$product $brand $size $category"),
    )
}

class ProductRepository(
    private val api: SheetApi,
    private val db: AppDatabase,
    private val settings: SettingsStore,
) {
    private val dao = db.products()
    /** Keeps a download that started before a link from overwriting it with older data. */
    private val cacheLock = Mutex()

    val count: Flow<Int> = dao.count()

    /** Downloads every product from the sheet and replaces the local cache. Returns the product count. */
    suspend fun sync(): Int = cacheLock.withLock {
        val result = api.products(settings.current().endpoint)
        val entities = result.products.map { it.toEntity() }
        val barcodes = result.products.flatMap { p ->
            p.barcodes.map(::normalizeBarcode).filter { it.isNotEmpty() }.map { BarcodeEntity(it, "${p.category}#${p.row}") }
        }
        dao.replaceAll(entities, barcodes)
        settings.setLastSynced(System.currentTimeMillis())
        entities.size
    }

    /** All products with this barcode (usually one; several when e.g. pack and per-piece share it). */
    suspend fun findByBarcode(raw: String): List<ProductEntity> =
        barcodeVariants(raw).firstNotNullOfOrNull { code -> dao.byBarcode(code).takeIf { it.isNotEmpty() } }.orEmpty()

    fun search(query: String): Flow<List<ProductEntity>> = dao.search(searchKey(query))

    /**
     * Links [rawBarcode] to [product] in the sheet, then updates the local cache.
     * Throws [ApiException] with code BARCODE_IN_USE when another product has it (unless [force]).
     */
    suspend fun linkBarcode(product: ProductEntity, rawBarcode: String, force: Boolean = false): LinkBarcodeResult = cacheLock.withLock {
        val barcode = normalizeBarcode(rawBarcode)
        val result = api.linkBarcode(
            settings.current().endpoint,
            LinkBarcodeRequest(product.category, product.row, product.product, product.brand, product.size, barcode, force),
        )
        // If the row moved in the sheet, our cached row may now be another product; the caller re-syncs instead.
        if (result.row == product.row) {
            dao.insertBarcodes(listOf(BarcodeEntity(barcode, product.id)))
            dao.setBarcodesText(product.id, result.barcodes.joinToString(", "))
        }
        result
    }

    /** Lines whose sheet price is no longer the one in [cart]. Services and items without a sheet price never change. */
    suspend fun priceChanges(cart: Cart): List<PriceChange> = cart.lines.mapNotNull { l ->
        val prices = dao.prices(l.product, l.brand, l.size)
        if (prices.isEmpty() || l.price in prices) null else PriceChange(l, prices.first())
    }

    suspend fun byId(id: String): ProductEntity? = dao.byId(id)

    /** The products listed in a BARCODE_IN_USE error. */
    fun conflictsIn(e: ApiException): List<ProductEntity> =
        e.body?.get("conflicts")?.let { api.json.decodeFromJsonElement<List<ProductDto>>(it) }.orEmpty().map { it.toEntity() }
}

/**
 * Sales and GCash writes are saved locally first, then sent. If the phone is offline they stay queued and
 * are retried; the backend ignores IDs it has already written, so retries never create duplicate rows.
 */
class OutboxRepository(
    private val api: SheetApi,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    /** called after something is queued, to trigger an upload */
    private val onEnqueued: () -> Unit = {},
) {
    private val dao = db.outbox()
    private val flushLock = Mutex()

    val pendingCount: Flow<Int> = dao.pendingCount()
    val failed: Flow<List<OutboxEntity>> = dao.failed()
    val all: Flow<List<OutboxEntity>> = dao.all()

    suspend fun retryAll() {
        dao.retryAll()
        onEnqueued()
    }

    suspend fun delete(id: String) = dao.delete(id)

    suspend fun enqueueSale(req: SaleRequest) {
        dao.insert(OutboxEntity(req.saleId, "recordSale", api.json.encodeToString(req), System.currentTimeMillis()))
        onEnqueued()
    }

    suspend fun enqueueTerminalSale(req: TerminalSaleRequest) {
        dao.insert(OutboxEntity(req.saleId, "recordTerminalSale", api.json.encodeToString(req), System.currentTimeMillis()))
        onEnqueued()
    }

    suspend fun enqueueGcash(req: GcashRequest) {
        dao.insert(OutboxEntity(req.txnId, "recordGcash", api.json.encodeToString(req), System.currentTimeMillis()))
        onEnqueued()
    }

    data class FlushResult(val sent: Int, val remaining: Int, val error: String?)

    /** Sends queued writes oldest-first. Stops at the first temporary failure (e.g. no internet). */
    suspend fun flush(): FlushResult = flushLock.withLock {
        val endpoint = settings.current().endpoint
        val items = dao.pending()
        var sent = 0
        var skipped = 0
        for (item in items) {
            try {
                api.send(endpoint, item.action, api.json.parseToJsonElement(item.payload).jsonObject)
                dao.delete(item.id)
                sent++
            } catch (e: ApiException) {
                dao.markError(item.id, "${e.code}: ${e.message}", failed = e.isPermanent)
                if (e.code == "SERVER_ERROR") { skipped++; continue } // one bad entry mustn't block the rest
                if (!e.isPermanent) return FlushResult(sent, items.size - sent, e.message)
            } catch (e: Exception) {
                dao.markError(item.id, e.message ?: e.javaClass.simpleName, failed = false)
                return FlushResult(sent, items.size - sent, e.message ?: "Network error")
            }
        }
        FlushResult(sent, skipped, null)
    }
}

/** What the GCash holder and the store owe each other. Always read live from the sheet. */
class SettlementRepository(private val api: SheetApi, private val settings: SettingsStore, private val outbox: OutboxRepository) {
    /** Uploads waiting entries first so they are included. */
    suspend fun load(): SettlementResult {
        outbox.flush()
        return api.settlement(settings.current().endpoint)
    }

    suspend fun record(req: SettlementRequest) = api.recordSettlement(settings.current().endpoint, req)
}

package com.outsmart247.scanner.data

import com.outsmart247.scanner.data.local.AppDatabase
import com.outsmart247.scanner.data.local.BarcodeEntity
import com.outsmart247.scanner.data.local.OutboxEntity
import com.outsmart247.scanner.data.local.ProductEntity
import com.outsmart247.scanner.data.remote.ApiException
import com.outsmart247.scanner.data.remote.GcashRequest
import com.outsmart247.scanner.data.remote.LinkBarcodeRequest
import com.outsmart247.scanner.data.remote.LoadRequest
import com.outsmart247.scanner.data.remote.ProductDto
import com.outsmart247.scanner.data.remote.SaleItem
import com.outsmart247.scanner.data.remote.SaleRequest
import com.outsmart247.scanner.data.remote.SettlementRequest
import com.outsmart247.scanner.data.remote.SettlementResult
import com.outsmart247.scanner.data.remote.SheetApi
import com.outsmart247.scanner.data.remote.TerminalSaleRequest
import com.outsmart247.scanner.data.settings.SettingsStore
import androidx.room.withTransaction
import com.outsmart247.scanner.domain.Cart
import com.outsmart247.scanner.domain.Ids
import com.outsmart247.scanner.domain.PriceChange
import com.outsmart247.scanner.domain.barcodeVariants
import com.outsmart247.scanner.domain.normalizeBarcode
import com.outsmart247.scanner.domain.searchKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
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

/** [products] with barcodes the sheet doesn't have yet. Each goes to the same row the backend would choose. */
fun withLinks(products: List<ProductDto>, links: List<LinkBarcodeRequest>): List<ProductDto> {
    val out = products.toMutableList()
    for (l in links) {
        fun same(p: ProductDto) = p.category == l.category && p.product == l.product && p.brand == l.brand && p.size == l.size
        val i = out.indexOfFirst { same(it) && it.row == l.row }.takeIf { it >= 0 } ?: out.indexOfFirst(::same)
        if (i >= 0 && l.barcode !in out[i].barcodes) out[i] = out[i].copy(barcodes = out[i].barcodes + l.barcode)
    }
    return out
}

class ProductRepository(
    private val api: SheetApi,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    /** called after a link is queued, to trigger an upload */
    private val onEnqueued: () -> Unit,
) {
    private val dao = db.products()
    /** One download at a time, so an older one never replaces a newer one. */
    private val syncLock = Mutex()
    /** Held only for moments, never during a download, so linking doesn't wait for one. */
    private val cacheLock = Mutex()
    /** Links made since the app started, by outbox ID. */
    private val made = mutableListOf<Pair<String, LinkBarcodeRequest>>()

    val count: Flow<Int> = dao.count()

    /** Downloads every product from the sheet and replaces the local cache. Returns the product count. */
    suspend fun sync(): Int = syncLock.withLock {
        val (before, madeBefore) = cacheLock.withLock { queuedLinks() to made.size }
        val result = api.products(settings.current().endpoint)
        cacheLock.withLock {
            // The download may be older than links made or uploaded while it ran, so they're put back, except rejected ones.
            val rejected = db.outbox().links().filter { it.failed }.map { it.id }.toSet()
            val links = (before + made.drop(madeBefore) + queuedLinks()).filter { it.first !in rejected }.map { it.second }
            val products = withLinks(result.products, links)
            dao.replaceAll(
                products.map { it.toEntity() },
                products.flatMap { p ->
                    p.barcodes.map(::normalizeBarcode).filter { it.isNotEmpty() }.map { BarcodeEntity(it, "${p.category}#${p.row}") }
                },
            )
            settings.setLastSynced(System.currentTimeMillis())
            products.size
        }
    }

    private suspend fun queuedLinks(): List<Pair<String, LinkBarcodeRequest>> =
        db.outbox().links().filterNot { it.failed }.map { it.id to api.json.decodeFromString<LinkBarcodeRequest>(it.payload) }

    /** All products with this barcode (usually one; several when e.g. pack and per-piece share it). */
    suspend fun findByBarcode(raw: String): List<ProductEntity> =
        barcodeVariants(raw).firstNotNullOfOrNull { code -> dao.byBarcode(code).takeIf { it.isNotEmpty() } }.orEmpty()

    fun search(query: String): Flow<List<ProductEntity>> = dao.search(searchKey(query))

    /**
     * Links [rawBarcode] to [product] on this phone and queues it for the sheet. [force] when the cashier was shown
     * the other products that have it; otherwise the sheet rejects a barcode another product already has.
     */
    suspend fun linkBarcode(product: ProductEntity, rawBarcode: String, force: Boolean) {
        val barcode = normalizeBarcode(rawBarcode)
        cacheLock.withLock {
            val now = dao.byId(product.id)?.takeIf { it.product == product.product && it.brand == product.brand && it.size == product.size }
            val req = LinkBarcodeRequest(product.category, product.row, product.product, product.brand, product.size, barcode, force)
            val item = OutboxEntity(Ids.link(), "linkBarcode", api.json.encodeToString(req), System.currentTimeMillis())
            db.withTransaction {
                db.outbox().insert(item)
                // After a sync moved the rows, this ID may be another product; the next sync puts the barcode where it belongs.
                if (now != null) {
                    dao.insertBarcodes(listOf(BarcodeEntity(barcode, now.id)))
                    dao.setBarcodesText(now.id, listOf(now.barcodes, barcode).filter { it.isNotBlank() }.joinToString(", "))
                }
            }
            made += item.id to req
        }
        onEnqueued()
    }

    /** Lines whose sheet price is no longer the one in [cart]. Services and items without a sheet price never change. */
    suspend fun priceChanges(cart: Cart): List<PriceChange> = cart.lines.mapNotNull { l ->
        val prices = dao.prices(l.product, l.brand, l.size)
        if (prices.isEmpty() || l.price in prices) null else PriceChange(l, prices.first())
    }

    suspend fun byId(id: String): ProductEntity? = dao.byId(id)

}

/**
 * Sales, GCash entries and barcode links are saved locally first, then sent. If the phone is offline they stay queued and
 * are retried; the backend ignores IDs it has already written, so retries never create duplicate rows.
 */
class OutboxRepository(
    private val api: SheetApi,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    /** called after something is queued, to trigger an upload */
    private val onEnqueued: () -> Unit = {},
    /** called when the sheet rejected a link or put it on another row, so this phone's copy needs refreshing */
    private val onLinkChanged: () -> Unit = {},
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

    suspend fun enqueueSale(req: SaleRequest) = enqueueWithStock(req.saleId, "recordSale", api.json.encodeToString(req), req.items)

    suspend fun enqueueTerminalSale(req: TerminalSaleRequest) =
        enqueueWithStock(req.saleId, "recordTerminalSale", api.json.encodeToString(req), req.items)

    private suspend fun enqueueWithStock(id: String, action: String, payload: String, items: List<SaleItem>) {
        db.withTransaction {
            val queued = dao.insert(OutboxEntity(id, action, payload, System.currentTimeMillis())) != -1L // not already queued
            if (queued) items.filter { it.category.isNotEmpty() }.forEach {
                db.products().deductStock("${it.category}#${it.row}", it.product, it.brand, it.size, it.qty)
            }
        }
        onEnqueued()
    }

    suspend fun enqueueLoad(req: LoadRequest) {
        dao.insert(OutboxEntity(req.loadId, "recordLoad", api.json.encodeToString(req), System.currentTimeMillis()))
        onEnqueued()
    }

    suspend fun enqueueGcash(req: GcashRequest) {
        dao.insert(OutboxEntity(req.txnId, "recordGcash", api.json.encodeToString(req), System.currentTimeMillis()))
        onEnqueued()
    }

    /** Sends a rejected link again, even though other products have the barcode. */
    suspend fun linkAnyway(item: OutboxEntity) {
        val req = api.json.decodeFromString<LinkBarcodeRequest>(item.payload)
        dao.resend(item.id, api.json.encodeToString(req.copy(force = true)))
        onEnqueued()
        onLinkChanged()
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
                val res = api.send(endpoint, item.action, api.json.parseToJsonElement(item.payload).jsonObject)
                if (item.action == "linkBarcode" && res.row != api.json.decodeFromString<LinkBarcodeRequest>(item.payload).row) onLinkChanged()
                dao.delete(item.id)
                sent++
            } catch (e: ApiException) {
                dao.markError(item.id, "${e.code}: ${e.message}", failed = e.isPermanent)
                if (e.isPermanent && item.action == "linkBarcode") onLinkChanged()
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

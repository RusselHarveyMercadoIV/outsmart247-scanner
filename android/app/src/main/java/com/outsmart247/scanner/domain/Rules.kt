package com.outsmart247.scanner.domain

import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.random.Random

/** Value written to the sheet's Device column for rows created by this app. */
const val DEVICE = "Scanner"

/**
 * IDs in the existing sheet format: prefix + base36(epoch ms, uppercase) + 3 random chars,
 * e.g. `SMWN0C4GWRR2` (sale) or `GMX07HXV6FID` (GCash).
 */
object Ids {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    fun sale(nowMs: Long = System.currentTimeMillis(), random: Random = Random.Default) = make("S", nowMs, random)
    fun gcash(nowMs: Long = System.currentTimeMillis(), random: Random = Random.Default) = make("G", nowMs, random)

    fun settlement(nowMs: Long = System.currentTimeMillis(), random: Random = Random.Default) = make("P", nowMs, random)

    fun load(nowMs: Long = System.currentTimeMillis(), random: Random = Random.Default) = make("L", nowMs, random)
    fun link(nowMs: Long = System.currentTimeMillis(), random: Random = Random.Default) = make("L", nowMs, random)

    private fun make(prefix: String, nowMs: Long, random: Random): String {
        val suffix = (1..3).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        return prefix + nowMs.toString(36).uppercase() + suffix
    }
}

/** Barcode as stored/compared: alphanumerics only, uppercase (matches the backend). */
fun normalizeBarcode(raw: String): String = raw.filter { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' }.uppercase()

/** The barcode to store when linking, or null for things that aren't product barcodes (e.g. QR links). */
fun linkableBarcode(raw: String): String? =
    normalizeBarcode(raw).takeIf { "://" !in raw && it.length in 4..32 }

/**
 * Codes to try when looking up a scan: UPC-A (12 digits) and EAN-13 (13 digits) are the same barcode with or
 * without a leading 0, and the sheet may have either form.
 */
fun barcodeVariants(raw: String): List<String> {
    val code = normalizeBarcode(raw)
    if (code.isEmpty()) return emptyList()
    val out = linkedSetOf(code)
    if (code.all(Char::isDigit)) {
        if (code.length == 12) out += "0$code"
        if (code.length == 13 && code.startsWith("0")) out += code.substring(1)
    }
    return out.toList()
}

/** Search key: lowercase alphanumerics only, so "vcut" matches "V-Cut" (like the sheet's Search tab). */
fun searchKey(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

// ---------------------------------------------------------------------------------------------
// GCash
// ---------------------------------------------------------------------------------------------

enum class GcashType(val label: String) { CASH_IN("Cash-in"), CASH_OUT("Cash-out") }

/** [label] is what the sheet says, [short] what the app's buttons say. */
enum class FeePaid(val label: String, val short: String) {
    CASH_ON_TOP("Cash, on top", "In person"),
    DEDUCTED("Deducted", "Deducted"),
    VIA_GCASH_ON_TOP("Via GCash, on top", "In GCash");

    companion object {
        fun optionsFor(type: GcashType): List<FeePaid> = when (type) {
            GcashType.CASH_IN -> listOf(CASH_ON_TOP)
            GcashType.CASH_OUT -> listOf(DEDUCTED, CASH_ON_TOP, VIA_GCASH_ON_TOP)
        }
    }
}

data class GcashFlows(val drawer: Double, val wallet: Double)

object Gcash {
    /** ₱5 for every ₱500 or part of it. */
    fun suggestedFee(amount: Double): Double = if (amount <= 0) 0.0 else ceil(amount / 500.0) * 5.0

    /** Cash drawer / GCash wallet movement; mirrors `gcashFlows` in backend/Code.gs. */
    fun flows(type: GcashType, feePaid: FeePaid, amount: Double, fee: Double): GcashFlows = when {
        type == GcashType.CASH_IN && feePaid == FeePaid.CASH_ON_TOP -> GcashFlows(amount + fee, -amount)
        type == GcashType.CASH_OUT && feePaid == FeePaid.DEDUCTED -> GcashFlows(-(amount - fee), amount)
        // The customer gets the whole amount and hands over the fee.
        type == GcashType.CASH_OUT && feePaid == FeePaid.CASH_ON_TOP -> GcashFlows(-(amount - fee), amount)
        type == GcashType.CASH_OUT && feePaid == FeePaid.VIA_GCASH_ON_TOP -> GcashFlows(-amount, amount + fee)
        else -> throw IllegalArgumentException("Unsupported: ${type.label} / ${feePaid.label}")
    }
}

/** Prepaid load sent from the GCash holder's account. */
object Load {
    const val TYPE = "Load"

    /** ₱1 to ₱99 is a small load; its charge depends on whether GCash takes ₱1. */
    fun isSmall(amount: Double) = amount < 100

    /** The store's charge, collected in cash on top of the load. [gcashFee] is what GCash took (0 or 1). */
    fun charge(amount: Double, gcashFee: Double): Double = when {
        amount <= 0 -> 0.0
        !isSmall(amount) -> 10.0
        gcashFee >= 1 -> 5.0
        else -> 7.0
    }
}

object Terminal {
    /**
     * GCash takes 3% of the whole amount charged (fee included), so the fee is 3/97 of the total, rounded up to
     * the next peso. In centavos to stay exact.
     */
    fun fee(total: Double): Double {
        val c = Math.round(total * 100)
        return if (c <= 0) 0.0 else ((3 * c + 9699) / 9700).toDouble()
    }

    fun charged(total: Double): Double = money(total + fee(total))
}

// ---------------------------------------------------------------------------------------------
// Settlement with the GCash holder
// ---------------------------------------------------------------------------------------------

const val HOLDER_PAID_STORE = "Holder paid store"
const val STORE_PAID_HOLDER = "Store paid holder"

/** Something one side still owes the other. [direction] is who pays to settle it. */
@Serializable
data class SettleItem(
    val id: String, val type: String, val date: String = "", val direction: String, val amount: Double, val remaining: Double,
    /** how much of it the other side's items cancelled; see [Settlement.netted] */
    val offset: Double = 0.0,
) {
    val toStore get() = direction == HOLDER_PAID_STORE
}

@Serializable
data class SettleLine(val id: String, val direction: String, val amount: Double)

object Settlement {
    /**
     * Cancels the two sides against each other, oldest first, leaving only what the side that owes more still has to
     * pay. Nothing is recorded for this: the sheet's balance already subtracts one side from the other, so paying
     * what is left here brings it to zero.
     */
    fun netted(items: List<SettleItem>): List<SettleItem> {
        fun cents(v: Double) = Math.round(v * 100)
        val toStore = items.filter { it.toStore }.sumOf { cents(it.remaining) }
        val toHolder = items.filterNot { it.toStore }.sumOf { cents(it.remaining) }
        var pool = minOf(toStore, toHolder)
        return items.filter { it.toStore == (toStore > toHolder) }.mapNotNull { i ->
            val used = minOf(pool, cents(i.remaining))
            pool -= used
            val left = cents(i.remaining) - used
            if (left > 0) i.copy(remaining = left / 100.0, offset = used / 100.0) else null
        }
    }

    /** Cash that settles all of [items]: positive when the holder pays the store. */
    fun net(items: List<SettleItem>): Double = money(items.sumOf { if (it.toStore) it.remaining else -it.remaining })

    /**
     * What to record when [cash] changes hands for [items] (oldest first). The smaller side is offset in full and
     * the cash pays the rest of the larger side. Null when the cash is more than what's owed, or nothing is settled.
     */
    fun lines(items: List<SettleItem>, cash: Double): List<SettleLine>? {
        fun cents(v: Double) = Math.round(v * 100)
        val store = items.filter { it.toStore }.sumOf { cents(it.remaining) }
        val holder = items.filterNot { it.toStore }.sumOf { cents(it.remaining) }
        val c = cents(cash)
        if (c < 0 || c > kotlin.math.abs(store - holder)) return null
        var storeLeft = if (store >= holder) minOf(store, holder + c) else store
        var holderLeft = if (holder > store) minOf(holder, store + c) else holder
        return items.mapNotNull { i ->
            val pay = minOf(cents(i.remaining), if (i.toStore) storeLeft else holderLeft)
            if (i.toStore) storeLeft -= pay else holderLeft -= pay
            if (pay > 0) SettleLine(i.id, i.direction, pay / 100.0) else null
        }.ifEmpty { null }
    }
}

// ---------------------------------------------------------------------------------------------
// Print / photocopy services
// ---------------------------------------------------------------------------------------------

enum class ServiceType(val label: String, val defaultPrice: Double) {
    PRINT_BW("Print B&W", 5.0),
    PRINT_COLOR("Print Color", 10.0),
    PHOTOCOPY_BW("Photocopy B&W", 3.0),
    PHOTOCOPY_COLOR("Photocopy Color", 5.0),
}

enum class PaperSize(val label: String) { SHORT("Short"), LONG("Long") }

data class ServicePrices(
    val base: Map<ServiceType, Double> = ServiceType.entries.associateWith { it.defaultPrice },
    val longSurcharge: Double = 2.0,
) {
    fun perPage(type: ServiceType, size: PaperSize): Double =
        (base[type] ?: type.defaultPrice) + if (size == PaperSize.LONG) longSurcharge else 0.0
}

/** How a service appears on the Sales tab: `Print B&W | Service | Long, per page`. */
data class ServiceLine(val product: String, val brand: String, val size: String)

fun serviceLine(type: ServiceType, size: PaperSize) =
    ServiceLine(product = type.label, brand = "Service", size = "${size.label}, per page")

// ---------------------------------------------------------------------------------------------
// Money
// ---------------------------------------------------------------------------------------------

fun peso(amount: Double?): String {
    if (amount == null) return "—"
    val whole = amount == Math.rint(amount)
    val abs = kotlin.math.abs(amount)
    val body = if (whole) "%,.0f".format(abs) else "%,.2f".format(abs)
    return (if (amount < 0) "−₱" else "₱") + body
}

package com.outsmart247.scanner.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** One product row from a category tab. [id] is "<tab>#<row>". */
@Entity(tableName = "products", indices = [Index("searchKey")])
data class ProductEntity(
    @PrimaryKey val id: String,
    val category: String,
    val row: Int,
    val product: String,
    val brand: String,
    val size: String,
    val qty: Double?,
    val price: Double?,
    val notes: String,
    /** comma-joined barcodes, for display */
    val barcodes: String,
    /** normalized "product brand size category" for search */
    val searchKey: String,
)

@Entity(tableName = "barcodes", primaryKeys = ["barcode", "productId"], indices = [Index("productId")])
data class BarcodeEntity(val barcode: String, val productId: String)

/** A sale or GCash write waiting to be sent to the sheet. [id] is the Sale/Txn ID. */
@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val id: String,
    /** backend action: recordSale | recordTerminalSale | recordGcash | recordLoad | linkBarcode */
    val action: String,
    val payload: String,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
    /** true when the backend rejected it permanently (needs attention, not retried automatically) */
    val failed: Boolean = false,
)

@Dao
interface ProductDao {
    @Query("SELECT COUNT(*) FROM products")
    fun count(): Flow<Int>

    @Query(
        "SELECT p.* FROM products p JOIN barcodes b ON b.productId = p.id " +
            "WHERE b.barcode = :barcode ORDER BY p.category, p.row"
    )
    suspend fun byBarcode(barcode: String): List<ProductEntity>

    /** [key] is already normalized with searchKey(); empty matches everything. */
    @Query("SELECT * FROM products WHERE searchKey LIKE '%' || :key || '%' ORDER BY product, size LIMIT :limit")
    fun search(key: String, limit: Int = 200): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun byId(id: String): ProductEntity?

    @Query("SELECT price FROM products WHERE product = :product AND brand = :brand AND size = :size AND price IS NOT NULL")
    suspend fun prices(product: String, brand: String, size: String): List<Double>

    /** Takes sold items off this phone's stock count until the next sync brings the sheet's. */
    @Query("UPDATE products SET qty = qty - :qty WHERE product = :product AND brand = :brand AND size = :size AND qty IS NOT NULL AND id = :id")
    suspend fun deductStock(id: String, product: String, brand: String, size: String, qty: Double)

    @Query("DELETE FROM products")
    suspend fun clearProducts()

    @Query("DELETE FROM barcodes")
    suspend fun clearBarcodes()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProducts(items: List<ProductEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBarcodes(items: List<BarcodeEntity>)

    @Query("UPDATE products SET barcodes = :joined WHERE id = :productId")
    suspend fun setBarcodesText(productId: String, joined: String)

    @Transaction
    suspend fun replaceAll(products: List<ProductEntity>, barcodes: List<BarcodeEntity>) {
        clearBarcodes()
        clearProducts()
        insertProducts(products)
        insertBarcodes(barcodes)
    }
}

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: OutboxEntity): Long

    @Query("SELECT * FROM outbox WHERE failed = 0 ORDER BY createdAt")
    suspend fun pending(): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox WHERE failed = 0")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM outbox WHERE failed = 1 ORDER BY createdAt")
    fun failed(): Flow<List<OutboxEntity>>

    @Query("SELECT * FROM outbox ORDER BY createdAt")
    fun all(): Flow<List<OutboxEntity>>

    @Query("SELECT * FROM outbox WHERE action = 'linkBarcode' ORDER BY createdAt")
    suspend fun links(): List<OutboxEntity>

    @Query("UPDATE outbox SET payload = :payload, failed = 0, lastError = NULL WHERE id = :id")
    suspend fun resend(id: String, payload: String)

    @Query("UPDATE outbox SET failed = 0")
    suspend fun retryAll()

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE outbox SET attempts = attempts + 1, lastError = :error, failed = :failed WHERE id = :id")
    suspend fun markError(id: String, error: String, failed: Boolean)
}

@Database(entities = [ProductEntity::class, BarcodeEntity::class, OutboxEntity::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun products(): ProductDao
    abstract fun outbox(): OutboxDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "scanner.db").build()
    }
}

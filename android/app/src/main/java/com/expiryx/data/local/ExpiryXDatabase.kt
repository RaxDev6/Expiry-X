package com.expiryx.data.local

import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.RoomDatabase
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_consumer_products")
data class CachedConsumerProduct(
    @PrimaryKey val id: String,
    val name: String,
    val brand: String?,
    val categoryName: String?,
    val expiryDate: String,
    val quantity: String,
    val unit: String,
    val storageLocation: String?,
    val daysUntilExpiry: Int,
    val expiryStatus: String,
    val barcode: String?,
    val outcome: String
)

@Entity(tableName = "cached_deals")
data class CachedDeal(
    @PrimaryKey val id: String,
    val title: String,
    val sellerName: String,
    val sellerAddress: String,
    val categoryName: String?,
    val originalPrice: String,
    val discountedPrice: String,
    val discountPercentage: String,
    val availableQuantity: String,
    val expiryDate: String,
    val distanceKm: Double?,
    val isFavorite: Boolean
)

@Entity(tableName = "cached_notifications")
data class CachedNotification(
    @PrimaryKey val id: String,
    val type: String,
    val title: String,
    val body: String,
    val isRead: Boolean,
    val createdAt: String
)

@Entity(tableName = "cached_inventory")
data class CachedInventory(
    @PrimaryKey val id: String,
    val name: String,
    val brand: String?,
    val categoryName: String?,
    val unit: String,
    val totalQuantity: String,
    val batchCount: Int,
    val earliestExpiryDate: String?,
    val barcode: String? = null
)

@Dao
interface ExpiryXDao {
    @Query("SELECT * FROM cached_consumer_products ORDER BY expiryDate ASC")
    fun observeConsumerProducts(): Flow<List<CachedConsumerProduct>>

    @Query("SELECT * FROM cached_consumer_products WHERE barcode = :barcode AND expiryDate = :expiryDate AND outcome = 'active' LIMIT 1")
    suspend fun findActiveProductDuplicate(barcode: String, expiryDate: String): CachedConsumerProduct?

    @Query("SELECT * FROM cached_consumer_products WHERE barcode = :barcode ORDER BY expiryDate DESC LIMIT 1")
    suspend fun findLatestProductByBarcode(barcode: String): CachedConsumerProduct?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConsumerProducts(items: List<CachedConsumerProduct>)

    @Query("DELETE FROM cached_consumer_products")
    suspend fun clearConsumerProducts()

    @Query("SELECT * FROM cached_deals ORDER BY CAST(discountPercentage AS REAL) DESC")
    fun observeDeals(): Flow<List<CachedDeal>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeals(items: List<CachedDeal>)

    @Query("DELETE FROM cached_deals")
    suspend fun clearDeals()

    @Query("SELECT * FROM cached_notifications ORDER BY createdAt DESC")
    fun observeNotifications(): Flow<List<CachedNotification>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotifications(items: List<CachedNotification>)

    @Query("DELETE FROM cached_notifications")
    suspend fun clearNotifications()

    @Query("SELECT * FROM cached_inventory ORDER BY name ASC")
    fun observeInventory(): Flow<List<CachedInventory>>

    @Query("SELECT * FROM cached_inventory WHERE barcode = :barcode LIMIT 1")
    suspend fun findInventoryByBarcode(barcode: String): CachedInventory?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInventory(items: List<CachedInventory>)

    @Query("DELETE FROM cached_inventory")
    suspend fun clearInventory()
}

@Database(
    entities = [
        CachedConsumerProduct::class,
        CachedDeal::class,
        CachedNotification::class,
        CachedInventory::class
    ],
    version = 2,
    exportSchema = false
)
abstract class ExpiryXDatabase : RoomDatabase() {
    abstract fun expiryXDao(): ExpiryXDao
}

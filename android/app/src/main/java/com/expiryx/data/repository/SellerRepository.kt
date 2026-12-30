package com.expiryx.data.repository

import com.expiryx.core.NetworkResult
import com.expiryx.core.safeApiCall
import com.expiryx.data.local.CachedInventory
import com.expiryx.data.local.ExpiryXDao
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.data.remote.dto.*
import kotlinx.coroutines.flow.Flow
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SellerRepository @Inject constructor(
    private val api: ExpiryXApi,
    private val dao: ExpiryXDao
) {
    fun observeCachedInventory(): Flow<List<CachedInventory>> = dao.observeInventory()

    suspend fun getDashboard(): NetworkResult<SellerDashboardDto> =
        safeApiCall { api.getSellerDashboard() }

    suspend fun getInventory(search: String? = null, categoryId: String? = null): NetworkResult<List<InventoryDto>> {
        return when (val res = safeApiCall { api.getSellerInventory(search = search, categoryId = categoryId) }) {
            is NetworkResult.Success -> {
                if (search.isNullOrBlank() && categoryId == null) {
                    dao.clearInventory()
                    dao.insertInventory(
                        res.data.items.map {
                            CachedInventory(
                                id = it.id,
                                name = it.name,
                                brand = it.brand,
                                categoryName = it.category?.name,
                                unit = it.unit,
                                totalQuantity = it.totalQuantity,
                                batchCount = it.batchCount,
                                earliestExpiryDate = it.earliestExpiryDate,
                                barcode = it.barcode
                            )
                        }
                    )
                }
                NetworkResult.Success(res.data.items)
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun getCategories(): NetworkResult<List<CategoryDto>> =
        safeApiCall { api.getCategories() }

    suspend fun getInventoryDetail(id: String): NetworkResult<InventoryDto> =
        safeApiCall { api.getInventoryDetail(id) }

    suspend fun createInventory(req: InventoryCreateRequest): NetworkResult<InventoryDto> =
        safeApiCall { api.createInventory(req) }

    suspend fun updateInventory(id: String, req: InventoryUpdateRequest): NetworkResult<InventoryDto> =
        safeApiCall { api.updateInventory(id, req) }

    suspend fun deleteInventory(id: String): NetworkResult<MessageResponse> =
        safeApiCall { api.deleteInventory(id) }

    suspend fun bulkCreateInventory(items: List<InventoryCreateRequest>): NetworkResult<BulkInventoryResponseDto> =
        safeApiCall { api.bulkCreateInventory(BulkInventoryRequest(items)) }

    suspend fun importInventoryCsv(fileName: String, bytes: ByteArray): NetworkResult<BulkInventoryResponseDto> {
        val body = bytes.toRequestBody("text/csv".toMediaTypeOrNull())
        val part = MultipartBody.Part.createFormData("file", fileName, body)
        return safeApiCall { api.importInventoryCsv(part) }
    }

    suspend fun getActivity(): NetworkResult<List<InventoryActivityDto>> =
        when (val res = safeApiCall { api.getSellerActivity() }) {
            is NetworkResult.Success -> NetworkResult.Success(res.data.items)
            is NetworkResult.Error -> res
        }

    suspend fun uploadStoreLogo(fileName: String, mimeType: String, bytes: ByteArray): NetworkResult<UploadResponseDto> {
        val body = bytes.toRequestBody(mimeType.toMediaTypeOrNull())
        val part = MultipartBody.Part.createFormData("file", fileName, body)
        return safeApiCall { api.uploadImage(part, category = "stores") }
    }

    suspend fun createBatch(req: BatchCreateRequest): NetworkResult<InventoryBatchDto> =
        safeApiCall { api.createBatch(req) }

    suspend fun lookupBarcode(barcode: String): NetworkResult<SellerBarcodeLookupDto> =
        safeApiCall { api.lookupSellerBarcode(barcode) }

    suspend fun findLocalInventoryByBarcode(barcode: String): CachedInventory? =
        dao.findInventoryByBarcode(barcode)

    suspend fun applyBatchAction(batchId: String, action: String, qty: String, note: String? = null): NetworkResult<InventoryBatchDto> =
        safeApiCall { api.applyBatchAction(batchId, BatchActionRequest(action, qty, note)) }

    suspend fun getExpiryBuckets(): NetworkResult<SellerExpiryBucketsDto> =
        safeApiCall { api.getSellerExpiryBuckets() }

    suspend fun getDeals(): NetworkResult<List<DealDto>> =
        safeApiCall { api.getSellerDeals() }

    suspend fun createDeal(req: DealCreateRequest): NetworkResult<DealDto> =
        safeApiCall { api.createDeal(req) }

    suspend fun updateDealStatus(id: String, status: String): NetworkResult<DealDto> =
        safeApiCall { api.updateDeal(id, DealUpdateRequest(status = status)) }

    suspend fun deleteDeal(id: String): NetworkResult<MessageResponse> =
        safeApiCall { api.deleteDeal(id) }

    suspend fun cleanupExpiredDeals(): NetworkResult<DealCleanupResponseDto> =
        safeApiCall { api.cleanupExpiredDeals() }

    suspend fun getOrders(): NetworkResult<List<OrderDto>> =
        safeApiCall { api.getSellerOrders() }

    suspend fun getOrderDetail(orderId: String): NetworkResult<OrderDto> =
        safeApiCall { api.getOrderDetail(orderId) }

    suspend fun updateOrderStatus(orderId: String, status: String): NetworkResult<OrderDto> =
        safeApiCall { api.updateOrderStatus(orderId, OrderStatusUpdateRequest(status)) }

    suspend fun getBatches(inventoryId: String? = null, statusFilter: String? = null): NetworkResult<List<InventoryBatchDto>> =
        safeApiCall { api.getSellerBatches(inventoryId = inventoryId, statusFilter = statusFilter) }

    suspend fun updateBatch(batchId: String, req: BatchUpdateRequest): NetworkResult<InventoryBatchDto> =
        safeApiCall { api.updateBatch(batchId, req) }

    suspend fun getSellerProfile(): NetworkResult<SellerProfileSelfDto> =
        safeApiCall { api.getSellerProfile() }

    suspend fun updateSellerProfile(req: SellerProfileSelfUpdateRequest): NetworkResult<SellerProfileSelfDto> =
        safeApiCall { api.updateSellerProfile(req) }

    suspend fun getAnalytics(startDate: String? = null, endDate: String? = null): NetworkResult<SellerAnalyticsDto> =
        safeApiCall { api.getSellerAnalytics(startDate, endDate) }

    suspend fun getIntelligenceDashboard(): NetworkResult<SellerIntelligenceDashboardDto> =
        safeApiCall { api.getSellerIntelligenceDashboard() }

    suspend fun getRecommendations(): NetworkResult<List<DiscountRecommendationDto>> =
        safeApiCall { api.getSellerRecommendations() }

    suspend fun getBatchRecommendation(batchId: String): NetworkResult<DiscountRecommendationDto> =
        safeApiCall { api.getBatchRecommendation(batchId) }
}

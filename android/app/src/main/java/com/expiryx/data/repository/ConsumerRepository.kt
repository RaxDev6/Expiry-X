package com.expiryx.data.repository

import com.expiryx.core.NetworkResult
import com.expiryx.core.safeApiCall
import com.expiryx.data.local.CachedConsumerProduct
import com.expiryx.data.local.ExpiryXDao
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.data.remote.dto.*
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ConsumerRepository @Inject constructor(
    private val api: ExpiryXApi,
    private val dao: ExpiryXDao
) {
    fun observeCachedProducts(): Flow<List<CachedConsumerProduct>> = dao.observeConsumerProducts()

    suspend fun getDashboard(): NetworkResult<ConsumerDashboardDto> =
        safeApiCall { api.getConsumerDashboard() }

    suspend fun getCategories(): NetworkResult<List<CategoryDto>> =
        safeApiCall { api.getCategories() }

    suspend fun getProducts(
        search: String? = null,
        categoryId: String? = null,
        status: String? = null,
        sortBy: String = "expiry_date"
    ): NetworkResult<List<ConsumerProductDto>> {
        return when (val res = safeApiCall {
            api.getConsumerProducts(search = search, categoryId = categoryId, status = status, sortBy = sortBy)
        }) {
            is NetworkResult.Success -> {
                if (search.isNullOrBlank() && categoryId == null && status == null) {
                    dao.clearConsumerProducts()
                    dao.insertConsumerProducts(
                        res.data.items.map {
                            CachedConsumerProduct(
                                id = it.id,
                                name = it.name,
                                brand = it.brand,
                                categoryName = it.category?.name,
                                expiryDate = it.expiryDate,
                                quantity = it.quantity,
                                unit = it.unit,
                                storageLocation = it.storageLocation,
                                daysUntilExpiry = it.daysUntilExpiry,
                                expiryStatus = it.expiryStatus,
                                barcode = it.barcode,
                                outcome = it.outcome
                            )
                        }
                    )
                }
                NetworkResult.Success(res.data.items)
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun getProduct(id: String): NetworkResult<ConsumerProductDto> =
        safeApiCall { api.getConsumerProduct(id) }

    suspend fun createProduct(req: ConsumerProductRequest): NetworkResult<ConsumerProductDto> =
        safeApiCall { api.createConsumerProduct(req) }

    suspend fun updateProduct(id: String, req: ConsumerProductRequest): NetworkResult<ConsumerProductDto> =
        safeApiCall { api.updateConsumerProduct(id, req) }

    suspend fun deleteProduct(id: String): NetworkResult<MessageResponse> =
        safeApiCall { api.deleteConsumerProduct(id) }

    suspend fun lookupBarcode(barcode: String): NetworkResult<BarcodeLookupDto> =
        safeApiCall { api.lookupBarcode(barcode) }

    suspend fun findLocalByBarcode(barcode: String): CachedConsumerProduct? =
        dao.findLatestProductByBarcode(barcode)

    suspend fun findLocalDuplicate(barcode: String, expiryDate: String): CachedConsumerProduct? =
        dao.findActiveProductDuplicate(barcode, expiryDate)

    suspend fun checkDuplicate(
        barcode: String?,
        expiryDate: String,
        name: String?
    ): NetworkResult<ConsumerDuplicateCheckDto> =
        safeApiCall { api.checkConsumerDuplicate(barcode = barcode, expiryDate = expiryDate, name = name) }

    suspend fun getAnalytics(startDate: String? = null, endDate: String? = null): NetworkResult<ConsumerAnalyticsDto> =
        safeApiCall { api.getConsumerAnalytics(startDate, endDate) }

    suspend fun getProfile(): NetworkResult<ConsumerProfileSelfDto> =
        safeApiCall { api.getConsumerProfile() }

    suspend fun updateProfile(req: ConsumerProfileSelfUpdateRequest): NetworkResult<ConsumerProfileSelfDto> =
        safeApiCall { api.updateConsumerProfile(req) }
}

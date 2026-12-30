package com.expiryx.data.repository

import com.expiryx.core.NetworkResult
import com.expiryx.core.safeApiCall
import com.expiryx.data.local.CachedDeal
import com.expiryx.data.local.ExpiryXDao
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.data.remote.dto.*
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DealRepository @Inject constructor(
    private val api: ExpiryXApi,
    private val dao: ExpiryXDao
) {
    fun observeCachedDeals(): Flow<List<CachedDeal>> = dao.observeDeals()

    suspend fun discoverDeals(
        search: String? = null,
        categoryId: String? = null,
        sortBy: String = "discount",
        lat: Double? = null,
        lon: Double? = null
    ): NetworkResult<List<DealDto>> {
        return when (val res = safeApiCall {
            api.discoverDeals(search = search, categoryId = categoryId, sortBy = sortBy, lat = lat, lon = lon)
        }) {
            is NetworkResult.Success -> {
                if (search.isNullOrBlank() && categoryId == null) {
                    dao.clearDeals()
                    dao.insertDeals(
                        res.data.items.map {
                            CachedDeal(
                                id = it.id,
                                title = it.title,
                                sellerName = it.sellerName,
                                sellerAddress = it.sellerAddress,
                                categoryName = it.categoryName,
                                originalPrice = it.originalPrice,
                                discountedPrice = it.discountedPrice,
                                discountPercentage = it.discountPercentage,
                                availableQuantity = it.availableQuantity,
                                expiryDate = it.expiryDate,
                                distanceKm = it.distanceKm,
                                isFavorite = it.isFavorite
                            )
                        }
                    )
                }
                NetworkResult.Success(res.data.items)
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun getDealDetail(id: String, lat: Double? = null, lon: Double? = null): NetworkResult<DealDto> =
        safeApiCall { api.getDealDetail(id, lat, lon) }

    suspend fun toggleFavorite(dealId: String): NetworkResult<FavoriteToggleDto> =
        safeApiCall { api.toggleFavorite(dealId) }

    suspend fun getFavorites(): NetworkResult<List<DealDto>> =
        safeApiCall { api.getFavorites() }

    suspend fun createOrder(req: OrderCreateRequest): NetworkResult<OrderDto> =
        safeApiCall { api.createOrder(req) }

    suspend fun getConsumerOrders(): NetworkResult<List<OrderDto>> =
        safeApiCall { api.getConsumerOrders() }

    suspend fun reportDeal(dealId: String, reason: String, details: String?): NetworkResult<MessageResponse> =
        safeApiCall { api.reportDeal(ReportDealRequest(dealId, reason, details)) }
}

package com.expiryx.data.repository

import com.expiryx.core.NetworkResult
import com.expiryx.core.safeApiCall
import com.expiryx.data.local.CachedNotification
import com.expiryx.data.local.ExpiryXDao
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.data.remote.dto.*
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationRepository @Inject constructor(
    private val api: ExpiryXApi,
    private val dao: ExpiryXDao
) {
    fun observeCached(): Flow<List<CachedNotification>> = dao.observeNotifications()

    suspend fun getNotifications(): NetworkResult<List<NotificationDto>> {
        return when (val res = safeApiCall { api.getNotifications() }) {
            is NetworkResult.Success -> {
                dao.clearNotifications()
                dao.insertNotifications(
                    res.data.items.map {
                        CachedNotification(
                            id = it.id,
                            type = it.type,
                            title = it.title,
                            body = it.body,
                            isRead = it.isRead,
                            createdAt = it.createdAt
                        )
                    }
                )
                NetworkResult.Success(res.data.items)
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun markRead(id: String): NetworkResult<NotificationDto> =
        safeApiCall { api.markNotificationRead(id) }

    suspend fun markAllRead(): NetworkResult<MessageResponse> =
        safeApiCall { api.markAllNotificationsRead() }

    suspend fun getPreferences(): NetworkResult<NotificationPreferenceDto> =
        safeApiCall { api.getNotificationPreferences() }

    suspend fun updatePreferences(dto: NotificationPreferenceDto): NetworkResult<NotificationPreferenceDto> =
        safeApiCall { api.updateNotificationPreferences(dto) }

    suspend fun exportMyData(): NetworkResult<Map<String, Any>> =
        safeApiCall { api.exportMyData() }

    suspend fun deleteAccount(confirmation: String): NetworkResult<MessageResponse> =
        safeApiCall { api.deleteAccount(mapOf("confirmation" to confirmation)) }

    suspend fun getActiveSessions(): NetworkResult<List<Map<String, String>>> =
        safeApiCall { api.getActiveSessions() }

    suspend fun revokeAllSessions(): NetworkResult<MessageResponse> =
        safeApiCall { api.revokeAllSessions() }
}

@Singleton
class AdminRepository @Inject constructor(
    private val api: ExpiryXApi
) {
    suspend fun getStats(): NetworkResult<AdminPlatformStatsDto> =
        safeApiCall { api.getAdminStats() }

    suspend fun getUsers(role: String? = null): NetworkResult<List<AdminUserDto>> =
        safeApiCall { api.getAdminUsers(role) }

    suspend fun updateUserStatus(userId: String, status: String, reason: String? = null): NetworkResult<AdminUserDto> =
        safeApiCall { api.updateUserStatus(userId, AdminAccountStatusRequest(status, reason)) }

    suspend fun verifySeller(sellerId: String, status: String, notes: String? = null): NetworkResult<AdminUserDto> =
        safeApiCall { api.verifySeller(sellerId, AdminSellerVerificationRequest(status, notes)) }

    suspend fun createCategory(name: String, description: String?): NetworkResult<CategoryDto> =
        safeApiCall { api.createCategory(CategoryCreateRequest(name, description)) }

    suspend fun getReports(): NetworkResult<List<ProductReportDto>> =
        safeApiCall { api.getAdminReports() }

    suspend fun resolveReport(reportId: String, status: String, removeDeal: Boolean, notes: String?): NetworkResult<ProductReportDto> =
        safeApiCall { api.updateReport(reportId, AdminReportUpdateRequest(status, notes, removeDeal)) }
}

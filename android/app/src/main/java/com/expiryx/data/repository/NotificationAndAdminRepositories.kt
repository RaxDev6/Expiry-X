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

    suspend fun getNotifications(
        unreadOnly: Boolean = false,
        type: String? = null
    ): NetworkResult<List<NotificationDto>> {
        return when (val res = safeApiCall { api.getNotifications(unreadOnly = unreadOnly, type = type) }) {
            is NetworkResult.Success -> {
                if (!unreadOnly && type == null) {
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
                }
                NetworkResult.Success(res.data.items)
            }
            is NetworkResult.Error -> res
        }
    }

    suspend fun getUnreadCount(): NetworkResult<UnreadCountDto> =
        safeApiCall { api.getUnreadCount() }

    suspend fun markRead(id: String): NetworkResult<NotificationDto> =
        safeApiCall { api.markNotificationRead(id) }

    suspend fun markAllRead(): NetworkResult<MessageResponse> =
        safeApiCall { api.markAllNotificationsRead() }

    suspend fun getPreferences(): NetworkResult<NotificationPreferenceDto> =
        safeApiCall { api.getNotificationPreferences() }

    suspend fun updatePreferences(dto: NotificationPreferenceDto): NetworkResult<NotificationPreferenceDto> =
        safeApiCall { api.updateNotificationPreferences(dto) }

    suspend fun getDevices(): NetworkResult<List<DeviceTokenDto>> =
        safeApiCall { api.getRegisteredDevices() }

    suspend fun registerDevice(token: String, deviceLabel: String? = null): NetworkResult<DeviceTokenDto> =
        safeApiCall { api.registerDevice(DeviceTokenRegisterRequest(token = token, deviceLabel = deviceLabel)) }

    suspend fun unregisterDevice(token: String): NetworkResult<MessageResponse> =
        safeApiCall { api.unregisterDevice(token) }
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

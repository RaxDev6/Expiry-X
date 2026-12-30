package com.expiryx.data.remote

import com.expiryx.data.remote.dto.*
import okhttp3.MultipartBody
import retrofit2.http.*

interface ExpiryXApi {
    // Authentication
    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): AuthTokenResponse

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): AuthTokenResponse

    @POST("auth/google")
    suspend fun googleSignIn(@Body body: GoogleAuthRequest): AuthTokenResponse

    @POST("auth/role")
    suspend fun selectRole(@Body body: SelectRoleRequest): AuthTokenResponse

    @POST("auth/refresh")
    suspend fun refresh(@Body body: RefreshTokenRequest): AuthTokenResponse

    @POST("auth/logout")
    suspend fun logout(@Body body: LogoutRequest): MessageResponse

    @GET("auth/me")
    suspend fun getMe(): UserDto

    @PUT("auth/profile")
    suspend fun updateProfile(@Body body: ProfileUpdateRequest): UserDto

    @POST("auth/verify-email")
    suspend fun verifyEmail(@Body body: VerifyEmailRequest): UserDto

    @POST("auth/resend-otp")
    suspend fun resendOtp(@Body body: ResendOtpRequest): DevOtpResponse

    @POST("auth/forgot-password")
    suspend fun forgotPassword(@Body body: ForgotPasswordRequest): DevOtpResponse

    @POST("auth/reset-password")
    suspend fun resetPassword(@Body body: ResetPasswordRequest): MessageResponse

    // Catalog
    @GET("products/categories")
    suspend fun getCategories(): List<CategoryDto>

    // Consumer
    @GET("consumer/dashboard")
    suspend fun getConsumerDashboard(): ConsumerDashboardDto

    @GET("consumer/products")
    suspend fun getConsumerProducts(
        @Query("search") search: String? = null,
        @Query("category_id") categoryId: String? = null,
        @Query("status") status: String? = null,
        @Query("sort_by") sortBy: String = "expiry_date",
        @Query("sort_dir") sortDir: String = "asc",
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 50
    ): PaginatedResponse<ConsumerProductDto>

    @GET("consumer/products/{id}")
    suspend fun getConsumerProduct(@Path("id") id: String): ConsumerProductDto

    @POST("consumer/products")
    suspend fun createConsumerProduct(@Body body: ConsumerProductRequest): ConsumerProductDto

    @PUT("consumer/products/{id}")
    suspend fun updateConsumerProduct(
        @Path("id") id: String,
        @Body body: ConsumerProductRequest
    ): ConsumerProductDto

    @DELETE("consumer/products/{id}")
    suspend fun deleteConsumerProduct(@Path("id") id: String): MessageResponse

    @GET("consumer/barcode/{barcode}")
    suspend fun lookupBarcode(@Path("barcode") barcode: String): BarcodeLookupDto

    @GET("consumer/products/check-duplicate")
    suspend fun checkConsumerDuplicate(
        @Query("barcode") barcode: String? = null,
        @Query("expiry_date") expiryDate: String? = null,
        @Query("name") name: String? = null
    ): ConsumerDuplicateCheckDto

    @GET("consumer/analytics")
    suspend fun getConsumerAnalytics(): ConsumerAnalyticsDto

    @GET("consumer/favorites")
    suspend fun getFavorites(): List<DealDto>

    @POST("consumer/favorites/{dealId}")
    suspend fun toggleFavorite(@Path("dealId") dealId: String): FavoriteToggleDto

    // Deals & Discovery
    @GET("deals")
    suspend fun discoverDeals(
        @Query("search") search: String? = null,
        @Query("category_id") categoryId: String? = null,
        @Query("min_price") minPrice: String? = null,
        @Query("max_price") maxPrice: String? = null,
        @Query("sort_by") sortBy: String = "discount",
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null,
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 30
    ): PaginatedResponse<DealDto>

    @GET("deals/{id}")
    suspend fun getDealDetail(
        @Path("id") id: String,
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null
    ): DealDto

    @POST("deals/report")
    suspend fun reportDeal(@Body body: ReportDealRequest): MessageResponse

    // Orders
    @POST("orders")
    suspend fun createOrder(@Body body: OrderCreateRequest): OrderDto

    @GET("orders/consumer")
    suspend fun getConsumerOrders(): List<OrderDto>

    @GET("orders/seller")
    suspend fun getSellerOrders(): List<OrderDto>

    @PUT("orders/{id}/status")
    suspend fun updateOrderStatus(
        @Path("id") id: String,
        @Body body: OrderStatusUpdateRequest
    ): OrderDto

    // Seller
    @GET("seller/dashboard")
    suspend fun getSellerDashboard(): SellerDashboardDto

    @GET("seller/barcode/{barcode}")
    suspend fun lookupSellerBarcode(@Path("barcode") barcode: String): SellerBarcodeLookupDto

    @GET("seller/inventory")
    suspend fun getSellerInventory(
        @Query("search") search: String? = null,
        @Query("category_id") categoryId: String? = null,
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 50
    ): PaginatedResponse<InventoryDto>

    @GET("seller/inventory/{id}")
    suspend fun getInventoryDetail(@Path("id") id: String): InventoryDto

    @POST("seller/inventory")
    suspend fun createInventory(@Body body: InventoryCreateRequest): InventoryDto

    @PUT("seller/inventory/{id}")
    suspend fun updateInventory(
        @Path("id") id: String,
        @Body body: InventoryUpdateRequest
    ): InventoryDto

    @DELETE("seller/inventory/{id}")
    suspend fun deleteInventory(@Path("id") id: String): MessageResponse

    @POST("seller/inventory/bulk")
    suspend fun bulkCreateInventory(@Body body: BulkInventoryRequest): BulkInventoryResponseDto

    @Multipart
    @POST("seller/inventory/import-csv")
    suspend fun importInventoryCsv(@Part file: MultipartBody.Part): BulkInventoryResponseDto

    @GET("seller/activity")
    suspend fun getSellerActivity(
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 50
    ): PaginatedResponse<InventoryActivityDto>

    @Multipart
    @POST("uploads")
    suspend fun uploadImage(
        @Part file: MultipartBody.Part,
        @Query("category") category: String = "stores"
    ): UploadResponseDto

    @POST("seller/batches")
    suspend fun createBatch(@Body body: BatchCreateRequest): InventoryBatchDto

    @POST("seller/batches/{id}/action")
    suspend fun applyBatchAction(
        @Path("id") id: String,
        @Body body: BatchActionRequest
    ): InventoryBatchDto

    @GET("seller/expiry")
    suspend fun getSellerExpiryBuckets(): SellerExpiryBucketsDto

    @GET("seller/deals")
    suspend fun getSellerDeals(): List<DealDto>

    @POST("seller/deals")
    suspend fun createDeal(@Body body: DealCreateRequest): DealDto

    @PUT("seller/deals/{id}")
    suspend fun updateDeal(@Path("id") id: String, @Body body: DealUpdateRequest): DealDto

    @DELETE("seller/deals/{id}")
    suspend fun deleteDeal(@Path("id") id: String): MessageResponse

    @POST("seller/deals/cleanup-expired")
    suspend fun cleanupExpiredDeals(): DealCleanupResponseDto

    @GET("seller/analytics")
    suspend fun getSellerAnalytics(): SellerAnalyticsDto

    // Notifications
    @GET("notifications")
    suspend fun getNotifications(
        @Query("unread_only") unreadOnly: Boolean = false,
        @Query("type") type: String? = null,
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 50
    ): PaginatedResponse<NotificationDto>

    @GET("notifications/unread-count")
    suspend fun getUnreadCount(): UnreadCountDto

    @PUT("notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: String): NotificationDto

    @POST("notifications/read-all")
    suspend fun markAllNotificationsRead(): MessageResponse

    @GET("notifications/preferences")
    suspend fun getNotificationPreferences(): NotificationPreferenceDto

    @PUT("notifications/preferences")
    suspend fun updateNotificationPreferences(@Body body: NotificationPreferenceDto): NotificationPreferenceDto

    @GET("notifications/devices")
    suspend fun getRegisteredDevices(): List<DeviceTokenDto>

    @POST("notifications/devices")
    suspend fun registerDevice(@Body body: DeviceTokenRegisterRequest): DeviceTokenDto

    @DELETE("notifications/devices/{token}")
    suspend fun unregisterDevice(@Path("token") token: String): MessageResponse

    // Admin
    @GET("admin/stats")
    suspend fun getAdminStats(): AdminPlatformStatsDto

    @GET("admin/users")
    suspend fun getAdminUsers(@Query("role") role: String? = null): List<AdminUserDto>

    @PUT("admin/users/{id}/status")
    suspend fun updateUserStatus(
        @Path("id") id: String,
        @Body body: AdminAccountStatusRequest
    ): AdminUserDto

    @PUT("admin/sellers/{id}/verification")
    suspend fun verifySeller(
        @Path("id") id: String,
        @Body body: AdminSellerVerificationRequest
    ): AdminUserDto

    @POST("admin/categories")
    suspend fun createCategory(@Body body: CategoryCreateRequest): CategoryDto

    @GET("admin/reports")
    suspend fun getAdminReports(): List<ProductReportDto>

    @PUT("admin/reports/{id}")
    suspend fun updateReport(
        @Path("id") id: String,
        @Body body: AdminReportUpdateRequest
    ): ProductReportDto
}

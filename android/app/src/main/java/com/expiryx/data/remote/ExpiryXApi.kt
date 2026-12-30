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

    @POST("auth/firebase")
    suspend fun firebaseAuth(@Body body: FirebaseAuthRequest): AuthTokenResponse

    @POST("auth/role")
    suspend fun selectRole(@Body body: SelectRoleRequest): AuthTokenResponse

    @GET("auth/state")
    suspend fun getAuthState(): AuthStateResponse

    @GET("profiles")
    suspend fun getProfiles(): List<UserProfileDto>

    @POST("profiles")
    suspend fun createProfile(@Body body: ProfileCreateRequest): AuthTokenResponse

    @PUT("profiles/{id}")
    suspend fun updateMultiProfile(
        @Path("id") id: String,
        @Body body: ProfileUpdateMultiRequest
    ): UserProfileDto

    @POST("profiles/{id}/switch")
    suspend fun switchProfile(@Path("id") id: String): AuthTokenResponse

    @DELETE("profiles/{id}")
    suspend fun deleteProfile(@Path("id") id: String): MessageResponse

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

    // Catalog & Recognition
    @GET("products/categories")
    suspend fun getCategories(): List<CategoryDto>

    @Multipart
    @POST("recognition/ocr")
    suspend fun recognizeProductImage(
        @Part file: MultipartBody.Part,
        @Query("reference_date") referenceDate: String? = null
    ): RecognitionResultDto

    @POST("recognition/parse-text")
    suspend fun parseRecognizedText(@Body body: TextRecognitionRequest): RecognitionResultDto

    @POST("recognition/barcode-lookup")
    suspend fun recognitionBarcodeLookup(@Body body: RecognitionBarcodeRequest): RecognitionBarcodeLookupDto

    // Consumer
    @GET("consumer/profile")
    suspend fun getConsumerProfile(): ConsumerProfileSelfDto

    @PUT("consumer/profile")
    suspend fun updateConsumerProfile(@Body body: ConsumerProfileSelfUpdateRequest): ConsumerProfileSelfDto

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
    suspend fun getConsumerAnalytics(
        @Query("start_date") startDate: String? = null,
        @Query("end_date") endDate: String? = null
    ): ConsumerAnalyticsDto

    @GET("consumer/calendar")
    suspend fun getConsumerCalendar(
        @Query("year") year: Int,
        @Query("month") month: Int
    ): ConsumerCalendarDto

    @GET("consumer/favorites")
    suspend fun getFavorites(): List<DealDto>

    @POST("consumer/favorites/{dealId}")
    suspend fun toggleFavorite(@Path("dealId") dealId: String): FavoriteToggleDto

    @DELETE("consumer/favorites/{dealId}")
    suspend fun removeFavorite(@Path("dealId") dealId: String): FavoriteToggleDto

    // Deals & Discovery
    @GET("deals")
    suspend fun discoverDeals(
        @Query("search") search: String? = null,
        @Query("category_id") categoryId: String? = null,
        @Query("seller_user_id") sellerUserId: String? = null,
        @Query("min_price") minPrice: String? = null,
        @Query("max_price") maxPrice: String? = null,
        @Query("max_distance_km") maxDistanceKm: Double? = null,
        @Query("sort_by") sortBy: String = "discount",
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null,
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 30
    ): PaginatedResponse<DealDto>

    @GET("marketplace/shops")
    suspend fun getNearbyShops(
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null,
        @Query("radius_km") radiusKm: Double? = null,
        @Query("search") search: String? = null
    ): List<NearbyShopDto>

    @GET("marketplace/shops/{sellerUserId}/deals")
    suspend fun getShopDeals(
        @Path("sellerUserId") sellerUserId: String,
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null
    ): PaginatedResponse<DealDto>

    @GET("consumer/recommendations")
    suspend fun getConsumerRecommendations(
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null,
        @Query("radius_km") radiusKm: Double? = null
    ): PersonalizedDealsDto

    @GET("consumer/preferences")
    suspend fun getConsumerPreferences(): ConsumerPreferenceDto

    @PUT("consumer/preferences")
    suspend fun updateConsumerPreferences(@Body body: ConsumerPreferenceDto): ConsumerPreferenceDto

    @GET("consumer/recently-viewed")
    suspend fun getRecentlyViewed(
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null
    ): List<DealDto>

    @POST("consumer/recently-viewed/{dealId}")
    suspend fun trackRecentlyViewed(@Path("dealId") dealId: String): MessageResponse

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

    @GET("orders/{id}")
    suspend fun getOrderDetail(@Path("id") id: String): OrderDto

    @PUT("orders/{id}/status")
    suspend fun updateOrderStatus(
        @Path("id") id: String,
        @Body body: OrderStatusUpdateRequest
    ): OrderDto

    // Seller
    @GET("seller/profile")
    suspend fun getSellerProfile(): SellerProfileSelfDto

    @PUT("seller/profile")
    suspend fun updateSellerProfile(@Body body: SellerProfileSelfUpdateRequest): SellerProfileSelfDto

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

    @GET("seller/batches")
    suspend fun getSellerBatches(
        @Query("inventory_id") inventoryId: String? = null,
        @Query("status_filter") statusFilter: String? = null
    ): List<InventoryBatchDto>

    @POST("seller/batches")
    suspend fun createBatch(@Body body: BatchCreateRequest): InventoryBatchDto

    @PUT("seller/batches/{id}")
    suspend fun updateBatch(
        @Path("id") id: String,
        @Body body: BatchUpdateRequest
    ): InventoryBatchDto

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
    suspend fun getSellerAnalytics(
        @Query("start_date") startDate: String? = null,
        @Query("end_date") endDate: String? = null
    ): SellerAnalyticsDto

    @GET("seller/intelligence/dashboard")
    suspend fun getSellerIntelligenceDashboard(): SellerIntelligenceDashboardDto

    @GET("seller/intelligence/recommendations")
    suspend fun getSellerRecommendations(): List<DiscountRecommendationDto>

    @GET("seller/intelligence/batches/{batchId}/recommendation")
    suspend fun getBatchRecommendation(@Path("batchId") batchId: String): DiscountRecommendationDto

    // Notifications
    @GET("notifications")
    suspend fun getNotifications(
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

    @PUT("auth/fcm-token")
    suspend fun registerFcmToken(@Body body: Map<String, String>): MessageResponse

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

    // Privacy & Account Management
    @GET("account/export")
    suspend fun exportMyData(): Map<String, Any>

    @HTTP(method = "DELETE", path = "account", hasBody = true)
    suspend fun deleteAccount(@Body body: Map<String, String>): MessageResponse

    @GET("account/sessions")
    suspend fun getActiveSessions(): List<Map<String, String>>

    @DELETE("account/sessions/{id}")
    suspend fun revokeSession(@Path("id") id: String): MessageResponse

    @POST("account/sessions/revoke-all")
    suspend fun revokeAllSessions(): MessageResponse
}

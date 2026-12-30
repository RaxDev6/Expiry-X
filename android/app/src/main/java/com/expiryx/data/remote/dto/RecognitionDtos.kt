package com.expiryx.data.remote.dto

import com.google.gson.annotations.SerializedName

data class OcrLineInputDto(
    val text: String,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f
)

data class TextRecognitionRequest(
    @SerializedName("raw_text") val rawText: String? = null,
    val lines: List<OcrLineInputDto> = emptyList(),
    @SerializedName("reference_date") val referenceDate: String? = null
)

data class RecognitionBarcodeRequest(
    val barcode: String,
    val mode: String = "consumer",
    @SerializedName("expiry_date") val expiryDate: String? = null,
    @SerializedName("allow_external_lookup") val allowExternalLookup: Boolean = true
)

data class DateCandidateDto(
    @SerializedName("parsed_date") val parsedDate: String,
    @SerializedName("raw_token") val rawToken: String,
    val role: String,
    @SerializedName("source_label") val sourceLabel: String? = null,
    val confidence: String,
    @SerializedName("confidence_score") val confidenceScore: Float = 0f,
    @SerializedName("is_month_year_only") val isMonthYearOnly: Boolean = false,
    @SerializedName("is_ambiguous_order") val isAmbiguousOrder: Boolean = false,
    @SerializedName("is_computed_from_shelf_life") val isComputedFromShelfLife: Boolean = false
)

data class NetQuantityDto(
    @SerializedName("raw_text") val rawText: String,
    val value: String,
    val unit: String
)

data class RecognitionResultDto(
    val engine: String,
    @SerializedName("ocr_available") val ocrAvailable: Boolean = true,
    @SerializedName("product_name") val productName: String? = null,
    @SerializedName("product_name_confidence") val productNameConfidence: String = "none",
    @SerializedName("product_name_confidence_score") val productNameConfidenceScore: Float = 0f,
    val brand: String? = null,
    @SerializedName("brand_confidence") val brandConfidence: String = "none",
    @SerializedName("brand_confidence_score") val brandConfidenceScore: Float = 0f,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("category_confidence") val categoryConfidence: String = "none",
    @SerializedName("category_confidence_score") val categoryConfidenceScore: Float = 0f,
    val mrp: String? = null,
    @SerializedName("mrp_confidence") val mrpConfidence: String = "none",
    @SerializedName("net_quantity") val netQuantity: NetQuantityDto? = null,
    @SerializedName("manufacturing_date") val manufacturingDate: String? = null,
    @SerializedName("manufacturing_date_source") val manufacturingDateSource: String? = null,
    @SerializedName("manufacturing_confidence") val manufacturingConfidence: String = "none",
    @SerializedName("manufacturing_confidence_score") val manufacturingConfidenceScore: Float = 0f,
    @SerializedName("expiry_date") val expiryDate: String? = null,
    @SerializedName("expiry_date_source") val expiryDateSource: String? = null,
    @SerializedName("expiry_confidence") val expiryConfidence: String = "none",
    @SerializedName("expiry_confidence_score") val expiryConfidenceScore: Float = 0f,
    @SerializedName("best_before_date") val bestBeforeDate: String? = null,
    @SerializedName("best_before_source") val bestBeforeSource: String? = null,
    @SerializedName("batch_number") val batchNumber: String? = null,
    @SerializedName("is_expiry_computed_from_shelf_life") val isExpiryComputedFromShelfLife: Boolean = false,
    @SerializedName("is_already_expired") val isAlreadyExpired: Boolean = false,
    @SerializedName("date_conflict_warning") val dateConflictWarning: String? = null,
    @SerializedName("has_ambiguous_dates") val hasAmbiguousDates: Boolean = false,
    @SerializedName("requires_manual_confirmation") val requiresManualConfirmation: Boolean = true,
    @SerializedName("overall_confidence_score") val overallConfidenceScore: Float = 0f,
    @SerializedName("unlabeled_date_candidates") val unlabeledDateCandidates: List<DateCandidateDto> = emptyList(),
    @SerializedName("all_date_candidates") val allDateCandidates: List<DateCandidateDto> = emptyList(),
    val warnings: List<String> = emptyList(),
    @SerializedName("raw_text") val rawText: String = "",
    @SerializedName("image_stored") val imageStored: Boolean = false
)

data class RecognitionBarcodeLookupDto(
    val found: Boolean,
    val barcode: String,
    @SerializedName("normalized_barcode") val normalizedBarcode: String,
    @SerializedName("format_hint") val formatHint: String? = null,
    @SerializedName("is_checksum_valid") val isChecksumValid: Boolean? = null,
    val name: String? = null,
    val brand: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("default_unit") val defaultUnit: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("net_quantity") val netQuantity: String? = null,
    val source: String = "not_found",
    @SerializedName("existing_record_id") val existingRecordId: String? = null,
    @SerializedName("existing_record_name") val existingRecordName: String? = null,
    @SerializedName("existing_batch_count") val existingBatchCount: Int = 0,
    @SerializedName("existing_batches") val existingBatches: List<String> = emptyList(),
    @SerializedName("duplicate_found") val duplicateFound: Boolean = false,
    @SerializedName("requires_manual_entry") val requiresManualEntry: Boolean = false,
    val warnings: List<String> = emptyList()
)

data class ConsumerProfileSelfDto(
    @SerializedName("user_id") val userId: String,
    val email: String,
    @SerializedName("full_name") val fullName: String,
    val phone: String? = null,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    @SerializedName("default_currency") val defaultCurrency: String = "USD",
    val timezone: String = "UTC",
    @SerializedName("preferred_category_ids") val preferredCategoryIds: List<String> = emptyList(),
    @SerializedName("search_radius_km") val searchRadiusKm: Double = 10.0,
    @SerializedName("max_budget") val maxBudget: String? = null,
    @SerializedName("manual_location_name") val manualLocationName: String? = null
)

data class ConsumerProfileSelfUpdateRequest(
    @SerializedName("full_name") val fullName: String? = null,
    val phone: String? = null,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    @SerializedName("default_currency") val defaultCurrency: String? = null,
    val timezone: String? = null,
    @SerializedName("preferred_category_ids") val preferredCategoryIds: List<String>? = null,
    @SerializedName("search_radius_km") val searchRadiusKm: Double? = null,
    @SerializedName("max_budget") val maxBudget: String? = null,
    @SerializedName("manual_location_name") val manualLocationName: String? = null
)

data class SellerProfileSelfDto(
    @SerializedName("user_id") val userId: String,
    val email: String,
    @SerializedName("business_name") val businessName: String,
    @SerializedName("owner_name") val ownerName: String,
    @SerializedName("business_category") val businessCategory: String = "Grocery",
    @SerializedName("business_address") val businessAddress: String = "",
    val description: String? = null,
    val phone: String? = null,
    @SerializedName("logo_url") val logoUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("verification_status") val verificationStatus: String = "pending",
    @SerializedName("default_currency") val defaultCurrency: String = "USD",
    val timezone: String = "UTC"
)

data class SellerProfileSelfUpdateRequest(
    @SerializedName("business_name") val businessName: String? = null,
    @SerializedName("owner_name") val ownerName: String? = null,
    @SerializedName("business_category") val businessCategory: String? = null,
    @SerializedName("business_address") val businessAddress: String? = null,
    val description: String? = null,
    val phone: String? = null,
    @SerializedName("logo_url") val logoUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("default_currency") val defaultCurrency: String? = null,
    val timezone: String? = null
)

data class BatchUpdateRequest(
    @SerializedName("batch_number") val batchNumber: String? = null,
    @SerializedName("manufacturing_date") val manufacturingDate: String? = null,
    @SerializedName("expiry_date") val expiryDate: String? = null,
    val quantity: String? = null,
    @SerializedName("purchase_price") val purchasePrice: String? = null,
    @SerializedName("selling_price") val sellingPrice: String? = null,
    @SerializedName("minimum_selling_price") val minimumSellingPrice: String? = null
)

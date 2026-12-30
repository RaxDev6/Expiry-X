package com.expiryx.ui.scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expiryx.core.DateUtils
import com.expiryx.core.NetworkResult
import com.expiryx.core.Validators
import com.expiryx.data.remote.dto.BatchCreateRequest
import com.expiryx.data.remote.dto.ConsumerProductRequest
import com.expiryx.data.remote.dto.InventoryCreateRequest
import com.expiryx.data.repository.ConsumerRepository
import com.expiryx.data.repository.RecognitionRepository
import com.expiryx.data.repository.SellerRepository
import com.expiryx.scanner.DuplicateWarning
import com.expiryx.scanner.ExtractionConfidence
import com.expiryx.scanner.LabelExtractionResult
import com.expiryx.scanner.ScanSessionResult
import com.expiryx.scanner.ScanSessionStore
import com.expiryx.scanner.ScanTargetMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class ScanConfirmationUiState(
    val initialized: Boolean = false,
    val targetMode: ScanTargetMode = ScanTargetMode.CONSUMER,
    val capturedImagePath: String? = null,
    val barcodeFormatLabel: String? = null,
    val hasGs1Expiry: Boolean = false,
    val isLookupLoading: Boolean = false,
    val lookupStatusLabel: String? = null,
    val isSaving: Boolean = false,
    val saveSucceeded: Boolean = false,
    val savedRecordId: String? = null,
    val savedTargetMode: ScanTargetMode? = null,
    val error: String? = null,

    // Seller existing-inventory match (auto-switches to batch creation to prevent duplicate SKUs)
    val existingInventoryId: String? = null,
    val existingInventoryName: String? = null,
    val existingBatches: List<String> = emptyList(),
    val addAsBatchToExisting: Boolean = false,

    // Editable fields
    val name: String = "",
    val brand: String = "",
    val categoryName: String = "Food",
    val expiryDate: String = "",
    val manufacturingDate: String = "",
    val purchaseDate: String = DateUtils.todayIso(),
    val quantity: String = "1",
    val unit: String = "unit",
    val storageLocation: String = "",
    val mrp: String = "",
    val purchasePrice: String = "",
    val sellingPrice: String = "",
    val sku: String = "",
    val batchNumber: String = "",
    val barcode: String = "",
    val notes: String = "",

    // Field confidence & extraction metadata
    val nameConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val brandConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val mrpConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val expiryConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val expirySourceLabel: String? = null,
    val mfgConfidence: ExtractionConfidence = ExtractionConfidence.NONE,
    val mfgSourceLabel: String? = null,
    val isExpiryComputedFromShelfLife: Boolean = false,
    val isAlreadyExpired: Boolean = false,
    val needsExpiryLabelConfirmation: Boolean = false,
    val unlabeledDates: List<LocalDate> = emptyList(),
    val extractionWarnings: List<String> = emptyList(),
    val rawOcrText: String = "",

    // Duplicate protection
    val duplicateWarning: DuplicateWarning? = null,
    val allowDuplicateOverride: Boolean = false,
    val nameEditedByUser: Boolean = false,
    val brandEditedByUser: Boolean = false
)

@HiltViewModel
class ScanConfirmationViewModel @Inject constructor(
    private val scanSessionStore: ScanSessionStore,
    private val consumerRepository: ConsumerRepository,
    private val sellerRepository: SellerRepository,
    private val recognitionRepository: RecognitionRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScanConfirmationUiState())
    val uiState: StateFlow<ScanConfirmationUiState> = _uiState.asStateFlow()

    private var duplicateCheckJob: Job? = null

    fun initialize(fallbackMode: ScanTargetMode, fallbackInventoryId: String? = null) {
        if (_uiState.value.initialized) return

        val session: ScanSessionResult? = scanSessionStore.consumePendingScan()
        val mode = session?.targetMode ?: fallbackMode
        val invId = session?.existingInventoryId ?: fallbackInventoryId
        val label: LabelExtractionResult? = session?.label
        val barcode = session?.effectiveBarcode ?: ""
        val expDate = session?.effectiveExpiryDate?.toString() ?: ""
        val mfgDate = session?.effectiveManufacturingDate?.toString() ?: ""
        val batchNum = session?.effectiveBatchNumber ?: ""

        val hasGs1Exp = session?.barcode?.gs1ExpiryDate != null
        val hasGs1Mfg = session?.barcode?.gs1ManufacturingDate != null

        _uiState.value = ScanConfirmationUiState(
            initialized = true,
            targetMode = mode,
            capturedImagePath = session?.capturedImagePath,
            barcodeFormatLabel = session?.barcode?.formatLabel,
            hasGs1Expiry = hasGs1Exp,
            existingInventoryId = invId,
            addAsBatchToExisting = (mode == ScanTargetMode.SELLER_BATCH && !invId.isNullOrBlank()),
            name = label?.productName ?: "",
            brand = label?.brand ?: "",
            categoryName = label?.suggestedCategory ?: "Food",
            expiryDate = expDate,
            manufacturingDate = mfgDate,
            purchaseDate = if (mode == ScanTargetMode.CONSUMER) DateUtils.todayIso() else "",
            quantity = "1",
            unit = label?.netQuantityUnit ?: "unit",
            mrp = label?.mrp ?: "",
            sellingPrice = label?.mrp ?: "",
            batchNumber = batchNum,
            barcode = barcode,
            notes = label?.netQuantity?.let { "Net Qty: $it" } ?: "",
            nameConfidence = label?.productNameConfidence ?: ExtractionConfidence.NONE,
            brandConfidence = label?.brandConfidence ?: ExtractionConfidence.NONE,
            mrpConfidence = label?.mrpConfidence ?: ExtractionConfidence.NONE,
            expiryConfidence = if (hasGs1Exp) ExtractionConfidence.HIGH else (label?.expiryConfidence ?: ExtractionConfidence.NONE),
            expirySourceLabel = if (hasGs1Exp) "GS1 Barcode (17)" else label?.expiryDateSource,
            mfgConfidence = if (hasGs1Mfg) ExtractionConfidence.HIGH else (label?.manufacturingConfidence ?: ExtractionConfidence.NONE),
            mfgSourceLabel = if (hasGs1Mfg) "GS1 Barcode (11)" else label?.manufacturingDateSource,
            isExpiryComputedFromShelfLife = !hasGs1Exp && (label?.isExpiryComputedFromShelfLife == true),
            isAlreadyExpired = expDate.isNotBlank() && DateUtils.daysRemaining(expDate) < 0,
            needsExpiryLabelConfirmation = !hasGs1Exp && (label?.needsExpiryLabelConfirmation == true),
            unlabeledDates = label?.unlabeledDateCandidates?.map { it.date }?.distinct().orEmpty(),
            extractionWarnings = label?.warnings.orEmpty(),
            rawOcrText = label?.rawText ?: ""
        )

        if (barcode.isNotBlank()) {
            performBarcodeLookup(barcode, mode, invId)
        }
        if (mode == ScanTargetMode.SELLER_BATCH && !invId.isNullOrBlank()) {
            loadSellerInventoryContext(invId)
        }
        if (mode == ScanTargetMode.CONSUMER && (barcode.isNotBlank() || expDate.isNotBlank())) {
            scheduleDuplicateCheck()
        }
    }

    private fun performBarcodeLookup(barcode: String, mode: ScanTargetMode, explicitInventoryId: String?) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLookupLoading = true)
            val expArg = _uiState.value.expiryDate.trim().takeIf { Validators.isValidDateIso(it) }
            val modeArg = if (mode == ScanTargetMode.CONSUMER) "consumer" else "seller"

            // Prefer Phase 6 unified recognition lookup (internal catalog + history + Open Food Facts)
            when (val recRes = recognitionRepository.lookupBarcode(
                barcode = barcode,
                mode = modeArg,
                expiryDate = if (mode == ScanTargetMode.CONSUMER) expArg else null,
                allowExternalLookup = true
            )) {
                is NetworkResult.Success -> {
                    val data = recRes.data
                    val cur = _uiState.value
                    val extraWarnings = if (data.warnings.isNotEmpty()) {
                        (cur.extractionWarnings + data.warnings).distinct()
                    } else cur.extractionWarnings

                    if (mode != ScanTargetMode.CONSUMER && data.source == "seller_inventory" && data.existingRecordId != null) {
                        val matchId = explicitInventoryId ?: data.existingRecordId
                        _uiState.value = cur.copy(
                            isLookupLoading = false,
                            lookupStatusLabel = "Matched existing inventory item",
                            existingInventoryId = matchId,
                            existingInventoryName = data.existingRecordName ?: data.name,
                            existingBatches = data.existingBatches,
                            addAsBatchToExisting = true,
                            name = if (!cur.nameEditedByUser && !data.name.isNullOrBlank()) data.name else cur.name,
                            brand = if (!cur.brandEditedByUser && !data.brand.isNullOrBlank()) data.brand else cur.brand,
                            categoryName = data.categoryName ?: cur.categoryName,
                            unit = data.defaultUnit ?: cur.unit,
                            extractionWarnings = extraWarnings,
                            duplicateWarning = DuplicateWarning(
                                isHardConflict = false,
                                existingId = matchId,
                                existingName = data.existingRecordName ?: data.name,
                                existingBatches = data.existingBatches,
                                message = "This barcode already exists in your inventory (${data.existingBatchCount} batch(es)). New stock will be added as a separate batch.",
                                source = "seller_inventory"
                            )
                        )
                        return@launch
                    } else if (data.found) {
                        val sourceLabel = when (data.source) {
                            "user_history" -> "Matched from your history"
                            "open_food_facts" -> "Matched via Open Food Facts"
                            "internal_catalog" -> "Matched in catalog"
                            else -> "Product matched"
                        }
                        _uiState.value = cur.copy(
                            isLookupLoading = false,
                            lookupStatusLabel = sourceLabel,
                            name = if (!cur.nameEditedByUser && !data.name.isNullOrBlank()) data.name else cur.name,
                            brand = if (!cur.brandEditedByUser && !data.brand.isNullOrBlank()) data.brand else cur.brand,
                            nameConfidence = if (!cur.nameEditedByUser && !data.name.isNullOrBlank()) {
                                if (data.source == "open_food_facts") ExtractionConfidence.MEDIUM else ExtractionConfidence.HIGH
                            } else cur.nameConfidence,
                            brandConfidence = if (!cur.brandEditedByUser && !data.brand.isNullOrBlank()) {
                                if (data.source == "open_food_facts") ExtractionConfidence.MEDIUM else ExtractionConfidence.HIGH
                            } else cur.brandConfidence,
                            categoryName = data.categoryName ?: cur.categoryName,
                            unit = data.defaultUnit ?: cur.unit,
                            notes = if (cur.notes.isBlank() && !data.netQuantity.isNullOrBlank()) "Net Qty: ${data.netQuantity}" else cur.notes,
                            extractionWarnings = extraWarnings
                        )
                        if (mode == ScanTargetMode.CONSUMER) scheduleDuplicateCheck()
                        return@launch
                    } else {
                        _uiState.value = cur.copy(
                            isLookupLoading = false,
                            lookupStatusLabel = "New barcode — enter details manually & save",
                            extractionWarnings = extraWarnings
                        )
                        if (mode == ScanTargetMode.CONSUMER) scheduleDuplicateCheck()
                        return@launch
                    }
                }
                is NetworkResult.Error -> {
                    // Graceful offline fallback to legacy local Room cache below
                }
            }

            if (mode == ScanTargetMode.CONSUMER) {
                when (val res = consumerRepository.lookupBarcode(barcode)) {
                    is NetworkResult.Success -> {
                        val data = res.data
                        if (data.found) {
                            val cur = _uiState.value
                            _uiState.value = cur.copy(
                                isLookupLoading = false,
                                lookupStatusLabel = if (data.source == "user_history") "Matched from your history" else "Matched in catalog",
                                name = if (!cur.nameEditedByUser && !data.name.isNullOrBlank()) data.name else cur.name,
                                brand = if (!cur.brandEditedByUser && !data.brand.isNullOrBlank()) data.brand else cur.brand,
                                nameConfidence = if (!cur.nameEditedByUser && !data.name.isNullOrBlank()) ExtractionConfidence.HIGH else cur.nameConfidence,
                                brandConfidence = if (!cur.brandEditedByUser && !data.brand.isNullOrBlank()) ExtractionConfidence.HIGH else cur.brandConfidence,
                                categoryName = data.categoryName ?: cur.categoryName,
                                unit = data.defaultUnit ?: cur.unit
                            )
                        } else {
                            _uiState.value = _uiState.value.copy(
                                isLookupLoading = false,
                                lookupStatusLabel = "New barcode — review & save to catalog"
                            )
                        }
                    }
                    is NetworkResult.Error -> {
                        // Offline-first fallback to Room cache
                        val local = consumerRepository.findLocalByBarcode(barcode)
                        val cur = _uiState.value
                        _uiState.value = cur.copy(
                            isLookupLoading = false,
                            lookupStatusLabel = if (local != null) "Offline match from cache" else "Offline — details kept locally",
                            name = if (!cur.nameEditedByUser && local != null) local.name else cur.name,
                            brand = if (!cur.brandEditedByUser && local?.brand != null) local.brand else cur.brand,
                            categoryName = local?.categoryName ?: cur.categoryName,
                            unit = local?.unit ?: cur.unit
                        )
                    }
                }
                scheduleDuplicateCheck()
            } else {
                when (val res = sellerRepository.lookupBarcode(barcode)) {
                    is NetworkResult.Success -> {
                        val data = res.data
                        val cur = _uiState.value
                        if (data.source == "seller_inventory" && data.existingInventoryId != null) {
                            val matchId = explicitInventoryId ?: data.existingInventoryId
                            _uiState.value = cur.copy(
                                isLookupLoading = false,
                                lookupStatusLabel = "Matched existing inventory item",
                                existingInventoryId = matchId,
                                existingInventoryName = data.existingInventoryName ?: data.name,
                                existingBatches = data.existingBatches,
                                addAsBatchToExisting = true,
                                name = if (!cur.nameEditedByUser && !data.name.isNullOrBlank()) data.name else cur.name,
                                brand = if (!cur.brandEditedByUser && !data.brand.isNullOrBlank()) data.brand else cur.brand,
                                categoryName = data.categoryName ?: cur.categoryName,
                                unit = data.defaultUnit ?: cur.unit,
                                duplicateWarning = DuplicateWarning(
                                    isHardConflict = false,
                                    existingId = matchId,
                                    existingName = data.existingInventoryName ?: data.name,
                                    existingBatches = data.existingBatches,
                                    message = "This barcode already exists in your inventory (${data.existingBatchCount} batch(es)). New stock will be added as a separate batch.",
                                    source = "seller_inventory"
                                )
                            )
                        } else if (data.found) {
                            _uiState.value = cur.copy(
                                isLookupLoading = false,
                                lookupStatusLabel = "Matched in product catalog",
                                name = if (!cur.nameEditedByUser && !data.name.isNullOrBlank()) data.name else cur.name,
                                brand = if (!cur.brandEditedByUser && !data.brand.isNullOrBlank()) data.brand else cur.brand,
                                nameConfidence = if (!cur.nameEditedByUser && !data.name.isNullOrBlank()) ExtractionConfidence.HIGH else cur.nameConfidence,
                                brandConfidence = if (!cur.brandEditedByUser && !data.brand.isNullOrBlank()) ExtractionConfidence.HIGH else cur.brandConfidence,
                                categoryName = data.categoryName ?: cur.categoryName,
                                unit = data.defaultUnit ?: cur.unit
                            )
                        } else {
                            _uiState.value = cur.copy(
                                isLookupLoading = false,
                                lookupStatusLabel = "New barcode — will create inventory item"
                            )
                        }
                    }
                    is NetworkResult.Error -> {
                        val local = sellerRepository.findLocalInventoryByBarcode(barcode)
                        val cur = _uiState.value
                        if (local != null) {
                            _uiState.value = cur.copy(
                                isLookupLoading = false,
                                lookupStatusLabel = "Offline match in your inventory",
                                existingInventoryId = explicitInventoryId ?: local.id,
                                existingInventoryName = local.name,
                                addAsBatchToExisting = true,
                                name = if (!cur.nameEditedByUser) local.name else cur.name,
                                brand = if (!cur.brandEditedByUser && local.brand != null) local.brand else cur.brand,
                                categoryName = local.categoryName ?: cur.categoryName,
                                unit = local.unit
                            )
                        } else {
                            _uiState.value = cur.copy(
                                isLookupLoading = false,
                                lookupStatusLabel = "Offline — review extracted values"
                            )
                        }
                    }
                }
            }
        }
    }

    private fun loadSellerInventoryContext(inventoryId: String) {
        viewModelScope.launch {
            when (val res = sellerRepository.getInventoryDetail(inventoryId)) {
                is NetworkResult.Success -> {
                    val inv = res.data
                    val cur = _uiState.value
                    _uiState.value = cur.copy(
                        existingInventoryId = inv.id,
                        existingInventoryName = inv.name,
                        existingBatches = inv.batches.map { it.batchNumber },
                        name = if (cur.name.isBlank()) inv.name else cur.name,
                        brand = if (cur.brand.isBlank()) (inv.brand ?: "") else cur.brand,
                        categoryName = inv.category?.name ?: cur.categoryName,
                        unit = inv.unit,
                        barcode = if (cur.barcode.isBlank()) (inv.barcode ?: "") else cur.barcode
                    )
                }
                is NetworkResult.Error -> Unit
            }
        }
    }

    fun scheduleDuplicateCheck() {
        val state = _uiState.value
        if (state.targetMode != ScanTargetMode.CONSUMER) return
        duplicateCheckJob?.cancel()
        duplicateCheckJob = viewModelScope.launch {
            delay(350)
            val s = _uiState.value
            val validExp = Validators.isValidDateIso(s.expiryDate)
            if (!validExp) return@launch

            val barcodeArg = s.barcode.trim().ifBlank { null }
            val nameArg = s.name.trim().ifBlank { null }
            if (barcodeArg == null && nameArg == null) return@launch

            // Check server first, then local Room cache
            when (val res = consumerRepository.checkDuplicate(barcodeArg, s.expiryDate.trim(), nameArg)) {
                is NetworkResult.Success -> {
                    val dup = res.data
                    _uiState.value = _uiState.value.copy(
                        duplicateWarning = if (dup.duplicateFound) {
                            val reason = if (dup.matchReason == "barcode_and_expiry") {
                                "barcode & expiry date"
                            } else {
                                "name & expiry date"
                            }
                            DuplicateWarning(
                                isHardConflict = dup.matchReason == "barcode_and_expiry",
                                existingId = dup.existingProductId,
                                existingName = dup.existingProductName,
                                existingExpiryDate = dup.existingExpiryDate,
                                existingQuantity = dup.existingQuantity,
                                message = "'${dup.existingProductName}' (Qty ${dup.existingQuantity ?: "1"}) with the same $reason is already tracked.",
                                source = "server"
                            )
                        } else null
                    )
                }
                is NetworkResult.Error -> {
                    if (barcodeArg != null) {
                        val localDup = consumerRepository.findLocalDuplicate(barcodeArg, s.expiryDate.trim())
                        _uiState.value = _uiState.value.copy(
                            duplicateWarning = localDup?.let {
                                DuplicateWarning(
                                    isHardConflict = true,
                                    existingId = it.id,
                                    existingName = it.name,
                                    existingExpiryDate = it.expiryDate,
                                    existingQuantity = it.quantity,
                                    message = "'${it.name}' with the same barcode & expiry date appears in your cached list.",
                                    source = "local_cache"
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    fun updateName(v: String) {
        _uiState.value = _uiState.value.copy(name = v, nameEditedByUser = true, error = null)
        scheduleDuplicateCheck()
    }

    fun updateBrand(v: String) {
        _uiState.value = _uiState.value.copy(brand = v, brandEditedByUser = true)
    }

    fun updateCategory(v: String) { _uiState.value = _uiState.value.copy(categoryName = v) }

    fun updateExpiryDate(v: String, fromUnlabeledChip: Boolean = false) {
        val expired = Validators.isValidDateIso(v) && DateUtils.daysRemaining(v) < 0
        _uiState.value = _uiState.value.copy(
            expiryDate = v,
            isAlreadyExpired = expired,
            expiryConfidence = if (fromUnlabeledChip) ExtractionConfidence.HIGH else _uiState.value.expiryConfidence,
            expirySourceLabel = if (fromUnlabeledChip) "Selected by you" else _uiState.value.expirySourceLabel,
            needsExpiryLabelConfirmation = if (fromUnlabeledChip) false else _uiState.value.needsExpiryLabelConfirmation,
            allowDuplicateOverride = false,
            error = null
        )
        scheduleDuplicateCheck()
    }

    fun updateManufacturingDate(v: String) {
        _uiState.value = _uiState.value.copy(manufacturingDate = v, error = null)
    }

    fun updatePurchaseDate(v: String) {
        _uiState.value = _uiState.value.copy(purchaseDate = v, error = null)
    }

    fun updateQuantity(v: String) { _uiState.value = _uiState.value.copy(quantity = v, error = null) }
    fun updateUnit(v: String) { _uiState.value = _uiState.value.copy(unit = v) }
    fun updateStorageLocation(v: String) { _uiState.value = _uiState.value.copy(storageLocation = v) }
    fun updateMrp(v: String) {
        val cur = _uiState.value
        _uiState.value = cur.copy(
            mrp = v,
            sellingPrice = if (cur.targetMode != ScanTargetMode.CONSUMER && (cur.sellingPrice.isBlank() || cur.sellingPrice == cur.mrp)) v else cur.sellingPrice,
            error = null
        )
    }
    fun updatePurchasePrice(v: String) { _uiState.value = _uiState.value.copy(purchasePrice = v, error = null) }
    fun updateSellingPrice(v: String) { _uiState.value = _uiState.value.copy(sellingPrice = v, error = null) }
    fun updateSku(v: String) { _uiState.value = _uiState.value.copy(sku = v, error = null) }
    fun updateBatchNumber(v: String) { _uiState.value = _uiState.value.copy(batchNumber = v, error = null) }
    fun updateBarcode(v: String) {
        _uiState.value = _uiState.value.copy(barcode = v, allowDuplicateOverride = false, error = null)
        scheduleDuplicateCheck()
    }
    fun updateNotes(v: String) { _uiState.value = _uiState.value.copy(notes = v) }

    fun toggleAddAsBatch(asBatch: Boolean) {
        _uiState.value = _uiState.value.copy(addAsBatchToExisting = asBatch, error = null)
    }

    fun confirmAllowDuplicate() {
        _uiState.value = _uiState.value.copy(allowDuplicateOverride = true, error = null)
        save()
    }

    fun save() {
        val s = _uiState.value
        if (s.isSaving) return

        val expParsed = DateUtils.parseIso(s.expiryDate.trim())
        val mfgParsed = if (s.manufacturingDate.isNotBlank()) DateUtils.parseIso(s.manufacturingDate.trim()) else null
        val purParsed = if (s.purchaseDate.isNotBlank()) DateUtils.parseIso(s.purchaseDate.trim()) else null

        // Strict cross-field validation
        val validationError = when {
            !s.addAsBatchToExisting && s.name.isBlank() -> "Product name is required"
            expParsed == null -> "Enter a valid expiry date (YYYY-MM-DD)"
            s.manufacturingDate.isNotBlank() && mfgParsed == null -> "Enter a valid manufacturing date (YYYY-MM-DD)"
            mfgParsed != null && expParsed.isBefore(mfgParsed) ->
                "Expiry date ($expParsed) cannot be earlier than manufacturing date ($mfgParsed). Please check the label."
            s.targetMode == ScanTargetMode.CONSUMER && s.purchaseDate.isNotBlank() && purParsed == null ->
                "Enter a valid purchase date (YYYY-MM-DD)"
            s.targetMode == ScanTargetMode.CONSUMER && purParsed != null && expParsed.isBefore(purParsed) ->
                "Expiry date cannot be earlier than purchase date"
            !Validators.isPositiveNumber(s.quantity) -> "Quantity must be greater than zero"
            s.addAsBatchToExisting && s.batchNumber.isBlank() -> "Batch number is required when adding a batch"
            s.addAsBatchToExisting && s.purchasePrice.isNotBlank() && !Validators.isNonNegativeNumber(s.purchasePrice) ->
                "Enter a valid purchase price"
            s.addAsBatchToExisting && !Validators.isPositiveNumber(s.sellingPrice.ifBlank { s.mrp }) ->
                "Selling price / MRP must be greater than zero"
            else -> null
        }

        if (validationError != null) {
            _uiState.value = s.copy(error = validationError)
            return
        }

        // For sellers adding a batch to an existing item, block duplicate batch numbers early
        if (s.addAsBatchToExisting && s.existingBatches.any { it.equals(s.batchNumber.trim(), ignoreCase = true) }) {
            _uiState.value = s.copy(
                error = "Batch '${s.batchNumber.trim()}' already exists for this item. Enter a distinct batch number."
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, error = null)
            if (s.targetMode == ScanTargetMode.CONSUMER) {
                val req = ConsumerProductRequest(
                    name = s.name.trim(),
                    brand = s.brand.trim().ifBlank { null },
                    categoryName = s.categoryName,
                    purchaseDate = s.purchaseDate.trim().ifBlank { null },
                    expiryDate = s.expiryDate.trim(),
                    quantity = s.quantity.trim(),
                    unit = s.unit.trim().ifBlank { "unit" },
                    storageLocation = s.storageLocation.trim().ifBlank { null },
                    estimatedValue = s.mrp.trim().ifBlank { null },
                    barcode = s.barcode.trim().ifBlank { null },
                    notes = buildNotesWithMfg(s.notes, s.manufacturingDate),
                    allowDuplicate = s.allowDuplicateOverride
                )
                when (val res = consumerRepository.createProduct(req)) {
                    is NetworkResult.Success -> {
                        scanSessionStore.clear()
                        _uiState.value = _uiState.value.copy(
                            isSaving = false,
                            saveSucceeded = true,
                            savedRecordId = res.data.id,
                            savedTargetMode = ScanTargetMode.CONSUMER
                        )
                    }
                    is NetworkResult.Error -> {
                        if (res.code == 409) {
                            _uiState.value = _uiState.value.copy(
                                isSaving = false,
                                error = res.message,
                                duplicateWarning = DuplicateWarning(
                                    isHardConflict = true,
                                    existingId = s.duplicateWarning?.existingId,
                                    existingName = s.name,
                                    existingExpiryDate = s.expiryDate,
                                    message = res.message,
                                    source = "server"
                                )
                            )
                        } else {
                            _uiState.value = _uiState.value.copy(isSaving = false, error = res.message)
                        }
                    }
                }
            } else if (s.addAsBatchToExisting && !s.existingInventoryId.isNullOrBlank()) {
                val req = BatchCreateRequest(
                    inventoryId = s.existingInventoryId,
                    batchNumber = s.batchNumber.trim(),
                    manufacturingDate = s.manufacturingDate.trim().ifBlank { null },
                    expiryDate = s.expiryDate.trim(),
                    quantity = s.quantity.trim(),
                    purchasePrice = s.purchasePrice.trim().ifBlank { "0" },
                    sellingPrice = s.sellingPrice.ifBlank { s.mrp }.trim()
                )
                when (val res = sellerRepository.createBatch(req)) {
                    is NetworkResult.Success -> {
                        scanSessionStore.clear()
                        _uiState.value = _uiState.value.copy(
                            isSaving = false,
                            saveSucceeded = true,
                            savedRecordId = res.data.inventoryId,
                            savedTargetMode = ScanTargetMode.SELLER_BATCH
                        )
                    }
                    is NetworkResult.Error -> {
                        _uiState.value = _uiState.value.copy(isSaving = false, error = res.message)
                    }
                }
            } else {
                val batchNo = s.batchNumber.trim().ifBlank {
                    "B-${s.expiryDate.trim().replace("-", "").takeLast(6)}"
                }
                val sellPrice = s.sellingPrice.ifBlank { s.mrp }.trim().ifBlank { null }
                val req = InventoryCreateRequest(
                    name = s.name.trim(),
                    brand = s.brand.trim().ifBlank { null },
                    categoryName = s.categoryName.ifBlank { "Food" },
                    sku = s.sku.trim().ifBlank { null },
                    barcode = s.barcode.trim().ifBlank { null },
                    unit = s.unit.trim().ifBlank { "unit" },
                    initialBatchNumber = batchNo,
                    initialExpiryDate = s.expiryDate.trim(),
                    initialManufacturingDate = s.manufacturingDate.trim().ifBlank { null },
                    initialQuantity = s.quantity.trim(),
                    initialPurchasePrice = s.purchasePrice.trim().ifBlank { "0" },
                    initialSellingPrice = sellPrice ?: "0.01",
                    allowDuplicateBarcode = false
                )
                when (val res = sellerRepository.createInventory(req)) {
                    is NetworkResult.Success -> {
                        scanSessionStore.clear()
                        _uiState.value = _uiState.value.copy(
                            isSaving = false,
                            saveSucceeded = true,
                            savedRecordId = res.data.id,
                            savedTargetMode = ScanTargetMode.SELLER_INVENTORY
                        )
                    }
                    is NetworkResult.Error -> {
                        _uiState.value = _uiState.value.copy(isSaving = false, error = res.message)
                    }
                }
            }
        }
    }

    private fun buildNotesWithMfg(notes: String, mfgDate: String): String? {
        val cleanNotes = notes.trim()
        val cleanMfg = mfgDate.trim()
        if (cleanMfg.isBlank()) return cleanNotes.ifBlank { null }
        val mfgTag = "MFG/PKD: $cleanMfg"
        return when {
            cleanNotes.isBlank() -> mfgTag
            cleanNotes.contains(cleanMfg) -> cleanNotes
            else -> "$cleanNotes\n$mfgTag"
        }
    }
}

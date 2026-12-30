package com.expiryx.ui.seller

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expiryx.core.NetworkResult
import com.expiryx.core.RealtimeSyncClient
import com.expiryx.core.SyncEventTypes
import com.expiryx.data.remote.dto.*
import com.expiryx.data.repository.SellerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SellerUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val dashboard: SellerDashboardDto? = null,
    val inventory: List<InventoryDto> = emptyList(),
    val categories: List<CategoryDto> = emptyList(),
    val selectedInventory: InventoryDto? = null,
    val expiryBuckets: SellerExpiryBucketsDto? = null,
    val deals: List<DealDto> = emptyList(),
    val orders: List<OrderDto> = emptyList(),
    val activityLog: List<InventoryActivityDto> = emptyList(),
    val bulkResult: BulkInventoryResponseDto? = null,
    val analytics: SellerAnalyticsDto? = null,
    val intelligence: SellerIntelligenceDashboardDto? = null,
    val batchRecommendation: DiscountRecommendationDto? = null,
    val actionCompleted: Boolean = false
)

@OptIn(FlowPreview::class)
@HiltViewModel
class SellerViewModel @Inject constructor(
    private val sellerRepository: SellerRepository,
    private val realtimeSyncClient: RealtimeSyncClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(SellerUiState())
    val uiState: StateFlow<SellerUiState> = _uiState.asStateFlow()
    private var wsStarted = false
    private var analyticsJob: Job? = null

    private val sellerRefreshEvents = setOf(
        SyncEventTypes.INVENTORY_CREATED,
        SyncEventTypes.INVENTORY_UPDATED,
        SyncEventTypes.INVENTORY_DELETED,
        SyncEventTypes.BATCH_CREATED,
        SyncEventTypes.BATCH_UPDATED,
        SyncEventTypes.DEAL_CREATED,
        SyncEventTypes.DEAL_UPDATED,
        SyncEventTypes.DEAL_DELETED,
        SyncEventTypes.ORDER_CREATED,
        SyncEventTypes.ORDER_UPDATED,
        SyncEventTypes.PRODUCT_EXPIRY_UPDATED,
        SyncEventTypes.PROFILE_UPDATED
    )

    init {
        startRealtimeSync()
    }

    fun startRealtimeSync() {
        if (wsStarted) return
        wsStarted = true
        viewModelScope.launch {
            realtimeSyncClient.events
                .filter { it.eventType in sellerRefreshEvents }
                .debounce(300L)
                .collect { ev ->
                    val s = _uiState.value
                    when (ev.eventType) {
                        SyncEventTypes.INVENTORY_CREATED,
                        SyncEventTypes.INVENTORY_UPDATED,
                        SyncEventTypes.INVENTORY_DELETED -> {
                            if (s.dashboard != null) loadDashboard()
                            if (s.inventory.isNotEmpty()) loadInventory()
                        }
                        SyncEventTypes.BATCH_CREATED,
                        SyncEventTypes.BATCH_UPDATED,
                        SyncEventTypes.PRODUCT_EXPIRY_UPDATED -> {
                            if (s.dashboard != null) loadDashboard()
                            if (s.expiryBuckets != null) loadExpiryBuckets()
                            if (s.intelligence != null) loadIntelligence()
                            s.selectedInventory?.let { inv -> loadInventoryDetail(inv.id) }
                        }
                        SyncEventTypes.DEAL_CREATED,
                        SyncEventTypes.DEAL_UPDATED,
                        SyncEventTypes.DEAL_DELETED -> {
                            if (s.deals.isNotEmpty()) loadDeals()
                            if (s.dashboard != null) loadDashboard()
                            if (s.intelligence != null) loadIntelligence()
                        }
                        SyncEventTypes.ORDER_CREATED,
                        SyncEventTypes.ORDER_UPDATED -> {
                            if (s.orders.isNotEmpty()) loadOrders()
                            if (s.dashboard != null) loadDashboard()
                        }
                        SyncEventTypes.PROFILE_UPDATED -> {
                            if (s.dashboard != null) loadDashboard()
                        }
                    }
                }
        }
        viewModelScope.launch {
            realtimeSyncClient.reconnected.collect {
                val s = _uiState.value
                if (s.dashboard != null) loadDashboard()
                if (s.inventory.isNotEmpty()) loadInventory()
                if (s.deals.isNotEmpty()) loadDeals()
                if (s.orders.isNotEmpty()) loadOrders()
                if (s.expiryBuckets != null) loadExpiryBuckets()
                if (s.intelligence != null) loadIntelligence()
            }
        }
    }

    fun consumeActionFlag() {
        _uiState.value = _uiState.value.copy(actionCompleted = false)
    }

    fun loadDashboard() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.getDashboard()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, dashboard = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun loadInventory(search: String? = null, categoryId: String? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val catsRes = sellerRepository.getCategories()
            val cats = if (catsRes is NetworkResult.Success) catsRes.data else _uiState.value.categories
            when (val res = sellerRepository.getInventory(search, categoryId)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, inventory = res.data, categories = cats)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message, categories = cats)
            }
        }
    }

    fun loadInventoryDetail(id: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.getInventoryDetail(id)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, selectedInventory = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun createInventory(req: InventoryCreateRequest) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, actionCompleted = false)
            when (val res = sellerRepository.createInventory(req)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        selectedInventory = res.data,
                        actionCompleted = true
                    )
                    loadDashboard()
                    loadInventory()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun updateInventory(id: String, req: InventoryUpdateRequest) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, actionCompleted = false)
            when (val res = sellerRepository.updateInventory(id, req)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        selectedInventory = res.data,
                        actionCompleted = true,
                        message = "Inventory updated"
                    )
                    loadDashboard()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun deleteInventory(id: String, onDeleted: () -> Unit) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.deleteInventory(id)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        inventory = _uiState.value.inventory.filterNot { it.id == id }
                    )
                    loadDashboard()
                    onDeleted()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun importCsv(fileName: String, bytes: ByteArray) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, bulkResult = null)
            when (val res = sellerRepository.importInventoryCsv(fileName, bytes)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    bulkResult = res.data,
                    message = "Imported ${res.data.createdCount} item(s)"
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun bulkCreateInventory(items: List<InventoryCreateRequest>) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, bulkResult = null)
            when (val res = sellerRepository.bulkCreateInventory(items)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    bulkResult = res.data,
                    message = "Created ${res.data.createdCount} item(s)"
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun loadActivity() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.getActivity()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, activityLog = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun createBatch(req: BatchCreateRequest) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, actionCompleted = false)
            when (val res = sellerRepository.createBatch(req)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(isLoading = false, actionCompleted = true, message = "Batch added")
                    loadInventoryDetail(req.inventoryId)
                    loadDashboard()
                    loadExpiryBuckets()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun updateBatch(batchId: String, req: BatchUpdateRequest, inventoryId: String? = null) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.updateBatch(batchId, req)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(isLoading = false, message = "Batch updated")
                    if (inventoryId != null) loadInventoryDetail(inventoryId) else loadExpiryBuckets()
                    loadDashboard()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun applyBatchAction(batchId: String, action: String, qty: String, inventoryId: String? = null) {
        viewModelScope.launch {
            when (val res = sellerRepository.applyBatchAction(batchId, action, qty)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(message = "Updated batch stock")
                    if (inventoryId != null) loadInventoryDetail(inventoryId) else loadExpiryBuckets()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun loadExpiryBuckets() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.getExpiryBuckets()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, expiryBuckets = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun loadDeals() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.getDeals()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, deals = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun createDeal(req: DealCreateRequest) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, actionCompleted = false)
            when (val res = sellerRepository.createDeal(req)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        actionCompleted = true,
                        message = "Deal published"
                    )
                    loadDeals()
                    loadDashboard()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun toggleDealActive(deal: DealDto) {
        val next = if (deal.status == "active") "inactive" else "active"
        viewModelScope.launch {
            when (val res = sellerRepository.updateDealStatus(deal.id, next)) {
                is NetworkResult.Success -> loadDeals()
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun deleteDeal(dealId: String) {
        viewModelScope.launch {
            when (val res = sellerRepository.deleteDeal(dealId)) {
                is NetworkResult.Success -> loadDeals()
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun cleanupExpiredDeals() {
        viewModelScope.launch {
            when (val res = sellerRepository.cleanupExpiredDeals()) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(message = res.data.message)
                    loadDeals()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun loadOrders() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            when (val res = sellerRepository.getOrders()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, orders = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun updateOrderStatus(orderId: String, status: String) {
        viewModelScope.launch {
            when (val res = sellerRepository.updateOrderStatus(orderId, status)) {
                is NetworkResult.Success -> {
                    loadOrders()
                    loadDashboard()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun loadAnalytics(startDate: String? = null, endDate: String? = null) {
        analyticsJob?.cancel()
        analyticsJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.getAnalytics(startDate, endDate)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, analytics = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun loadIntelligence() {
        startRealtimeSync()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = sellerRepository.getIntelligenceDashboard()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, intelligence = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun loadBatchRecommendation(batchId: String) {
        viewModelScope.launch {
            when (val res = sellerRepository.getBatchRecommendation(batchId)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(batchRecommendation = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(batchRecommendation = null)
            }
        }
    }
}

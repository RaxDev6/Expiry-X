package com.expiryx.ui.consumer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expiryx.core.NetworkResult
import com.expiryx.data.remote.ConsumerSyncManager
import com.expiryx.data.remote.dto.*
import com.expiryx.data.repository.ConsumerRepository
import com.expiryx.data.repository.DealRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConsumerUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val dashboard: ConsumerDashboardDto? = null,
    val products: List<ConsumerProductDto> = emptyList(),
    val categories: List<CategoryDto> = emptyList(),
    val analytics: ConsumerAnalyticsDto? = null,
    val selectedProduct: ConsumerProductDto? = null,
    val scannedLookup: BarcodeLookupDto? = null,
    val savedSuccess: Boolean = false
)

@HiltViewModel
class ConsumerViewModel @Inject constructor(
    private val consumerRepository: ConsumerRepository,
    private val syncManager: ConsumerSyncManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConsumerUiState())
    val uiState: StateFlow<ConsumerUiState> = _uiState.asStateFlow()

    init {
        syncManager.connectIfNeeded()
        viewModelScope.launch {
            syncManager.events.collect { event ->
                if (event == "products_changed") {
                    loadDashboard()
                    loadProducts()
                }
            }
        }
    }

    fun loadDashboard() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = consumerRepository.getDashboard()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    dashboard = res.data
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun loadProducts(
        search: String? = null,
        categoryId: String? = null,
        status: String? = null,
        sortBy: String = "expiry_date"
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val catsRes = consumerRepository.getCategories()
            val cats = if (catsRes is NetworkResult.Success) catsRes.data else _uiState.value.categories
            when (val res = consumerRepository.getProducts(search, categoryId, status, sortBy)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    products = res.data,
                    categories = cats
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message,
                    categories = cats
                )
            }
        }
    }

    fun loadProduct(id: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = consumerRepository.getProduct(id)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    selectedProduct = res.data
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun saveProduct(request: ConsumerProductRequest, existingId: String? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, savedSuccess = false)
            val res = if (existingId == null) {
                consumerRepository.createProduct(request)
            } else {
                consumerRepository.updateProduct(existingId, request)
            }
            when (res) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    selectedProduct = res.data,
                    savedSuccess = true,
                    message = "Product saved"
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun markProductOutcome(product: ConsumerProductDto, outcome: String) {
        viewModelScope.launch {
            val req = ConsumerProductRequest(
                name = product.name,
                expiryDate = product.expiryDate,
                quantity = product.quantity,
                unit = product.unit,
                outcome = outcome
            )
            when (val res = consumerRepository.updateProduct(product.id, req)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        selectedProduct = res.data,
                        message = "Updated status"
                    )
                    loadDashboard()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun deleteProduct(id: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            when (val res = consumerRepository.deleteProduct(id)) {
                is NetworkResult.Success -> onDeleted()
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun lookupBarcode(barcode: String) {
        viewModelScope.launch {
            when (val res = consumerRepository.lookupBarcode(barcode)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(scannedLookup = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun loadAnalytics() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = consumerRepository.getAnalytics()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    analytics = res.data
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun consumeSavedFlag() {
        _uiState.value = _uiState.value.copy(savedSuccess = false)
    }
}

data class DiscoverUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val deals: List<DealDto> = emptyList(),
    val favorites: List<DealDto> = emptyList(),
    val orders: List<OrderDto> = emptyList(),
    val selectedDeal: DealDto? = null
)

@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val dealRepository: DealRepository,
    private val syncManager: ConsumerSyncManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    init {
        syncManager.connectIfNeeded()
        viewModelScope.launch {
            syncManager.events.collect { event ->
                if (event == "favorites_changed") {
                    loadFavorites()
                }
            }
        }
    }

    fun loadDeals(search: String? = null, sortBy: String = "discount", lat: Double? = null, lon: Double? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = dealRepository.discoverDeals(search = search, sortBy = sortBy, lat = lat, lon = lon)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    deals = res.data
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun loadDeal(id: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = dealRepository.getDealDetail(id)) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    selectedDeal = res.data
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun toggleFavorite(dealId: String) {
        viewModelScope.launch {
            when (val res = dealRepository.toggleFavorite(dealId)) {
                is NetworkResult.Success -> {
                    val isFav = res.data.isFavorite
                    _uiState.value = _uiState.value.copy(
                        deals = _uiState.value.deals.map { if (it.id == dealId) it.copy(isFavorite = isFav) else it },
                        selectedDeal = _uiState.value.selectedDeal?.let { if (it.id == dealId) it.copy(isFavorite = isFav) else it }
                    )
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun placeOrder(dealId: String, qty: String, fulfillmentType: String = "pickup") {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, message = null)
            when (val res = dealRepository.createOrder(OrderCreateRequest(dealId, qty, fulfillmentType))) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        message = "Reservation placed (#${res.data.id.take(8)}). Seller will confirm shortly."
                    )
                    loadDeal(dealId)
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun loadFavorites() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            when (val res = dealRepository.getFavorites()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, favorites = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun loadOrders() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            when (val res = dealRepository.getConsumerOrders()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, orders = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }
}

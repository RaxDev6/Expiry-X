package com.expiryx.ui.consumer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expiryx.core.DeviceCoordinates
import com.expiryx.core.LocationHelper
import com.expiryx.core.NetworkResult
import com.expiryx.core.RealtimeSyncClient
import com.expiryx.core.SyncEventTypes
import com.expiryx.data.remote.dto.*
import com.expiryx.data.repository.ConsumerRepository
import com.expiryx.data.repository.DealRepository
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

@OptIn(FlowPreview::class)
@HiltViewModel
class ConsumerViewModel @Inject constructor(
    private val consumerRepository: ConsumerRepository,
    private val realtimeSyncClient: RealtimeSyncClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConsumerUiState())
    val uiState: StateFlow<ConsumerUiState> = _uiState.asStateFlow()
    private var analyticsJob: Job? = null
    private var hasLoadedDashboard = false
    private var hasLoadedProducts = false

    init {
        viewModelScope.launch {
            realtimeSyncClient.events
                .filter { it.eventType == SyncEventTypes.PRODUCT_EXPIRY_UPDATED }
                .debounce(300L)
                .collect {
                    if (hasLoadedDashboard) loadDashboard()
                    if (hasLoadedProducts) loadProducts()
                }
        }
        viewModelScope.launch {
            realtimeSyncClient.reconnected.collect {
                if (hasLoadedDashboard) loadDashboard()
                if (hasLoadedProducts) loadProducts()
            }
        }
    }

    fun loadDashboard() {
        hasLoadedDashboard = true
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
        hasLoadedProducts = true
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
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, savedSuccess = false)
            val res = if (existingId == null) {
                consumerRepository.createProduct(request)
            } else {
                consumerRepository.updateProduct(existingId, request)
            }
            when (res) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        selectedProduct = res.data,
                        savedSuccess = true,
                        message = "Product saved"
                    )
                    loadDashboard()
                    loadProducts()
                }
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
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = consumerRepository.deleteProduct(id)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        products = _uiState.value.products.filterNot { it.id == id }
                    )
                    loadDashboard()
                    onDeleted()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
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

    fun loadAnalytics(startDate: String? = null, endDate: String? = null) {
        analyticsJob?.cancel()
        analyticsJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = consumerRepository.getAnalytics(startDate, endDate)) {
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
    val categories: List<CategoryDto> = emptyList(),
    val selectedCategoryId: String? = null,
    val shops: List<NearbyShopDto> = emptyList(),
    val shopDeals: List<DealDto> = emptyList(),
    val personalized: PersonalizedDealsDto? = null,
    val preferences: ConsumerPreferenceDto = ConsumerPreferenceDto(),
    val favorites: List<DealDto> = emptyList(),
    val orders: List<OrderDto> = emptyList(),
    val selectedDeal: DealDto? = null,
    val deviceCoords: DeviceCoordinates? = null,
    val locationLabel: String? = null,
    val lastSortBy: String = "discount",
    val lastSearch: String? = null
)

@OptIn(FlowPreview::class)
@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val dealRepository: DealRepository,
    private val locationHelper: LocationHelper,
    private val realtimeSyncClient: RealtimeSyncClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()
    private var wsStarted = false

    fun startRealtimeSync() {
        if (wsStarted) return
        wsStarted = true
        viewModelScope.launch {
            realtimeSyncClient.events
                .filter {
                    it.eventType in SyncEventTypes.MARKETPLACE_EVENTS ||
                        it.eventType in SyncEventTypes.ORDER_EVENTS
                }
                .debounce(300L)
                .collect { ev ->
                    val s = _uiState.value
                    if (ev.eventType in SyncEventTypes.MARKETPLACE_EVENTS) {
                        loadDeals(search = s.lastSearch, categoryId = s.selectedCategoryId, sortBy = s.lastSortBy)
                        loadRecommendations()
                        s.selectedDeal?.let { current ->
                            if (ev.entityId == null || ev.entityId == current.id) {
                                loadDeal(current.id)
                            }
                        }
                    } else if (ev.eventType in SyncEventTypes.ORDER_EVENTS) {
                        loadOrders()
                    }
                }
        }
        viewModelScope.launch {
            realtimeSyncClient.reconnected.collect {
                val s = _uiState.value
                loadDeals(search = s.lastSearch, categoryId = s.selectedCategoryId, sortBy = s.lastSortBy)
                loadRecommendations()
                if (s.orders.isNotEmpty()) loadOrders()
            }
        }
    }

    fun hasLocationPermission(): Boolean = locationHelper.hasLocationPermission()

    fun refreshDeviceLocation(onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            val coords = locationHelper.getCurrentCoordinates()
            _uiState.value = _uiState.value.copy(
                deviceCoords = coords,
                locationLabel = if (coords != null) "Current location" else _uiState.value.preferences.manualLocationName
            )
            onDone?.invoke()
            val s = _uiState.value
            loadDeals(search = s.lastSearch, categoryId = s.selectedCategoryId, sortBy = s.lastSortBy)
            loadNearbyShops()
            loadRecommendations()
        }
    }

    private fun effectiveLat(): Double? = _uiState.value.deviceCoords?.latitude ?: _uiState.value.preferences.manualLatitude
    private fun effectiveLon(): Double? = _uiState.value.deviceCoords?.longitude ?: _uiState.value.preferences.manualLongitude

    fun loadInitialMarketplace() {
        startRealtimeSync()
        viewModelScope.launch {
            val catsRes = dealRepository.getCategories()
            val cats = if (catsRes is NetworkResult.Success) catsRes.data else _uiState.value.categories
            val prefRes = dealRepository.getConsumerPreferences()
            val prefs = if (prefRes is NetworkResult.Success) prefRes.data else _uiState.value.preferences
            _uiState.value = _uiState.value.copy(
                categories = cats,
                preferences = prefs,
                locationLabel = _uiState.value.deviceCoords?.let { "Current location" } ?: prefs.manualLocationName
            )
            if (locationHelper.hasLocationPermission() && _uiState.value.deviceCoords == null) {
                val coords = locationHelper.getCurrentCoordinates()
                if (coords != null) {
                    _uiState.value = _uiState.value.copy(deviceCoords = coords, locationLabel = "Current location")
                }
            }
            loadDeals(sortBy = _uiState.value.lastSortBy)
            loadNearbyShops()
            loadRecommendations()
        }
    }

    fun loadDeals(
        search: String? = _uiState.value.lastSearch,
        categoryId: String? = _uiState.value.selectedCategoryId,
        sortBy: String = _uiState.value.lastSortBy,
        lat: Double? = effectiveLat(),
        lon: Double? = effectiveLon()
    ) {
        _uiState.value = _uiState.value.copy(lastSearch = search, selectedCategoryId = categoryId, lastSortBy = sortBy)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = dealRepository.discoverDeals(search = search, categoryId = categoryId, sortBy = sortBy, lat = lat, lon = lon)) {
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

    fun loadNearbyShops(search: String? = null) {
        viewModelScope.launch {
            when (val res = dealRepository.getNearbyShops(
                lat = effectiveLat(),
                lon = effectiveLon(),
                radiusKm = _uiState.value.preferences.searchRadiusKm,
                search = search
            )) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(shops = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun loadShopDeals(sellerUserId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = dealRepository.getShopDeals(sellerUserId, effectiveLat(), effectiveLon())) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(isLoading = false, shopDeals = res.data)
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun loadRecommendations() {
        viewModelScope.launch {
            when (val res = dealRepository.getRecommendations(
                lat = effectiveLat(),
                lon = effectiveLon(),
                radiusKm = _uiState.value.preferences.searchRadiusKm
            )) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(personalized = res.data)
                is NetworkResult.Error -> Unit
            }
        }
    }

    fun loadPreferences() {
        viewModelScope.launch {
            val catsRes = dealRepository.getCategories()
            val cats = if (catsRes is NetworkResult.Success) catsRes.data else _uiState.value.categories
            when (val res = dealRepository.getConsumerPreferences()) {
                is NetworkResult.Success -> _uiState.value = _uiState.value.copy(
                    categories = cats,
                    preferences = res.data,
                    locationLabel = _uiState.value.deviceCoords?.let { "Current location" } ?: res.data.manualLocationName
                )
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(categories = cats, error = res.message)
            }
        }
    }

    fun savePreferences(dto: ConsumerPreferenceDto, onSaved: (() -> Unit)? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, message = null)
            when (val res = dealRepository.updateConsumerPreferences(dto)) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        preferences = res.data,
                        locationLabel = _uiState.value.deviceCoords?.let { "Current location" } ?: res.data.manualLocationName,
                        message = "Preferences saved"
                    )
                    loadDeals()
                    loadNearbyShops()
                    loadRecommendations()
                    onSaved?.invoke()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(isLoading = false, error = res.message)
            }
        }
    }

    fun loadDeal(id: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val res = dealRepository.getDealDetail(id, effectiveLat(), effectiveLon())) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        selectedDeal = res.data
                    )
                    launch { dealRepository.trackRecentlyViewed(id) }
                }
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
                        shopDeals = _uiState.value.shopDeals.map { if (it.id == dealId) it.copy(isFavorite = isFav) else it },
                        favorites = if (!isFav) _uiState.value.favorites.filterNot { it.id == dealId } else _uiState.value.favorites,
                        selectedDeal = _uiState.value.selectedDeal?.let { if (it.id == dealId) it.copy(isFavorite = isFav) else it }
                    )
                    loadRecommendations()
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(error = res.message)
            }
        }
    }

    fun placeOrder(dealId: String, qty: String, fulfillmentType: String = "pickup") {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, message = null)
            when (val res = dealRepository.createOrder(OrderCreateRequest(dealId, qty, fulfillmentType))) {
                is NetworkResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        message = "Reservation placed (#${res.data.id.take(8)}). Seller will confirm shortly."
                    )
                    loadDeal(dealId)
                    loadOrders()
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

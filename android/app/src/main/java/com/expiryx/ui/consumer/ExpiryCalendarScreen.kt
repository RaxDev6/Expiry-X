package com.expiryx.ui.consumer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.expiryx.core.DateUtils
import com.expiryx.core.NetworkResult
import com.expiryx.core.RealtimeSyncClient
import com.expiryx.core.SyncEventTypes
import com.expiryx.data.remote.dto.CalendarDayEntryDto
import com.expiryx.data.repository.ConsumerRepository
import com.expiryx.ui.components.*
import com.expiryx.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject

data class ExpiryCalendarUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val yearMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val entriesByDate: Map<LocalDate, CalendarDayEntryDto> = emptyMap()
)

@HiltViewModel
class ExpiryCalendarViewModel @Inject constructor(
    private val consumerRepository: ConsumerRepository,
    private val realtimeSyncClient: RealtimeSyncClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExpiryCalendarUiState())
    val uiState: StateFlow<ExpiryCalendarUiState> = _uiState.asStateFlow()

    init {
        loadMonth(_uiState.value.yearMonth)
        viewModelScope.launch {
            realtimeSyncClient.events.collect { event ->
                if (event.eventType == SyncEventTypes.PRODUCT_EXPIRY_UPDATED) {
                    loadMonth(_uiState.value.yearMonth)
                }
            }
        }
    }

    fun loadMonth(yearMonth: YearMonth) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, yearMonth = yearMonth)
            when (val res = consumerRepository.getProducts()) {
                is NetworkResult.Success -> {
                    val map = res.data
                        .mapNotNull { product ->
                            runCatching { LocalDate.parse(product.expiryDate) to product }.getOrNull()
                        }
                        .filter { (date, _) -> YearMonth.from(date) == yearMonth }
                        .groupBy({ it.first }, { it.second })
                        .mapValues { (date, products) ->
                            CalendarDayEntryDto(
                                date = date.toString(),
                                total = products.size,
                                expiredCount = products.count { it.expiryStatus == "expired" },
                                expiringTodayCount = products.count { it.expiryStatus == "expiring_today" },
                                expiringSoonCount = products.count { it.expiryStatus == "expiring_soon" },
                                freshCount = products.count { it.expiryStatus == "fresh" },
                                products = products.sortedBy { it.name.lowercase() }
                            )
                        }
                    val currentSelected = _uiState.value.selectedDate
                    val nextSelected = if (YearMonth.from(currentSelected) == yearMonth) {
                        currentSelected
                    } else {
                        yearMonth.atDay(1)
                    }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        entriesByDate = map,
                        selectedDate = nextSelected
                    )
                }
                is NetworkResult.Error -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = res.message
                )
            }
        }
    }

    fun selectDate(date: LocalDate) {
        _uiState.value = _uiState.value.copy(selectedDate = date)
    }

    fun previousMonth() = loadMonth(_uiState.value.yearMonth.minusMonths(1))
    fun nextMonth() = loadMonth(_uiState.value.yearMonth.plusMonths(1))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpiryCalendarScreen(
    onBack: () -> Unit,
    onOpenProduct: (String) -> Unit,
    viewModel: ExpiryCalendarViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val monthTitle = "${state.yearMonth.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${state.yearMonth.year}"
    val firstDayOffset = state.yearMonth.atDay(1).dayOfWeek.value % 7 // Sun = 0
    val daysInMonth = state.yearMonth.lengthOfMonth()
    val selectedEntry = state.entriesByDate[state.selectedDate]
    val today = remember { LocalDate.now() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Expiry calendar") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Spacing.screenHorizontal)
        ) {
            ExpiryXCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = viewModel::previousMonth) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Previous month")
                    }
                    Text(monthTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = viewModel::nextMonth) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Next month")
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                val weekdays = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekdays.forEach { day ->
                        Text(
                            text = day,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.xs))
                val totalCells = ((firstDayOffset + daysInMonth + 6) / 7) * 7
                for (weekStart in 0 until totalCells step 7) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (offset in 0..6) {
                            val dayNum = weekStart + offset - firstDayOffset + 1
                            if (dayNum in 1..daysInMonth) {
                                val cellDate = state.yearMonth.atDay(dayNum)
                                val entry = state.entriesByDate[cellDate]
                                val isSelected = cellDate == state.selectedDate
                                val isToday = cellDate == today
                                val dotColor = when {
                                    entry == null -> null
                                    entry.expiredCount > 0 -> MaterialTheme.colorScheme.error
                                    entry.expiringTodayCount > 0 -> StatusTodayFg
                                    entry.expiringSoonCount > 0 -> StatusSoonFg
                                    else -> StatusFreshFg
                                }

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(2.dp)
                                        .clip(MaterialTheme.shapes.small)
                                        .background(
                                            when {
                                                isSelected -> MaterialTheme.colorScheme.primary
                                                isToday -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                                else -> MaterialTheme.colorScheme.surface
                                            }
                                        )
                                        .then(
                                            if (isToday && !isSelected) {
                                                Modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), MaterialTheme.shapes.small)
                                            } else Modifier
                                        )
                                        .clickable { viewModel.selectDate(cellDate) }
                                        .padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = dayNum.toString(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = when {
                                            isSelected -> MaterialTheme.colorScheme.onPrimary
                                            else -> MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    if (dotColor != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(if (isSelected) MaterialTheme.colorScheme.onPrimary else dotColor)
                                        )
                                    } else {
                                        Spacer(Modifier.height(5.dp))
                                    }
                                }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(Spacing.md))
            Text(
                text = "Expiring on ${state.selectedDate}",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(Spacing.sm))

            when {
                state.isLoading && state.entriesByDate.isEmpty() -> LoadingStateView()
                state.error != null -> ErrorStateView(state.error!!, { viewModel.loadMonth(state.yearMonth) })
                selectedEntry == null || selectedEntry.products.isEmpty() -> ExpiryXCard {
                    Text(
                        "No products expiring on this date.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                else -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    contentPadding = PaddingValues(bottom = Spacing.xl)
                ) {
                    items(selectedEntry.products, key = { it.id }) { product ->
                        ExpiryXCard(onClick = { onOpenProduct(product.id) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(product.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${product.quantity} ${product.unit} · ${DateUtils.formatDaysLabel(product.daysUntilExpiry)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                ExpiryStatusBadge(product.expiryStatus)
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.expiryx.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.expiryx.core.NetworkResult
import com.expiryx.data.remote.dto.*
import com.expiryx.data.repository.AdminRepository
import com.expiryx.ui.components.*
import com.expiryx.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AdminUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val stats: AdminPlatformStatsDto? = null,
    val users: List<AdminUserDto> = emptyList(),
    val reports: List<ProductReportDto> = emptyList()
)

@HiltViewModel
class AdminViewModel @Inject constructor(
    private val repo: AdminRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(AdminUiState())
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    fun loadAll() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val s = repo.getStats()
            val u = repo.getUsers()
            val r = repo.getReports()
            _uiState.value = AdminUiState(
                isLoading = false,
                stats = (s as? NetworkResult.Success)?.data,
                users = (u as? NetworkResult.Success)?.data ?: emptyList(),
                reports = (r as? NetworkResult.Success)?.data ?: emptyList(),
                error = (s as? NetworkResult.Error)?.message
            )
        }
    }

    fun verifySeller(sellerId: String, status: String) {
        viewModelScope.launch {
            repo.verifySeller(sellerId, status)
            loadAll()
        }
    }

    fun updateUserStatus(userId: String, status: String) {
        viewModelScope.launch {
            repo.updateUserStatus(userId, status)
            loadAll()
        }
    }

    fun resolveReport(reportId: String, removeDeal: Boolean) {
        viewModelScope.launch {
            repo.resolveReport(reportId, "resolved", removeDeal, "Reviewed by admin")
            loadAll()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDashboardScreen(
    onLogout: () -> Unit,
    viewModel: AdminViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadAll() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ExpiryX Admin") },
                actions = { TextButton(onClick = onLogout) { Text("Sign out") } }
            )
        }
    ) { padding ->
        when {
            state.isLoading && state.stats == null -> LoadingStateView(modifier = Modifier.padding(padding))
            state.error != null && state.stats == null -> ErrorStateView(state.error!!, { viewModel.loadAll() }, Modifier.padding(padding))
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                state.stats?.let { st ->
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            MetricTile("Users", st.totalUsers.toString(), Modifier.weight(1f))
                            MetricTile("Sellers", st.totalSellers.toString(), Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            MetricTile("Pending verif.", st.pendingSellerVerifications.toString(), Modifier.weight(1f))
                            MetricTile("Open reports", st.openReports.toString(), Modifier.weight(1f))
                        }
                    }
                }
                item { Text("Accounts & Seller Verification", style = MaterialTheme.typography.titleMedium) }
                items(state.users, key = { it.id }) { user ->
                    ExpiryXCard {
                        Text(user.businessName ?: user.displayName, style = MaterialTheme.typography.titleSmall)
                        Text("${user.email} · ${user.role} · ${user.status}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(Spacing.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            if (user.role == "seller" && user.verificationStatus == "pending") {
                                OutlinedButton(onClick = { viewModel.verifySeller(user.id, "approved") }) { Text("Approve") }
                                OutlinedButton(onClick = { viewModel.verifySeller(user.id, "rejected") }) { Text("Reject") }
                            }
                            if (user.role != "admin") {
                                val nextStatus = if (user.status == "suspended") "active" else "suspended"
                                OutlinedButton(onClick = { viewModel.updateUserStatus(user.id, nextStatus) }) {
                                    Text(if (user.status == "suspended") "Activate" else "Suspend")
                                }
                            }
                        }
                    }
                }
                if (state.reports.isNotEmpty()) {
                    item { Text("Reported listings", style = MaterialTheme.typography.titleMedium) }
                    items(state.reports, key = { it.id }) { rep ->
                        ExpiryXCard {
                            Text(rep.dealTitle ?: "Listing", style = MaterialTheme.typography.titleSmall)
                            Text("${rep.reason} · ${rep.status}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (rep.status == "open") {
                                Spacer(Modifier.height(Spacing.sm))
                                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                    OutlinedButton(onClick = { viewModel.resolveReport(rep.id, false) }) { Text("Dismiss") }
                                    OutlinedButton(onClick = { viewModel.resolveReport(rep.id, true) }) { Text("Remove deal") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.expiryx.ui.seller

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expiryx.core.Validators
import com.expiryx.data.remote.dto.InventoryUpdateRequest
import com.expiryx.ui.components.ExpiryXPrimaryButton
import com.expiryx.ui.components.ExpiryXTextField
import com.expiryx.ui.components.LoadingStateView
import com.expiryx.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditInventoryScreen(
    inventoryId: String,
    onBack: () -> Unit,
    viewModel: SellerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var name by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Food") }
    var sku by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("unit") }
    var lowStock by remember { mutableStateOf("5") }
    var description by remember { mutableStateOf("") }
    var hydrated by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(inventoryId) { viewModel.loadInventoryDetail(inventoryId) }

    LaunchedEffect(state.selectedInventory) {
        val inv = state.selectedInventory ?: return@LaunchedEffect
        if (!hydrated && inv.id == inventoryId) {
            name = inv.name
            brand = inv.brand ?: ""
            category = inv.category?.name ?: "Food"
            sku = inv.sku ?: ""
            barcode = inv.barcode ?: ""
            unit = inv.unit
            lowStock = inv.lowStockThreshold
            description = inv.description ?: ""
            hydrated = true
        }
    }

    LaunchedEffect(state.actionCompleted) {
        if (state.actionCompleted) {
            viewModel.consumeActionFlag()
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Edit Inventory") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (state.isLoading && !hydrated) {
            LoadingStateView(modifier = Modifier.padding(padding))
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                ExpiryXTextField(name, { name = it }, "Product name *")
                ExpiryXTextField(brand, { brand = it }, "Brand")
                ExpiryXTextField(category, { category = it }, "Category")
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    ExpiryXTextField(sku, { sku = it }, "SKU", Modifier.weight(1f))
                    ExpiryXTextField(unit, { unit = it }, "Unit", Modifier.weight(1f))
                }
                ExpiryXTextField(barcode, { barcode = it }, "Barcode")
                ExpiryXTextField(
                    lowStock,
                    { lowStock = it },
                    "Low-stock alert threshold",
                    keyboardType = KeyboardType.Decimal
                )
                ExpiryXTextField(
                    description,
                    { description = it },
                    "Description",
                    singleLine = false,
                    maxLines = 3
                )
                (err ?: state.error)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                ExpiryXPrimaryButton(
                    text = "Save changes",
                    loading = state.isLoading,
                    onClick = {
                        when {
                            name.isBlank() -> err = "Product name is required"
                            !Validators.isNonNegativeNumber(lowStock) -> err = "Low-stock threshold must be >= 0"
                            else -> {
                                err = null
                                viewModel.updateInventory(
                                    inventoryId,
                                    InventoryUpdateRequest(
                                        name = name.trim(),
                                        brand = brand.ifBlank { null },
                                        categoryName = category.ifBlank { null },
                                        sku = sku.ifBlank { null },
                                        barcode = barcode.ifBlank { null },
                                        unit = unit.ifBlank { "unit" },
                                        description = description.ifBlank { null },
                                        lowStockThreshold = lowStock.trim()
                                    )
                                )
                            }
                        }
                    }
                )
            }
        }
    }
}

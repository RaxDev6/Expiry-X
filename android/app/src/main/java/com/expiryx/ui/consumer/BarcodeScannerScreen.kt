package com.expiryx.ui.consumer

import androidx.compose.runtime.Composable
import com.expiryx.scanner.ScanTargetMode
import com.expiryx.ui.scanner.ExpiryXScannerScreen

/**
 * Backwards-compatible wrapper delegating to the unified full-screen
 * [ExpiryXScannerScreen] powered by CameraX and bundled ML Kit models.
 */
@Composable
fun BarcodeScannerScreen(
    onBarcodeScanned: (String) -> Unit,
    onBack: () -> Unit
) {
    ExpiryXScannerScreen(
        targetMode = ScanTargetMode.CONSUMER,
        onScanReady = { result ->
            result.effectiveBarcode?.let(onBarcodeScanned) ?: onBack()
        },
        onEnterManually = onBack,
        onBack = onBack
    )
}

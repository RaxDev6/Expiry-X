package com.expiryx.ui.scanner

import androidx.lifecycle.ViewModel
import com.expiryx.scanner.ScanSessionResult
import com.expiryx.scanner.ScanSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class ScannerHandoffViewModel @Inject constructor(
    private val scanSessionStore: ScanSessionStore
) : ViewModel() {
    fun stageScanResult(result: ScanSessionResult) {
        scanSessionStore.setPendingScan(result)
    }
}

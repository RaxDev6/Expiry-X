package com.expiryx.scanner

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory handoff store between the full-screen scanner and the editable
 * confirmation screen so rich OCR data, GS1 metadata, and preview paths are
 * preserved cleanly without encoding large payloads into navigation routes.
 */
@Singleton
class ScanSessionStore @Inject constructor() {
    private val _pendingScan = MutableStateFlow<ScanSessionResult?>(null)
    val pendingScan: StateFlow<ScanSessionResult?> = _pendingScan.asStateFlow()

    fun setPendingScan(result: ScanSessionResult) {
        _pendingScan.value = result
    }

    fun consumePendingScan(): ScanSessionResult? = _pendingScan.value

    fun clear() {
        _pendingScan.value = null
    }
}

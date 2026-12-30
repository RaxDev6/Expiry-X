package com.expiryx.data.repository

import com.expiryx.core.NetworkResult
import com.expiryx.core.safeApiCall
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.data.remote.dto.OcrLineInputDto
import com.expiryx.data.remote.dto.RecognitionBarcodeLookupDto
import com.expiryx.data.remote.dto.RecognitionBarcodeRequest
import com.expiryx.data.remote.dto.RecognitionResultDto
import com.expiryx.data.remote.dto.TextRecognitionRequest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RecognitionRepository @Inject constructor(
    private val api: ExpiryXApi
) {
    suspend fun recognizeImage(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        referenceDate: String? = null
    ): NetworkResult<RecognitionResultDto> {
        val body = bytes.toRequestBody(mimeType.toMediaTypeOrNull())
        val part = MultipartBody.Part.createFormData("file", fileName, body)
        return safeApiCall { api.recognizeProductImage(part, referenceDate) }
    }

    suspend fun parseText(
        rawText: String? = null,
        lines: List<OcrLineInputDto> = emptyList(),
        referenceDate: String? = null
    ): NetworkResult<RecognitionResultDto> =
        safeApiCall {
            api.parseRecognizedText(
                TextRecognitionRequest(
                    rawText = rawText,
                    lines = lines,
                    referenceDate = referenceDate
                )
            )
        }

    suspend fun lookupBarcode(
        barcode: String,
        mode: String = "consumer",
        expiryDate: String? = null,
        allowExternalLookup: Boolean = true
    ): NetworkResult<RecognitionBarcodeLookupDto> =
        safeApiCall {
            api.recognitionBarcodeLookup(
                RecognitionBarcodeRequest(
                    barcode = barcode,
                    mode = mode,
                    expiryDate = expiryDate,
                    allowExternalLookup = allowExternalLookup
                )
            )
        }
}

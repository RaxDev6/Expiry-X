package com.expiryx.core

import com.google.gson.JsonParser
import retrofit2.HttpException
import java.io.IOException

sealed class NetworkResult<out T> {
    data class Success<T>(val data: T) : NetworkResult<T>()
    data class Error(val message: String, val code: Int? = null) : NetworkResult<Nothing>()
}

suspend fun <T> safeApiCall(block: suspend () -> T): NetworkResult<T> {
    return try {
        NetworkResult.Success(block())
    } catch (e: HttpException) {
        val raw = try {
            e.response()?.errorBody()?.string()
        } catch (_: Exception) {
            null
        }
        val parsedMsg = raw?.let {
            try {
                val obj = JsonParser.parseString(it).asJsonObject
                obj.getAsJsonObject("error")?.get("message")?.asString
                    ?: obj.get("detail")?.asString
            } catch (_: Exception) {
                null
            }
        }
        NetworkResult.Error(
            message = parsedMsg ?: "Request failed (${e.code()})",
            code = e.code()
        )
    } catch (_: IOException) {
        NetworkResult.Error(message = "Network unavailable. Showing offline data when available.")
    } catch (e: Exception) {
        NetworkResult.Error(message = e.message ?: "Unexpected error occurred")
    }
}

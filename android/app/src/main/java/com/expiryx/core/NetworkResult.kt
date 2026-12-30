package com.expiryx.core

import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

sealed class NetworkResult<out T> {
    data class Success<T>(val data: T) : NetworkResult<T>()
    data class Error(val message: String, val code: Int? = null) : NetworkResult<Nothing>()
}

suspend fun <T> safeApiCall(block: suspend () -> T): NetworkResult<T> {
    return try {
        NetworkResult.Success(block())
    } catch (e: CancellationException) {
        throw e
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
        val fallback = when (e.code()) {
            401 -> "Session expired. Please sign in again."
            403 -> "You do not have permission to perform this action."
            404 -> "Requested item was not found."
            409 -> "This item already exists."
            429 -> "Too many requests. Please wait a moment and try again."
            in 500..599 -> "Server error (${e.code()}). Please try again shortly."
            else -> "Request failed (${e.code()})"
        }
        NetworkResult.Error(
            message = parsedMsg ?: fallback,
            code = e.code()
        )
    } catch (_: SocketTimeoutException) {
        NetworkResult.Error(message = "Request timed out. Check your connection and try again.")
    } catch (_: UnknownHostException) {
        NetworkResult.Error(message = "Cannot reach ExpiryX server. You appear to be offline.")
    } catch (_: IOException) {
        NetworkResult.Error(message = "Network unavailable. Showing offline data when available.")
    } catch (e: Exception) {
        NetworkResult.Error(message = e.message ?: "Unexpected error occurred")
    }
}

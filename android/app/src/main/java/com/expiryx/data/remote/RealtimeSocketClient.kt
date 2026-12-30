package com.expiryx.data.remote

import com.expiryx.core.Constants
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

data class RealtimeEvent(
    val event: String,
    val dealId: String? = null,
    val status: String? = null,
    val raw: String = ""
)

@Singleton
class RealtimeSocketClient @Inject constructor(
    @Named("refreshClient") private val client: OkHttpClient
) {
    private fun toWsBaseUrl(httpBaseUrl: String): String {
        val trimmed = httpBaseUrl.trimEnd('/')
        return when {
            trimmed.startsWith("https://") -> "wss://" + trimmed.removePrefix("https://")
            trimmed.startsWith("http://") -> "ws://" + trimmed.removePrefix("http://")
            else -> trimmed
        }
    }

    fun observeMarketplaceEvents(): Flow<RealtimeEvent> = openSocket(
        "${toWsBaseUrl(Constants.API_BASE_URL)}/ws/marketplace"
    )

    fun observeSellerEvents(accessToken: String): Flow<RealtimeEvent> = openSocket(
        "${toWsBaseUrl(Constants.API_BASE_URL)}/ws/seller?token=$accessToken"
    )

    private fun openSocket(url: String): Flow<RealtimeEvent> = callbackFlow {
        val request = Request.Builder().url(url).build()
        val socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val json = JSONObject(text)
                        val data = json.optJSONObject("data")
                        trySend(
                            RealtimeEvent(
                                event = json.optString("event", "unknown"),
                                dealId = data?.optString("deal_id")?.ifBlank { null },
                                status = data?.optString("status")?.ifBlank { null },
                                raw = text
                            )
                        )
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    // Fail silently; UI still supports pull/manual refresh.
                }
            }
        )
        awaitClose { socket.close(1000, "closed") }
    }
}

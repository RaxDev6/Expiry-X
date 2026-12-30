package com.expiryx.data.remote

import com.expiryx.BuildConfig
import com.expiryx.core.SessionManager
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight WebSocket client for real-time cross-platform synchronization
 * between Android and Web Consumer clients.
 */
@Singleton
class ConsumerSyncManager @Inject constructor(
    private val sessionManager: SessionManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient()
    private var webSocket: WebSocket? = null
    private var activeToken: String? = null

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun connectIfNeeded() {
        scope.launch {
            val token = sessionManager.getAccessToken()
            if (token.isNullOrBlank()) {
                disconnect()
                return@launch
            }
            if (token == activeToken && webSocket != null) return@launch

            disconnect()
            activeToken = token
            val wsBase = BuildConfig.API_BASE_URL
                .replace("https://", "wss://")
                .replace("http://", "ws://")
                .trimEnd('/')
            val url = "$wsBase/ws/consumer?token=$token"
            val request = Request.Builder().url(url).build()

            webSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val obj = JsonParser.parseString(text).asJsonObject
                        val event = obj.get("event")?.asString
                        if (!event.isNullOrBlank() && event != "pong") {
                            _events.tryEmit(event)
                        }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (this@ConsumerSyncManager.webSocket === webSocket) {
                        this@ConsumerSyncManager.webSocket = null
                        activeToken = null
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (this@ConsumerSyncManager.webSocket === webSocket) {
                        this@ConsumerSyncManager.webSocket = null
                        activeToken = null
                    }
                }
            })
        }
    }

    fun disconnect() {
        webSocket?.close(1000, "Session closed")
        webSocket = null
        activeToken = null
    }
}

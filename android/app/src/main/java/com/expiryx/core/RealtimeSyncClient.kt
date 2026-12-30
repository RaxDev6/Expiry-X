package com.expiryx.core

import com.expiryx.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.LinkedHashSet
import javax.inject.Inject
import javax.inject.Singleton

data class SyncEvent(
    val eventId: String,
    val eventType: String,
    val entityType: String,
    val entityId: String?,
    val timestamp: String,
    val payloadJson: String
)

/**
 * Authenticated WebSocket real-time sync client with automatic reconnect
 * and event-ID deduplication.
 */
@Singleton
class RealtimeSyncClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val sessionManager: SessionManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var pingJob: Job? = null
    private var shouldRun = false
    private var attempt = 0
    private val seenEventIds = LinkedHashSet<String>()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _events = MutableSharedFlow<SyncEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<SyncEvent> = _events.asSharedFlow()

    fun start() {
        if (shouldRun) return
        shouldRun = true
        connect()
    }

    fun stop() {
        shouldRun = false
        reconnectJob?.cancel()
        pingJob?.cancel()
        webSocket?.close(1000, "Client disconnecting")
        webSocket = null
        _connected.value = false
    }

    private fun buildWsUrl(token: String): String {
        val base = BuildConfig.API_BASE_URL.trimEnd('/')
        val wsBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        return "$wsBase/ws?token=$token"
    }

    private fun connect() {
        scope.launch {
            val token = sessionManager.getAccessToken()
            if (token.isNullOrBlank()) {
                scheduleReconnect()
                return@launch
            }
            val request = Request.Builder().url(buildWsUrl(token)).build()
            webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    attempt = 0
                    _connected.value = true
                    startKeepAlive(webSocket)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val obj = JSONObject(text)
                        val type = obj.optString("event_type")
                        if (type == "pong" || type == "connection.ready") return
                        val eventId = obj.optString("event_id")
                        if (eventId.isNotBlank()) {
                            synchronized(seenEventIds) {
                                if (!seenEventIds.add(eventId)) return
                                if (seenEventIds.size > 500) {
                                    val it = seenEventIds.iterator()
                                    if (it.hasNext()) { it.next(); it.remove() }
                                }
                            }
                        }
                        _events.tryEmit(
                            SyncEvent(
                                eventId = eventId,
                                eventType = type,
                                entityType = obj.optString("entity_type"),
                                entityId = obj.optString("entity_id").ifBlank { null },
                                timestamp = obj.optString("timestamp"),
                                payloadJson = obj.optJSONObject("payload")?.toString() ?: "{}"
                            )
                        )
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    _connected.value = false
                    pingJob?.cancel()
                    scheduleReconnect()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    _connected.value = false
                    pingJob?.cancel()
                    scheduleReconnect()
                }
            })
        }
    }

    private fun startKeepAlive(ws: WebSocket) {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (shouldRun) {
                delay(25_000)
                ws.send("ping")
            }
        }
    }

    private fun scheduleReconnect() {
        if (!shouldRun) return
        reconnectJob?.cancel()
        val delayMs = (1_000L shl attempt.coerceAtMost(5)).coerceAtMost(30_000L)
        attempt++
        reconnectJob = scope.launch {
            delay(delayMs)
            if (shouldRun) connect()
        }
    }
}

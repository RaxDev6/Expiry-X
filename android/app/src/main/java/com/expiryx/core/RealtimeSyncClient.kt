package com.expiryx.core

import com.expiryx.BuildConfig
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.data.remote.dto.RefreshTokenRequest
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.time.Instant
import java.util.LinkedHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.random.Random

enum class RealtimeConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING
}

data class SyncEvent(
    val version: Int = 1,
    val eventId: String,
    val eventType: String,
    val entityType: String,
    val entityId: String?,
    val scope: String = "user",
    val sequence: Long = 0L,
    val timestamp: String,
    val payloadJson: String
)

object SyncEventTypes {
    const val INVENTORY_CREATED = "inventory.created"
    const val INVENTORY_UPDATED = "inventory.updated"
    const val INVENTORY_DELETED = "inventory.deleted"
    const val BATCH_CREATED = "batch.created"
    const val BATCH_UPDATED = "batch.updated"
    const val DEAL_CREATED = "deal.created"
    const val DEAL_UPDATED = "deal.updated"
    const val DEAL_DELETED = "deal.deleted"
    const val ORDER_CREATED = "order.created"
    const val ORDER_UPDATED = "order.updated"
    const val PRODUCT_EXPIRY_UPDATED = "product.expiry.updated"
    const val PROFILE_UPDATED = "profile.updated"
    const val NOTIFICATION_CREATED = "notification.created"

    val SELLER_ONLY = setOf(
        INVENTORY_CREATED,
        INVENTORY_UPDATED,
        INVENTORY_DELETED,
        BATCH_CREATED,
        BATCH_UPDATED
    )

    val MARKETPLACE_EVENTS = setOf(
        DEAL_CREATED,
        DEAL_UPDATED,
        DEAL_DELETED
    )

    val ORDER_EVENTS = setOf(
        ORDER_CREATED,
        ORDER_UPDATED
    )
}

/**
 * Pure Kotlin processor enforcing event deduplication, stale-event rejection,
 * and client-side role isolation (defense in depth).
 */
class SyncEventProcessor(
    private val maxSeenEvents: Int = 500,
    private val maxTrackedEntities: Int = 500
) {
    private val lock = Any()
    private val seenEventIds = LinkedHashMap<String, Boolean>(maxSeenEvents, 0.75f, true)
    private val lastSeqByEntity = LinkedHashMap<String, Long>(maxTrackedEntities, 0.75f, true)
    private val lastTimestampByEntity = LinkedHashMap<String, Instant>(maxTrackedEntities, 0.75f, true)

    fun accept(event: SyncEvent, currentRole: String?): Boolean {
        if (event.eventType.isBlank()) return false

        // Defense-in-depth role check
        if (event.eventType in SyncEventTypes.SELLER_ONLY &&
            currentRole != "seller" && currentRole != "admin"
        ) {
            return false
        }

        val parsedTs = runCatching { Instant.parse(event.timestamp) }.getOrNull()

        synchronized(lock) {
            // 1. Deduplicate by eventId
            if (event.eventId.isNotBlank()) {
                if (seenEventIds.containsKey(event.eventId)) return false
                seenEventIds[event.eventId] = true
                while (seenEventIds.size > maxSeenEvents) {
                    val it = seenEventIds.entries.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
            }

            // 2. Reject stale events for the same entity (by monotonic sequence or timestamp)
            val entityKey = if (!event.entityId.isNullOrBlank() && event.entityType.isNotBlank()) {
                "${event.entityType}:${event.entityId}"
            } else {
                null
            }
            if (entityKey != null) {
                if (event.sequence > 0L) {
                    val prevSeq = lastSeqByEntity[entityKey]
                    if (prevSeq != null && event.sequence < prevSeq) {
                        return false
                    }
                    lastSeqByEntity[entityKey] = event.sequence
                }
                if (parsedTs != null) {
                    val prevTs = lastTimestampByEntity[entityKey]
                    if (prevTs != null && parsedTs.isBefore(prevTs)) {
                        return false
                    }
                    lastTimestampByEntity[entityKey] = parsedTs
                }
                while (lastSeqByEntity.size > maxTrackedEntities) {
                    val it = lastSeqByEntity.entries.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
                while (lastTimestampByEntity.size > maxTrackedEntities) {
                    val it = lastTimestampByEntity.entries.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
            }
        }
        return true
    }

    fun clear() {
        synchronized(lock) {
            seenEventIds.clear()
            lastSeqByEntity.clear()
            lastTimestampByEntity.clear()
        }
    }
}

/**
 * Authenticated WebSocket real-time sync client with:
 * - Authorization Bearer header (no token in query string)
 * - Automatic reconnect with exponential backoff + jitter
 * - Token refresh attempt on 4401 closure
 * - Heartbeat ping/pong and dead-connection detection
 * - Foreground/background lifecycle awareness
 * - Deduplication, stale-event rejection, and role isolation
 * - Reconnect signal so ViewModels re-fetch authoritative DB state via REST
 */
@Singleton
class RealtimeSyncClient @Inject constructor(
    @Named("refreshClient") private val okHttpClient: OkHttpClient,
    @Named("refreshApi") private val refreshApi: ExpiryXApi,
    private val sessionManager: SessionManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val processor = SyncEventProcessor()

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var reconnectJob: Job? = null
    @Volatile private var heartbeatJob: Job? = null
    @Volatile private var isForeground = false
    @Volatile private var shouldRun = false
    @Volatile private var attempt = 0
    @Volatile private var lastMessageAtMs = 0L
    @Volatile private var hasEverConnected = false
    @Volatile private var activeToken: String? = null
    @Volatile private var activeRole: String? = null
    @Volatile private var activeUserId: String? = null
    @Volatile private var refreshAttempted = false

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _connectionState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
    val connectionState: StateFlow<RealtimeConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<SyncEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<SyncEvent> = _events.asSharedFlow()

    private val _reconnected = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val reconnected: SharedFlow<Unit> = _reconnected.asSharedFlow()

    init {
        scope.launch {
            sessionManager.sessionFlow
                .map { Triple(it.accessToken, it.userId, it.role) }
                .distinctUntilChanged()
                .collect { (token, userId, role) ->
                    val identityChanged = userId != activeUserId || role != activeRole
                    activeToken = token
                    activeUserId = userId
                    activeRole = role

                    if (token.isNullOrBlank()) {
                        processor.clear()
                        hasEverConnected = false
                        stopInternal()
                    } else if (isForeground) {
                        if (identityChanged) {
                            processor.clear()
                            hasEverConnected = false
                            stopInternal()
                        }
                        shouldRun = true
                        refreshAttempted = false
                        if (webSocket == null) {
                            connect()
                        }
                    }
                }
        }
    }

    fun onAppForeground() {
        isForeground = true
        if (!activeToken.isNullOrBlank()) {
            shouldRun = true
            attempt = 0
            refreshAttempted = false
            if (webSocket == null) {
                connect()
            }
        }
    }

    fun onAppBackground() {
        isForeground = false
        stopInternal()
    }

    fun start() {
        onAppForeground()
    }

    fun stop() {
        onAppBackground()
    }

    private fun stopInternal() {
        shouldRun = false
        reconnectJob?.cancel()
        reconnectJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        val ws = webSocket
        webSocket = null
        ws?.close(1000, "Client disconnecting")
        _connected.value = false
        _connectionState.value = RealtimeConnectionState.DISCONNECTED
    }

    private fun buildWsUrl(): String {
        val base = BuildConfig.API_BASE_URL.trimEnd('/')
        val wsBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        return "$wsBase/ws"
    }

    private fun connect() {
        if (!shouldRun || !isForeground) return
        val existing = webSocket
        if (existing != null) return

        scope.launch {
            val token = sessionManager.getAccessToken()
            if (token.isNullOrBlank()) {
                _connectionState.value = RealtimeConnectionState.DISCONNECTED
                return@launch
            }
            activeToken = token
            _connectionState.value = if (hasEverConnected) {
                RealtimeConnectionState.RECONNECTING
            } else {
                RealtimeConnectionState.CONNECTING
            }

            val request = Request.Builder()
                .url(buildWsUrl())
                .header("Authorization", "Bearer $token")
                .build()

            val socket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    if (webSocket !== ws) return
                    val wasReconnect = hasEverConnected
                    hasEverConnected = true
                    attempt = 0
                    refreshAttempted = false
                    lastMessageAtMs = System.currentTimeMillis()
                    _connected.value = true
                    _connectionState.value = RealtimeConnectionState.CONNECTED
                    startHeartbeat(ws)
                    if (wasReconnect) {
                        _reconnected.tryEmit(Unit)
                    }
                }

                override fun onMessage(ws: WebSocket, text: String) {
                    if (webSocket !== ws) return
                    lastMessageAtMs = System.currentTimeMillis()
                    handleIncomingMessage(ws, text)
                }

                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                    if (webSocket === ws) {
                        webSocket = null
                    }
                    _connected.value = false
                    heartbeatJob?.cancel()
                    handleClosure(code)
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    if (webSocket === ws) {
                        webSocket = null
                    }
                    _connected.value = false
                    heartbeatJob?.cancel()
                    val code = response?.code ?: 0
                    if (code == 401) {
                        handleClosure(4401)
                    } else {
                        scheduleReconnect()
                    }
                }
            })
            webSocket = socket
        }
    }

    private fun handleIncomingMessage(ws: WebSocket, text: String) {
        runCatching {
            val obj = JSONObject(text)
            val type = obj.optString("event_type").ifBlank { obj.optString("event") }
            when (type) {
                "ping" -> {
                    ws.send("""{"event_type":"pong"}""")
                    return
                }
                "pong", "connection.ready", "subscribed" -> return
            }

            val event = SyncEvent(
                version = obj.optInt("version", 1),
                eventId = obj.optString("event_id"),
                eventType = type,
                entityType = obj.optString("entity_type"),
                entityId = obj.optString("entity_id").ifBlank { null },
                scope = obj.optString("scope", "user"),
                sequence = obj.optLong("sequence", 0L),
                timestamp = obj.optString("timestamp"),
                payloadJson = obj.optJSONObject("payload")?.toString() ?: "{}"
            )
            if (processor.accept(event, activeRole)) {
                _events.tryEmit(event)
            }
        }
    }

    private fun handleClosure(code: Int) {
        if (!shouldRun || !isForeground) {
            _connectionState.value = RealtimeConnectionState.DISCONNECTED
            return
        }
        when (code) {
            4403 -> {
                // Forbidden / suspended / role mismatch — do not spin reconnect loop.
                _connectionState.value = RealtimeConnectionState.DISCONNECTED
            }
            4401 -> {
                if (!refreshAttempted) {
                    refreshAttempted = true
                    scope.launch {
                        val rt = sessionManager.getRefreshToken()
                        if (rt.isNullOrBlank()) {
                            _connectionState.value = RealtimeConnectionState.DISCONNECTED
                            return@launch
                        }
                        val refreshed = runCatching {
                            val tokens = refreshApi.refresh(RefreshTokenRequest(rt))
                            sessionManager.updateTokens(tokens.accessToken, tokens.refreshToken)
                            true
                        }.getOrDefault(false)
                        if (refreshed && shouldRun && isForeground) {
                            connect()
                        } else {
                            _connectionState.value = RealtimeConnectionState.DISCONNECTED
                        }
                    }
                } else {
                    _connectionState.value = RealtimeConnectionState.DISCONNECTED
                }
            }
            else -> scheduleReconnect()
        }
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (shouldRun && isForeground && webSocket === ws) {
                delay(25_000L)
                val idleMs = System.currentTimeMillis() - lastMessageAtMs
                if (idleMs > 75_000L) {
                    ws.cancel()
                    return@launch
                }
                val sent = runCatching { ws.send("""{"event_type":"ping"}""") }.getOrDefault(false)
                if (!sent) {
                    ws.cancel()
                    return@launch
                }
            }
        }
    }

    private fun scheduleReconnect() {
        if (!shouldRun || !isForeground) {
            _connectionState.value = RealtimeConnectionState.DISCONNECTED
            return
        }
        _connectionState.value = RealtimeConnectionState.RECONNECTING
        reconnectJob?.cancel()
        val expDelay = (1_000L shl attempt.coerceAtMost(5)).coerceAtMost(30_000L)
        val jitter = Random.nextLong(0L, 500L)
        attempt++
        reconnectJob = scope.launch {
            delay(expDelay + jitter)
            if (shouldRun && isForeground && webSocket == null) {
                connect()
            }
        }
    }
}

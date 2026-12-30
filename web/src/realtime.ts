import { getStoredToken, getWsUrl, tryRefreshToken } from "./api";
import type { RealtimeConnectionState, RealtimeSyncEvent } from "./types";

const HEARTBEAT_INTERVAL_MS = 25_000;
const HEARTBEAT_TIMEOUT_MS = 75_000;
const MAX_RECONNECT_DELAY_MS = 30_000;
const MAX_SEEN_EVENTS = 500;
const MAX_TRACKED_ENTITIES = 500;
const VALID_SUBPROTOCOL_TOKEN_RE = /^[A-Za-z0-9\-_.~]+$/;

const SELLER_ONLY_EVENTS = new Set([
  "inventory.created",
  "inventory.updated",
  "inventory.deleted",
  "batch.created",
  "batch.updated",
]);

export const REALTIME_EVENTS = {
  INVENTORY_CREATED: "inventory.created",
  INVENTORY_UPDATED: "inventory.updated",
  INVENTORY_DELETED: "inventory.deleted",
  BATCH_CREATED: "batch.created",
  BATCH_UPDATED: "batch.updated",
  DEAL_CREATED: "deal.created",
  DEAL_UPDATED: "deal.updated",
  DEAL_DELETED: "deal.deleted",
  ORDER_CREATED: "order.created",
  ORDER_UPDATED: "order.updated",
  PRODUCT_EXPIRY_UPDATED: "product.expiry.updated",
  PROFILE_UPDATED: "profile.updated",
  NOTIFICATION_CREATED: "notification.created",
} as const;

export interface RealtimeListeners {
  onEvent?: (event: RealtimeSyncEvent) => void;
  onReconnect?: () => void;
  onStateChange?: (state: RealtimeConnectionState) => void;
}

/**
 * Pure event processor handling deduplication, stale-event rejection,
 * and client-side role isolation (defense in depth).
 */
export class EventDeduplicator {
  private seenIds = new Map<string, number>();
  private lastSeqByEntity = new Map<string, number>();
  private lastTsByEntity = new Map<string, number>();

  accept(event: RealtimeSyncEvent, currentRole: string | null): boolean {
    if (!event.event_type) return false;

    // Defense-in-depth role isolation
    if (
      SELLER_ONLY_EVENTS.has(event.event_type) &&
      currentRole !== "seller" &&
      currentRole !== "admin"
    ) {
      return false;
    }

    // 1. Deduplicate by event_id
    if (event.event_id) {
      if (this.seenIds.has(event.event_id)) return false;
      this.seenIds.set(event.event_id, Date.now());
      while (this.seenIds.size > MAX_SEEN_EVENTS) {
        const oldestKey = this.seenIds.keys().next().value;
        if (oldestKey === undefined) break;
        this.seenIds.delete(oldestKey);
      }
    }

    // 2. Reject stale events for the same entity (by monotonic sequence or timestamp)
    if (event.entity_type && event.entity_id) {
      const entityKey = `${event.entity_type}:${event.entity_id}`;
      if (event.sequence > 0) {
        const prevSeq = this.lastSeqByEntity.get(entityKey);
        if (prevSeq !== undefined && event.sequence < prevSeq) {
          return false;
        }
        this.lastSeqByEntity.set(entityKey, event.sequence);
      }

      const parsedTs = event.timestamp ? Date.parse(event.timestamp) : Number.NaN;
      if (!Number.isNaN(parsedTs)) {
        const prevTs = this.lastTsByEntity.get(entityKey);
        if (prevTs !== undefined && parsedTs < prevTs) {
          return false;
        }
        this.lastTsByEntity.set(entityKey, parsedTs);
      }

      while (this.lastSeqByEntity.size > MAX_TRACKED_ENTITIES) {
        const oldest = this.lastSeqByEntity.keys().next().value;
        if (oldest === undefined) break;
        this.lastSeqByEntity.delete(oldest);
      }
      while (this.lastTsByEntity.size > MAX_TRACKED_ENTITIES) {
        const oldest = this.lastTsByEntity.keys().next().value;
        if (oldest === undefined) break;
        this.lastTsByEntity.delete(oldest);
      }
    }

    return true;
  }

  clear() {
    this.seenIds.clear();
    this.lastSeqByEntity.clear();
    this.lastTsByEntity.clear();
  }
}

class ExpiryXRealtimeClient {
  private ws: WebSocket | null = null;
  private reconnectTimer: number | null = null;
  private heartbeatTimer: number | null = null;
  private attempt = 0;
  private lastMessageAt = 0;
  private hasEverConnected = false;
  private activeRole: string | null = null;
  private activeMode: "auth" | "marketplace" | null = null;
  private refreshAttempted = false;
  private shouldRun = false;
  private state: RealtimeConnectionState = "disconnected";
  private deduper = new EventDeduplicator();
  private listeners = new Set<RealtimeListeners>();
  private browserHooksAttached = false;

  private handleOnline = () => {
    if (!this.shouldRun) return;
    this.attempt = 0;
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN) {
      this.openSocket();
    }
  };

  private handleOffline = () => {
    this.clearTimers();
    this.setState("disconnected");
  };

  private handleVisibility = () => {
    if (document.visibilityState === "visible" && this.shouldRun) {
      if (!this.ws || this.ws.readyState !== WebSocket.OPEN) {
        this.attempt = 0;
        this.openSocket();
      }
    }
  };

  private attachBrowserHooks() {
    if (this.browserHooksAttached || typeof window === "undefined") return;
    this.browserHooksAttached = true;
    window.addEventListener("online", this.handleOnline);
    window.addEventListener("offline", this.handleOffline);
    document.addEventListener("visibilitychange", this.handleVisibility);
  }

  private detachBrowserHooks() {
    if (!this.browserHooksAttached || typeof window === "undefined") return;
    this.browserHooksAttached = false;
    window.removeEventListener("online", this.handleOnline);
    window.removeEventListener("offline", this.handleOffline);
    document.removeEventListener("visibilitychange", this.handleVisibility);
  }

  subscribe(listener: RealtimeListeners): () => void {
    this.listeners.add(listener);
    listener.onStateChange?.(this.state);
    return () => {
      this.listeners.delete(listener);
    };
  }

  private setState(next: RealtimeConnectionState) {
    if (this.state === next) return;
    this.state = next;
    this.listeners.forEach((l) => l.onStateChange?.(next));
  }

  connect(role: string | null) {
    const token = role ? getStoredToken() : null;
    const nextMode: "auth" | "marketplace" = token && role ? "auth" : "marketplace";

    if (
      this.shouldRun &&
      this.activeRole === role &&
      this.activeMode === nextMode &&
      this.ws &&
      (this.ws.readyState === WebSocket.OPEN || this.ws.readyState === WebSocket.CONNECTING)
    ) {
      return;
    }

    const identityChanged = this.activeRole !== role || this.activeMode !== nextMode;
    this.activeRole = role;
    this.activeMode = nextMode;
    this.shouldRun = true;
    this.attempt = 0;
    this.refreshAttempted = false;
    if (identityChanged) {
      this.deduper.clear();
      this.hasEverConnected = false;
    }
    this.attachBrowserHooks();
    this.closeCurrentSocket();
    this.openSocket();
  }

  disconnect() {
    this.shouldRun = false;
    this.activeRole = null;
    this.activeMode = null;
    this.hasEverConnected = false;
    this.deduper.clear();
    this.clearTimers();
    this.detachBrowserHooks();
    this.closeCurrentSocket();
    this.setState("disconnected");
  }

  private clearTimers() {
    if (this.reconnectTimer !== null) {
      window.clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    if (this.heartbeatTimer !== null) {
      window.clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
  }

  private closeCurrentSocket() {
    const current = this.ws;
    this.ws = null;
    if (current) {
      current.onopen = null;
      current.onmessage = null;
      current.onclose = null;
      current.onerror = null;
      if (current.readyState === WebSocket.OPEN || current.readyState === WebSocket.CONNECTING) {
        try {
          current.close(1000, "Client disconnecting");
        } catch {
          // ignore
        }
      }
    }
  }

  private openSocket() {
    if (!this.shouldRun) return;
    this.clearTimers();
    this.closeCurrentSocket();

    const token = this.activeMode === "auth" ? getStoredToken() : null;
    const isAuth = Boolean(token && this.activeRole);
    this.activeMode = isAuth ? "auth" : "marketplace";

    this.setState(this.hasEverConnected ? "reconnecting" : "connecting");

    let socket: WebSocket;
    try {
      if (isAuth && token) {
        if (VALID_SUBPROTOCOL_TOKEN_RE.test(token)) {
          // Send JWT via Sec-WebSocket-Protocol to avoid exposing it in URL query strings.
          socket = new WebSocket(getWsUrl("/ws"), ["bearer", token]);
        } else {
          socket = new WebSocket(getWsUrl("/ws", token));
        }
      } else {
        socket = new WebSocket(getWsUrl("/ws/marketplace"));
      }
    } catch {
      this.scheduleReconnect();
      return;
    }

    this.ws = socket;

    socket.onopen = () => {
      if (this.ws !== socket) return;
      const wasReconnect = this.hasEverConnected;
      this.hasEverConnected = true;
      this.attempt = 0;
      this.refreshAttempted = false;
      this.lastMessageAt = Date.now();
      this.setState("connected");
      this.startHeartbeat(socket);
      if (wasReconnect) {
        this.listeners.forEach((l) => l.onReconnect?.());
      }
    };

    socket.onmessage = (msgEvent) => {
      if (this.ws !== socket) return;
      this.lastMessageAt = Date.now();
      this.handleMessage(socket, msgEvent.data);
    };

    socket.onerror = () => {
      // Closure handler handles backoff/reconnect.
    };

    socket.onclose = (closeEvent) => {
      if (this.ws === socket) {
        this.ws = null;
      }
      if (this.heartbeatTimer !== null) {
        window.clearInterval(this.heartbeatTimer);
        this.heartbeatTimer = null;
      }
      if (!this.shouldRun) {
        this.setState("disconnected");
        return;
      }
      if (closeEvent.code === 4403) {
        this.setState("disconnected");
        return;
      }
      if (closeEvent.code === 4401 && this.activeMode === "auth") {
        if (!this.refreshAttempted) {
          this.refreshAttempted = true;
          void tryRefreshToken().then((ok) => {
            if (!this.shouldRun) return;
            if (ok) {
              this.openSocket();
            } else {
              // Fall back to read-only marketplace stream if session cannot refresh
              this.activeRole = null;
              this.activeMode = "marketplace";
              this.openSocket();
            }
          });
          return;
        }
        this.setState("disconnected");
        return;
      }
      this.scheduleReconnect();
    };
  }

  private handleMessage(socket: WebSocket, raw: unknown) {
    if (typeof raw !== "string") return;
    let parsed: Record<string, unknown>;
    try {
      parsed = JSON.parse(raw) as Record<string, unknown>;
    } catch {
      return;
    }
    const eventType = String(parsed.event_type || parsed.event || "");
    if (eventType === "ping") {
      try {
        socket.send(JSON.stringify({ event_type: "pong" }));
      } catch {
        // ignore
      }
      return;
    }
    if (eventType === "pong" || eventType === "connection.ready" || eventType === "subscribed") {
      return;
    }

    const normalized: RealtimeSyncEvent = {
      version: Number(parsed.version ?? 1),
      event_id: String(parsed.event_id ?? ""),
      event_type: eventType,
      entity_type: String(parsed.entity_type ?? ""),
      entity_id: parsed.entity_id ? String(parsed.entity_id) : null,
      scope: String(parsed.scope ?? "user"),
      sequence: Number(parsed.sequence ?? 0),
      timestamp: String(parsed.timestamp ?? ""),
      payload:
        parsed.payload && typeof parsed.payload === "object"
          ? (parsed.payload as Record<string, unknown>)
          : parsed.data && typeof parsed.data === "object"
            ? (parsed.data as Record<string, unknown>)
            : {},
    };

    if (this.deduper.accept(normalized, this.activeRole)) {
      this.listeners.forEach((l) => l.onEvent?.(normalized));
    }
  }

  private startHeartbeat(socket: WebSocket) {
    if (this.heartbeatTimer !== null) {
      window.clearInterval(this.heartbeatTimer);
    }
    this.heartbeatTimer = window.setInterval(() => {
      if (this.ws !== socket || socket.readyState !== WebSocket.OPEN) return;
      if (Date.now() - this.lastMessageAt > HEARTBEAT_TIMEOUT_MS) {
        try {
          socket.close(4000, "Heartbeat timeout");
        } catch {
          // ignore
        }
        return;
      }
      try {
        socket.send(JSON.stringify({ event_type: "ping" }));
      } catch {
        try {
          socket.close(4000, "Ping failed");
        } catch {
          // ignore
        }
      }
    }, HEARTBEAT_INTERVAL_MS);
  }

  private scheduleReconnect() {
    if (!this.shouldRun) {
      this.setState("disconnected");
      return;
    }
    this.setState("reconnecting");
    const expDelay = Math.min(1000 * 2 ** Math.min(this.attempt, 5), MAX_RECONNECT_DELAY_MS);
    const jitter = Math.floor(Math.random() * 500);
    this.attempt += 1;
    this.reconnectTimer = window.setTimeout(() => {
      this.reconnectTimer = null;
      if (this.shouldRun) {
        this.openSocket();
      }
    }, expDelay + jitter);
  }
}

export const realtimeClient = new ExpiryXRealtimeClient();

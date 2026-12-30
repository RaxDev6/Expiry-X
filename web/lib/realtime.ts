import { API_BASE_URL, getAccessToken } from "./api";
import type { SyncEvent } from "./types";

type SyncListener = (event: SyncEvent) => void;

class RealtimeSyncManager {
  private ws: WebSocket | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private pingTimer: ReturnType<typeof setInterval> | null = null;
  private attempt = 0;
  private running = false;
  private seenIds = new Set<string>();
  private listeners = new Set<SyncListener>();

  subscribe(listener: SyncListener): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  start(): void {
    if (typeof window === "undefined" || this.running) return;
    this.running = true;
    this.connect();
  }

  stop(): void {
    this.running = false;
    if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
    if (this.pingTimer) clearInterval(this.pingTimer);
    this.ws?.close(1000, "Client signed out");
    this.ws = null;
  }

  private wsUrl(token: string): string {
    const wsBase = API_BASE_URL.replace(/^https:\/\//, "wss://").replace(/^http:\/\//, "ws://");
    return `${wsBase}/ws?token=${encodeURIComponent(token)}`;
  }

  private connect(): void {
    const token = getAccessToken();
    if (!token) {
      this.scheduleReconnect();
      return;
    }

    const socket = new WebSocket(this.wsUrl(token));
    this.ws = socket;

    socket.onopen = () => {
      this.attempt = 0;
      if (this.pingTimer) clearInterval(this.pingTimer);
      this.pingTimer = setInterval(() => {
        if (socket.readyState === WebSocket.OPEN) {
          socket.send("ping");
        }
      }, 25_000);
    };

    socket.onmessage = (msg) => {
      try {
        const parsed = JSON.parse(msg.data) as Partial<SyncEvent> & { event_type?: string };
        if (!parsed.event_type || parsed.event_type === "pong" || parsed.event_type === "connection.ready") {
          return;
        }
        if (parsed.event_id) {
          if (this.seenIds.has(parsed.event_id)) return;
          this.seenIds.add(parsed.event_id);
          if (this.seenIds.size > 500) {
            const first = this.seenIds.values().next().value;
            if (first) this.seenIds.delete(first);
          }
        }
        this.listeners.forEach((cb) => cb(parsed as SyncEvent));
      } catch {
        // Ignore malformed frames
      }
    };

    socket.onclose = () => {
      if (this.pingTimer) clearInterval(this.pingTimer);
      this.scheduleReconnect();
    };

    socket.onerror = () => {
      socket.close();
    };
  }

  private scheduleReconnect(): void {
    if (!this.running) return;
    if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
    const delay = Math.min(1000 * 2 ** Math.min(this.attempt, 5), 30_000);
    this.attempt += 1;
    this.reconnectTimer = setTimeout(() => {
      if (this.running) this.connect();
    }, delay);
  }
}

export const realtimeSync = new RealtimeSyncManager();

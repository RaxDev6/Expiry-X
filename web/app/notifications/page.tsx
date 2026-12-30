"use client";

import { Check, CheckCheck } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { useAuth } from "@/components/AuthProvider";
import { Button } from "@/components/ui/Button";
import { EmptyState, ErrorState, LoadingState } from "@/components/ui/StateView";
import { apiFetch } from "@/lib/api";
import { realtimeSync } from "@/lib/realtime";
import type { NotificationItem } from "@/lib/types";

export default function NotificationsPage() {
  const { user, loading: authLoading } = useAuth();
  const [items, setItems] = useState<NotificationItem[]>([]);
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setError(null);
      const res = await apiFetch<{ items: NotificationItem[] }>(
        `/notifications?unread_only=${unreadOnly}&page_size=50`
      );
      setItems(res.items || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load notifications.");
    } finally {
      setLoading(false);
    }
  }, [unreadOnly]);

  useEffect(() => {
    if (authLoading || !user) return;
    load();
    return realtimeSync.subscribe((ev) => {
      if (ev.entity_type === "notification") load();
    });
  }, [authLoading, user, load]);

  async function markRead(id: string) {
    try {
      await apiFetch(`/notifications/${id}/read`, { method: "PUT" });
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not update notification.");
    }
  }

  async function markAllRead() {
    try {
      await apiFetch("/notifications/read-all", { method: "POST" });
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not mark all read.");
    }
  }

  return (
    <AppShell>
      <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="type-display animate-fade-up">Notifications</h1>
          <p className="stagger-1 mt-1 animate-fade-up type-body">
            Duplicate-free expiry reminders synced across your devices.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Button
            variant={unreadOnly ? "primary" : "secondary"}
            size="sm"
            onClick={() => setUnreadOnly((v) => !v)}
          >
            Unread only
          </Button>
          <Button variant="secondary" size="sm" onClick={markAllRead}>
            <CheckCheck className="h-3.5 w-3.5" aria-hidden="true" />
            Mark all read
          </Button>
        </div>
      </div>

      {error && <div className="mb-6"><ErrorState message={error} onRetry={load} /></div>}

      {loading ? (
        <LoadingState label="Loading notifications..." />
      ) : items.length === 0 ? (
        <EmptyState
          title="You're all caught up"
          description="Expiry reminders will appear here before your products expire."
        />
      ) : (
        <div className="space-y-2.5">
          {items.map((n) => (
            <div
              key={n.id}
              className={`flex items-start justify-between gap-4 rounded-xl border p-4 transition-colors ${
                n.is_read
                  ? "border-neutral-200 bg-white opacity-70 dark:border-neutral-800 dark:bg-surface-dark-muted"
                  : "border-neutral-300 bg-white shadow-subtle dark:border-neutral-700 dark:bg-surface-dark-muted"
              }`}
            >
              <div className="min-w-0">
                <p className="text-sm font-semibold text-neutral-950 dark:text-white">{n.title}</p>
                <p className="mt-1 type-body">{n.body}</p>
              </div>
              {!n.is_read && (
                <Button variant="ghost" size="sm" onClick={() => markRead(n.id)}>
                  <Check className="h-3.5 w-3.5" aria-hidden="true" />
                  Read
                </Button>
              )}
            </div>
          ))}
        </div>
      )}
    </AppShell>
  );
}

"use client";

import { ChevronLeft, ChevronRight } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { useAuth } from "@/components/AuthProvider";
import { ProductCard } from "@/components/ui/ProductCard";
import { EmptyState, ErrorState, LoadingState } from "@/components/ui/StateView";
import { apiFetch } from "@/lib/api";
import { realtimeSync } from "@/lib/realtime";
import type { ConsumerProduct } from "@/lib/types";

const WEEKDAYS = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];

export default function ExpiryCalendarPage() {
  const { user, loading: authLoading } = useAuth();
  const [items, setItems] = useState<ConsumerProduct[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [cursor, setCursor] = useState(() => {
    const d = new Date();
    return new Date(d.getFullYear(), d.getMonth(), 1);
  });
  const [selectedDay, setSelectedDay] = useState<string | null>(null);

  const loadProducts = useCallback(async () => {
    try {
      setError(null);
      const res = await apiFetch<{ items: ConsumerProduct[] }>("/consumer/products?page_size=100");
      setItems(res.items || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load calendar.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (authLoading || !user) return;
    loadProducts();
    return realtimeSync.subscribe((ev) => {
      if (ev.entity_type === "consumer_product") loadProducts();
    });
  }, [authLoading, user, loadProducts]);

  const byDate = useMemo(() => {
    const map = new Map<string, ConsumerProduct[]>();
    for (const item of items) {
      const list = map.get(item.expiry_date) || [];
      list.push(item);
      map.set(item.expiry_date, list);
    }
    return map;
  }, [items]);

  const year = cursor.getFullYear();
  const month = cursor.getMonth();
  const firstWeekday = new Date(year, month, 1).getDay();
  const daysInMonth = new Date(year, month + 1, 0).getDate();
  const monthLabel = cursor.toLocaleDateString("en-US", { month: "long", year: "numeric" });

  const cells: (number | null)[] = [
    ...Array(firstWeekday).fill(null),
    ...Array.from({ length: daysInMonth }, (_, i) => i + 1),
  ];

  const fmtDate = (day: number) =>
    `${year}-${String(month + 1).padStart(2, "0")}-${String(day).padStart(2, "0")}`;

  const selectedItems = selectedDay ? byDate.get(selectedDay) || [] : [];

  return (
    <AppShell>
      <div className="mb-8 flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="type-display animate-fade-up">Expiry Calendar</h1>
          <p className="stagger-1 mt-1 animate-fade-up type-body">
            Select a date to see products expiring that day.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            aria-label="Previous month"
            onClick={() => setCursor(new Date(year, month - 1, 1))}
            className="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-neutral-200 hover:bg-neutral-50 dark:border-neutral-800 dark:hover:bg-neutral-800"
          >
            <ChevronLeft className="h-4 w-4" />
          </button>
          <span className="min-w-[140px] text-center text-sm font-medium">{monthLabel}</span>
          <button
            type="button"
            aria-label="Next month"
            onClick={() => setCursor(new Date(year, month + 1, 1))}
            className="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-neutral-200 hover:bg-neutral-50 dark:border-neutral-800 dark:hover:bg-neutral-800"
          >
            <ChevronRight className="h-4 w-4" />
          </button>
        </div>
      </div>

      {error && <div className="mb-6"><ErrorState message={error} onRetry={loadProducts} /></div>}

      {loading ? (
        <LoadingState label="Loading expiry calendar..." />
      ) : (
        <div className="grid grid-cols-1 gap-8 lg:grid-cols-12">
          <div className="rounded-xl border border-neutral-200 bg-white p-4 shadow-subtle dark:border-neutral-800 dark:bg-surface-dark-muted lg:col-span-8">
            <div className="grid grid-cols-7 pb-2 text-center type-caption">
              {WEEKDAYS.map((d) => (
                <div key={d}>{d}</div>
              ))}
            </div>
            <div className="grid grid-cols-7 gap-1.5">
              {cells.map((day, idx) => {
                if (day === null) return <div key={`empty-${idx}`} />;
                const key = fmtDate(day);
                const dayItems = byDate.get(key) || [];
                const active = selectedDay === key;
                const dotColor = dayItems.some((i) => i.expiry_status === "expired" || i.expiry_status === "expiring_today")
                  ? "bg-red-500"
                  : dayItems.some((i) => i.expiry_status === "expiring_soon")
                    ? "bg-amber-500"
                    : "bg-emerald-500";
                return (
                  <button
                    key={key}
                    type="button"
                    onClick={() => setSelectedDay(key)}
                    className={`flex h-14 flex-col items-center justify-center gap-1 rounded-lg border text-sm transition-colors ${
                      active
                        ? "border-brand bg-brand/5 font-semibold text-brand dark:border-brand-dark dark:text-brand-dark"
                        : "border-transparent hover:bg-neutral-50 dark:hover:bg-neutral-800/70"
                    }`}
                  >
                    <span>{day}</span>
                    {dayItems.length > 0 && (
                      <span className={`h-1.5 w-1.5 rounded-full ${dotColor}`} aria-hidden="true" />
                    )}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="lg:col-span-4">
            <h2 className="mb-4 type-heading">
              {selectedDay ? `Expiring on ${selectedDay}` : "Select a date"}
            </h2>
            {!selectedDay ? (
              <EmptyState
                title="No date selected"
                description="Click any day on the calendar to inspect expiring products."
              />
            ) : selectedItems.length === 0 ? (
              <EmptyState
                title="Nothing expiring"
                description="No tracked products expire on this date."
              />
            ) : (
              <div className="space-y-3">
                {selectedItems.map((item) => (
                  <ProductCard key={item.id} item={item} />
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </AppShell>
  );
}

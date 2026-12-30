"use client";

import { useCallback, useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { useAuth } from "@/components/AuthProvider";
import { apiFetch } from "@/lib/api";
import { realtimeSync } from "@/lib/realtime";

interface InventoryRow {
  id: string;
  product_name?: string;
  name?: string;
  total_quantity?: number;
  sku?: string | null;
}

export default function SellerPage() {
  const { user, loading: authLoading } = useAuth();
  const [rows, setRows] = useState<InventoryRow[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadInventory = useCallback(async () => {
    try {
      setError(null);
      const res = await apiFetch<{ items: InventoryRow[] }>("/seller/inventory?page_size=50");
      setRows(res.items || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load inventory.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (authLoading || !user) return;
    loadInventory();
    const unsub = realtimeSync.subscribe((ev) => {
      if (ev.entity_type === "inventory" || ev.entity_type === "batch" || ev.entity_type === "deal") {
        loadInventory();
      }
    });
    return unsub;
  }, [authLoading, user, loadInventory]);

  return (
    <AppShell>
      <div className="mb-8">
        <h1 className="text-2xl font-semibold tracking-tight">Seller Dashboard</h1>
        <p className="mt-1 text-sm text-neutral-500 dark:text-neutral-400">
          Batch-based inventory and expiry tracking synced with Android.
        </p>
      </div>
      {error && <p className="mb-4 text-sm text-red-600 dark:text-red-400">{error}</p>}
      {loading ? (
        <p className="text-sm text-neutral-500">Loading inventory...</p>
      ) : rows.length === 0 ? (
        <p className="text-sm text-neutral-500">No inventory items yet.</p>
      ) : (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {rows.map((row) => (
            <div key={row.id} className="rounded-xl border border-neutral-200 p-4 dark:border-neutral-800">
              <p className="font-medium">{row.product_name || row.name || "Inventory item"}</p>
              <p className="mt-1 text-xs text-neutral-500">
                Stock: {row.total_quantity ?? 0} {row.sku ? `· SKU ${row.sku}` : ""}
              </p>
            </div>
          ))}
        </div>
      )}
    </AppShell>
  );
}

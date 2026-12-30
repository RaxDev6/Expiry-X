"use client";

import Link from "next/link";
import { ArrowRight, Plus } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { useAuth } from "@/components/AuthProvider";
import { Button } from "@/components/ui/Button";
import { Modal } from "@/components/ui/Modal";
import { ProductCard } from "@/components/ui/ProductCard";
import { StatCard } from "@/components/ui/StatCard";
import { EmptyState, ErrorState, LoadingState } from "@/components/ui/StateView";
import { apiFetch } from "@/lib/api";
import { realtimeSync } from "@/lib/realtime";
import type { ConsumerDashboardResponse, ConsumerProduct } from "@/lib/types";

export default function ConsumerDashboardPage() {
  const { user, loading: authLoading } = useAuth();
  const [dashboard, setDashboard] = useState<ConsumerDashboardResponse | null>(null);
  const [products, setProducts] = useState<ConsumerProduct[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [modalOpen, setModalOpen] = useState(false);

  const [name, setName] = useState("");
  const [expiryDate, setExpiryDate] = useState("");
  const [quantity, setQuantity] = useState(1);
  const [storage, setStorage] = useState("");
  const [saving, setSaving] = useState(false);

  const loadData = useCallback(async () => {
    try {
      setError(null);
      const [dash, list] = await Promise.all([
        apiFetch<ConsumerDashboardResponse>("/consumer/dashboard"),
        apiFetch<{ items: ConsumerProduct[] }>("/consumer/products?sort_by=expiry_date&sort_dir=asc&page_size=6"),
      ]);
      setDashboard(dash);
      setProducts(list.items || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load dashboard.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (authLoading || !user) return;
    loadData();
    return realtimeSync.subscribe((ev) => {
      if (ev.entity_type === "consumer_product" || ev.entity_type === "notification") {
        loadData();
      }
    });
  }, [authLoading, user, loadData]);

  async function handleAdd(e: React.FormEvent) {
    e.preventDefault();
    if (!name.trim() || !expiryDate) return;
    setSaving(true);
    try {
      await apiFetch("/consumer/products", {
        method: "POST",
        body: JSON.stringify({
          name: name.trim(),
          expiry_date: expiryDate,
          quantity,
          unit: "pcs",
          storage_location: storage.trim() || undefined,
        }),
      });
      setName("");
      setExpiryDate("");
      setQuantity(1);
      setStorage("");
      setModalOpen(false);
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not add product.");
    } finally {
      setSaving(false);
    }
  }

  const greeting =
    dashboard?.greeting_name || user?.consumer_profile?.full_name?.split(" ")[0] || "there";

  return (
    <AppShell>
      {/* Page Header */}
      <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="type-display animate-fade-up">Hello, {greeting}</h1>
          <p className="stagger-1 mt-1 animate-fade-up type-body">
            Here is what needs your attention today.
          </p>
        </div>
        <Button onClick={() => setModalOpen(true)}>
          <Plus className="h-4 w-4" aria-hidden="true" />
          Add product
        </Button>
      </div>

      {error && <div className="mb-6"><ErrorState message={error} onRetry={loadData} /></div>}

      {loading ? (
        <LoadingState label="Loading your dashboard..." />
      ) : (
        <>
          {/* 12-column Overview Grid */}
          <section className="grid animate-fade-up grid-cols-2 gap-4 lg:grid-cols-12">
            <div className="lg:col-span-3">
              <StatCard label="Active products" value={dashboard?.total_active_products ?? 0} />
            </div>
            <div className="lg:col-span-3">
              <StatCard
                label="Expiring soon"
                value={dashboard?.expiring_soon_count ?? 0}
                accent
              />
            </div>
            <div className="lg:col-span-3">
              <StatCard label="Today" value={dashboard?.expiring_today_count ?? 0} />
            </div>
            <div className="lg:col-span-3">
              <StatCard label="Expired" value={dashboard?.expired_count ?? 0} />
            </div>
          </section>

          {/* Expiring Next */}
          <section className="stagger-2 mt-10 animate-fade-up">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="type-heading">Expiring next</h2>
              <Link
                href="/consumer/products"
                className="inline-flex items-center gap-1 text-xs font-medium text-brand hover:underline dark:text-brand-dark"
              >
                View all
                <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
              </Link>
            </div>

            {products.length === 0 ? (
              <EmptyState
                title="No products tracked yet"
                description="Add an item here or scan a barcode on the ExpiryX Android app to keep everything synced."
                action={<Button onClick={() => setModalOpen(true)}>Add your first product</Button>}
              />
            ) : (
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
                {products.map((item) => (
                  <ProductCard key={item.id} item={item} />
                ))}
              </div>
            )}
          </section>
        </>
      )}

      {/* Add Product Dialog */}
      <Modal open={modalOpen} title="Add product" onClose={() => setModalOpen(false)}>
        <form onSubmit={handleAdd} className="space-y-4">
          <label className="block">
            <span className="type-caption">Product name</span>
            <input
              type="text"
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Organic whole milk"
              className="mt-1.5 h-10 w-full rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-700 dark:bg-surface-dark"
            />
          </label>
          <div className="grid grid-cols-2 gap-3">
            <label className="block">
              <span className="type-caption">Expiry date</span>
              <input
                type="date"
                required
                value={expiryDate}
                onChange={(e) => setExpiryDate(e.target.value)}
                className="mt-1.5 h-10 w-full rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-700 dark:bg-surface-dark"
              />
            </label>
            <label className="block">
              <span className="type-caption">Quantity</span>
              <input
                type="number"
                min={1}
                required
                value={quantity}
                onChange={(e) => setQuantity(Number(e.target.value))}
                className="mt-1.5 h-10 w-full rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-700 dark:bg-surface-dark"
              />
            </label>
          </div>
          <label className="block">
            <span className="type-caption">Storage location (optional)</span>
            <input
              type="text"
              value={storage}
              onChange={(e) => setStorage(e.target.value)}
              placeholder="Fridge, Pantry, Medicine cabinet"
              className="mt-1.5 h-10 w-full rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-700 dark:bg-surface-dark"
            />
          </label>
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setModalOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" loading={saving}>
              Save product
            </Button>
          </div>
        </form>
      </Modal>
    </AppShell>
  );
}

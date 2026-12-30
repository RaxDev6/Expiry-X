"use client";

import { Plus, Search } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { useAuth } from "@/components/AuthProvider";
import { Button } from "@/components/ui/Button";
import { Modal } from "@/components/ui/Modal";
import { ProductCard } from "@/components/ui/ProductCard";
import { EmptyState, ErrorState, LoadingState } from "@/components/ui/StateView";
import { apiFetch } from "@/lib/api";
import { realtimeSync } from "@/lib/realtime";
import type { ConsumerProduct } from "@/lib/types";

export default function MyProductsPage() {
  const { user, loading: authLoading } = useAuth();
  const [items, setItems] = useState<ConsumerProduct[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState("");
  const [statusFilter, setStatusFilter] = useState("all");
  const [sortBy, setSortBy] = useState("expiry_date");
  const [modalOpen, setModalOpen] = useState(false);

  const [name, setName] = useState("");
  const [expiryDate, setExpiryDate] = useState("");
  const [quantity, setQuantity] = useState(1);
  const [storage, setStorage] = useState("");
  const [saving, setSaving] = useState(false);

  const loadProducts = useCallback(async () => {
    try {
      setError(null);
      const params = new URLSearchParams({ sort_by: sortBy, sort_dir: "asc", page_size: "100" });
      if (search.trim()) params.set("search", search.trim());
      if (statusFilter !== "all") params.set("status", statusFilter);
      const res = await apiFetch<{ items: ConsumerProduct[] }>(`/consumer/products?${params}`);
      setItems(res.items || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load products.");
    } finally {
      setLoading(false);
    }
  }, [search, statusFilter, sortBy]);

  useEffect(() => {
    if (authLoading || !user) return;
    loadProducts();
    return realtimeSync.subscribe((ev) => {
      if (ev.entity_type === "consumer_product") loadProducts();
    });
  }, [authLoading, user, loadProducts]);

  async function handleCreate(e: React.FormEvent) {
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
      await loadProducts();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not add product.");
    } finally {
      setSaving(false);
    }
  }

  return (
    <AppShell>
      <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="type-display animate-fade-up">My Products</h1>
          <p className="stagger-1 mt-1 animate-fade-up type-body">
            Search, filter, and manage everything in your pantry.
          </p>
        </div>
        <Button onClick={() => setModalOpen(true)}>
          <Plus className="h-4 w-4" aria-hidden="true" />
          Add product
        </Button>
      </div>

      {/* Search & Filter Bar */}
      <div className="mb-6 grid grid-cols-1 gap-3 sm:grid-cols-12">
        <div className="relative sm:col-span-6">
          <Search
            className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-neutral-400"
            aria-hidden="true"
          />
          <input
            type="search"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search products..."
            aria-label="Search products"
            className="h-10 w-full rounded-lg border border-neutral-200 bg-white pl-9 pr-3 text-sm transition-colors hover:border-neutral-300 dark:border-neutral-800 dark:bg-surface-dark-muted dark:hover:border-neutral-700"
          />
        </div>
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          aria-label="Filter by expiry status"
          className="h-10 rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-800 dark:bg-surface-dark-muted sm:col-span-3"
        >
          <option value="all">All statuses</option>
          <option value="fresh">Fresh</option>
          <option value="expiring_soon">Expiring soon</option>
          <option value="expiring_today">Expiring today</option>
          <option value="expired">Expired</option>
        </select>
        <select
          value={sortBy}
          onChange={(e) => setSortBy(e.target.value)}
          aria-label="Sort products"
          className="h-10 rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-800 dark:bg-surface-dark-muted sm:col-span-3"
        >
          <option value="expiry_date">Soonest expiry</option>
          <option value="name">Name (A–Z)</option>
          <option value="created_at">Recently added</option>
        </select>
      </div>

      {error && <div className="mb-6"><ErrorState message={error} onRetry={loadProducts} /></div>}

      {loading ? (
        <LoadingState label="Loading products..." />
      ) : items.length === 0 ? (
        <EmptyState
          title="No matching products"
          description="Try clearing your search or filters, or add a new product."
          action={<Button onClick={() => setModalOpen(true)}>Add product</Button>}
        />
      ) : (
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {items.map((item) => (
            <ProductCard key={item.id} item={item} />
          ))}
        </div>
      )}

      <Modal open={modalOpen} title="Add product" onClose={() => setModalOpen(false)}>
        <form onSubmit={handleCreate} className="space-y-4">
          <label className="block">
            <span className="type-caption">Product name</span>
            <input
              type="text"
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Greek yogurt"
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
              placeholder="Fridge, Freezer, Pantry"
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

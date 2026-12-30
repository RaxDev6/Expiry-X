"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { ArrowLeft, Check, Trash2 } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { Button } from "@/components/ui/Button";
import { ProductImage } from "@/components/ui/ProductImage";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { ErrorState, LoadingState } from "@/components/ui/StateView";
import { apiFetch } from "@/lib/api";
import type { ConsumerProduct } from "@/lib/types";

export default function ProductDetailPage() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const [item, setItem] = useState<ConsumerProduct | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const [name, setName] = useState("");
  const [expiryDate, setExpiryDate] = useState("");
  const [quantity, setQuantity] = useState(1);
  const [storage, setStorage] = useState("");

  const load = useCallback(async () => {
    try {
      setError(null);
      const data = await apiFetch<ConsumerProduct>(`/consumer/products/${id}`);
      setItem(data);
      setName(data.name);
      setExpiryDate(data.expiry_date);
      setQuantity(data.quantity);
      setStorage(data.storage_location || "");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Product not found.");
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    load();
  }, [load]);

  async function handleSave(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    try {
      const updated = await apiFetch<ConsumerProduct>(`/consumer/products/${id}`, {
        method: "PUT",
        body: JSON.stringify({
          name: name.trim(),
          expiry_date: expiryDate,
          quantity,
          storage_location: storage.trim() || null,
        }),
      });
      setItem(updated);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save changes.");
    } finally {
      setSaving(false);
    }
  }

  async function markConsumed() {
    setSaving(true);
    try {
      await apiFetch(`/consumer/products/${id}`, {
        method: "PUT",
        body: JSON.stringify({ outcome: "consumed" }),
      });
      router.replace("/consumer/products");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not update outcome.");
      setSaving(false);
    }
  }

  async function handleDelete() {
    setSaving(true);
    try {
      await apiFetch(`/consumer/products/${id}`, { method: "DELETE" });
      router.replace("/consumer/products");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not delete product.");
      setSaving(false);
    }
  }

  return (
    <AppShell>
      <Link
        href="/consumer/products"
        className="mb-6 inline-flex items-center gap-1.5 text-xs font-medium text-neutral-500 hover:text-neutral-900 dark:hover:text-white"
      >
        <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
        Back to products
      </Link>

      {loading ? (
        <LoadingState label="Loading product details..." />
      ) : error && !item ? (
        <ErrorState message={error} onRetry={load} />
      ) : item ? (
        <div className="grid grid-cols-1 gap-8 lg:grid-cols-12">
          {/* Summary */}
          <div className="lg:col-span-5">
            <div className="rounded-xl border border-neutral-200 bg-white p-6 shadow-subtle dark:border-neutral-800 dark:bg-surface-dark-muted">
              <ProductImage
                name={item.name}
                category={item.category?.name}
                imageUrl={item.image_url}
                aspect="hero"
                priority
                className="mb-5"
              />
              <StatusBadge status={item.expiry_status} days={item.days_until_expiry} />
              <h1 className="mt-3 type-display">{item.name}</h1>
              <p className="mt-1 type-body">
                {item.brand || item.storage_location || "Tracked household item"}
              </p>

              <dl className="mt-6 space-y-3 border-t border-neutral-100 pt-5 text-sm dark:border-neutral-800">
                <div className="flex justify-between">
                  <dt className="type-caption">Expiry date</dt>
                  <dd className="font-medium">{item.expiry_date}</dd>
                </div>
                <div className="flex justify-between">
                  <dt className="type-caption">Quantity</dt>
                  <dd className="font-medium">
                    {item.quantity} {item.unit}
                  </dd>
                </div>
                <div className="flex justify-between">
                  <dt className="type-caption">Storage</dt>
                  <dd className="font-medium">{item.storage_location || "—"}</dd>
                </div>
              </dl>

              <div className="mt-6 flex flex-wrap gap-2 border-t border-neutral-100 pt-5 dark:border-neutral-800">
                <Button variant="secondary" size="sm" onClick={markConsumed} loading={saving}>
                  <Check className="h-3.5 w-3.5" aria-hidden="true" />
                  Mark consumed
                </Button>
                <Button variant="danger" size="sm" onClick={handleDelete} disabled={saving}>
                  <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                  Delete
                </Button>
              </div>
            </div>
          </div>

          {/* Edit Form */}
          <div className="lg:col-span-7">
            <form
              onSubmit={handleSave}
              className="space-y-5 rounded-xl border border-neutral-200 bg-white p-6 shadow-subtle dark:border-neutral-800 dark:bg-surface-dark-muted"
            >
              <h2 className="type-heading">Edit details</h2>
              {error && <p className="text-xs text-red-600 dark:text-red-400">{error}</p>}
              <label className="block">
                <span className="type-caption">Product name</span>
                <input
                  type="text"
                  required
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  className="mt-1.5 h-10 w-full rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-700 dark:bg-surface-dark"
                />
              </label>
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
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
                <span className="type-caption">Storage location</span>
                <input
                  type="text"
                  value={storage}
                  onChange={(e) => setStorage(e.target.value)}
                  className="mt-1.5 h-10 w-full rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-700 dark:bg-surface-dark"
                />
              </label>
              <div className="flex justify-end">
                <Button type="submit" loading={saving}>
                  Save changes
                </Button>
              </div>
            </form>
          </div>
        </div>
      ) : null}
    </AppShell>
  );
}

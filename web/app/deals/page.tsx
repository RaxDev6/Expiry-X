"use client";

import { Search } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { useAuth } from "@/components/AuthProvider";
import { DealCard } from "@/components/ui/DealCard";
import { EmptyState, ErrorState, LoadingState } from "@/components/ui/StateView";
import { apiFetch } from "@/lib/api";
import { realtimeSync } from "@/lib/realtime";
import type { DealItem } from "@/lib/types";

export default function DiscoverDealsPage() {
  const { user } = useAuth();
  const [deals, setDeals] = useState<DealItem[]>([]);
  const [favIds, setFavIds] = useState<Set<string>>(new Set());
  const [search, setSearch] = useState("");
  const [sortBy, setSortBy] = useState("discount");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadDeals = useCallback(async () => {
    try {
      setError(null);
      const params = new URLSearchParams({ sort_by: sortBy, page_size: "30" });
      if (search.trim()) params.set("search", search.trim());
      const res = await apiFetch<{ items: DealItem[] }>(`/deals?${params}`);
      setDeals(res.items || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load deals.");
    } finally {
      setLoading(false);
    }
  }, [search, sortBy]);

  const loadFavorites = useCallback(async () => {
    if (!user || user.role !== "consumer") return;
    try {
      const favs = await apiFetch<DealItem[]>("/consumer/favorites");
      setFavIds(new Set(favs.map((f) => f.id)));
    } catch {
      // Non-blocking
    }
  }, [user]);

  useEffect(() => {
    loadDeals();
    loadFavorites();
    return realtimeSync.subscribe((ev) => {
      if (ev.entity_type === "deal") loadDeals();
    });
  }, [loadDeals, loadFavorites]);

  async function toggleFavorite(dealId: string) {
    try {
      const res = await apiFetch<{ deal_id: string; is_favorite: boolean }>(
        `/consumer/favorites/${dealId}`,
        { method: "POST" }
      );
      setFavIds((prev) => {
        const next = new Set(prev);
        if (res.is_favorite) next.add(dealId);
        else next.delete(dealId);
        return next;
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not update favorite.");
    }
  }

  return (
    <AppShell>
      <div className="mb-8">
        <h1 className="type-display animate-fade-up">Discover</h1>
        <p className="stagger-1 mt-1 animate-fade-up type-body">
          Near-expiry deals from verified local sellers, updated in real time.
        </p>
      </div>

      <div className="mb-6 grid grid-cols-1 gap-3 sm:grid-cols-12">
        <div className="relative sm:col-span-8">
          <Search
            className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-neutral-400"
            aria-hidden="true"
          />
          <input
            type="search"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search deals..."
            aria-label="Search deals"
            className="h-10 w-full rounded-lg border border-neutral-200 bg-white pl-9 pr-3 text-sm dark:border-neutral-800 dark:bg-surface-dark-muted"
          />
        </div>
        <select
          value={sortBy}
          onChange={(e) => setSortBy(e.target.value)}
          aria-label="Sort deals"
          className="h-10 rounded-lg border border-neutral-200 bg-white px-3 text-sm dark:border-neutral-800 dark:bg-surface-dark-muted sm:col-span-4"
        >
          <option value="discount">Highest discount</option>
          <option value="price_asc">Lowest price</option>
          <option value="expiry">Expiring soonest</option>
        </select>
      </div>

      {error && <div className="mb-6"><ErrorState message={error} onRetry={loadDeals} /></div>}

      {loading ? (
        <LoadingState label="Loading deals..." />
      ) : deals.length === 0 ? (
        <EmptyState
          title="No deals available"
          description="Check back soon for new discounted near-expiry listings."
        />
      ) : (
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {deals.map((deal) => (
            <DealCard
              key={deal.id}
              deal={deal}
              isFavorite={favIds.has(deal.id)}
              onToggleFavorite={user?.role === "consumer" ? toggleFavorite : undefined}
            />
          ))}
        </div>
      )}
    </AppShell>
  );
}

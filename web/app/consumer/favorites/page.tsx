"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { useAuth } from "@/components/AuthProvider";
import { Button } from "@/components/ui/Button";
import { DealCard } from "@/components/ui/DealCard";
import { EmptyState, ErrorState, LoadingState } from "@/components/ui/StateView";
import { apiFetch } from "@/lib/api";
import type { DealItem } from "@/lib/types";

export default function FavoritesPage() {
  const { user, loading: authLoading } = useAuth();
  const [deals, setDeals] = useState<DealItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadFavorites = useCallback(async () => {
    try {
      setError(null);
      const data = await apiFetch<DealItem[]>("/consumer/favorites");
      setDeals(data || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load favorites.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (authLoading || !user) return;
    loadFavorites();
  }, [authLoading, user, loadFavorites]);

  async function removeFavorite(dealId: string) {
    try {
      await apiFetch(`/consumer/favorites/${dealId}`, { method: "POST" });
      setDeals((prev) => prev.filter((d) => d.id !== dealId));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not remove favorite.");
    }
  }

  return (
    <AppShell>
      <div className="mb-8">
        <h1 className="type-display animate-fade-up">Favorites</h1>
        <p className="stagger-1 mt-1 animate-fade-up type-body">
          Saved near-expiry deals synced across web and Android.
        </p>
      </div>

      {error && <div className="mb-6"><ErrorState message={error} onRetry={loadFavorites} /></div>}

      {loading ? (
        <LoadingState label="Loading favorites..." />
      ) : deals.length === 0 ? (
        <EmptyState
          title="No saved deals yet"
          description="Tap the heart icon on any deal in Discover to save it here."
          action={
            <Link href="/deals">
              <Button variant="secondary">Browse deals</Button>
            </Link>
          }
        />
      ) : (
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {deals.map((deal) => (
            <DealCard key={deal.id} deal={deal} isFavorite onToggleFavorite={removeFavorite} />
          ))}
        </div>
      )}
    </AppShell>
  );
}

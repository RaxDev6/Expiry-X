"use client";

import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch } from "@/lib/api";

interface AdminStats {
  total_users?: number;
  total_consumers?: number;
  total_sellers?: number;
  active_deals?: number;
}

export default function AdminPage() {
  const [stats, setStats] = useState<AdminStats | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    apiFetch<AdminStats>("/admin/stats")
      .then(setStats)
      .catch((err) => setError(err instanceof Error ? err.message : "Admin access required."));
  }, []);

  return (
    <AppShell>
      <h1 className="text-2xl font-semibold tracking-tight">Admin Interface</h1>
      <p className="mt-1 mb-6 text-sm text-neutral-500 dark:text-neutral-400">
        Platform overview, seller verification, and moderation.
      </p>
      {error && <p className="text-sm text-red-600 dark:text-red-400">{error}</p>}
      {stats && (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          {[
            ["Total Users", stats.total_users ?? 0],
            ["Consumers", stats.total_consumers ?? 0],
            ["Sellers", stats.total_sellers ?? 0],
            ["Active Deals", stats.active_deals ?? 0],
          ].map(([label, val]) => (
            <div key={String(label)} className="rounded-xl border border-neutral-200 p-4 dark:border-neutral-800">
              <p className="text-xs text-neutral-500">{label}</p>
              <p className="mt-1 text-2xl font-semibold">{val}</p>
            </div>
          ))}
        </div>
      )}
    </AppShell>
  );
}

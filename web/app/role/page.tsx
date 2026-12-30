"use client";

import { useRouter } from "next/navigation";
import { ShoppingBag, Store } from "lucide-react";
import { useState } from "react";
import { apiFetch, saveTokens } from "@/lib/api";
import type { AuthTokenResponse } from "@/lib/types";
import { ThemeToggle } from "@/components/ui/ThemeToggle";

export default function RoleSelectionPage() {
  const router = useRouter();
  const [submitting, setSubmitting] = useState<"consumer" | "seller" | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function selectRole(role: "consumer" | "seller") {
    setError(null);
    setSubmitting(role);
    try {
      const res = await apiFetch<AuthTokenResponse>("/auth/role", {
        method: "POST",
        body: JSON.stringify({ role }),
      });
      saveTokens(res);
      router.replace(role === "seller" ? "/seller" : "/consumer");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not update role.");
    } finally {
      setSubmitting(null);
    }
  }

  return (
    <div className="min-h-screen bg-white px-6 py-10 dark:bg-surface-dark">
      <div className="mx-auto flex max-w-3xl justify-end">
        <ThemeToggle />
      </div>

      <main className="mx-auto mt-16 max-w-2xl text-center">
        <h1 className="type-display animate-fade-up">How will you use ExpiryX?</h1>
        <p className="stagger-1 mt-2 animate-fade-up type-body">
          Choose your workspace. You can manage everything from web and Android.
        </p>

        <div className="stagger-2 mt-10 grid animate-fade-up gap-4 text-left sm:grid-cols-2">
          <button
            type="button"
            disabled={submitting !== null}
            onClick={() => selectRole("consumer")}
            className="flex flex-col gap-3 rounded-xl border border-neutral-200 bg-white p-6 shadow-subtle transition-all duration-150 hover:border-brand hover:shadow-card active:scale-[0.99] disabled:opacity-60 dark:border-neutral-800 dark:bg-surface-dark-muted dark:hover:border-brand-dark"
          >
            <ShoppingBag className="h-5 w-5 text-brand dark:text-brand-dark" />
            <div>
              <h2 className="text-base font-semibold text-neutral-950 dark:text-white">Consumer</h2>
              <p className="mt-1 type-body">
                Track household groceries, get expiry reminders, and discover near-expiry deals.
              </p>
            </div>
          </button>

          <button
            type="button"
            disabled={submitting !== null}
            onClick={() => selectRole("seller")}
            className="flex flex-col gap-3 rounded-xl border border-neutral-200 bg-white p-6 shadow-subtle transition-all duration-150 hover:border-brand hover:shadow-card active:scale-[0.99] disabled:opacity-60 dark:border-neutral-800 dark:bg-surface-dark-muted dark:hover:border-brand-dark"
          >
            <Store className="h-5 w-5 text-brand dark:text-brand-dark" />
            <div>
              <h2 className="text-base font-semibold text-neutral-950 dark:text-white">Seller</h2>
              <p className="mt-1 type-body">
                Manage batch-based inventory, prevent stock write-offs, and publish discounted deals.
              </p>
            </div>
          </button>
        </div>

        {error && (
          <p role="alert" className="mt-5 text-sm text-red-600 dark:text-red-400">
            {error}
          </p>
        )}
      </main>
    </div>
  );
}

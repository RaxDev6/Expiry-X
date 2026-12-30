"use client";

import { useEffect } from "react";
import { useRouter } from "next/navigation";
import { Bell, CalendarDays, Smartphone, Tag } from "lucide-react";
import { useAuth } from "@/components/AuthProvider";
import { GoogleSignInButton } from "@/components/GoogleSignInButton";
import { ThemeToggle } from "@/components/ui/ThemeToggle";

const FEATURES = [
  {
    icon: CalendarDays,
    title: "Expiry tracking",
    description: "Know exactly what expires today, this week, or next month — sorted automatically.",
  },
  {
    icon: Bell,
    title: "Timely reminders",
    description: "Duplicate-free alerts at 7, 3, 1, and 0 days before expiration across every device.",
  },
  {
    icon: Tag,
    title: "Near-expiry deals",
    description: "Discover server-validated discounts from local verified sellers before items go to waste.",
  },
  {
    icon: Smartphone,
    title: "Web & Android sync",
    description: "One Google account keeps your pantry, alerts, and saved deals updated in real time.",
  },
];

export default function LandingPage() {
  const { user, loading, error, signInWithGoogle, configured } = useAuth();
  const router = useRouter();

  useEffect(() => {
    if (!user) return;
    if (user.role === "seller") router.replace("/seller");
    else if (user.role === "admin") router.replace("/admin");
    else router.replace("/consumer");
  }, [user, router]);

  return (
    <div className="min-h-screen bg-white text-neutral-900 dark:bg-surface-dark dark:text-neutral-100">
      <header className="mx-auto flex h-16 max-w-7xl items-center justify-between px-6">
        <div className="flex items-center gap-2.5 font-semibold tracking-tight">
          <span className="grid h-8 w-8 place-items-center rounded-lg bg-brand text-xs font-bold text-white dark:bg-brand-dark dark:text-neutral-950">
            EX
          </span>
          <span className="text-base text-neutral-950 dark:text-white">ExpiryX</span>
        </div>
        <ThemeToggle />
      </header>

      <main className="mx-auto max-w-7xl px-6 pb-20 pt-14 sm:pt-24">
        {/* Minimal Centered Hero */}
        <section className="mx-auto max-w-xl text-center">
          <h1 className="animate-fade-up text-4xl font-semibold tracking-tight text-neutral-950 dark:text-white sm:text-5xl">
            Stop throwing away what you already bought.
          </h1>
          <p className="stagger-1 mt-5 animate-fade-up text-base leading-relaxed text-neutral-600 dark:text-neutral-400">
            ExpiryX tracks expiry dates, sends quiet reminders, and syncs seamlessly across web and
            Android with a single Google account.
          </p>

          <div className="stagger-2 mx-auto mt-10 max-w-xs animate-fade-up">
            <GoogleSignInButton onClick={signInWithGoogle} loading={loading} />
            {!configured && !error && (
              <p className="mt-3 text-xs text-amber-600 dark:text-amber-400">
                Add NEXT_PUBLIC_FIREBASE_* values in web/.env.local to enable Google Sign-In.
              </p>
            )}
            {error && (
              <p className="mt-3 text-xs text-red-600 dark:text-red-400" role="alert">
                {error}
              </p>
            )}
          </div>
        </section>

        {/* Clean 12-column Feature Grid */}
        <section className="mt-24 grid grid-cols-1 gap-6 border-t border-neutral-200 pt-14 dark:border-neutral-800 sm:grid-cols-2 lg:grid-cols-12">
          {FEATURES.map((feat, idx) => {
            const Icon = feat.icon;
            return (
              <div
                key={feat.title}
                className={`animate-fade-up stagger-${idx + 1} lg:col-span-3`}
              >
                <Icon className="h-5 w-5 text-brand dark:text-brand-dark" aria-hidden="true" />
                <h2 className="mt-3 text-sm font-semibold text-neutral-950 dark:text-white">
                  {feat.title}
                </h2>
                <p className="mt-1.5 type-body">{feat.description}</p>
              </div>
            );
          })}
        </section>
      </main>

      <footer className="border-t border-neutral-200 py-8 dark:border-neutral-800">
        <div className="mx-auto flex max-w-7xl items-center justify-between px-6 type-caption">
          <span>ExpiryX</span>
          <span>Synchronized across Web &amp; Android</span>
        </div>
      </footer>
    </div>
  );
}

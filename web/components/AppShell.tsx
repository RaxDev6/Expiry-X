"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  Bell,
  CalendarDays,
  Heart,
  Home,
  LogOut,
  Package,
  Settings,
  Tag,
} from "lucide-react";
import { useEffect, useState } from "react";
import { useAuth } from "./AuthProvider";
import { ThemeToggle } from "./ui/ThemeToggle";
import { apiFetch } from "@/lib/api";
import { realtimeSync } from "@/lib/realtime";

const CONSUMER_NAV = [
  { href: "/consumer", label: "Dashboard", icon: Home },
  { href: "/consumer/products", label: "Products", icon: Package },
  { href: "/consumer/calendar", label: "Calendar", icon: CalendarDays },
  { href: "/deals", label: "Discover", icon: Tag },
  { href: "/consumer/favorites", label: "Favorites", icon: Heart },
  { href: "/notifications", label: "Notifications", icon: Bell },
  { href: "/profile", label: "Profile", icon: Settings },
];

const MOBILE_NAV = [
  { href: "/consumer", label: "Home", icon: Home },
  { href: "/consumer/products", label: "Products", icon: Package },
  { href: "/consumer/calendar", label: "Calendar", icon: CalendarDays },
  { href: "/deals", label: "Discover", icon: Tag },
  { href: "/profile", label: "Profile", icon: Settings },
];

export function AppShell({ children }: { children: React.ReactNode }) {
  const { user, signOut } = useAuth();
  const pathname = usePathname();
  const [unreadCount, setUnreadCount] = useState(0);

  useEffect(() => {
    if (!user) return;
    const loadCount = () => {
      apiFetch<{ unread_count: number }>("/notifications/unread-count")
        .then((res) => setUnreadCount(res.unread_count || 0))
        .catch(() => {});
    };
    loadCount();
    return realtimeSync.subscribe((ev) => {
      if (ev.entity_type === "notification") loadCount();
    });
  }, [user]);

  const isActive = (href: string) =>
    href === "/consumer" ? pathname === "/consumer" : pathname.startsWith(href);

  return (
    <div className="flex min-h-screen bg-surface-light text-neutral-900 dark:bg-surface-dark dark:text-neutral-100">
      {/* Desktop Sidebar */}
      <aside className="hidden w-60 shrink-0 flex-col border-r border-neutral-200 bg-white px-4 py-5 dark:border-neutral-800 dark:bg-surface-dark lg:flex">
        <Link href="/consumer" className="flex items-center gap-2.5 px-2 font-semibold tracking-tight">
          <span className="grid h-8 w-8 place-items-center rounded-lg bg-brand text-xs font-bold text-white dark:bg-brand-dark dark:text-neutral-950">
            EX
          </span>
          <span className="text-base text-neutral-950 dark:text-white">ExpiryX</span>
        </Link>

        <nav aria-label="Sidebar" className="mt-8 flex flex-1 flex-col gap-1">
          {CONSUMER_NAV.map((item) => {
            const Icon = item.icon;
            const active = isActive(item.href);
            return (
              <Link
                key={item.href}
                href={item.href}
                className={`flex items-center justify-between rounded-lg px-3 py-2 text-sm font-medium transition-colors ${
                  active
                    ? "bg-neutral-100 text-neutral-950 dark:bg-neutral-800 dark:text-white"
                    : "text-neutral-600 hover:bg-neutral-50 hover:text-neutral-950 dark:text-neutral-400 dark:hover:bg-neutral-800/50 dark:hover:text-white"
                }`}
              >
                <span className="flex items-center gap-2.5">
                  <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                  {item.label}
                </span>
                {item.href === "/notifications" && unreadCount > 0 && (
                  <span className="text-xs font-semibold text-brand dark:text-brand-dark">
                    {unreadCount}
                  </span>
                )}
              </Link>
            );
          })}
        </nav>

        <div className="border-t border-neutral-200 pt-4 dark:border-neutral-800">
          {user && (
            <div className="mb-3 px-2">
              <p className="truncate text-xs font-medium text-neutral-900 dark:text-white">
                {user.consumer_profile?.full_name || user.email}
              </p>
              <p className="truncate text-xs text-neutral-500">{user.email}</p>
            </div>
          )}
          <div className="flex items-center justify-between gap-2 px-1">
            <ThemeToggle />
            <button
              type="button"
              onClick={signOut}
              className="inline-flex h-9 items-center gap-1.5 rounded-lg px-3 text-xs font-medium text-neutral-600 transition-colors hover:bg-neutral-100 hover:text-neutral-950 dark:text-neutral-400 dark:hover:bg-neutral-800 dark:hover:text-white"
            >
              <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
              Sign out
            </button>
          </div>
        </div>
      </aside>

      {/* Main Content Area */}
      <div className="flex min-w-0 flex-1 flex-col">
        {/* Mobile / Tablet Top Header */}
        <header className="sticky top-0 z-20 flex h-14 items-center justify-between border-b border-neutral-200 bg-white/95 px-4 backdrop-blur dark:border-neutral-800 dark:bg-surface-dark/95 lg:hidden">
          <Link href="/consumer" className="flex items-center gap-2 font-semibold tracking-tight">
            <span className="grid h-7 w-7 place-items-center rounded-md bg-brand text-[11px] font-bold text-white dark:bg-brand-dark dark:text-neutral-950">
              EX
            </span>
            <span className="text-sm">ExpiryX</span>
          </Link>
          <div className="flex items-center gap-2">
            <Link
              href="/notifications"
              aria-label="Notifications"
              className="relative inline-flex h-9 w-9 items-center justify-center rounded-lg border border-neutral-200 bg-white text-neutral-600 dark:border-neutral-800 dark:bg-surface-dark-muted dark:text-neutral-400"
            >
              <Bell className="h-4 w-4" />
              {unreadCount > 0 && (
                <span className="absolute right-2 top-2 h-1.5 w-1.5 rounded-full bg-brand dark:bg-brand-dark" />
              )}
            </Link>
            <ThemeToggle />
          </div>
        </header>

        <main className="mx-auto w-full max-w-7xl flex-1 px-4 pb-24 pt-6 sm:px-6 lg:px-10 lg:pb-12 lg:pt-10">
          {children}
        </main>

        {/* Mobile Bottom Tab Bar */}
        <nav
          aria-label="Mobile navigation"
          className="fixed bottom-0 left-0 right-0 z-30 flex items-center justify-around border-t border-neutral-200 bg-white/95 px-2 py-2 backdrop-blur dark:border-neutral-800 dark:bg-surface-dark/95 lg:hidden"
        >
          {MOBILE_NAV.map((item) => {
            const Icon = item.icon;
            const active = isActive(item.href);
            return (
              <Link
                key={item.href}
                href={item.href}
                className={`flex flex-col items-center gap-1 rounded-lg px-3 py-1 text-[11px] font-medium transition-colors ${
                  active
                    ? "text-brand dark:text-brand-dark"
                    : "text-neutral-500 dark:text-neutral-400"
                }`}
              >
                <Icon className="h-5 w-5" aria-hidden="true" />
                {item.label}
              </Link>
            );
          })}
        </nav>
      </div>
    </div>
  );
}

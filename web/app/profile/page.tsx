"use client";

import { useCallback, useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { useAuth } from "@/components/AuthProvider";
import { Button } from "@/components/ui/Button";
import { ErrorState, LoadingState } from "@/components/ui/StateView";
import { ThemeToggle } from "@/components/ui/ThemeToggle";
import { apiFetch } from "@/lib/api";
import type { NotificationPreference } from "@/lib/types";

export default function ProfileSettingsPage() {
  const { user, signOut } = useAuth();
  const [prefs, setPrefs] = useState<NotificationPreference | null>(null);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [savedMsg, setSavedMsg] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const loadPrefs = useCallback(async () => {
    try {
      setError(null);
      const data = await apiFetch<NotificationPreference>("/notifications/preferences");
      setPrefs(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load preferences.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!user) return;
    loadPrefs();
  }, [user, loadPrefs]);

  async function savePreferences() {
    if (!prefs) return;
    setSaving(true);
    setSavedMsg(null);
    setError(null);
    try {
      const updated = await apiFetch<NotificationPreference>("/notifications/preferences", {
        method: "PUT",
        body: JSON.stringify(prefs),
      });
      setPrefs(updated);
      setSavedMsg("Preferences saved.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save preferences.");
    } finally {
      setSaving(false);
    }
  }

  return (
    <AppShell>
      <div className="mb-8">
        <h1 className="type-display animate-fade-up">Profile &amp; Settings</h1>
        <p className="stagger-1 mt-1 animate-fade-up type-body">
          Manage your unified ExpiryX account and reminder preferences.
        </p>
      </div>

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        {/* Account Info */}
        <section className="rounded-xl border border-neutral-200 bg-white p-6 shadow-subtle dark:border-neutral-800 dark:bg-surface-dark-muted lg:col-span-5">
          <h2 className="type-heading">Account</h2>
          {user && (
            <dl className="mt-5 space-y-4 text-sm">
              <div>
                <dt className="type-caption">Name</dt>
                <dd className="mt-0.5 font-medium">
                  {user.consumer_profile?.full_name || "—"}
                </dd>
              </div>
              <div>
                <dt className="type-caption">Email</dt>
                <dd className="mt-0.5 font-medium">{user.email}</dd>
              </div>
              <div>
                <dt className="type-caption">Workspace role</dt>
                <dd className="mt-0.5 font-medium capitalize">{user.role}</dd>
              </div>
              <div>
                <dt className="type-caption">Appearance</dt>
                <dd className="mt-1.5 flex items-center gap-3">
                  <ThemeToggle />
                  <span className="type-body">Light / Dark theme</span>
                </dd>
              </div>
            </dl>
          )}
          <div className="mt-6 border-t border-neutral-100 pt-5 dark:border-neutral-800">
            <Button variant="danger" size="sm" onClick={signOut}>
              Sign out
            </Button>
          </div>
        </section>

        {/* Notification Preferences */}
        <section className="rounded-xl border border-neutral-200 bg-white p-6 shadow-subtle dark:border-neutral-800 dark:bg-surface-dark-muted lg:col-span-7">
          <h2 className="type-heading">Reminders</h2>
          <p className="mt-1 type-body">
            Control when ExpiryX notifies you about expiring products and deals.
          </p>

          {error && <div className="mt-4"><ErrorState message={error} onRetry={loadPrefs} /></div>}

          {loading ? (
            <div className="mt-4"><LoadingState label="Loading preferences..." /></div>
          ) : prefs ? (
            <div className="mt-6 space-y-4">
              {[
                {
                  key: "push_enabled" as const,
                  title: "Push notifications",
                  desc: "Receive expiry reminders on connected devices.",
                },
                {
                  key: "daily_digest_enabled" as const,
                  title: "Daily digest",
                  desc: "Get one concise summary of items expiring soon.",
                },
                {
                  key: "deal_updates_enabled" as const,
                  title: "Deal updates",
                  desc: "Be notified about saved deals and price drops.",
                },
              ].map((row) => (
                <label
                  key={row.key}
                  className="flex cursor-pointer items-center justify-between gap-4 rounded-lg border border-neutral-200 p-4 dark:border-neutral-800"
                >
                  <div>
                    <p className="text-sm font-medium text-neutral-950 dark:text-white">
                      {row.title}
                    </p>
                    <p className="type-caption">{row.desc}</p>
                  </div>
                  <input
                    type="checkbox"
                    checked={prefs[row.key]}
                    onChange={(e) =>
                      setPrefs((prev) => (prev ? { ...prev, [row.key]: e.target.checked } : prev))
                    }
                    className="h-4 w-4 accent-brand"
                  />
                </label>
              ))}

              <div className="flex items-center justify-between pt-2">
                <span className="text-xs text-emerald-600 dark:text-emerald-400">
                  {savedMsg || ""}
                </span>
                <Button onClick={savePreferences} loading={saving}>
                  Save preferences
                </Button>
              </div>
            </div>
          ) : null}
        </section>
      </div>
    </AppShell>
  );
}

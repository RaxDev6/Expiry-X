import { useState } from "react";
import type { UserProfile } from "../types";
import {
  IconAdd,
  IconCheck,
  IconInventory,
  IconMoon,
  IconStorefront,
  IconSun,
} from "./Icons";

interface RoleSelectionViewProps {
  isDarkActive: boolean;
  isLoading: boolean;
  error: string | null;
  onToggleTheme: () => void;
  onContinue: (role: "consumer" | "seller") => void;
  onSignOut: () => void;
}

/**
 * Mirrors Android RoleSelectionScreen (OnboardingScreens.kt).
 */
export function RoleSelectionView({
  isDarkActive,
  isLoading,
  error,
  onToggleTheme,
  onContinue,
  onSignOut,
}: RoleSelectionViewProps) {
  const [selected, setSelected] = useState<"consumer" | "seller" | null>(null);

  const roles: {
    id: "consumer" | "seller";
    title: string;
    description: string;
    chip: string;
    icon: typeof IconInventory;
  }[] = [
    {
      id: "consumer",
      title: "Consumer",
      description: "Track expiry dates, scan products, get reminders and explore nearby deals.",
      chip: "Select Consumer",
      icon: IconInventory,
    },
    {
      id: "seller",
      title: "Seller",
      description: "Manage your store, inventory batches, expiry dates and discounts.",
      chip: "Select Seller",
      icon: IconStorefront,
    },
  ];

  return (
    <div className="landing-shell">
      <header className="landing-header">
        <div className="brand">
          <span className="brand-mark">
            <IconInventory size={20} />
          </span>
          <span>ExpiryX</span>
        </div>
        <button
          type="button"
          className="icon-btn"
          aria-label={isDarkActive ? "Switch to light mode" : "Switch to dark mode"}
          onClick={onToggleTheme}
        >
          {isDarkActive ? <IconSun size={20} /> : <IconMoon size={20} />}
        </button>
      </header>

      <main className="landing-main" style={{ maxWidth: 680, justifyContent: "center" }}>
        <div style={{ textAlign: "center" }} className="stack-xs">
          <div style={{ display: "flex", justifyContent: "center", marginBottom: 8 }}>
            <span className="status-pill status-primary">
              <IconCheck size={14} />
              Google Sign-In successful
            </span>
          </div>
          <h1 className="type-display-small">Welcome to ExpiryX</h1>
          <p className="type-body-large" style={{ color: "var(--md-on-surface-variant)" }}>
            How would you like to use ExpiryX?
          </p>
        </div>

        <div className="list-grid-2">
          {roles.map((r) => {
            const Icon = r.icon;
            const isSelected = selected === r.id;
            return (
              <button
                key={r.id}
                type="button"
                disabled={isLoading}
                className={`ex-card ex-card-interactive ${isSelected ? "ex-card-selected" : ""}`}
                style={{ textAlign: "left", padding: 24, gap: 16 }}
                onClick={() => setSelected(r.id)}
              >
                <div className="row-between" style={{ width: "100%" }}>
                  <div className="feature-icon-box" style={{ width: 48, height: 48 }}>
                    <Icon size={24} />
                  </div>
                  <span className={`selection-radio ${isSelected ? "selected" : ""}`}>
                    {isSelected && <IconCheck size={14} />}
                  </span>
                </div>
                <div className="stack-xs">
                  <span className="type-title-medium">{r.title}</span>
                  <span className="type-body-small">{r.description}</span>
                </div>
                <span className={`status-pill ${isSelected ? "status-fresh" : "status-primary"}`}>
                  {r.chip}
                </span>
              </button>
            );
          })}
        </div>

        {error && (
          <p className="error-text" role="alert" style={{ textAlign: "center" }}>
            {error}
          </p>
        )}

        <div className="stack-sm">
          <button
            type="button"
            className="btn-primary btn-lg btn-full"
            disabled={!selected || isLoading}
            onClick={() => selected && onContinue(selected)}
          >
            {isLoading ? "Setting up..." : "Continue"}
          </button>
          <button
            type="button"
            className="btn-text btn-full"
            disabled={isLoading}
            onClick={onSignOut}
          >
            Use a different Google account
          </button>
        </div>
      </main>
    </div>
  );
}

interface ProfileSelectorViewProps {
  profiles: UserProfile[];
  initialSelectedId: string | null;
  isDarkActive: boolean;
  isLoading: boolean;
  error: string | null;
  onToggleTheme: () => void;
  onContinue: (profileId: string) => void;
  onAddProfile: () => void;
  onSignOut: () => void;
}

/**
 * Mirrors Android ProfileSelectorScreen.kt ("Who's using ExpiryX?").
 */
export function ProfileSelectorView({
  profiles,
  initialSelectedId,
  isDarkActive,
  isLoading,
  error,
  onToggleTheme,
  onContinue,
  onAddProfile,
  onSignOut,
}: ProfileSelectorViewProps) {
  const [selectedId, setSelectedId] = useState<string | null>(
    initialSelectedId ||
      profiles.find((p) => p.is_default)?.id ||
      profiles[0]?.id ||
      null
  );

  return (
    <div className="landing-shell">
      <header className="landing-header">
        <div className="brand">
          <span className="brand-mark">
            <IconInventory size={20} />
          </span>
          <span>ExpiryX</span>
        </div>
        <div className="row" style={{ gap: 6 }}>
          <button
            type="button"
            className="icon-btn"
            aria-label={isDarkActive ? "Switch to light mode" : "Switch to dark mode"}
            onClick={onToggleTheme}
          >
            {isDarkActive ? <IconSun size={20} /> : <IconMoon size={20} />}
          </button>
          <button type="button" className="btn-text btn-sm" onClick={onSignOut}>
            Sign out
          </button>
        </div>
      </header>

      <main className="landing-main" style={{ maxWidth: 560, justifyContent: "center" }}>
        <div className="stack-xs">
          <h1 className="type-headline-medium">Who&apos;s using ExpiryX?</h1>
          <p className="type-body-medium">
            Choose a profile linked to your Google account. Each profile keeps its own data and settings.
          </p>
        </div>

        <div className="stack-sm">
          {profiles.map((p) => {
            const selected = selectedId === p.id;
            return (
              <button
                key={p.id}
                type="button"
                className={`profile-select-card ${selected ? "selected" : ""}`}
                onClick={() => setSelectedId(p.id)}
              >
                <div className="avatar">
                  {p.avatar_url ? (
                    <img
                      src={p.avatar_url}
                      alt={p.profile_name}
                      style={{ width: "100%", height: "100%", objectFit: "cover" }}
                    />
                  ) : (
                    p.profile_name.slice(0, 1).toUpperCase()
                  )}
                </div>
                <div className="stack-xs flex-1">
                  <span className="type-title-medium">{p.profile_name}</span>
                  <span className="type-body-small" style={{ textTransform: "capitalize" }}>
                    {p.role}
                    {p.business_name ? ` · ${p.business_name}` : ""}
                  </span>
                </div>
                <span className={`selection-radio ${selected ? "selected" : ""}`}>
                  {selected && <IconCheck size={14} />}
                </span>
              </button>
            );
          })}

          <button
            type="button"
            className="profile-select-card"
            onClick={onAddProfile}
          >
            <div
              className="avatar"
              style={{
                background: "var(--md-surface-variant)",
                color: "var(--md-primary)",
              }}
            >
              <IconAdd size={22} />
            </div>
            <div className="stack-xs flex-1">
              <span className="type-title-medium">Add New Profile</span>
              <span className="type-body-small">
                Create another Consumer or Seller profile without signing out.
              </span>
            </div>
          </button>
        </div>

        {error && (
          <p className="error-text" role="alert">
            {error}
          </p>
        )}

        <button
          type="button"
          className="btn-primary btn-lg btn-full"
          disabled={!selectedId || isLoading}
          onClick={() => selectedId && onContinue(selectedId)}
        >
          {isLoading ? "Opening dashboard..." : "Continue"}
        </button>
      </main>
    </div>
  );
}

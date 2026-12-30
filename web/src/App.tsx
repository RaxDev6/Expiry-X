import { useEffect, useState } from "react";
import { api, clearTokens, createSyncSocket, getAccessToken } from "./api";
import { AuthPage, RoleSelectionPage } from "./pages/AuthPages";
import {
  AnalyticsPage,
  CalendarPage,
  DashboardPage,
  DiscoverPage,
  NotificationsPage,
  ProductsPage,
  SettingsPage
} from "./pages/ConsumerPages";
import type { ConsumerProduct, User } from "./types";

type TabKey = "home" | "products" | "calendar" | "discover" | "alerts" | "analytics" | "settings";
type ThemeMode = "system" | "light" | "dark";

const NAV_ITEMS: Array<{ key: TabKey; label: string }> = [
  { key: "home", label: "Home" },
  { key: "products", label: "Products" },
  { key: "calendar", label: "Calendar" },
  { key: "discover", label: "Deals" },
  { key: "alerts", label: "Alerts" },
  { key: "analytics", label: "Analytics" },
  { key: "settings", label: "Settings" }
];

export function App() {
  const [user, setUser] = useState<User | null>(null);
  const [booting, setBooting] = useState(true);
  const [needsRole, setNeedsRole] = useState(false);
  const [tab, setTab] = useState<TabKey>("home");
  const [syncTick, setSyncTick] = useState(0);
  const [selectedProduct, setSelectedProduct] = useState<ConsumerProduct | null>(null);
  const [startCreating, setStartCreating] = useState(false);
  const [theme, setTheme] = useState<ThemeMode>(
    () => (localStorage.getItem("expiryx_theme") as ThemeMode) || "system"
  );

  useEffect(() => {
    const applied =
      theme === "system"
        ? window.matchMedia("(prefers-color-scheme: dark)").matches
          ? "dark"
          : "light"
        : theme;
    document.documentElement.setAttribute("data-theme", applied);
    localStorage.setItem("expiryx_theme", theme);
  }, [theme]);

  useEffect(() => {
    if (!getAccessToken()) {
      setBooting(false);
      return;
    }
    api
      .me()
      .then((u) => {
        setUser(u);
        setNeedsRole(!u.role_selected || !u.is_setup_complete);
      })
      .catch(() => {
        clearTokens();
      })
      .finally(() => setBooting(false));
  }, []);

  useEffect(() => {
    if (!user || needsRole || user.role !== "consumer") return;
    const ws = createSyncSocket(() => {
      setSyncTick((n) => n + 1);
    });
    return () => ws?.close();
  }, [user, needsRole]);

  if (booting) {
    return (
      <div className="auth-center">
        <span className="muted">Loading ExpiryX...</span>
      </div>
    );
  }

  if (!user) {
    return (
      <AuthPage
        onAuthenticated={(u, needRole) => {
          setUser(u);
          setNeedsRole(needRole);
        }}
      />
    );
  }

  if (needsRole) {
    return (
      <RoleSelectionPage
        onRoleSaved={(u) => {
          setUser(u);
          setNeedsRole(false);
        }}
      />
    );
  }

  if (user.role !== "consumer") {
    return (
      <div className="auth-center">
        <div className="card auth-card stack" style={{ maxWidth: 460 }}>
          <h1 className="page-title">Consumer phase active</h1>
          <p className="page-subtitle">
            Seller UI development is scheduled for the next phase. Sign out to use a Consumer account.
          </p>
          <button
            className="btn btn-secondary"
            onClick={async () => {
              await api.logout().catch(() => {});
              clearTokens();
              setUser(null);
            }}
          >
            Sign out
          </button>
        </div>
      </div>
    );
  }

  const handleLogout = async () => {
    await api.logout().catch(() => {});
    clearTokens();
    setUser(null);
  };

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">ExpiryX</div>
        {NAV_ITEMS.map((item) => (
          <button
            key={item.key}
            className={`nav-item ${tab === item.key ? "active" : ""}`}
            onClick={() => {
              setSelectedProduct(null);
              setStartCreating(false);
              setTab(item.key);
            }}
          >
            {item.label}
          </button>
        ))}
      </aside>

      <main className="main-content">
        {tab === "home" && (
          <DashboardPage
            syncTick={syncTick}
            onOpenProduct={(p) => {
              setSelectedProduct(p);
              setStartCreating(false);
              setTab("products");
            }}
            onAddProduct={() => {
              setSelectedProduct(null);
              setStartCreating(true);
              setTab("products");
            }}
            onNavigate={(next) => setTab(next as TabKey)}
          />
        )}
        {tab === "products" && (
          <ProductsPage
            syncTick={syncTick}
            initialProduct={selectedProduct}
            startCreating={startCreating}
            onClearInitial={() => {
              setSelectedProduct(null);
              setStartCreating(false);
            }}
          />
        )}
        {tab === "calendar" && (
          <CalendarPage
            syncTick={syncTick}
            onOpenProduct={(p) => {
              setSelectedProduct(p);
              setStartCreating(false);
              setTab("products");
            }}
          />
        )}
        {tab === "discover" && <DiscoverPage syncTick={syncTick} />}
        {tab === "alerts" && <NotificationsPage syncTick={syncTick} />}
        {tab === "analytics" && <AnalyticsPage syncTick={syncTick} />}
        {tab === "settings" && (
          <SettingsPage
            user={user}
            theme={theme}
            onThemeChange={setTheme}
            onUserUpdated={setUser}
            onLogout={handleLogout}
          />
        )}
      </main>

      <nav className="mobile-nav">
        {NAV_ITEMS.slice(0, 5).map((item) => (
          <button
            key={item.key}
            className={`nav-item ${tab === item.key ? "active" : ""}`}
            onClick={() => setTab(item.key)}
          >
            {item.label}
          </button>
        ))}
      </nav>
    </div>
  );
}

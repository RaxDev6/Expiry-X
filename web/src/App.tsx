import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, clearSession, getStoredToken, saveSession } from "./api";
import { REALTIME_EVENTS, realtimeClient } from "./realtime";
import { AndroidDownloadButton } from "./components/AndroidDownloadButton";
import { LandingView } from "./components/LandingView";
import { ProfileSelectorView, RoleSelectionView } from "./components/AuthOnboardingViews";
import {
  consumeGoogleRedirectIdToken,
  isFirebaseConfigured,
  signInWithGoogleGetIdToken,
  signOutFirebase,
} from "./firebase";
import { ScanProductView } from "./components/ScanProductView";
import {
  InventoryDetailModal,
  SellerActivityView,
  SellerBulkImportView,
  SellerExpiryBucketsView,
  SellerProfileEditor,
} from "./components/SellerOperationsView";
import {
  IconAdd,
  IconAnalytics,
  IconBell,
  IconCalendar,
  IconCheck,
  IconChevronLeft,
  IconChevronRight,
  IconClock,
  IconClose,
  IconDashboard,
  IconDirections,
  IconDownload,
  IconEdit,
  IconHeart,
  IconHistory,
  IconHome,
  IconInbox,
  IconInventory,
  IconLocation,
  IconLogout,
  IconMoon,
  IconPerson,
  IconRefresh,
  IconScanner,
  IconSearch,
  IconShield,
  IconSparkles,
  IconStorefront,
  IconSun,
  IconSwitch,
  IconTag,
  IconTrash,
  IconUpload,
} from "./components/Icons";
import { resolveProductImage } from "./productImages";
import type {
  ActiveSession,
  AdminPlatformStats,
  AdminUserItem,
  Category,
  ConsumerAnalytics,
  ConsumerDashboard,
  ConsumerPreference,
  ConsumerProduct,
  Deal,
  DiscountRecommendation,
  InventoryBatchItem,
  InventoryDetailItem,
  NearbyShop,
  NotificationItem,
  NotificationPreference,
  OrderItem,
  PersonalizedDeals,
  ProductReportItem,
  SellerAnalytics,
  SellerDashboard,
  SellerIntelligenceDashboard,
  SellerInventoryItem,
  UserProfile,
} from "./types";

type View =
  | "landing"
  | "role-select"
  | "profile-select"
  | "consumer-home"
  | "consumer-scan"
  | "consumer-products"
  | "consumer-calendar"
  | "deals"
  | "for-you"
  | "shops"
  | "saved"
  | "consumer-orders"
  | "seller-dashboard"
  | "seller-inventory"
  | "seller-expiry"
  | "seller-scan"
  | "seller-import"
  | "seller-activity"
  | "seller-intel"
  | "seller-deals"
  | "seller-orders"
  | "admin-dashboard"
  | "notifications"
  | "analytics"
  | "privacy";

type ThemeMode = "system" | "light" | "dark";

interface NavItem {
  id: View;
  label: string;
  shortLabel: string;
  icon: (active: boolean) => ReactNode;
}

function formatDaysLabel(days: number): string {
  if (days < 0) return `${Math.abs(days)}d ago`;
  if (days === 0) return "Today";
  if (days === 1) return "1d left";
  return `${days}d left`;
}

function ExpiryStatusBadge({ days, status }: { days?: number; status?: string }) {
  const s = status?.toLowerCase();
  let cls = "status-fresh";
  let label = "Fresh";

  if (s === "expired" || (typeof days === "number" && days < 0)) {
    cls = "status-expired";
    label = typeof days === "number" && days < 0 ? `${Math.abs(days)}d ago` : "Expired";
  } else if (s === "expiring_today" || days === 0) {
    cls = "status-today";
    label = "Today";
  } else if (s === "expiring_soon" || (typeof days === "number" && days <= 5)) {
    cls = "status-soon";
    label = typeof days === "number" ? formatDaysLabel(days) : "Expiring soon";
  } else if (s === "inactive") {
    cls = "status-neutral";
    label = "Inactive";
  } else if (s === "sold_out") {
    cls = "status-neutral";
    label = "Sold out";
  } else if (s === "active") {
    cls = "status-fresh";
    label = "Active";
  } else if (typeof days === "number") {
    label = formatDaysLabel(days);
  }

  return <span className={`status-pill ${cls}`}>{label}</span>;
}

function SimpleBarChart({
  items,
}: {
  items: { label: string; value: number; display: string }[];
}) {
  if (items.length === 0) return null;
  const maxVal = Math.max(1, ...items.map((i) => i.value));
  return (
    <div className="bar-chart">
      {items.map((item) => (
        <div key={item.label} className="bar-chart-row">
          <span className="bar-chart-label" title={item.label}>
            {item.label}
          </span>
          <div className="bar-chart-track">
            <div
              className="bar-chart-fill"
              style={{ width: `${Math.min(100, Math.max(0, (item.value / maxVal) * 100))}%` }}
            />
          </div>
          <span className="bar-chart-value">{item.display}</span>
        </div>
      ))}
    </div>
  );
}

function applyThemeMode(mode: ThemeMode) {
  const prefersDark =
    typeof window !== "undefined" &&
    window.matchMedia("(prefers-color-scheme: dark)").matches;
  const isDark = mode === "dark" || (mode === "system" && prefersDark);
  document.documentElement.setAttribute("data-theme", isDark ? "dark" : "light");
  document.documentElement.classList.toggle("dark", isDark);
}

function defaultViewForRole(r: string | null): View {
  if (r === "seller") return "seller-dashboard";
  if (r === "admin") return "admin-dashboard";
  if (r === "consumer") return "consumer-home";
  return "landing";
}

export default function App() {
  const [role, setRole] = useState<string | null>(() => localStorage.getItem("expiryx_role"));
  const [email, setEmail] = useState<string | null>(() => localStorage.getItem("expiryx_email"));
  const [view, setView] = useState<View>(() =>
    defaultViewForRole(localStorage.getItem("expiryx_role"))
  );
  const [themeMode, setThemeMode] = useState<ThemeMode>(() => {
    const saved = localStorage.getItem("expiryx_theme_mode");
    return saved === "light" || saved === "dark" || saved === "system" ? saved : "system";
  });

  const [categories, setCategories] = useState<Category[]>([]);
  const [deals, setDeals] = useState<Deal[]>([]);
  const [shops, setShops] = useState<NearbyShop[]>([]);
  const [savedDeals, setSavedDeals] = useState<Deal[]>([]);
  const [personalized, setPersonalized] = useState<PersonalizedDeals | null>(null);
  const [prefs, setPrefs] = useState<ConsumerPreference>({
    preferred_category_ids: [],
    search_radius_km: 10,
  });
  const [sellerIntel, setSellerIntel] = useState<SellerIntelligenceDashboard | null>(null);
  const [sellerDashboard, setSellerDashboard] = useState<SellerDashboard | null>(null);
  const [sellerInventory, setSellerInventory] = useState<SellerInventoryItem[]>([]);
  const [invSearch, setInvSearch] = useState("");
  const [sellerDeals, setSellerDeals] = useState<Deal[]>([]);
  const [sellerDealFilter, setSellerDealFilter] = useState("all");
  const [consumerDashboard, setConsumerDashboard] = useState<ConsumerDashboard | null>(null);
  const [consumerProducts, setConsumerProducts] = useState<ConsumerProduct[]>([]);
  const [productSearch, setProductSearch] = useState("");
  const [productStatusFilter, setProductStatusFilter] = useState("all");
  const [productCategoryFilter, setProductCategoryFilter] = useState("");
  const [orders, setOrders] = useState<OrderItem[]>([]);
  const [showAddProduct, setShowAddProduct] = useState(false);
  const [newProdName, setNewProdName] = useState("");
  const [newProdBrand, setNewProdBrand] = useState("");
  const [newProdExpiry, setNewProdExpiry] = useState("");
  const [newProdQty, setNewProdQty] = useState("1");
  const [newProdStorage, setNewProdStorage] = useState("");
  const [editingProduct, setEditingProduct] = useState<ConsumerProduct | null>(null);
  const [selectedInventory, setSelectedInventory] = useState<InventoryDetailItem | null>(null);
  const [showAddInventory, setShowAddInventory] = useState(false);
  const [newInvName, setNewInvName] = useState("");
  const [newInvBatch, setNewInvBatch] = useState("B-001");
  const [newInvExpiry, setNewInvExpiry] = useState("");
  const [newInvQty, setNewInvQty] = useState("10");
  const [newInvSellPrice, setNewInvSellPrice] = useState("");
  const [authTab, setAuthTab] = useState<"login" | "register" | "verify" | "forgot">("login");
  const [regRole, setRegRole] = useState<"consumer" | "seller">("consumer");
  const [regName, setRegName] = useState("");
  const [regPhone, setRegPhone] = useState("");
  const [regConfirmPass, setRegConfirmPass] = useState("");
  const [regBizName, setRegBizName] = useState("");
  const [regBizAddr, setRegBizAddr] = useState("");
  const [authOtp, setAuthOtp] = useState("");
  const [authNewPass, setAuthNewPass] = useState("");
  const [devOtpHint, setDevOtpHint] = useState<string | null>(null);
  const [googleLoading, setGoogleLoading] = useState(false);
  const [googleAuthError, setGoogleAuthError] = useState<string | null>(null);
  const [activeProfileId, setActiveProfileId] = useState<string | null>(null);
  const [calendarCursor, setCalendarCursor] = useState(() => {
    const d = new Date();
    return new Date(d.getFullYear(), d.getMonth(), 1);
  });
  const [selectedDay, setSelectedDay] = useState<string | null>(null);
  const [notifications, setNotifications] = useState<NotificationItem[]>([]);
  const [notifUnreadOnly, setNotifUnreadOnly] = useState(false);
  const [unreadCount, setUnreadCount] = useState(0);
  const [notifPrefs, setNotifPrefs] = useState<NotificationPreference | null>(null);
  const [adminStats, setAdminStats] = useState<AdminPlatformStats | null>(null);
  const [adminUsers, setAdminUsers] = useState<AdminUserItem[]>([]);
  const [adminReports, setAdminReports] = useState<ProductReportItem[]>([]);
  const [consumerAnalytics, setConsumerAnalytics] = useState<ConsumerAnalytics | null>(null);
  const [sellerAnalytics, setSellerAnalytics] = useState<SellerAnalytics | null>(null);
  const [rangeDays, setRangeDays] = useState<number | null>(null);
  const [sessions, setSessions] = useState<ActiveSession[]>([]);
  const [deleteConfirm, setDeleteConfirm] = useState("");
  const [profiles, setProfiles] = useState<UserProfile[]>([]);
  const [showProfilePicker, setShowProfilePicker] = useState(false);
  const [newProfileRole, setNewProfileRole] = useState<"consumer" | "seller">("consumer");
  const [newProfileName, setNewProfileName] = useState("");
  const [newBizName, setNewBizName] = useState("");
  const [newBizAddr, setNewBizAddr] = useState("");

  const [search, setSearch] = useState("");
  const [debouncedSearch, setDebouncedSearch] = useState("");
  const [categoryId, setCategoryId] = useState("");
  const [sortBy, setSortBy] = useState("discount");
  const [coords, setCoords] = useState<{ lat: number; lon: number } | null>(null);
  const [wsConnected, setWsConnected] = useState(false);
  const [loadingDeals, setLoadingDeals] = useState(true);

  const [selectedDeal, setSelectedDeal] = useState<Deal | null>(null);
  const [reserveQty, setReserveQty] = useState("1");
  const [publishTarget, setPublishTarget] = useState<DiscountRecommendation | null>(null);
  const [publishDiscount, setPublishDiscount] = useState("25");
  const [publishQty, setPublishQty] = useState("1");
  const [publishDays, setPublishDays] = useState("3");

  const [showAuth, setShowAuth] = useState(false);
  const [authEmail, setAuthEmail] = useState("");
  const [authPass, setAuthPass] = useState("");
  const [notice, setNotice] = useState<{ text: string; error?: boolean } | null>(null);

  const effectiveLat = coords?.lat ?? prefs.manual_latitude ?? undefined;
  const effectiveLon = coords?.lon ?? prefs.manual_longitude ?? undefined;

  useEffect(() => {
    applyThemeMode(themeMode);
    localStorage.setItem("expiryx_theme_mode", themeMode);
    if (themeMode !== "system") return;
    const mq = window.matchMedia("(prefers-color-scheme: dark)");
    const listener = () => applyThemeMode("system");
    mq.addEventListener("change", listener);
    return () => mq.removeEventListener("change", listener);
  }, [themeMode]);

  const flash = (text: string, error = false) => {
    setNotice({ text, error });
    window.setTimeout(() => setNotice(null), 4000);
  };

  useEffect(() => {
    const t = window.setTimeout(() => setDebouncedSearch(search), 300);
    return () => window.clearTimeout(t);
  }, [search]);

  const loadDeals = useCallback(async () => {
    setLoadingDeals(true);
    try {
      const res = await api.discoverDeals({
        search: debouncedSearch || undefined,
        category_id: categoryId || undefined,
        sort_by: sortBy,
        lat: effectiveLat,
        lon: effectiveLon,
      });
      setDeals(res.items);
    } catch (e) {
      flash((e as Error).message, true);
    } finally {
      setLoadingDeals(false);
    }
  }, [debouncedSearch, categoryId, sortBy, effectiveLat, effectiveLon]);

  const loadAnalytics = useCallback(async () => {
    if (!role) return;
    const start =
      rangeDays !== null
        ? new Date(Date.now() - rangeDays * 86400 * 1000).toISOString().slice(0, 10)
        : undefined;
    try {
      if (role === "consumer") {
        setConsumerAnalytics(await api.getConsumerAnalytics(start));
      } else if (role === "seller") {
        setSellerAnalytics(await api.getSellerAnalytics(start));
      }
    } catch (e) {
      flash((e as Error).message, true);
    }
  }, [role, rangeDays]);

  const loadPrivacy = useCallback(async () => {
    if (!role) return;
    try {
      const [sess, profs] = await Promise.all([api.getActiveSessions(), api.getProfiles()]);
      setSessions(sess);
      setProfiles(profs);
    } catch (e) {
      flash((e as Error).message, true);
    }
  }, [role]);

  const loadShops = useCallback(async () => {
    try {
      const list = await api.getNearbyShops(effectiveLat, effectiveLon, prefs.search_radius_km);
      setShops(list);
    } catch (e) {
      flash((e as Error).message, true);
    }
  }, [effectiveLat, effectiveLon, prefs.search_radius_km]);

  const loadSellerData = useCallback(async () => {
    if (role !== "seller") return;
    try {
      const [dash, inv, intel, list] = await Promise.all([
        api.getSellerDashboard(),
        api.listSellerInventory(invSearch.trim() || undefined),
        api.getSellerIntelligence(),
        api.getSellerDeals(),
      ]);
      setSellerDashboard(dash);
      setSellerInventory(inv.items || []);
      setSellerIntel(intel);
      setSellerDeals(list);
    } catch (e) {
      flash((e as Error).message, true);
    }
  }, [role, invSearch]);

  const loadConsumerDashboard = useCallback(async () => {
    if (role !== "consumer") return;
    try {
      setConsumerDashboard(await api.getConsumerDashboard());
    } catch (e) {
      flash((e as Error).message, true);
    }
  }, [role]);

  const loadConsumerProducts = useCallback(async () => {
    if (role !== "consumer") return;
    try {
      const res = await api.listConsumerProducts({
        search: productSearch.trim() || undefined,
        status: productStatusFilter,
      });
      setConsumerProducts(res.items || []);
    } catch (e) {
      flash((e as Error).message, true);
    }
  }, [role, productSearch, productStatusFilter]);

  const loadNotifications = useCallback(async () => {
    if (!role) return;
    try {
      const [list, cnt] = await Promise.all([
        api.getNotifications(notifUnreadOnly),
        api.getUnreadNotificationCount(),
      ]);
      setNotifications(list.items || []);
      setUnreadCount(cnt.unread_count || 0);
    } catch (e) {
      flash((e as Error).message, true);
    }
  }, [role, notifUnreadOnly]);

  const loadNotifPrefs = useCallback(async () => {
    if (!role) return;
    try {
      setNotifPrefs(await api.getNotificationPreferences());
    } catch {
      // non-blocking
    }
  }, [role]);

  const loadAdminData = useCallback(async () => {
    if (role !== "admin") return;
    try {
      const [stats, users, reports] = await Promise.all([
        api.getAdminStats(),
        api.listAdminUsers(),
        api.listAdminReports(),
      ]);
      setAdminStats(stats);
      setAdminUsers(users);
      setAdminReports(reports);
    } catch (e) {
      flash((e as Error).message, true);
    }
  }, [role]);

  const loadConsumerExtras = useCallback(async () => {
    if (role !== "consumer") return;
    try {
      const [rec, favs, p] = await Promise.all([
        api.getRecommendations(effectiveLat, effectiveLon),
        api.getFavorites(),
        api.getPreferences(),
      ]);
      setPersonalized(rec);
      setSavedDeals(favs);
      setPrefs(p);
    } catch {
      // ignore if session expired
    }
  }, [role, effectiveLat, effectiveLon]);

  useEffect(() => {
    api.getCategories().then(setCategories).catch(() => undefined);
  }, []);

  useEffect(() => {
    loadDeals();
  }, [loadDeals]);

  useEffect(() => {
    if (view === "consumer-home") loadConsumerDashboard();
    if (view === "consumer-products" || view === "consumer-calendar") loadConsumerProducts();
    if (view === "shops") loadShops();
    if (view === "for-you" || view === "saved") loadConsumerExtras();
    if (view === "consumer-orders") {
      api.getConsumerOrders().then(setOrders).catch((e) => flash((e as Error).message, true));
    }
    if (view === "seller-orders") {
      api.getSellerOrders().then(setOrders).catch((e) => flash((e as Error).message, true));
    }
    if (
      view === "seller-dashboard" ||
      view === "seller-inventory" ||
      view === "seller-intel" ||
      view === "seller-deals"
    ) {
      loadSellerData();
    }
    if (view === "admin-dashboard") loadAdminData();
    if (view === "notifications") loadNotifications();
    if (view === "analytics") loadAnalytics();
    if (view === "privacy") {
      loadPrivacy();
      loadNotifPrefs();
    }
  }, [
    view,
    loadConsumerDashboard,
    loadConsumerProducts,
    loadShops,
    loadConsumerExtras,
    loadSellerData,
    loadAdminData,
    loadNotifications,
    loadNotifPrefs,
    loadAnalytics,
    loadPrivacy,
  ]);

  useEffect(() => {
    if (!role) {
      setUnreadCount(0);
      return;
    }
    api
      .getUnreadNotificationCount()
      .then((res) => setUnreadCount(res.unread_count || 0))
      .catch(() => undefined);
  }, [role]);

  // Keep latest loaders in refs so the single WebSocket subscription never tears down on view/filter changes.
  const realtimeStateRef = useRef({
    role,
    view,
    loadDeals,
    loadShops,
    loadSellerData,
    loadConsumerDashboard,
    loadConsumerProducts,
    loadConsumerExtras,
    loadNotifications,
    loadAnalytics,
    loadPrivacy,
    loadAdminData,
  });
  realtimeStateRef.current = {
    role,
    view,
    loadDeals,
    loadShops,
    loadSellerData,
    loadConsumerDashboard,
    loadConsumerProducts,
    loadConsumerExtras,
    loadNotifications,
    loadAnalytics,
    loadPrivacy,
    loadAdminData,
  };

  // Real-time WebSocket sync across web & Android (single authenticated connection, auto-reconnect, dedup, stale rejection)
  useEffect(() => {
    const timers = new Map<string, number>();
    const schedule = (key: string, fn: () => void, delayMs = 200) => {
      const prev = timers.get(key);
      if (prev !== undefined) window.clearTimeout(prev);
      timers.set(
        key,
        window.setTimeout(() => {
          timers.delete(key);
          fn();
        }, delayMs)
      );
    };

    const refreshAuthoritative = () => {
      const s = realtimeStateRef.current;
      s.loadDeals();
      if (s.view === "shops") s.loadShops();
      if (s.role === "consumer") {
        s.loadConsumerDashboard();
        s.loadConsumerProducts();
        s.loadConsumerExtras();
        s.loadNotifications();
      } else if (s.role === "seller") {
        s.loadSellerData();
        s.loadNotifications();
      } else if (s.role === "admin") {
        s.loadAdminData();
        s.loadNotifications();
      }
      if (s.view === "analytics") s.loadAnalytics();
      if (s.view === "privacy") s.loadPrivacy();
    };

    const unsubscribe = realtimeClient.subscribe({
      onStateChange: (state) => {
        setWsConnected(state === "connected");
      },
      onReconnect: () => {
        schedule("reconnect", refreshAuthoritative, 150);
      },
      onEvent: (ev) => {
        const s = realtimeStateRef.current;
        switch (ev.event_type) {
          case REALTIME_EVENTS.DEAL_CREATED:
          case REALTIME_EVENTS.DEAL_UPDATED:
          case REALTIME_EVENTS.DEAL_DELETED:
            schedule("deals", () => s.loadDeals());
            if (s.view === "shops") schedule("shops", () => s.loadShops());
            if (s.role === "seller") schedule("seller", () => s.loadSellerData());
            if (s.role === "consumer") schedule("consumer-extras", () => s.loadConsumerExtras());
            if (s.view === "analytics") schedule("analytics", () => s.loadAnalytics());
            break;
          case REALTIME_EVENTS.INVENTORY_CREATED:
          case REALTIME_EVENTS.INVENTORY_UPDATED:
          case REALTIME_EVENTS.INVENTORY_DELETED:
          case REALTIME_EVENTS.BATCH_CREATED:
          case REALTIME_EVENTS.BATCH_UPDATED:
            if (s.role === "seller") {
              schedule("seller", () => s.loadSellerData());
              if (s.view === "analytics") schedule("analytics", () => s.loadAnalytics());
            }
            break;
          case REALTIME_EVENTS.ORDER_CREATED:
          case REALTIME_EVENTS.ORDER_UPDATED:
            if (s.role === "seller") {
              schedule("seller", () => s.loadSellerData());
              schedule("notifications", () => s.loadNotifications());
            } else if (s.role === "consumer") {
              schedule("consumer-extras", () => s.loadConsumerExtras());
              schedule("notifications", () => s.loadNotifications());
            }
            if (s.view === "analytics") schedule("analytics", () => s.loadAnalytics());
            break;
          case REALTIME_EVENTS.PRODUCT_EXPIRY_UPDATED:
            if (s.role === "consumer") {
              schedule("consumer-dash", () => s.loadConsumerDashboard());
              schedule("consumer-products", () => s.loadConsumerProducts());
              if (s.view === "analytics") schedule("analytics", () => s.loadAnalytics());
            } else if (s.role === "seller") {
              schedule("seller", () => s.loadSellerData());
            }
            break;
          case REALTIME_EVENTS.NOTIFICATION_CREATED:
            if (s.role) schedule("notifications", () => s.loadNotifications());
            break;
          case REALTIME_EVENTS.PROFILE_UPDATED:
            if (s.role) schedule("privacy", () => s.loadPrivacy());
            if (s.role === "consumer") schedule("consumer-dash", () => s.loadConsumerDashboard());
            if (s.role === "seller") schedule("seller", () => s.loadSellerData());
            break;
        }
      },
    });

    realtimeClient.connect(role);

    return () => {
      unsubscribe();
      timers.forEach((id) => window.clearTimeout(id));
      timers.clear();
    };
  }, [role]);

  const navItems: NavItem[] = useMemo(() => {
    if (role === "admin") {
      return [
        { id: "admin-dashboard", label: "Admin Dashboard", shortLabel: "Admin", icon: () => <IconShield size={20} /> },
        { id: "deals", label: "Marketplace", shortLabel: "Discover", icon: () => <IconTag size={20} /> },
        { id: "notifications", label: "Alerts", shortLabel: "Alerts", icon: () => <IconBell size={20} /> },
        { id: "privacy", label: "Profile & Settings", shortLabel: "Profile", icon: () => <IconPerson size={20} /> },
      ];
    }
    if (role === "seller") {
      return [
        { id: "seller-dashboard", label: "Dashboard", shortLabel: "Dashboard", icon: () => <IconDashboard size={20} /> },
        { id: "seller-inventory", label: "Inventory", shortLabel: "Inventory", icon: () => <IconInventory size={20} /> },
        { id: "seller-expiry", label: "Expiry Monitor", shortLabel: "Expiry", icon: () => <IconClock size={20} /> },
        { id: "seller-scan", label: "Scan Product", shortLabel: "Scan", icon: () => <IconScanner size={20} /> },
        { id: "seller-import", label: "CSV Import", shortLabel: "CSV", icon: () => <IconUpload size={20} /> },
        { id: "seller-activity", label: "Activity Log", shortLabel: "Log", icon: () => <IconHistory size={20} /> },
        { id: "seller-deals", label: "Deals (Optional)", shortLabel: "Deals", icon: () => <IconTag size={20} /> },
        { id: "seller-orders", label: "Orders", shortLabel: "Orders", icon: () => <IconHistory size={20} /> },
        { id: "seller-intel", label: "Intelligence", shortLabel: "Intel", icon: () => <IconSparkles size={20} /> },
        { id: "analytics", label: "Analytics", shortLabel: "Analytics", icon: () => <IconAnalytics size={20} /> },
        { id: "notifications", label: "Alerts", shortLabel: "Alerts", icon: () => <IconBell size={20} /> },
        { id: "privacy", label: "Profile & Settings", shortLabel: "Profile", icon: () => <IconPerson size={20} /> },
      ];
    }
    if (role === "consumer") {
      return [
        { id: "consumer-home", label: "Home", shortLabel: "Home", icon: () => <IconHome size={20} /> },
        { id: "consumer-scan", label: "Scan Product", shortLabel: "Scan", icon: () => <IconScanner size={20} /> },
        { id: "consumer-products", label: "My Products", shortLabel: "Products", icon: () => <IconInventory size={20} /> },
        { id: "consumer-calendar", label: "Expiry Calendar", shortLabel: "Calendar", icon: () => <IconCalendar size={20} /> },
        { id: "notifications", label: "Alerts", shortLabel: "Alerts", icon: () => <IconBell size={20} /> },
        { id: "analytics", label: "Analytics", shortLabel: "Analytics", icon: () => <IconAnalytics size={20} /> },
        { id: "deals", label: "Near-Expiry Deals", shortLabel: "Deals", icon: () => <IconTag size={20} /> },
        { id: "consumer-orders", label: "Reservations", shortLabel: "Orders", icon: () => <IconHistory size={20} /> },
        { id: "shops", label: "Nearby Shops", shortLabel: "Shops", icon: () => <IconStorefront size={20} /> },
        {
          id: "saved",
          label: savedDeals.length > 0 ? `Saved (${savedDeals.length})` : "Saved",
          shortLabel: "Saved",
          icon: (active) => <IconHeart size={20} filled={active} />,
        },
        { id: "privacy", label: "Profile & Settings", shortLabel: "Profile", icon: () => <IconPerson size={20} /> },
      ];
    }
    return [
      { id: "landing", label: "Overview", shortLabel: "Home", icon: () => <IconHome size={20} /> },
      { id: "deals", label: "Near-Expiry Deals", shortLabel: "Deals", icon: () => <IconTag size={20} /> },
      { id: "shops", label: "Nearby Shops", shortLabel: "Shops", icon: () => <IconStorefront size={20} /> },
    ];
  }, [role, savedDeals.length]);

  const mobileNavItems = useMemo(() => {
    if (role === "consumer") {
      return navItems.filter((n) =>
        ["consumer-home", "consumer-products", "consumer-scan", "notifications", "privacy"].includes(n.id)
      );
    }
    if (role === "seller") {
      return navItems.filter((n) =>
        ["seller-dashboard", "seller-inventory", "seller-expiry", "seller-scan", "privacy"].includes(n.id)
      );
    }
    return navItems.slice(0, 5);
  }, [navItems, role]);

  const pageTitle: Record<View, { title: string; subtitle: string }> = {
    landing: {
      title: "ExpiryX",
      subtitle: "Smart product expiry tracking & inventory management",
    },
    "role-select": {
      title: "Welcome to ExpiryX",
      subtitle: "Choose how you would like to use ExpiryX",
    },
    "profile-select": {
      title: "Who's using ExpiryX?",
      subtitle: "Select a profile linked to your Google account",
    },
    "consumer-home": {
      title: consumerDashboard?.greeting_name
        ? `Hello, ${consumerDashboard.greeting_name}`
        : "ExpiryX",
      subtitle: "Track expiry dates before waste happens",
    },
    "consumer-scan": {
      title: "Scan Product",
      subtitle: "Barcode lookup & OCR expiry-date extraction",
    },
    "consumer-products": {
      title: "My Products",
      subtitle: "Search, filter, edit, and manage tracked items",
    },
    "consumer-calendar": {
      title: "Expiry Calendar",
      subtitle: "Select a date to inspect expiring items",
    },
    deals: {
      title: "Near-Expiry Deals",
      subtitle: coords
        ? "Supporting waste-reduction offers · Location active"
        : "Supporting waste-reduction offers from verified sellers",
    },
    shops: {
      title: "Nearby Shops",
      subtitle: "Verified local stores with active offers",
    },
    "for-you": {
      title: "For You",
      subtitle: "Tailored picks based on your preferences",
    },
    saved: {
      title: "Saved Deals",
      subtitle: "Tracked across web and Android",
    },
    "consumer-orders": {
      title: "My Reservations",
      subtitle: "Pickup orders synced across web and Android",
    },
    "seller-orders": {
      title: "Store Reservations",
      subtitle: "Manage pickup reservations from consumers",
    },
    "seller-dashboard": {
      title: sellerDashboard?.business_name || "Seller Dashboard",
      subtitle: sellerDashboard
        ? `Verification: ${sellerDashboard.verification_status}`
        : "Overview of stock, expiry risk, and batches",
    },
    "seller-inventory": {
      title: "Store Inventory",
      subtitle: "Batch-level expiry tracking synced with Android",
    },
    "seller-expiry": {
      title: "Expiry Monitoring",
      subtitle: "Expired, today, 3-day, 7-day, and 30-day stock buckets",
    },
    "seller-scan": {
      title: "Scan Inventory",
      subtitle: "Barcode lookup & OCR batch extraction",
    },
    "seller-import": {
      title: "CSV Bulk Import",
      subtitle: "Import multiple products and expiry batches",
    },
    "seller-activity": {
      title: "Stock Movement Log",
      subtitle: "Additions, sales, write-offs, and deal activity",
    },
    "seller-intel": {
      title: "Expiry Intelligence",
      subtitle: "Risk classification & smart discount suggestions",
    },
    "seller-deals": {
      title: "Deals (Optional)",
      subtitle: "Supporting waste-reduction discounts on eligible stock",
    },
    "admin-dashboard": {
      title: "Admin Dashboard",
      subtitle: "Platform overview, users, and moderation",
    },
    notifications: {
      title: "Notifications",
      subtitle: "Duplicate-free alerts synced across devices",
    },
    analytics: {
      title: role === "seller" ? "Inventory Analytics" : "Consumer Analytics",
      subtitle: "Live metrics synced with your account",
    },
    privacy: {
      title: "Profile & Settings",
      subtitle: email || "Manage appearance, sessions, and data",
    },
  };

  const requestLocation = () => {
    if (!navigator.geolocation) {
      flash("Browser geolocation unavailable. Set an area manually.", true);
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setCoords({ lat: pos.coords.latitude, lon: pos.coords.longitude });
        setSortBy("distance");
        flash("Location updated locally (never shared with sellers).");
      },
      () => flash("Location permission denied. Use manual area selection instead.", true)
    );
  };

  const cycleQuickTheme = () => {
    const isDark = document.documentElement.getAttribute("data-theme") === "dark";
    setThemeMode(isDark ? "light" : "dark");
  };

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const res = await api.login(authEmail, authPass);
      saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
      setRole(res.user.role);
      setEmail(res.user.email);
      setShowAuth(false);
      setView(defaultViewForRole(res.user.role));
      flash(`Signed in as ${res.user.email}`);
    } catch (err) {
      flash((err as Error).message, true);
    }
  };

  const finishFirebaseLogin = useCallback(async (idToken: string) => {
    const res = await api.firebaseSignIn(idToken);
    saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
    setRole(res.user.role);
    setEmail(res.user.email);
    setActiveProfileId(res.active_profile_id || null);
    if (res.profiles && res.profiles.length > 0) {
      setProfiles(res.profiles);
    }
    const authState = res.auth_state || (res.needs_role_selection ? "role_not_selected" : "ready");
    if (authState === "multiple_profiles" || (res.profiles && res.profiles.length > 1)) {
      if (!res.profiles || res.profiles.length === 0) {
        const fetched = await api.getProfiles().catch(() => []);
        setProfiles(fetched);
      }
      setView("profile-select");
    } else if (
      res.needs_role_selection ||
      authState === "role_not_selected" ||
      authState === "profile_incomplete"
    ) {
      setView("role-select");
    } else {
      setView(defaultViewForRole(res.user.role));
      flash(`Signed in as ${res.user.email}`);
    }
  }, []);

  useEffect(() => {
    if (!isFirebaseConfigured()) return;
    let active = true;
    consumeGoogleRedirectIdToken()
      .then((idToken) => {
        if (!active || !idToken) return;
        setGoogleLoading(true);
        setGoogleAuthError(null);
        return finishFirebaseLogin(idToken);
      })
      .catch((err) => {
        if (active) setGoogleAuthError((err as Error).message);
      })
      .finally(() => {
        if (active) setGoogleLoading(false);
      });
    return () => {
      active = false;
    };
  }, [finishFirebaseLogin]);

  const handleGoogleSignIn = async () => {
    setGoogleAuthError(null);
    setGoogleLoading(true);
    try {
      const idToken = await signInWithGoogleGetIdToken();
      if (!idToken) return; // Redirect flow or user closed popup
      await finishFirebaseLogin(idToken);
    } catch (err) {
      setGoogleAuthError((err as Error).message || "Google sign-in failed.");
    } finally {
      setGoogleLoading(false);
    }
  };

  const handleLogout = async () => {
    const refresh = localStorage.getItem("expiryx_refresh_token");
    if (getStoredToken()) {
      await api.logout(refresh).catch(() => undefined);
    }
    await signOutFirebase();
    clearSession();
    setRole(null);
    setEmail(null);
    setActiveProfileId(null);
    setGoogleAuthError(null);
    setSellerIntel(null);
    setSellerDashboard(null);
    setSellerInventory([]);
    setSelectedInventory(null);
    setConsumerDashboard(null);
    setConsumerProducts([]);
    setAdminStats(null);
    setAdminUsers([]);
    setAdminReports([]);
    setNotifications([]);
    setUnreadCount(0);
    setPersonalized(null);
    setSavedDeals([]);
    setView("landing");
  };

  const openInventoryDetail = async (id: string) => {
    try {
      setSelectedInventory(await api.getInventoryDetail(id));
    } catch (e) {
      flash((e as Error).message, true);
    }
  };

  const handleCreateDealFromBatch = (batch: InventoryBatchItem) => {
    if (batch.expiry_status === "expired" || batch.days_until_expiry < 0) {
      flash("Expired batches cannot be listed as discount offers.", true);
      return;
    }
    setSelectedInventory(null);
    setPublishTarget({
      batch_id: batch.id,
      product_name: batch.inventory_name || "Inventory item",
      batch_number: batch.batch_number,
      expiry_date: batch.expiry_date,
      days_until_expiry: batch.days_until_expiry,
      risk_level: "warning",
      priority_score: 50,
      quantity: batch.quantity,
      original_price: batch.selling_price,
      minimum_price_floor: batch.minimum_selling_price || "0",
      recommended_discount_min: "10",
      recommended_discount_max: "50",
      suggested_discount_pct: "25",
      suggested_price: batch.selling_price,
      estimated_recovery_value: "0",
      estimated_loss_if_unsold: "0",
      has_active_deal: false,
      can_publish_deal: true,
      rationale: ["Discount configured manually from eligible non-expired batch."],
    });
    setPublishDiscount("25");
    setPublishQty(batch.quantity);
    setPublishDays("3");
  };

  const handleAddConsumerProduct = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newProdName.trim() || !newProdExpiry) return;
    try {
      await api.createConsumerProduct({
        name: newProdName.trim(),
        expiry_date: newProdExpiry,
        quantity: Math.max(1, Number(newProdQty) || 1),
        storage_location: newProdStorage.trim() || undefined,
      });
      setNewProdName("");
      setNewProdExpiry("");
      setNewProdQty("1");
      setNewProdStorage("");
      setShowAddProduct(false);
      flash("Product added.");
      loadConsumerProducts();
      loadConsumerDashboard();
    } catch (err) {
      flash((err as Error).message, true);
    }
  };

  const handleToggleFav = async (dealId: string) => {
    if (!role) {
      setShowAuth(true);
      return;
    }
    try {
      const res = await api.toggleFavorite(dealId);
      setDeals((prev) =>
        prev.map((d) => (d.id === dealId ? { ...d, is_favorite: res.is_favorite } : d))
      );
      if (selectedDeal?.id === dealId) {
        setSelectedDeal({ ...selectedDeal, is_favorite: res.is_favorite });
      }
      loadConsumerExtras();
    } catch (e) {
      flash((e as Error).message, true);
    }
  };

  const handleReserve = async () => {
    if (!selectedDeal) return;
    if (!role) {
      setShowAuth(true);
      return;
    }
    try {
      const ord = await api.createOrder(selectedDeal.id, reserveQty || "1");
      flash(`Reservation placed (#${ord.id.slice(0, 8)}) · Total $${ord.total_price}`);
      setSelectedDeal(null);
      loadDeals();
    } catch (e) {
      flash((e as Error).message, true);
    }
  };

  const handlePublishRecommendedDeal = async () => {
    if (!publishTarget) return;
    try {
      const validUntil = new Date(
        Date.now() + Math.max(1, Number(publishDays) || 3) * 86400 * 1000
      ).toISOString();
      await api.createSellerDeal({
        batch_id: publishTarget.batch_id,
        discount_percentage: Number(publishDiscount),
        available_quantity: Number(publishQty),
        valid_until: validUntil,
      });
      flash("Deal published and synced live to marketplace.");
      setPublishTarget(null);
      loadSellerData();
      loadDeals();
    } catch (e) {
      flash((e as Error).message, true);
    }
  };

  const filteredSellerDeals = useMemo(() => {
    if (sellerDealFilter === "all") return sellerDeals;
    return sellerDeals.filter((d) => d.status === sellerDealFilter);
  }, [sellerDeals, sellerDealFilter]);

  const isDarkActive =
    themeMode === "dark" ||
    (themeMode === "system" &&
      typeof window !== "undefined" &&
      window.matchMedia("(prefers-color-scheme: dark)").matches);

  const renderDealCard = (deal: Deal) => {
    const imgSrc = resolveProductImage(deal.title, deal.category_name, deal.image_url);
    return (
      <article key={deal.id} className="ex-card ex-card-interactive">
        <div className="deal-card-body">
          <img
            className="deal-thumb"
            src={imgSrc}
            alt={deal.title}
            loading="lazy"
            decoding="async"
          />
          <div className="deal-meta">
            <div className="row-between">
              <div className="row" style={{ gap: 6, flexWrap: "wrap" }}>
                <span className="status-pill status-primary">
                  {Math.round(Number(deal.discount_percentage))}% OFF
                </span>
                <ExpiryStatusBadge days={deal.days_until_expiry} />
              </div>
              {role !== "seller" && (
                <button
                  type="button"
                  className={`icon-btn ${deal.is_favorite ? "active" : ""}`}
                  style={{ width: 32, height: 32, marginRight: -6 }}
                  aria-label={deal.is_favorite ? "Remove from saved" : "Save deal"}
                  onClick={(e) => {
                    e.stopPropagation();
                    handleToggleFav(deal.id);
                  }}
                >
                  <IconHeart size={18} filled={deal.is_favorite} />
                </button>
              )}
            </div>
            <h3 className="type-title-medium truncate" title={deal.title}>
              {deal.title}
            </h3>
            <p className="type-body-small truncate">
              {deal.seller_name}
              {deal.seller_verified ? " · Verified" : ""}
              {deal.distance_km != null ? ` · ${deal.distance_km} km` : ""}
            </p>
            <div className="deal-price-row">
              <span className="deal-price-new">${deal.discounted_price}</span>
              <span className="deal-price-old">${deal.original_price}</span>
            </div>
            <p className="type-label-small" style={{ color: "var(--md-on-surface-variant)", margin: 0 }}>
              {deal.available_quantity} left · Expires {deal.expiry_date}
            </p>
          </div>
        </div>
        <div className="deal-actions">
          <button
            type="button"
            className="btn-primary btn-sm flex-1"
            onClick={async () => {
              setReserveQty("1");
              const full = await api.getDeal(deal.id, effectiveLat, effectiveLon).catch(() => deal);
              setSelectedDeal(full);
            }}
          >
            View deal
          </button>
          {role !== "seller" && (
            <button
              type="button"
              className="btn-secondary btn-sm"
              onClick={() => handleToggleFav(deal.id)}
            >
              {deal.is_favorite ? "Saved" : "Save"}
            </button>
          )}
        </div>
      </article>
    );
  };

  const renderAuthModal = () =>
    showAuth ? (
      <div className="modal-backdrop" onClick={() => setShowAuth(false)}>
        <div
          className="modal-panel"
          onClick={(e) => e.stopPropagation()}
          role="dialog"
          aria-modal="true"
        >
          <div className="sheet-handle" />
          <div style={{ display: "flex", flexDirection: "column", alignItems: "center", gap: 6, textAlign: "center" }}>
            <div className="brand-mark brand-mark-lg">
              <IconInventory size={30} />
            </div>
            <h2 className="type-headline-medium" style={{ marginTop: 4 }}>
              {authTab === "login"
                ? "Sign in to ExpiryX"
                : authTab === "register"
                  ? "Create ExpiryX account"
                  : authTab === "verify"
                    ? "Verify email"
                    : "Reset password"}
            </h2>
            <p className="type-body-small" style={{ maxWidth: 340 }}>
              Use the same account as the ExpiryX Android app to keep your products, inventory, and alerts in sync.
            </p>
          </div>

          {(authTab === "login" || authTab === "register") && (
            <div className="tab-row" style={{ margin: "0 0 4px", padding: 0 }}>
              <button
                type="button"
                className={`tab-item flex-1 ${authTab === "login" ? "active" : ""}`}
                onClick={() => setAuthTab("login")}
              >
                Sign in
              </button>
              <button
                type="button"
                className={`tab-item flex-1 ${authTab === "register" ? "active" : ""}`}
                onClick={() => setAuthTab("register")}
              >
                Create account
              </button>
            </div>
          )}

          {authTab === "login" && (
            <form className="stack-sm" onSubmit={handleLogin}>
              <div className="field-group">
                <label className="field-label" htmlFor="auth-email">Email</label>
                <input
                  id="auth-email"
                  className="ex-input"
                  type="email"
                  required
                  placeholder="you@example.com"
                  value={authEmail}
                  onChange={(e) => setAuthEmail(e.target.value)}
                />
              </div>
              <div className="field-group">
                <label className="field-label" htmlFor="auth-password">Password</label>
                <input
                  id="auth-password"
                  className="ex-input"
                  type="password"
                  required
                  placeholder="Password"
                  value={authPass}
                  onChange={(e) => setAuthPass(e.target.value)}
                />
              </div>
              <button type="submit" className="btn-primary btn-lg btn-full">
                Sign in with email
              </button>
              <div className="row-between">
                <button type="button" className="btn-text btn-sm" onClick={() => setAuthTab("forgot")}>
                  Forgot password?
                </button>
                <button type="button" className="btn-text btn-sm" onClick={() => setShowAuth(false)}>
                  Cancel
                </button>
              </div>
              <p className="type-label-small" style={{ color: "var(--md-on-surface-variant)", textAlign: "center", margin: 0 }}>
                Google Sign-In requires installing the Firebase JS SDK with VITE_FIREBASE_* keys.
              </p>
            </form>
          )}

          {authTab === "register" && (
            <form
              className="stack-sm"
              onSubmit={async (e) => {
                e.preventDefault();
                if (authPass !== regConfirmPass) {
                  flash("Passwords do not match.", true);
                  return;
                }
                try {
                  const res = await api.register({
                    role: regRole,
                    email: authEmail,
                    password: authPass,
                    confirm_password: regConfirmPass,
                    full_name: regRole === "consumer" ? regName : undefined,
                    phone: regRole === "seller" ? regPhone : regPhone || undefined,
                    business_name: regRole === "seller" ? regBizName : undefined,
                    owner_name: regRole === "seller" ? regName : undefined,
                    business_category: regRole === "seller" ? "Grocery" : undefined,
                    business_address: regRole === "seller" ? regBizAddr : undefined,
                  });
                  saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
                  setRole(res.user.role);
                  setEmail(res.user.email);
                  const otpHint = res.dev_verification_otp || res.dev_otp || null;
                  setDevOtpHint(otpHint);
                  if (otpHint) {
                    setAuthTab("verify");
                    flash("Account created! Enter the verification OTP.");
                  } else {
                    setShowAuth(false);
                    setView(defaultViewForRole(res.user.role));
                    flash(`Welcome to ExpiryX, ${res.user.email}!`);
                  }
                } catch (err) {
                  flash((err as Error).message, true);
                }
              }}
            >
              <div className="list-grid-2">
                {(["consumer", "seller"] as const).map((r) => (
                  <button
                    key={r}
                    type="button"
                    className={`filter-chip ${regRole === r ? "active" : ""}`}
                    style={{ justifyContent: "center", height: 38 }}
                    onClick={() => setRegRole(r)}
                  >
                    {r === "consumer" ? "Consumer" : "Seller"}
                  </button>
                ))}
              </div>
              <input
                className="ex-input"
                required
                placeholder={regRole === "seller" ? "Owner name" : "Full name"}
                value={regName}
                onChange={(e) => setRegName(e.target.value)}
              />
              {regRole === "seller" && (
                <>
                  <input
                    className="ex-input"
                    required
                    minLength={5}
                    placeholder="Phone number"
                    value={regPhone}
                    onChange={(e) => setRegPhone(e.target.value)}
                  />
                  <input
                    className="ex-input"
                    required
                    placeholder="Business / store name"
                    value={regBizName}
                    onChange={(e) => setRegBizName(e.target.value)}
                  />
                  <input
                    className="ex-input"
                    required
                    placeholder="Business address"
                    value={regBizAddr}
                    onChange={(e) => setRegBizAddr(e.target.value)}
                  />
                </>
              )}
              <input
                className="ex-input"
                type="email"
                required
                placeholder="Email"
                value={authEmail}
                onChange={(e) => setAuthEmail(e.target.value)}
              />
              <input
                className="ex-input"
                type="password"
                required
                minLength={8}
                placeholder="Password (min 8 chars)"
                value={authPass}
                onChange={(e) => setAuthPass(e.target.value)}
              />
              <input
                className="ex-input"
                type="password"
                required
                minLength={8}
                placeholder="Confirm password"
                value={regConfirmPass}
                onChange={(e) => setRegConfirmPass(e.target.value)}
              />
              <button type="submit" className="btn-primary btn-lg btn-full">
                Create {regRole} account
              </button>
              <button type="button" className="btn-text btn-full" onClick={() => setShowAuth(false)}>
                Cancel
              </button>
            </form>
          )}

          {authTab === "verify" && (
            <form
              className="stack-sm"
              onSubmit={async (e) => {
                e.preventDefault();
                try {
                  await api.verifyEmail(authEmail, authOtp);
                  flash("Email verified.");
                  setAuthTab("login");
                } catch (err) {
                  flash((err as Error).message, true);
                }
              }}
            >
              {devOtpHint && <p className="type-label-medium accent-text">Dev OTP: {devOtpHint}</p>}
              <input
                className="ex-input"
                required
                placeholder="6-digit OTP code"
                value={authOtp}
                onChange={(e) => setAuthOtp(e.target.value)}
              />
              <button type="submit" className="btn-primary btn-full">Verify email</button>
              <button type="button" className="btn-text btn-full" onClick={() => setAuthTab("login")}>
                Back to sign in
              </button>
            </form>
          )}

          {authTab === "forgot" && (
            <form
              className="stack-sm"
              onSubmit={async (e) => {
                e.preventDefault();
                try {
                  if (!authOtp) {
                    const res = await api.forgotPassword(authEmail);
                    setDevOtpHint(res.dev_otp || null);
                    flash(res.message);
                  } else {
                    const res = await api.resetPassword(authEmail, authOtp, authNewPass);
                    flash(res.message);
                    setAuthOtp("");
                    setAuthNewPass("");
                    setAuthTab("login");
                  }
                } catch (err) {
                  flash((err as Error).message, true);
                }
              }}
            >
              <input
                className="ex-input"
                type="email"
                required
                placeholder="Account email"
                value={authEmail}
                onChange={(e) => setAuthEmail(e.target.value)}
              />
              {devOtpHint && <p className="type-label-medium accent-text">Dev OTP: {devOtpHint}</p>}
              <input
                className="ex-input"
                placeholder="Reset code (leave blank to send code)"
                value={authOtp}
                onChange={(e) => setAuthOtp(e.target.value)}
              />
              {authOtp && (
                <input
                  className="ex-input"
                  type="password"
                  required
                  minLength={8}
                  placeholder="New password"
                  value={authNewPass}
                  onChange={(e) => setAuthNewPass(e.target.value)}
                />
              )}
              <button type="submit" className="btn-primary btn-full">
                {authOtp ? "Reset password" : "Send reset code"}
              </button>
              <button type="button" className="btn-text btn-full" onClick={() => setAuthTab("login")}>
                Back to sign in
              </button>
            </form>
          )}
        </div>
      </div>
    ) : null;

  if (view === "role-select") {
    return (
      <RoleSelectionView
        isDarkActive={isDarkActive}
        isLoading={googleLoading}
        error={googleAuthError}
        onToggleTheme={cycleQuickTheme}
        onContinue={async (selectedRole) => {
          setGoogleLoading(true);
          setGoogleAuthError(null);
          try {
            const res = await api.selectRole(selectedRole);
            saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
            setRole(res.user.role);
            setEmail(res.user.email);
            setView(defaultViewForRole(res.user.role));
            flash(`Welcome to ExpiryX (${res.user.role})!`);
          } catch (err) {
            setGoogleAuthError((err as Error).message);
          } finally {
            setGoogleLoading(false);
          }
        }}
        onSignOut={() => void handleLogout()}
      />
    );
  }

  if (view === "profile-select") {
    return (
      <>
        <ProfileSelectorView
          profiles={profiles}
          initialSelectedId={activeProfileId}
          isDarkActive={isDarkActive}
          isLoading={googleLoading}
          error={googleAuthError}
          onToggleTheme={cycleQuickTheme}
          onContinue={async (profileId) => {
            setGoogleLoading(true);
            setGoogleAuthError(null);
            try {
              const res = await api.switchProfile(profileId);
              saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
              setRole(res.user.role);
              setEmail(res.user.email);
              setActiveProfileId(res.active_profile_id || profileId);
              setView(defaultViewForRole(res.user.role));
            } catch (err) {
              setGoogleAuthError((err as Error).message);
            } finally {
              setGoogleLoading(false);
            }
          }}
          onAddProfile={() => setShowProfilePicker(true)}
          onSignOut={() => void handleLogout()}
        />
        {showProfilePicker && (
          <div className="modal-backdrop" onClick={() => setShowProfilePicker(false)}>
            <div className="modal-panel" onClick={(e) => e.stopPropagation()} role="dialog" aria-modal="true">
              <div className="sheet-handle" />
              <h2 className="type-title-large">Add new profile</h2>
              <select
                className="ex-select"
                value={newProfileRole}
                onChange={(e) => setNewProfileRole(e.target.value as "consumer" | "seller")}
              >
                <option value="consumer">Consumer</option>
                <option value="seller">Seller</option>
              </select>
              <input
                className="ex-input"
                placeholder="Profile name"
                value={newProfileName}
                onChange={(e) => setNewProfileName(e.target.value)}
              />
              {newProfileRole === "seller" && (
                <>
                  <input
                    className="ex-input"
                    placeholder="Business name"
                    value={newBizName}
                    onChange={(e) => setNewBizName(e.target.value)}
                  />
                  <input
                    className="ex-input"
                    placeholder="Business address"
                    value={newBizAddr}
                    onChange={(e) => setNewBizAddr(e.target.value)}
                  />
                </>
              )}
              <div className="row" style={{ gap: 10 }}>
                <button type="button" className="btn-secondary flex-1" onClick={() => setShowProfilePicker(false)}>
                  Cancel
                </button>
                <button
                  type="button"
                  className="btn-primary flex-1"
                  onClick={async () => {
                    try {
                      const res = await api.createProfile({
                        role: newProfileRole,
                        profile_name: newProfileName,
                        business_name: newProfileRole === "seller" ? newBizName : undefined,
                        owner_name: newProfileRole === "seller" ? newProfileName : undefined,
                        business_address: newProfileRole === "seller" ? newBizAddr : undefined,
                      });
                      saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
                      setRole(res.user.role);
                      setProfiles(res.profiles);
                      setNewProfileName("");
                      setNewBizName("");
                      setNewBizAddr("");
                      setShowProfilePicker(false);
                      setView(defaultViewForRole(res.user.role));
                      flash("New profile created!");
                    } catch (e) {
                      setGoogleAuthError((e as Error).message);
                    }
                  }}
                >
                  Create profile
                </button>
              </div>
            </div>
          </div>
        )}
      </>
    );
  }

  if (view === "landing" && !role) {
    return (
      <>
        <LandingView
          isDarkActive={isDarkActive}
          googleLoading={googleLoading}
          googleConfigured={isFirebaseConfigured()}
          authError={googleAuthError}
          onToggleTheme={cycleQuickTheme}
          onGoogleSignIn={() => void handleGoogleSignIn()}
          onOpenEmailSignIn={() => {
            setAuthTab("login");
            setShowAuth(true);
          }}
          onOpenRegister={() => {
            setAuthTab("register");
            setShowAuth(true);
          }}
        />
        {renderAuthModal()}
      </>
    );
  }

  return (
    <div className="app-shell">
      {/* Tablet NavigationRail (768px - 1023px) */}
      <aside className="app-rail" aria-label="Primary navigation">
        <div className="brand-mark" title="ExpiryX">
          <IconInventory size={20} />
        </div>
        <nav className="rail-nav">
          {navItems.map((item) => {
            const active = view === item.id;
            return (
              <button
                key={item.id}
                type="button"
                className={`rail-item ${active ? "active" : ""}`}
                onClick={() => setView(item.id)}
              >
                <span className="rail-indicator">{item.icon(active)}</span>
                <span>{item.shortLabel}</span>
              </button>
            );
          })}
        </nav>
        <button
          type="button"
          className="icon-btn"
          title={isDarkActive ? "Switch to light mode" : "Switch to dark mode"}
          onClick={cycleQuickTheme}
        >
          {isDarkActive ? <IconSun size={20} /> : <IconMoon size={20} />}
        </button>
      </aside>

      {/* Desktop Persistent Sidebar (>=1024px) */}
      <aside className="app-sidebar" aria-label="Sidebar navigation">
        <div className="sidebar-brand">
          <a
            href="#top"
            className="brand"
            onClick={(e) => {
              e.preventDefault();
              setView(role === "seller" ? "seller-intel" : "deals");
            }}
          >
            <span className="brand-mark">
              <IconInventory size={20} />
            </span>
            <span>ExpiryX</span>
          </a>
        </div>

        <nav className="sidebar-nav">
          {navItems.map((item) => {
            const active = view === item.id;
            return (
              <button
                key={item.id}
                type="button"
                className={`sidebar-item ${active ? "active" : ""}`}
                onClick={() => setView(item.id)}
              >
                {item.icon(active)}
                <span className="truncate">{item.label}</span>
                {item.id === "notifications" && unreadCount > 0 && (
                  <span className="nav-badge">{unreadCount}</span>
                )}
              </button>
            );
          })}
        </nav>

        <div className="sidebar-footer">
          <AndroidDownloadButton variant="compact" />
          <div className="row-between" style={{ padding: "0 4px" }}>
            <span className="sync-indicator">
              <span className={`sync-dot ${wsConnected ? "" : "offline"}`} />
              {wsConnected ? "Live sync" : "Syncing"}
            </span>
            <button
              type="button"
              className="icon-btn"
              style={{ width: 34, height: 34 }}
              aria-label={isDarkActive ? "Switch to light mode" : "Switch to dark mode"}
              onClick={cycleQuickTheme}
            >
              {isDarkActive ? <IconSun size={18} /> : <IconMoon size={18} />}
            </button>
          </div>

          {email ? (
            <>
              <div className="sidebar-user">
                <div className="avatar avatar-sm">{email.slice(0, 1).toUpperCase()}</div>
                <div className="sidebar-user-meta">
                  <div className="sidebar-user-name" title={email}>
                    {email}
                  </div>
                  <div className="sidebar-user-role">{role}</div>
                </div>
              </div>
              <div className="row" style={{ gap: 6 }}>
                <button
                  type="button"
                  className="btn-secondary btn-sm flex-1"
                  onClick={async () => {
                    const list = await api.getProfiles().catch(() => []);
                    setProfiles(list);
                    setShowProfilePicker(true);
                  }}
                >
                  <IconSwitch size={14} />
                  Switch
                </button>
                <button
                  type="button"
                  className="btn-text btn-sm"
                  aria-label="Sign out"
                  title="Sign out"
                  onClick={handleLogout}
                >
                  <IconLogout size={16} />
                </button>
              </div>
            </>
          ) : (
            <button
              type="button"
              className="btn-primary btn-full"
              onClick={() => setShowAuth(true)}
            >
              Sign in
            </button>
          )}
        </div>
      </aside>

      {/* Main Content Wrap */}
      <div className="app-main-wrap">
        {/* M3 TopAppBar */}
        <header className="app-topbar">
          <div className="topbar-left">
            <span className="brand-mark brand-mark-sm topbar-mobile-brand">
              <IconInventory size={18} />
            </span>
            <div className="topbar-title-group">
              <h1 className="topbar-title">{pageTitle[view].title}</h1>
              <p className="topbar-subtitle">{pageTitle[view].subtitle}</p>
            </div>
          </div>

          <div className="topbar-actions">
            {(view === "consumer-home" || view === "consumer-products") && (
              <button
                type="button"
                className="btn-primary btn-sm"
                onClick={() => setShowAddProduct(true)}
              >
                <IconAdd size={16} />
                Add
              </button>
            )}
            {(view === "deals" || view === "shops") && (
              <button
                type="button"
                className={`icon-btn ${coords ? "active" : ""}`}
                aria-label="Use my location"
                title={coords ? "Location active" : "Use my location"}
                onClick={requestLocation}
              >
                <IconLocation size={20} />
              </button>
            )}
            {view === "seller-intel" && (
              <button
                type="button"
                className="icon-btn"
                aria-label="Refresh intelligence"
                title="Refresh"
                onClick={loadSellerData}
              >
                <IconRefresh size={20} />
              </button>
            )}
            <button
              type="button"
              className="icon-btn"
              aria-label={isDarkActive ? "Switch to light mode" : "Switch to dark mode"}
              title={isDarkActive ? "Light mode" : "Dark mode"}
              onClick={cycleQuickTheme}
            >
              {isDarkActive ? <IconSun size={20} /> : <IconMoon size={20} />}
            </button>
            {!email && (
              <button
                type="button"
                className="btn-primary btn-sm"
                style={{ marginLeft: 4 }}
                onClick={() => setShowAuth(true)}
              >
                Sign in
              </button>
            )}
          </div>
        </header>

        <main className="app-content">
          {notice && (
            <div className={`notice-banner ${notice.error ? "error" : ""}`} role="status">
              <span>{notice.text}</span>
              <button
                type="button"
                className="icon-btn"
                style={{ width: 28, height: 28, color: "inherit" }}
                onClick={() => setNotice(null)}
                aria-label="Dismiss message"
              >
                <IconClose size={16} />
              </button>
            </div>
          )}

          {/* CONSUMER HOME (mirrors ConsumerHomeScreen) */}
          {view === "consumer-home" && (
            <section className="stack-lg">
              {!consumerDashboard ? (
                <div className="state-view">
                  <div className="spinner" />
                  <p className="state-subtitle">Loading your dashboard...</p>
                </div>
              ) : (
                <>
                  <div className="metric-grid">
                    <div className="metric-tile">
                      <span className="metric-label">Tracked</span>
                      <span className="metric-value">{consumerDashboard.total_tracked}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Expiring soon</span>
                      <span className="metric-value primary">{consumerDashboard.expiring_soon}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Today</span>
                      <span className="metric-value">{consumerDashboard.expiring_today}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Expired</span>
                      <span className={`metric-value ${consumerDashboard.expired > 0 ? "error" : ""}`}>
                        {consumerDashboard.expired}
                      </span>
                    </div>
                  </div>

                  {consumerDashboard.upcoming_reminders.length > 0 && (
                    <div className="stack-md">
                      <h2 className="type-title-medium">Upcoming reminders</h2>
                      <div className="list-grid-2">
                        {consumerDashboard.upcoming_reminders.map((rem) => (
                          <div key={rem.product_id} className="ex-card">
                            <div className="row-between">
                              <div className="stack-xs flex-1">
                                <strong className="type-title-medium truncate">
                                  {rem.product_name}
                                </strong>
                                <span className="type-body-small">
                                  {rem.expiry_date} · {formatDaysLabel(rem.days_until_expiry)}
                                </span>
                              </div>
                              <ExpiryStatusBadge status={rem.expiry_status} days={rem.days_until_expiry} />
                            </div>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  <div className="stack-md">
                    <div className="row-between">
                      <h2 className="type-title-medium">Recently added</h2>
                      <button
                        type="button"
                        className="btn-text btn-sm"
                        onClick={() => setView("consumer-products")}
                      >
                        View all
                      </button>
                    </div>
                    {consumerDashboard.recently_added.length === 0 ? (
                      <div className="state-view">
                        <div className="state-icon">
                          <IconInventory size={40} />
                        </div>
                        <h3 className="type-title-medium">No products tracked yet</h3>
                        <p className="state-subtitle">
                          Add an item here or scan a barcode on the ExpiryX Android app to keep everything synced.
                        </p>
                        <div style={{ marginTop: 12 }}>
                          <button
                            type="button"
                            className="btn-primary"
                            onClick={() => setShowAddProduct(true)}
                          >
                            <IconAdd size={18} />
                            Add product
                          </button>
                        </div>
                      </div>
                    ) : (
                      <div className="list-grid">
                        {consumerDashboard.recently_added.map((prod) => (
                          <div key={prod.id} className="ex-card">
                            <div className="product-row-body">
                              <img
                                className="product-thumb"
                                src={resolveProductImage(prod.name, prod.category?.name, prod.image_url)}
                                alt={prod.name}
                                loading="lazy"
                              />
                              <div className="stack-xs flex-1">
                                <div className="row-between">
                                  <strong className="type-title-medium truncate">{prod.name}</strong>
                                  <ExpiryStatusBadge status={prod.expiry_status} days={prod.days_until_expiry} />
                                </div>
                                <span className="type-body-small truncate">
                                  {[prod.category?.name, `${prod.quantity} ${prod.unit}`, prod.storage_location]
                                    .filter(Boolean)
                                    .join(" · ")}
                                </span>
                                <span className="type-label-small" style={{ color: "var(--md-on-surface-variant)" }}>
                                  Expires {prod.expiry_date}
                                </span>
                              </div>
                            </div>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                </>
              )}
            </section>
          )}

          {/* CONSUMER SCAN (Barcode Lookup + OCR) */}
          {view === "consumer-scan" && (
            <ScanProductView
              mode="consumer"
              categories={categories}
              onSaved={(msg) => {
                flash(msg);
                loadConsumerProducts();
                loadConsumerDashboard();
                setView("consumer-products");
              }}
              onError={(msg) => flash(msg, true)}
            />
          )}

          {/* CONSUMER PRODUCTS CRUD (mirrors MyProductsScreen) */}
          {view === "consumer-products" && (
            <section className="stack-md">
              <div className="controls-bar">
                <div className="input-wrap">
                  <input
                    className="ex-input has-trailing"
                    placeholder="Search products"
                    aria-label="Search products"
                    value={productSearch}
                    onChange={(e) => setProductSearch(e.target.value)}
                  />
                  <span className="input-trailing">
                    <IconSearch size={18} />
                  </span>
                </div>
                <button type="button" className="btn-secondary" onClick={loadConsumerProducts}>
                  <IconRefresh size={16} />
                  Refresh
                </button>
              </div>

              <div className="chip-row">
                {[
                  ["all", "All"],
                  ["fresh", "Fresh"],
                  ["expiring_soon", "Expiring soon"],
                  ["expiring_today", "Today"],
                  ["expired", "Expired"],
                ].map(([key, label]) => (
                  <button
                    key={key}
                    type="button"
                    className={`filter-chip ${productStatusFilter === key ? "active" : ""}`}
                    onClick={() => setProductStatusFilter(key)}
                  >
                    {label}
                  </button>
                ))}
              </div>

              {categories.length > 0 && (
                <div className="chip-row">
                  <button
                    type="button"
                    className={`filter-chip ${productCategoryFilter === "" ? "active" : ""}`}
                    onClick={() => setProductCategoryFilter("")}
                  >
                    All categories
                  </button>
                  {categories.map((cat) => (
                    <button
                      key={cat.id}
                      type="button"
                      className={`filter-chip ${productCategoryFilter === cat.id ? "active" : ""}`}
                      onClick={() =>
                        setProductCategoryFilter(productCategoryFilter === cat.id ? "" : cat.id)
                      }
                    >
                      {cat.name}
                    </button>
                  ))}
                </div>
              )}

              {(() => {
                const visibleProducts = productCategoryFilter
                  ? consumerProducts.filter((p) => p.category_id === productCategoryFilter || p.category?.id === productCategoryFilter)
                  : consumerProducts;
                return visibleProducts.length === 0;
              })() ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconInventory size={40} />
                  </div>
                  <h3 className="type-title-medium">No products found</h3>
                  <p className="state-subtitle">
                    Add your groceries, medicines, or cosmetics to get timely expiry alerts.
                  </p>
                  <div style={{ marginTop: 12 }}>
                    <button
                      type="button"
                      className="btn-primary"
                      onClick={() => setShowAddProduct(true)}
                    >
                      <IconAdd size={18} />
                      Add product
                    </button>
                  </div>
                </div>
              ) : (
                <div className="list-grid">
                  {(productCategoryFilter
                    ? consumerProducts.filter((p) => p.category_id === productCategoryFilter || p.category?.id === productCategoryFilter)
                    : consumerProducts
                  ).map((prod) => (
                    <div key={prod.id} className="ex-card">
                      <div className="product-row-body">
                        <img
                          className="product-thumb"
                          src={resolveProductImage(prod.name, prod.category?.name, prod.image_url)}
                          alt={prod.name}
                          loading="lazy"
                        />
                        <div className="stack-xs flex-1">
                          <div className="row-between">
                            <strong className="type-title-medium truncate">{prod.name}</strong>
                            <ExpiryStatusBadge status={prod.expiry_status} days={prod.days_until_expiry} />
                          </div>
                          <span className="type-body-small truncate">
                            {[prod.category?.name, `${prod.quantity} ${prod.unit}`, prod.storage_location]
                              .filter(Boolean)
                              .join(" · ")}
                          </span>
                          <span className="type-label-small" style={{ color: "var(--md-on-surface-variant)" }}>
                            Expires {prod.expiry_date}
                          </span>
                        </div>
                      </div>
                      <div className="deal-actions">
                        <button
                          type="button"
                          className="btn-secondary btn-sm flex-1"
                          onClick={() => setEditingProduct(prod)}
                        >
                          <IconEdit size={14} />
                          Edit
                        </button>
                        <button
                          type="button"
                          className="btn-secondary btn-sm flex-1"
                          onClick={async () => {
                            try {
                              await api.updateConsumerProduct(prod.id, { outcome: "consumed" });
                              flash(`Marked "${prod.name}" as consumed.`);
                              loadConsumerProducts();
                              loadConsumerDashboard();
                            } catch (e) {
                              flash((e as Error).message, true);
                            }
                          }}
                        >
                          <IconCheck size={14} />
                          Consumed
                        </button>
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ width: 34, height: 34, color: "var(--md-error)" }}
                          aria-label={`Delete ${prod.name}`}
                          onClick={async () => {
                            try {
                              await api.deleteConsumerProduct(prod.id);
                              flash(`Deleted "${prod.name}".`);
                              loadConsumerProducts();
                              loadConsumerDashboard();
                            } catch (e) {
                              flash((e as Error).message, true);
                            }
                          }}
                        >
                          <IconTrash size={16} />
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {/* CONSUMER EXPIRY CALENDAR */}
          {view === "consumer-calendar" && (() => {
            const year = calendarCursor.getFullYear();
            const month = calendarCursor.getMonth();
            const firstWeekday = new Date(year, month, 1).getDay();
            const daysInMonth = new Date(year, month + 1, 0).getDate();
            const monthLabel = calendarCursor.toLocaleDateString("en-US", {
              month: "long",
              year: "numeric",
            });
            const cells: (number | null)[] = [
              ...Array(firstWeekday).fill(null),
              ...Array.from({ length: daysInMonth }, (_, i) => i + 1),
            ];
            const byDate = new Map<string, ConsumerProduct[]>();
            for (const p of consumerProducts) {
              const list = byDate.get(p.expiry_date) || [];
              list.push(p);
              byDate.set(p.expiry_date, list);
            }
            const dayItems = selectedDay ? byDate.get(selectedDay) || [] : [];

            return (
              <section className="calendar-layout">
                <div className="ex-card">
                  <div className="row-between" style={{ marginBottom: 8 }}>
                    <button
                      type="button"
                      className="icon-btn"
                      aria-label="Previous month"
                      onClick={() => setCalendarCursor(new Date(year, month - 1, 1))}
                    >
                      <IconChevronLeft size={20} />
                    </button>
                    <h2 className="type-title-medium">{monthLabel}</h2>
                    <button
                      type="button"
                      className="icon-btn"
                      aria-label="Next month"
                      onClick={() => setCalendarCursor(new Date(year, month + 1, 1))}
                    >
                      <IconChevronRight size={20} />
                    </button>
                  </div>
                  <div className="calendar-weekdays">
                    {["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"].map((d) => (
                      <div key={d}>{d}</div>
                    ))}
                  </div>
                  <div className="calendar-grid">
                    {cells.map((day, idx) => {
                      if (day === null) return <div key={`empty-${idx}`} />;
                      const key = `${year}-${String(month + 1).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
                      const items = byDate.get(key) || [];
                      const dotClass = items.some((i) => i.expiry_status === "expired")
                        ? "expired"
                        : items.some((i) => i.expiry_status === "expiring_today")
                          ? "today"
                          : items.some((i) => i.expiry_status === "expiring_soon")
                            ? "soon"
                            : "fresh";
                      return (
                        <button
                          key={key}
                          type="button"
                          className={`calendar-day ${selectedDay === key ? "active" : ""}`}
                          onClick={() => setSelectedDay(key)}
                        >
                          <span>{day}</span>
                          {items.length > 0 && <span className={`calendar-dot ${dotClass}`} />}
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className="stack-md">
                  <h2 className="type-title-medium">
                    {selectedDay ? `Expiring on ${selectedDay}` : "Select a date"}
                  </h2>
                  {!selectedDay ? (
                    <div className="state-view">
                      <div className="state-icon">
                        <IconCalendar size={36} />
                      </div>
                      <h3 className="type-title-medium">No date selected</h3>
                      <p className="state-subtitle">
                        Click any day on the calendar to inspect expiring products.
                      </p>
                    </div>
                  ) : dayItems.length === 0 ? (
                    <div className="state-view">
                      <h3 className="type-title-medium">Nothing expiring</h3>
                      <p className="state-subtitle">No tracked products expire on this date.</p>
                    </div>
                  ) : (
                    <div className="stack-sm">
                      {dayItems.map((item) => (
                        <div key={item.id} className="ex-card">
                          <div className="row-between">
                            <strong className="type-title-medium">{item.name}</strong>
                            <ExpiryStatusBadge status={item.expiry_status} days={item.days_until_expiry} />
                          </div>
                          <span className="type-body-small">
                            {item.quantity} {item.unit}
                            {item.storage_location ? ` · ${item.storage_location}` : ""}
                          </span>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              </section>
            );
          })()}

          {/* SMART DEALS (mirrors DiscoverScreens.kt AllDealsTab) */}
          {view === "deals" && (
            <section>
              <div className="controls-bar">
                <div className="input-wrap">
                  <input
                    className="ex-input has-trailing"
                    placeholder="Search near-expiry deals"
                    aria-label="Search near-expiry deals"
                    value={search}
                    onChange={(e) => setSearch(e.target.value)}
                  />
                  <span className="input-trailing">
                    <IconSearch size={18} />
                  </span>
                </div>
                <select
                  className="ex-select"
                  aria-label="Sort deals"
                  value={sortBy}
                  onChange={(e) => setSortBy(e.target.value)}
                >
                  <option value="discount">Best discount</option>
                  <option value="distance">Nearest first</option>
                  <option value="price_asc">Lowest price</option>
                  <option value="expiry">Expiring soon</option>
                </select>
              </div>

              <div className="chip-row" style={{ marginBottom: 16 }}>
                <button
                  type="button"
                  className={`filter-chip ${categoryId === "" ? "active" : ""}`}
                  onClick={() => setCategoryId("")}
                >
                  All
                </button>
                {categories.map((c) => (
                  <button
                    key={c.id}
                    type="button"
                    className={`filter-chip ${categoryId === c.id ? "active" : ""}`}
                    onClick={() => setCategoryId(categoryId === c.id ? "" : c.id)}
                  >
                    {c.name}
                  </button>
                ))}
              </div>

              {loadingDeals && deals.length === 0 ? (
                <div className="state-view">
                  <div className="spinner" />
                  <p className="state-subtitle">Loading deals...</p>
                </div>
              ) : deals.length === 0 ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconInbox size={40} />
                  </div>
                  <h3 className="type-title-medium">No active deals right now</h3>
                  <p className="state-subtitle">
                    Verified sellers publish discounted near-expiry products here as stock approaches expiry.
                  </p>
                </div>
              ) : (
                <div className="list-grid">{deals.map(renderDealCard)}</div>
              )}
            </section>
          )}

          {/* NEARBY SHOPS (mirrors DiscoverScreens.kt NearbyShopsTab) */}
          {view === "shops" && (
            <section>
              {shops.length === 0 ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconStorefront size={40} />
                  </div>
                  <h3 className="type-title-medium">No participating shops found</h3>
                  <p className="state-subtitle">
                    Enable location or pick an area to discover nearby stores with active offers.
                  </p>
                  <div style={{ marginTop: 12 }}>
                    <button type="button" className="btn-primary" onClick={requestLocation}>
                      <IconLocation size={18} />
                      Use my location
                    </button>
                  </div>
                </div>
              ) : (
                <div className="list-grid">
                  {shops.map((shop) => (
                    <div key={shop.seller_user_id} className="ex-card">
                      <div className="row-between" style={{ alignItems: "flex-start" }}>
                        <div className="stack-xs flex-1">
                          <h3 className="type-title-medium">{shop.business_name}</h3>
                          <p className="type-body-small">
                            {shop.business_category}
                            {shop.verification_status === "approved" ? " · Verified" : ""}
                          </p>
                          <p className="type-label-small" style={{ color: "var(--md-on-surface-variant)", margin: 0 }}>
                            {shop.business_address}
                          </p>
                        </div>
                        <span className="status-pill status-primary">
                          {shop.active_deals_count} deals
                        </span>
                      </div>
                      <hr className="divider" />
                      <div className="row-between">
                        <span className="type-body-small accent-text" style={{ fontWeight: 500 }}>
                          Up to {Math.round(Number(shop.max_discount_pct))}% off
                          {shop.distance_km != null ? ` · ${shop.distance_km} km` : ""}
                        </span>
                        {shop.latitude != null && shop.longitude != null && (
                          <a
                            className="btn-text btn-sm"
                            target="_blank"
                            rel="noreferrer"
                            href={`https://www.google.com/maps/dir/?api=1&destination=${shop.latitude},${shop.longitude}`}
                          >
                            <IconDirections size={16} />
                            Directions
                          </a>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {/* FOR YOU (mirrors DiscoverScreens.kt PersonalizedTab) */}
          {view === "for-you" && (
            <section className="stack-lg">
              {!personalized ||
              (personalized.recommended_for_you.length === 0 &&
                personalized.budget_friendly.length === 0 &&
                personalized.recently_viewed.length === 0) ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconSparkles size={40} />
                  </div>
                  <h3 className="type-title-medium">Personalize your deals</h3>
                  <p className="state-subtitle">
                    Tailored recommendations appear as you browse deals and set preferred categories.
                  </p>
                  <div style={{ marginTop: 12 }}>
                    <button type="button" className="btn-primary" onClick={() => setView("deals")}>
                      Explore deals
                    </button>
                  </div>
                </div>
              ) : (
                <>
                  {personalized.recommended_for_you.length > 0 && (
                    <div className="stack-md">
                      <h2 className="type-title-medium">Recommended for you</h2>
                      <div className="list-grid">
                        {personalized.recommended_for_you.map(renderDealCard)}
                      </div>
                    </div>
                  )}
                  {personalized.budget_friendly.length > 0 && (
                    <div className="stack-md">
                      <h2 className="type-title-medium">Budget-friendly picks</h2>
                      <div className="list-grid">
                        {personalized.budget_friendly.map(renderDealCard)}
                      </div>
                    </div>
                  )}
                  {personalized.recently_viewed.length > 0 && (
                    <div className="stack-md">
                      <h2 className="type-title-medium">Recently viewed</h2>
                      <div className="list-grid">
                        {personalized.recently_viewed.map(renderDealCard)}
                      </div>
                    </div>
                  )}
                </>
              )}
            </section>
          )}

          {/* SAVED DEALS */}
          {view === "saved" && (
            <section>
              {savedDeals.length === 0 ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconHeart size={40} />
                  </div>
                  <h3 className="type-title-medium">No saved deals yet</h3>
                  <p className="state-subtitle">
                    Save any deal to track price updates and expiration reminders across devices.
                  </p>
                  <div style={{ marginTop: 12 }}>
                    <button type="button" className="btn-secondary" onClick={() => setView("deals")}>
                      Browse deals
                    </button>
                  </div>
                </div>
              ) : (
                <div className="list-grid">{savedDeals.map(renderDealCard)}</div>
              )}
            </section>
          )}

          {/* SELLER DASHBOARD (mirrors SellerDashboardScreen) */}
          {view === "seller-dashboard" && (
            <section className="stack-lg">
              {!sellerDashboard ? (
                <div className="state-view">
                  <div className="spinner" />
                  <p className="state-subtitle">Loading seller dashboard...</p>
                </div>
              ) : (
                <>
                  <div>
                    <span className="status-pill status-primary">
                      Verification: {sellerDashboard.verification_status}
                    </span>
                  </div>
                  <div className="metric-grid">
                    <div className="metric-tile">
                      <span className="metric-label">Products</span>
                      <span className="metric-value">{sellerDashboard.total_products}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Total qty</span>
                      <span className="metric-value">{sellerDashboard.total_inventory_quantity}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Expiring batches</span>
                      <span className="metric-value primary">{sellerDashboard.expiring_batches}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Expired</span>
                      <span className={`metric-value ${sellerDashboard.expired_stock_batches > 0 ? "error" : ""}`}>
                        {sellerDashboard.expired_stock_batches}
                      </span>
                    </div>
                  </div>
                  <div className="metric-grid">
                    <div className="metric-tile">
                      <span className="metric-label">Active deals</span>
                      <span className="metric-value">{sellerDashboard.active_listings}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Low stock</span>
                      <span className={`metric-value ${sellerDashboard.low_stock_products > 0 ? "error" : ""}`}>
                        {sellerDashboard.low_stock_products}
                      </span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Inventory value</span>
                      <span className="metric-value">${sellerDashboard.estimated_inventory_value}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Unread alerts</span>
                      <span className="metric-value primary">{sellerDashboard.unread_notifications}</span>
                    </div>
                  </div>

                  <div className="stack-md">
                    <h2 className="type-title-medium">Recent inventory activity</h2>
                    {sellerDashboard.recent_activity.length === 0 ? (
                      <div className="ex-card">
                        <p className="type-body-small">No inventory activity yet.</p>
                      </div>
                    ) : (
                      <div className="stack-sm">
                        {sellerDashboard.recent_activity.map((act) => (
                          <div key={act.id} className="ex-card">
                            <div className="row-between">
                              <strong className="type-title-small">{act.inventory_name || "Item"}</strong>
                              <span className="status-pill status-primary">
                                {act.event_type.replace(/_/g, " ")}
                              </span>
                            </div>
                            <p className="type-body-small">
                              {act.note || `Qty delta: ${act.quantity_delta}`}
                            </p>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                </>
              )}
            </section>
          )}

          {/* SELLER INVENTORY (mirrors SellerInventoryScreen) */}
          {view === "seller-inventory" && (
            <section className="stack-md">
              <div className="controls-bar">
                <div className="input-wrap">
                  <input
                    className="ex-input has-trailing"
                    placeholder="Search inventory, barcode, or SKU"
                    aria-label="Search inventory"
                    value={invSearch}
                    onChange={(e) => setInvSearch(e.target.value)}
                  />
                  <span className="input-trailing">
                    <IconSearch size={18} />
                  </span>
                </div>
                <button type="button" className="btn-primary" onClick={() => setShowAddInventory(true)}>
                  <IconAdd size={16} />
                  Add inventory
                </button>
                <button type="button" className="btn-secondary" onClick={() => setView("seller-scan")}>
                  <IconScanner size={16} />
                  Scan
                </button>
                <button type="button" className="btn-secondary" onClick={() => setView("seller-import")}>
                  <IconUpload size={16} />
                  CSV
                </button>
              </div>
              {sellerInventory.length === 0 ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconInventory size={40} />
                  </div>
                  <h3 className="type-title-medium">No inventory yet</h3>
                  <p className="state-subtitle">
                    Add products with batch-level expiry dates to track stock accurately across web and Android.
                  </p>
                  <div className="row" style={{ gap: 8, marginTop: 12 }}>
                    <button type="button" className="btn-primary" onClick={() => setShowAddInventory(true)}>
                      <IconAdd size={16} />
                      Add inventory
                    </button>
                    <button type="button" className="btn-secondary" onClick={() => setView("seller-scan")}>
                      <IconScanner size={16} />
                      Scan product
                    </button>
                  </div>
                </div>
              ) : (
                <div className="list-grid">
                  {sellerInventory.map((item) => (
                    <div key={item.id} className="ex-card ex-card-interactive" onClick={() => void openInventoryDetail(item.id)}>
                      <div className="row-between">
                        <strong className="type-title-medium truncate">{item.name}</strong>
                        <span className="status-pill status-neutral">
                          {item.batch_count} batch(es)
                        </span>
                      </div>
                      <p className="type-body-small">
                        Total {item.total_quantity} {item.unit}
                        {item.sku ? ` · SKU ${item.sku}` : ""}
                      </p>
                      {item.earliest_expiry_date && (
                        <p className="type-label-small" style={{ color: "var(--md-primary)", margin: 0 }}>
                          Earliest expiry: {item.earliest_expiry_date}
                        </p>
                      )}
                      <div className="deal-actions">
                        <button
                          type="button"
                          className="btn-secondary btn-sm flex-1"
                          onClick={(e) => {
                            e.stopPropagation();
                            void openInventoryDetail(item.id);
                          }}
                        >
                          Manage batches
                        </button>
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ width: 34, height: 34, color: "var(--md-error)" }}
                          aria-label={`Delete ${item.name}`}
                          onClick={async (e) => {
                            e.stopPropagation();
                            try {
                              await api.deleteInventory(item.id);
                              flash(`Deleted "${item.name}".`);
                              loadSellerData();
                            } catch (err) {
                              flash((err as Error).message, true);
                            }
                          }}
                        >
                          <IconTrash size={16} />
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {/* SELLER EXPIRY MONITORING BUCKETS */}
          {view === "seller-expiry" && (
            <SellerExpiryBucketsView
              onFlash={flash}
              onCreateDealForBatch={handleCreateDealFromBatch}
            />
          )}

          {/* SELLER SCAN (Barcode Lookup + OCR) */}
          {view === "seller-scan" && (
            <ScanProductView
              mode="seller"
              categories={categories}
              onSaved={(msg) => {
                flash(msg);
                loadSellerData();
                setView("seller-inventory");
              }}
              onError={(msg) => flash(msg, true)}
            />
          )}

          {/* SELLER CSV BULK IMPORT */}
          {view === "seller-import" && <SellerBulkImportView onFlash={flash} />}

          {/* SELLER STOCK MOVEMENT ACTIVITY LOG */}
          {view === "seller-activity" && <SellerActivityView onFlash={flash} />}

          {/* ADMIN DASHBOARD (mirrors AdminDashboardScreen) */}
          {view === "admin-dashboard" && (
            <section className="stack-lg">
              {!adminStats ? (
                <div className="state-view">
                  <div className="spinner" />
                  <p className="state-subtitle">Loading platform overview...</p>
                </div>
              ) : (
                <>
                  <div className="metric-grid">
                    <div className="metric-tile">
                      <span className="metric-label">Total users</span>
                      <span className="metric-value">{adminStats.total_users}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Consumers</span>
                      <span className="metric-value">{adminStats.total_consumers}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Sellers</span>
                      <span className="metric-value">{adminStats.total_sellers}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Active deals</span>
                      <span className="metric-value primary">{adminStats.active_deals}</span>
                    </div>
                  </div>
                  <div className="metric-grid">
                    <div className="metric-tile">
                      <span className="metric-label">Pending sellers</span>
                      <span className="metric-value primary">
                        {adminStats.pending_seller_verifications}
                      </span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Open reports</span>
                      <span className={`metric-value ${adminStats.open_reports > 0 ? "error" : ""}`}>
                        {adminStats.open_reports}
                      </span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Suspended</span>
                      <span className="metric-value">{adminStats.suspended_accounts}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Total orders</span>
                      <span className="metric-value">{adminStats.total_orders}</span>
                    </div>
                  </div>

                  {adminUsers.length > 0 && (
                    <div className="stack-sm">
                      <h2 className="type-title-medium">Accounts &amp; Seller Verification ({adminUsers.length})</h2>
                      <div className="table-wrap">
                        <table>
                          <thead>
                            <tr>
                              <th>Email</th>
                              <th>Role</th>
                              <th>Status</th>
                              <th>Verification</th>
                              <th>Actions</th>
                            </tr>
                          </thead>
                          <tbody>
                            {adminUsers.slice(0, 30).map((u) => (
                              <tr key={u.id}>
                                <td>{u.email}</td>
                                <td style={{ textTransform: "capitalize" }}>{u.role}</td>
                                <td>{u.status}</td>
                                <td>{u.verification_status || "—"}</td>
                                <td>
                                  <div className="row" style={{ gap: 6 }}>
                                    {u.role === "seller" && u.verification_status === "pending" && (
                                      <>
                                        <button
                                          type="button"
                                          className="btn-secondary btn-sm"
                                          onClick={async () => {
                                            await api.verifySeller(u.id, "approved");
                                            flash(`Approved seller ${u.email}.`);
                                            loadAdminData();
                                          }}
                                        >
                                          Approve
                                        </button>
                                        <button
                                          type="button"
                                          className="btn-danger btn-sm"
                                          onClick={async () => {
                                            await api.verifySeller(u.id, "rejected");
                                            flash(`Rejected seller ${u.email}.`);
                                            loadAdminData();
                                          }}
                                        >
                                          Reject
                                        </button>
                                      </>
                                    )}
                                    {u.role !== "admin" && (
                                      <button
                                        type="button"
                                        className="btn-secondary btn-sm"
                                        onClick={async () => {
                                          const next = u.status === "suspended" ? "active" : "suspended";
                                          await api.updateUserStatus(u.id, next);
                                          flash(`Updated ${u.email} to ${next}.`);
                                          loadAdminData();
                                        }}
                                      >
                                        {u.status === "suspended" ? "Activate" : "Suspend"}
                                      </button>
                                    )}
                                  </div>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>
                  )}

                  {adminReports.length > 0 && (
                    <div className="stack-sm">
                      <h2 className="type-title-medium">Reports ({adminReports.length})</h2>
                      <div className="stack-sm">
                        {adminReports.map((r) => (
                          <div key={r.id} className="ex-card">
                            <div className="row-between">
                              <strong className="type-title-small">{r.deal_title || "Listing report"}</strong>
                              <span className="status-pill status-soon">{r.status}</span>
                            </div>
                            <p className="type-body-small">{r.reason}{r.details ? ` — ${r.details}` : ""}</p>
                            {r.status === "open" && (
                              <div className="row" style={{ gap: 8, marginTop: 4 }}>
                                <button
                                  type="button"
                                  className="btn-secondary btn-sm"
                                  onClick={async () => {
                                    await api.resolveReport(r.id, false);
                                    flash("Report dismissed.");
                                    loadAdminData();
                                  }}
                                >
                                  Dismiss
                                </button>
                                <button
                                  type="button"
                                  className="btn-danger btn-sm"
                                  onClick={async () => {
                                    await api.resolveReport(r.id, true);
                                    flash("Deal removed & report resolved.");
                                    loadAdminData();
                                  }}
                                >
                                  Remove deal
                                </button>
                              </div>
                            )}
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                </>
              )}
            </section>
          )}

          {/* NOTIFICATIONS (mirrors NotificationsScreen) */}
          {view === "notifications" && (
            <section className="stack-md">
              <div className="row-between row-wrap">
                <div className="chip-row">
                  <button
                    type="button"
                    className={`filter-chip ${!notifUnreadOnly ? "active" : ""}`}
                    onClick={() => setNotifUnreadOnly(false)}
                  >
                    All
                  </button>
                  <button
                    type="button"
                    className={`filter-chip ${notifUnreadOnly ? "active" : ""}`}
                    onClick={() => setNotifUnreadOnly(true)}
                  >
                    Unread only
                  </button>
                </div>
                {notifications.some((n) => !n.is_read) && (
                  <button
                    type="button"
                    className="btn-text btn-sm"
                    onClick={async () => {
                      await api.markAllNotificationsRead();
                      loadNotifications();
                    }}
                  >
                    Mark all read
                  </button>
                )}
              </div>

              {notifications.length === 0 ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconBell size={40} />
                  </div>
                  <h3 className="type-title-medium">All caught up</h3>
                  <p className="state-subtitle">
                    Expiry reminders, batch alerts, and order updates will appear here.
                  </p>
                </div>
              ) : (
                <div className="stack-sm">
                  {notifications.map((n) => (
                    <div
                      key={n.id}
                      className={`ex-card ${n.is_read ? "" : "ex-card-muted"}`}
                    >
                      <div className="row-between" style={{ alignItems: "flex-start" }}>
                        <div className="stack-xs flex-1">
                          <div className="row row-wrap" style={{ gap: 8 }}>
                            <strong className="type-title-small">{n.title}</strong>
                            <span className="status-pill status-neutral">
                              {n.type.replace(/_/g, " ")}
                            </span>
                          </div>
                          <p className="type-body-small">{n.body}</p>
                          <span className="type-label-small">
                            {new Date(n.created_at).toLocaleString()}
                          </span>
                        </div>
                        <div className="row" style={{ gap: 6 }}>
                          {n.reference_type && (
                            <button
                              type="button"
                              className="btn-text btn-sm"
                              onClick={async () => {
                                if (!n.is_read) {
                                  await api.markNotificationRead(n.id);
                                  loadNotifications();
                                }
                                const rt = n.reference_type;
                                if (rt === "consumer_product" || rt === "consumer_digest") {
                                  setView("consumer-products");
                                } else if (rt === "inventory_batch" || rt === "inventory" || rt === "seller_digest") {
                                  setView("seller-inventory");
                                } else if (rt === "deal") {
                                  setView(role === "seller" ? "seller-deals" : "deals");
                                } else if (rt === "order") {
                                  setView(role === "seller" ? "seller-dashboard" : "deals");
                                } else if (rt === "seller_verification") {
                                  setView("privacy");
                                }
                              }}
                            >
                              Open
                            </button>
                          )}
                          {!n.is_read && (
                            <button
                              type="button"
                              className="btn-text btn-sm"
                              onClick={async () => {
                                await api.markNotificationRead(n.id);
                                loadNotifications();
                              }}
                            >
                              <IconCheck size={14} />
                              Read
                            </button>
                          )}
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {/* SELLER INTELLIGENCE (mirrors SellerIntelligenceScreen.kt) */}
          {view === "seller-intel" && !sellerIntel && (
            <div className="state-view">
              <div className="spinner" />
              <p className="state-subtitle">Loading expiry intelligence...</p>
            </div>
          )}

          {view === "seller-intel" && sellerIntel && (
            <section className="stack-lg">
              <div className="metric-grid">
                <div className="metric-tile">
                  <span className="metric-label">At-risk value</span>
                  <span className="metric-value primary">
                    ${sellerIntel.near_expiry_value_at_risk}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-label">Potential recovery</span>
                  <span className="metric-value">${sellerIntel.potential_recovery_value}</span>
                </div>
                <div className="metric-tile">
                  <span className="metric-label">Critical / Urgent</span>
                  <span className="metric-value">
                    {sellerIntel.critical_count + sellerIntel.urgent_count}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-label">Expired value</span>
                  <span className={`metric-value ${sellerIntel.expired_count > 0 ? "error" : ""}`}>
                    ${sellerIntel.expired_value}
                  </span>
                </div>
              </div>

              <div className="stack-md">
                <h2 className="type-title-medium">Smart discount recommendations</h2>
                {sellerIntel.recommendations.length === 0 ? (
                  <div className="state-view">
                    <div className="state-icon">
                      <IconSparkles size={40} />
                    </div>
                    <h3 className="type-title-medium">No discount suggestions</h3>
                    <p className="state-subtitle">
                      All active batches are either fresh or already protected. Expired or policy-blocked stock is never suggested.
                    </p>
                  </div>
                ) : (
                  <div className="list-grid">
                    {sellerIntel.recommendations.map((rec) => (
                      <div key={rec.batch_id} className="ex-card">
                        <div className="row-between">
                          <div className="row" style={{ gap: 6, minWidth: 0 }}>
                            <IconSparkles size={16} style={{ color: "var(--md-primary)", flexShrink: 0 }} />
                            <strong className="type-title-medium truncate">
                              {rec.product_name}
                            </strong>
                          </div>
                          <span className="status-pill status-primary">P{rec.priority_score}</span>
                        </div>
                        <p className="type-body-small">
                          Batch {rec.batch_number} · {formatDaysLabel(rec.days_until_expiry)} · {rec.quantity} units
                        </p>
                        <div className="stack-xs" style={{ marginTop: 4 }}>
                          <div className="detail-row">
                            <span className="detail-row-label">Suggested discount</span>
                            <span className="detail-row-value">
                              {rec.suggested_discount_pct}% ({rec.recommended_discount_min}–{rec.recommended_discount_max}%)
                            </span>
                          </div>
                          <div className="detail-row">
                            <span className="detail-row-label">Suggested / Floor price</span>
                            <span className="detail-row-value">
                              ${rec.suggested_price} / ${rec.minimum_price_floor}
                            </span>
                          </div>
                          <div className="detail-row">
                            <span className="detail-row-label">Est. recovery</span>
                            <span className="detail-row-value accent-text">
                              ${rec.estimated_recovery_value}
                            </span>
                          </div>
                        </div>
                        <p className="type-body-small">{rec.rationale[0]}</p>
                        <button
                          type="button"
                          className="btn-primary btn-full"
                          style={{ marginTop: 4 }}
                          disabled={!rec.can_publish_deal}
                          onClick={() => {
                            setPublishTarget(rec);
                            setPublishDiscount(rec.suggested_discount_pct);
                            setPublishQty(rec.quantity);
                            setPublishDays("3");
                          }}
                        >
                          {rec.has_active_deal ? "Adjust offer" : "Review & publish deal"}
                        </button>
                      </div>
                    ))}
                  </div>
                )}
              </div>

              <div className="stack-md">
                <h2 className="type-title-medium">Waste &amp; stock movement</h2>
                <div className="metric-grid">
                  <div className="metric-tile">
                    <span className="metric-label">Waste rate</span>
                    <span className="metric-value">{sellerIntel.waste_stats.waste_rate_pct}%</span>
                  </div>
                  <div className="metric-tile">
                    <span className="metric-label">Total waste value</span>
                    <span className="metric-value">${sellerIntel.waste_stats.total_waste_value}</span>
                  </div>
                  <div className="metric-tile">
                    <span className="metric-label">Recovered via deals</span>
                    <span className="metric-value primary">
                      ${sellerIntel.waste_stats.recovered_via_deals_value}
                    </span>
                  </div>
                  <div className="metric-tile">
                    <span className="metric-label">Avg sell-through</span>
                    <span className="metric-value">{sellerIntel.avg_sell_through_rate_pct}%</span>
                  </div>
                </div>
              </div>
            </section>
          )}

          {/* SELLER DEALS (mirrors SellerDealsScreen in SellerScreens.kt) */}
          {view === "seller-deals" && (
            <section className="stack-md">
              <div className="row-between row-wrap">
                <div className="chip-row">
                  {[
                    ["all", "All"],
                    ["active", "Active"],
                    ["inactive", "Inactive"],
                    ["expired", "Expired"],
                  ].map(([key, label]) => (
                    <button
                      key={key}
                      type="button"
                      className={`filter-chip ${sellerDealFilter === key ? "active" : ""}`}
                      onClick={() => setSellerDealFilter(key)}
                    >
                      {label}
                    </button>
                  ))}
                </div>
                {sellerDeals.some((d) => d.status === "expired" || d.status === "sold_out") && (
                  <button
                    type="button"
                    className="btn-text btn-sm"
                    onClick={async () => {
                      try {
                        const res = await api.cleanupExpiredDeals();
                        flash(res.message);
                        loadSellerData();
                        loadDeals();
                      } catch (e) {
                        flash((e as Error).message, true);
                      }
                    }}
                  >
                    Cleanup expired
                  </button>
                )}
              </div>

              {filteredSellerDeals.length === 0 ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconTag size={40} />
                  </div>
                  <h3 className="type-title-medium">No discounted deals yet</h3>
                  <p className="state-subtitle">
                    Publish a smart discount recommendation from Intelligence to list near-expiry stock.
                  </p>
                </div>
              ) : (
                <div className="list-grid">
                  {filteredSellerDeals.map((d) => (
                    <div key={d.id} className="ex-card">
                      <div className="row-between">
                        <strong className="type-title-medium truncate">{d.title}</strong>
                        <ExpiryStatusBadge status={d.status} />
                      </div>
                      <div className="detail-row">
                        <span className="detail-row-label">Batch</span>
                        <span className="detail-row-value">{d.batch_number}</span>
                      </div>
                      <div className="detail-row">
                        <span className="detail-row-label">Price</span>
                        <span className="detail-row-value">
                          ${d.original_price} → ${d.discounted_price} ({d.discount_percentage}% off)
                        </span>
                      </div>
                      <div className="detail-row">
                        <span className="detail-row-label">Available</span>
                        <span className="detail-row-value">{d.available_quantity}</span>
                      </div>
                      <div className="detail-row">
                        <span className="detail-row-label">Expires</span>
                        <span className="detail-row-value">{d.expiry_date}</span>
                      </div>
                      <div className="row" style={{ gap: 8, marginTop: 4 }}>
                        {(d.status === "active" || d.status === "inactive") && (
                          <button
                            type="button"
                            className="btn-secondary btn-sm flex-1"
                            onClick={async () => {
                              await api.updateSellerDealStatus(
                                d.id,
                                d.status === "active" ? "inactive" : "active"
                              );
                              loadSellerData();
                              loadDeals();
                            }}
                          >
                            {d.status === "active" ? "Disable" : "Enable"}
                          </button>
                        )}
                        <button
                          type="button"
                          className="btn-danger btn-sm"
                          onClick={async () => {
                            try {
                              await api.deleteSellerDeal(d.id);
                              flash(`Deleted deal "${d.title}".`);
                              loadSellerData();
                              loadDeals();
                            } catch (e) {
                              flash((e as Error).message, true);
                            }
                          }}
                        >
                          Delete
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {/* CONSUMER & SELLER ORDERS (mirrors ConsumerOrdersScreen / SellerOrdersScreen) */}
          {(view === "consumer-orders" || view === "seller-orders") && (
            <section className="stack-md">
              <div className="row-between">
                <p className="type-body-small">
                  {view === "consumer-orders"
                    ? "Your pickup reservations synced across web and Android."
                    : "Manage incoming pickup reservations for discounted near-expiry stock."}
                </p>
                <button
                  type="button"
                  className="btn-secondary btn-sm"
                  onClick={() => {
                    const req = view === "consumer-orders" ? api.getConsumerOrders() : api.getSellerOrders();
                    req.then(setOrders).catch((e) => flash((e as Error).message, true));
                  }}
                >
                  <IconRefresh size={14} />
                  Refresh
                </button>
              </div>
              {orders.length === 0 ? (
                <div className="state-view">
                  <div className="state-icon">
                    <IconHistory size={40} />
                  </div>
                  <h3 className="type-title-medium">No reservations yet</h3>
                  <p className="state-subtitle">
                    {view === "consumer-orders"
                      ? "Pickup reservations you place on near-expiry deals appear here."
                      : "Consumer pickup reservations for your discounted batches appear here."}
                  </p>
                </div>
              ) : (
                <div className="list-grid">
                  {orders.map((ord) => (
                    <div key={ord.id} className="ex-card">
                      <div className="row-between">
                        <strong className="type-title-medium truncate">{ord.item_name}</strong>
                        <span className="status-pill status-primary">{ord.status}</span>
                      </div>
                      <p className="type-body-small">
                        Qty {ord.quantity} · Total ${ord.total_price} ({ord.fulfillment_type})
                      </p>
                      {(view === "seller-orders" ? ord.consumer_name : ord.seller_name) && (
                        <p className="type-label-small" style={{ color: "var(--md-on-surface-variant)", margin: 0 }}>
                          {view === "seller-orders" ? `Buyer: ${ord.consumer_name}` : `Store: ${ord.seller_name}`}
                        </p>
                      )}
                      {view === "seller-orders" && ord.status === "pending" && (
                        <div className="row" style={{ gap: 8, marginTop: 4 }}>
                          <button
                            type="button"
                            className="btn-primary btn-sm flex-1"
                            onClick={async () => {
                              try {
                                await api.updateOrderStatus(ord.id, "confirmed");
                                flash("Reservation confirmed.");
                                setOrders(await api.getSellerOrders());
                              } catch (e) {
                                flash((e as Error).message, true);
                              }
                            }}
                          >
                            Confirm
                          </button>
                          <button
                            type="button"
                            className="btn-danger btn-sm"
                            onClick={async () => {
                              try {
                                await api.updateOrderStatus(ord.id, "cancelled");
                                flash("Reservation cancelled.");
                                setOrders(await api.getSellerOrders());
                              } catch (e) {
                                flash((e as Error).message, true);
                              }
                            }}
                          >
                            Cancel
                          </button>
                        </div>
                      )}
                      {view === "seller-orders" && ord.status === "confirmed" && (
                        <button
                          type="button"
                          className="btn-primary btn-sm btn-full"
                          style={{ marginTop: 4 }}
                          onClick={async () => {
                            try {
                              await api.updateOrderStatus(ord.id, "completed");
                              flash("Marked as completed.");
                              setOrders(await api.getSellerOrders());
                            } catch (e) {
                              flash((e as Error).message, true);
                            }
                          }}
                        >
                          Mark completed
                        </button>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {/* CONSUMER ANALYTICS (mirrors ConsumerAnalyticsScreen) */}
          {view === "analytics" && role === "consumer" && (
            <section className="stack-lg">
              <div className="chip-row">
                {[
                  [30, "30 days"],
                  [90, "90 days"],
                  [null, "All time"],
                ].map(([days, label]) => (
                  <button
                    key={String(days)}
                    type="button"
                    className={`filter-chip ${rangeDays === days ? "active" : ""}`}
                    onClick={() => setRangeDays(days as number | null)}
                  >
                    {label}
                  </button>
                ))}
              </div>

              {!consumerAnalytics ? (
                <div className="state-view">
                  <div className="spinner" />
                  <p className="state-subtitle">Loading analytics...</p>
                </div>
              ) : (
                <>
                  <div className="metric-grid">
                    <div className="metric-tile">
                      <span className="metric-label">Tracked</span>
                      <span className="metric-value">{consumerAnalytics.total_tracked}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Consumed</span>
                      <span className="metric-value">{consumerAnalytics.consumed_before_expiry}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Money saved</span>
                      <span className="metric-value primary">
                        ${consumerAnalytics.money_saved_on_deals}
                      </span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Expired</span>
                      <span
                        className={`metric-value ${consumerAnalytics.expired_count > 0 ? "error" : ""}`}
                      >
                        {consumerAnalytics.expired_count}
                      </span>
                    </div>
                  </div>

                  <div className="ex-card">
                    <div className="row-between">
                      <h3 className="type-title-medium">Waste-reduction progress</h3>
                      <span className="type-title-small accent-text">
                        {consumerAnalytics.waste_reduction_rate_pct}%
                      </span>
                    </div>
                    <div className="linear-progress">
                      <div
                        className="linear-progress-bar"
                        style={{
                          width: `${Math.min(100, Math.max(0, Number(consumerAnalytics.waste_reduction_rate_pct) || 0))}%`,
                        }}
                      />
                    </div>
                    <p className="type-body-small">
                      {consumerAnalytics.discounted_orders_count} discounted reservation(s) · Est. wastage ${consumerAnalytics.estimated_wastage}
                    </p>
                  </div>

                  <div className="ex-card">
                    <div className="row-between">
                      <h3 className="type-title-medium">Pantry health score</h3>
                      <span className="type-title-small accent-text">
                        {consumerAnalytics.pantry_health_score ?? 100} / 100
                      </span>
                    </div>
                    <div className="linear-progress">
                      <div
                        className="linear-progress-bar"
                        style={{
                          width: `${Math.min(100, Math.max(0, consumerAnalytics.pantry_health_score ?? 100))}%`,
                        }}
                      />
                    </div>
                    {consumerAnalytics.monthly_comparison && (
                      <p className="type-body-small">
                        {consumerAnalytics.monthly_comparison.current_month}: {consumerAnalytics.monthly_comparison.consumed_current_month} saved vs {consumerAnalytics.monthly_comparison.consumed_previous_month} last month · ${consumerAnalytics.monthly_comparison.savings_current_month} deal savings
                      </p>
                    )}
                  </div>

                  {consumerAnalytics.expiry_distribution && consumerAnalytics.expiry_distribution.length > 0 && (
                    <div className="ex-card">
                      <h3 className="type-title-medium">Expiry distribution</h3>
                      <SimpleBarChart
                        items={consumerAnalytics.expiry_distribution.map((b) => ({
                          label: b.label,
                          value: b.count,
                          display: `${b.count}`,
                        }))}
                      />
                    </div>
                  )}

                  {consumerAnalytics.monthly_trends.length > 0 && (
                    <div className="ex-card">
                      <h3 className="type-title-medium">Monthly consumption trends</h3>
                      <SimpleBarChart
                        items={consumerAnalytics.monthly_trends.map((t) => ({
                          label: t.month,
                          value: t.consumed_count,
                          display: `${t.consumed_count} saved`,
                        }))}
                      />
                    </div>
                  )}

                  {consumerAnalytics.category_distribution.length > 0 && (
                    <div className="ex-card">
                      <h3 className="type-title-medium">Category distribution</h3>
                      <SimpleBarChart
                        items={consumerAnalytics.category_distribution.map((c) => ({
                          label: c.category,
                          value: c.count,
                          display: `${c.count}`,
                        }))}
                      />
                    </div>
                  )}
                </>
              )}
            </section>
          )}

          {/* SELLER ANALYTICS */}
          {view === "analytics" && role === "seller" && (
            <section className="stack-lg">
              <div className="chip-row">
                {[
                  [30, "30 days"],
                  [90, "90 days"],
                  [null, "All time"],
                ].map(([days, label]) => (
                  <button
                    key={String(days)}
                    type="button"
                    className={`filter-chip ${rangeDays === days ? "active" : ""}`}
                    onClick={() => setRangeDays(days as number | null)}
                  >
                    {label}
                  </button>
                ))}
              </div>

              {!sellerAnalytics ? (
                <div className="state-view">
                  <div className="spinner" />
                  <p className="state-subtitle">Loading analytics...</p>
                </div>
              ) : (
                <>
                  <div className="metric-grid">
                    <div className="metric-tile">
                      <span className="metric-label">Inventory value</span>
                      <span className="metric-value">${sellerAnalytics.inventory_valuation}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Approaching expiry</span>
                      <span className="metric-value">${sellerAnalytics.approaching_expiry_value}</span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Losses prevented</span>
                      <span className="metric-value primary">
                        ${sellerAnalytics.estimated_losses_prevented}
                      </span>
                    </div>
                    <div className="metric-tile">
                      <span className="metric-label">Expired stock</span>
                      <span className="metric-value error">${sellerAnalytics.expired_stock_value}</span>
                    </div>
                  </div>

                  <div className="ex-card">
                    <div className="row-between">
                      <h3 className="type-title-medium">Inventory health score</h3>
                      <span className="type-title-small accent-text">
                        {sellerAnalytics.inventory_health_score ?? 100} / 100
                      </span>
                    </div>
                    <div className="linear-progress">
                      <div
                        className="linear-progress-bar"
                        style={{
                          width: `${Math.min(100, Math.max(0, sellerAnalytics.inventory_health_score ?? 100))}%`,
                        }}
                      />
                    </div>
                    <p className="type-body-small">
                      Total sales: ${sellerAnalytics.total_sales_revenue ?? sellerAnalytics.monthly_sales_total} · {sellerAnalytics.total_orders_count ?? sellerAnalytics.discount_orders_count} order(s) · {sellerAnalytics.unsold_expired_batches_count ?? 0} unsold expired batch(es)
                    </p>
                    {sellerAnalytics.monthly_comparison && (
                      <p className="type-body-small">
                        {sellerAnalytics.monthly_comparison.current_month} vs {sellerAnalytics.monthly_comparison.previous_month}: ${sellerAnalytics.monthly_comparison.sales_current_month} vs ${sellerAnalytics.monthly_comparison.sales_previous_month} ({sellerAnalytics.monthly_comparison.sales_change_pct}%)
                      </p>
                    )}
                  </div>

                  {sellerAnalytics.monthly_sales.length > 0 && (
                    <div className="ex-card">
                      <h3 className="type-title-medium">Monthly sales &amp; revenue trend</h3>
                      <SimpleBarChart
                        items={sellerAnalytics.monthly_sales.map((m) => ({
                          label: m.month,
                          value: Number(m.sales_revenue) || 0,
                          display: `$${m.sales_revenue}`,
                        }))}
                      />
                    </div>
                  )}

                  {sellerAnalytics.deal_performance && sellerAnalytics.deal_performance.length > 0 && (
                    <div className="table-wrap">
                      <table>
                        <thead>
                          <tr>
                            <th>Deal</th>
                            <th>Status</th>
                            <th>Orders</th>
                            <th>Views</th>
                            <th>Conversion</th>
                            <th>Revenue</th>
                          </tr>
                        </thead>
                        <tbody>
                          {sellerAnalytics.deal_performance.map((d) => (
                            <tr key={d.deal_id}>
                              <td>{d.title}</td>
                              <td>{d.status}</td>
                              <td>{d.orders_count}</td>
                              <td>{d.views_count}</td>
                              <td>{d.conversion_rate_pct}%</td>
                              <td>${d.revenue}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}

                  {sellerAnalytics.category_inventory.length > 0 && (
                    <div className="ex-card">
                      <h3 className="type-title-medium">Inventory by category</h3>
                      <SimpleBarChart
                        items={sellerAnalytics.category_inventory.map((c) => ({
                          label: c.category,
                          value: Number(c.value) || 0,
                          display: `$${c.value}`,
                        }))}
                      />
                    </div>
                  )}

                  {sellerAnalytics.category_inventory.length > 0 && (
                    <div className="table-wrap">
                      <table>
                        <thead>
                          <tr>
                            <th>Category</th>
                            <th>Quantity</th>
                            <th>Stock value</th>
                          </tr>
                        </thead>
                        <tbody>
                          {sellerAnalytics.category_inventory.map((c) => (
                            <tr key={c.category}>
                              <td>{c.category}</td>
                              <td>{c.quantity}</td>
                              <td>${c.value}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                </>
              )}
            </section>
          )}

          {/* PROFILE & SETTINGS (mirrors ProfileScreen.kt) */}
          {view === "privacy" && role && (
            <section className="stack-md" style={{ maxWidth: 680 }}>
              <div className="ex-card">
                <div className="profile-card">
                  <div className="avatar">{(email || "E").slice(0, 1).toUpperCase()}</div>
                  <div className="stack-xs flex-1">
                    <h2 className="type-headline-small truncate">{email || "ExpiryX User"}</h2>
                    <p className="type-label-medium accent-text" style={{ margin: 0, textTransform: "capitalize" }}>
                      Active profile role: {role}
                    </p>
                  </div>
                </div>
                <div className="row row-wrap" style={{ marginTop: 4 }}>
                  <button
                    type="button"
                    className="btn-secondary btn-sm"
                    onClick={async () => {
                      const list = await api.getProfiles().catch(() => []);
                      setProfiles(list);
                      setShowProfilePicker(true);
                    }}
                  >
                    Switch profile / Add profile
                  </button>
                </div>
              </div>

              {role === "seller" && <SellerProfileEditor onFlash={flash} />}

              <div className="ex-card">
                <h3 className="type-title-medium">Appearance</h3>
                <div className="chip-row chip-row-wrap">
                  {(["system", "light", "dark"] as ThemeMode[]).map((mode) => (
                    <button
                      key={mode}
                      type="button"
                      className={`filter-chip ${themeMode === mode ? "active" : ""}`}
                      onClick={() => setThemeMode(mode)}
                    >
                      {mode.charAt(0).toUpperCase() + mode.slice(1)}
                    </button>
                  ))}
                </div>
              </div>

              {notifPrefs && (
                <div className="ex-card">
                  <h3 className="type-title-medium">Notification preferences</h3>
                  <div className="stack-xs" style={{ marginBottom: 8 }}>
                    <span className="type-title-small">Reminder schedule</span>
                    <div className="chip-row chip-row-wrap">
                      {(
                        [
                          [7, "7 days"],
                          [3, "3 days"],
                          [1, "1 day"],
                          [0, "Expiry day"],
                        ] as const
                      ).map(([day, label]) => {
                        const active = notifPrefs.reminder_days.includes(day);
                        return (
                          <button
                            key={day}
                            type="button"
                            className={`filter-chip ${active ? "active" : ""}`}
                            onClick={async () => {
                              const nextSet = new Set(notifPrefs.reminder_days);
                              if (nextSet.has(day)) {
                                nextSet.delete(day);
                              } else {
                                nextSet.add(day);
                              }
                              if (nextSet.size === 0) nextSet.add(0);
                              const reminder_days = Array.from(nextSet).sort((a, b) => b - a);
                              setNotifPrefs({ ...notifPrefs, reminder_days });
                              await api.updateNotificationPreferences({ reminder_days }).catch(() => undefined);
                            }}
                          >
                            {label}
                          </button>
                        );
                      })}
                    </div>
                  </div>
                  <div className="stack-sm">
                    {(
                      [
                        ["push_enabled", "Push expiry reminders", "Reminders synced across devices."],
                        ["daily_digest_enabled", "Daily digest", "Summary of items expiring within 7 days."],
                        ["deal_updates_enabled", "Deal updates", "Deal expirations, deactivations and alerts."],
                        ["nearby_deals_enabled", "New nearby deals", "Alerts for near-expiry discounts near you."],
                        ["saved_offer_alerts_enabled", "Saved offer updates", "Price changes and expiration reminders."],
                        ...(role === "seller"
                          ? ([["inventory_warnings_enabled", "Inventory warnings", "Low-stock & critical batch alerts."]] as const)
                          : ([] as const)),
                      ] as const
                    ).map(([key, title, desc]) => (
                      <label key={key} className="pref-row">
                        <div className="stack-xs">
                          <span className="type-title-small">{title}</span>
                          <span className="type-body-small">{desc}</span>
                        </div>
                        <input
                          type="checkbox"
                          className="pref-checkbox"
                          checked={Boolean(notifPrefs[key])}
                          onChange={async (e) => {
                            const next = { ...notifPrefs, [key]: e.target.checked };
                            setNotifPrefs(next);
                            await api.updateNotificationPreferences({ [key]: e.target.checked }).catch(() => undefined);
                          }}
                        />
                      </label>
                    ))}
                  </div>
                </div>
              )}

              <div className="ex-card">
                <h3 className="type-title-medium">Privacy &amp; Account</h3>
                <p className="type-body-small">
                  Active sessions: {sessions.length}. Exact location is never exposed to sellers.
                </p>
                <div className="row row-wrap" style={{ marginTop: 4 }}>
                  <button
                    type="button"
                    className="btn-secondary btn-sm"
                    onClick={async () => {
                      try {
                        const data = await api.exportMyData();
                        const blob = new Blob([JSON.stringify(data, null, 2)], {
                          type: "application/json",
                        });
                        const url = URL.createObjectURL(blob);
                        const a = document.createElement("a");
                        a.href = url;
                        a.download = "expiryx-data-export.json";
                        a.click();
                        URL.revokeObjectURL(url);
                        flash("Export downloaded.");
                      } catch (e) {
                        flash((e as Error).message, true);
                      }
                    }}
                  >
                    <IconDownload size={16} />
                    Export data
                  </button>
                  <button
                    type="button"
                    className="btn-secondary btn-sm"
                    onClick={async () => {
                      try {
                        const res = await api.revokeAllSessions();
                        flash(res.message);
                        loadPrivacy();
                      } catch (e) {
                        flash((e as Error).message, true);
                      }
                    }}
                  >
                    Revoke sessions
                  </button>
                </div>
              </div>

              <div className="ex-card">
                <h3 className="type-title-medium" style={{ color: "var(--md-error)" }}>
                  Delete account
                </h3>
                <p className="type-body-small">
                  Permanently removes your account and data. Type DELETE to confirm.
                </p>
                <input
                  className="ex-input"
                  placeholder="Type DELETE"
                  value={deleteConfirm}
                  onChange={(e) => setDeleteConfirm(e.target.value)}
                />
                <button
                  type="button"
                  className="btn-danger btn-full"
                  disabled={deleteConfirm.trim().toUpperCase() !== "DELETE"}
                  onClick={async () => {
                    try {
                      await api.deleteMyAccount(deleteConfirm);
                      handleLogout();
                      flash("Account permanently deleted.");
                    } catch (e) {
                      flash((e as Error).message, true);
                    }
                  }}
                >
                  Delete account permanently
                </button>
              </div>

              <button type="button" className="btn-secondary btn-lg btn-full" onClick={handleLogout}>
                Sign out
              </button>
            </section>
          )}

          <AndroidDownloadButton variant="card" className="android-dl-mobile-only" />
        </main>
      </div>

      {/* Mobile Fixed M3 Bottom NavigationBar */}
      <nav className="bottom-nav" aria-label="Bottom navigation">
        {mobileNavItems.map((item) => {
          const active = view === item.id;
          return (
            <button
              key={item.id}
              type="button"
              className={`bottom-nav-item ${active ? "active" : ""}`}
              onClick={() => setView(item.id)}
            >
              <span className="bottom-nav-indicator">{item.icon(active)}</span>
              <span className="bottom-nav-label">{item.shortLabel}</span>
            </button>
          );
        })}
      </nav>

      {/* Deal Detail Sheet / Modal */}
      {selectedDeal && (
        <div className="modal-backdrop" onClick={() => setSelectedDeal(null)}>
          <div className="modal-panel" onClick={(e) => e.stopPropagation()} role="dialog" aria-modal="true">
            <div className="sheet-handle" />
            <div className="row-between">
              <div className="row" style={{ gap: 6 }}>
                <span className="status-pill status-primary">
                  {Math.round(Number(selectedDeal.discount_percentage))}% OFF
                </span>
                <ExpiryStatusBadge days={selectedDeal.days_until_expiry} status={selectedDeal.status} />
              </div>
              <button
                type="button"
                className="icon-btn"
                aria-label="Close"
                onClick={() => setSelectedDeal(null)}
              >
                <IconClose size={20} />
              </button>
            </div>
            <img
              src={resolveProductImage(selectedDeal.title, selectedDeal.category_name, selectedDeal.image_url)}
              alt={selectedDeal.title}
              style={{
                width: "100%",
                height: 180,
                objectFit: "cover",
                borderRadius: "var(--shape-lg)",
                background: "var(--md-surface-variant)",
              }}
            />
            <div className="stack-xs">
              <h2 className="type-headline-small">{selectedDeal.title}</h2>
              <p className="type-body-small">
                {selectedDeal.seller_name}
                {selectedDeal.seller_verified ? " · Verified" : ""} · {selectedDeal.seller_address}
              </p>
            </div>
            <div className="stack-xs">
              <div className="detail-row">
                <span className="detail-row-label">Original price</span>
                <span className="detail-row-value">${selectedDeal.original_price}</span>
              </div>
              <div className="detail-row">
                <span className="detail-row-label">Deal price</span>
                <span className="detail-row-value accent-text">${selectedDeal.discounted_price}</span>
              </div>
              <div className="detail-row">
                <span className="detail-row-label">Available</span>
                <span className="detail-row-value">{selectedDeal.available_quantity}</span>
              </div>
              <div className="detail-row">
                <span className="detail-row-label">Expiry date</span>
                <span className="detail-row-value">
                  {selectedDeal.expiry_date} ({formatDaysLabel(selectedDeal.days_until_expiry)})
                </span>
              </div>
              <div className="detail-row">
                <span className="detail-row-label">Offer valid until</span>
                <span className="detail-row-value">{selectedDeal.valid_until.slice(0, 10)}</span>
              </div>
            </div>
            {selectedDeal.description && <p className="type-body-medium">{selectedDeal.description}</p>}
            {role !== "seller" && (
              <div className="stack-sm" style={{ marginTop: 4 }}>
                <div className="field-group">
                  <label className="field-label" htmlFor="reserve-qty">
                    Reservation quantity
                  </label>
                  <input
                    id="reserve-qty"
                    className="ex-input"
                    type="number"
                    min={1}
                    max={Number(selectedDeal.available_quantity)}
                    value={reserveQty}
                    onChange={(e) => setReserveQty(e.target.value)}
                  />
                </div>
                <button type="button" className="btn-primary btn-lg btn-full" onClick={handleReserve}>
                  Reserve for pickup (no payment yet)
                </button>
                <button
                  type="button"
                  className="btn-secondary btn-lg btn-full"
                  onClick={() => handleToggleFav(selectedDeal.id)}
                >
                  {selectedDeal.is_favorite ? "Remove from favorites" : "Save to favorites"}
                </button>
              </div>
            )}
          </div>
        </div>
      )}

      {/* Publish Smart Discount Modal */}
      {publishTarget && (
        <div className="modal-backdrop" onClick={() => setPublishTarget(null)}>
          <div className="modal-panel" onClick={(e) => e.stopPropagation()} role="dialog" aria-modal="true">
            <div className="sheet-handle" />
            <div className="row-between">
              <h2 className="type-title-large">Publish near-expiry deal</h2>
              <button type="button" className="icon-btn" aria-label="Close" onClick={() => setPublishTarget(null)}>
                <IconClose size={20} />
              </button>
            </div>
            <p className="type-body-small">
              {publishTarget.product_name} · Batch {publishTarget.batch_number} · Floor ${publishTarget.minimum_price_floor}
            </p>
            <div className="field-group">
              <label className="field-label">Discount % (suggested: {publishTarget.suggested_discount_pct}%)</label>
              <input className="ex-input" value={publishDiscount} onChange={(e) => setPublishDiscount(e.target.value)} />
            </div>
            <div className="field-group">
              <label className="field-label">Available quantity</label>
              <input className="ex-input" value={publishQty} onChange={(e) => setPublishQty(e.target.value)} />
            </div>
            <div className="field-group">
              <label className="field-label">Listing validity (days)</label>
              <input className="ex-input" value={publishDays} onChange={(e) => setPublishDays(e.target.value)} />
            </div>
            <div className="row" style={{ gap: 10, marginTop: 4 }}>
              <button type="button" className="btn-secondary flex-1" onClick={() => setPublishTarget(null)}>
                Cancel
              </button>
              <button type="button" className="btn-primary flex-1" onClick={handlePublishRecommendedDeal}>
                Publish deal
              </button>
            </div>
          </div>
        </div>
      )}

      {renderAuthModal()}

      {/* Edit Consumer Product Modal */}
      {editingProduct && (
        <div className="modal-backdrop" onClick={() => setEditingProduct(null)}>
          <form
            className="modal-panel"
            onClick={(e) => e.stopPropagation()}
            onSubmit={async (e) => {
              e.preventDefault();
              try {
                await api.updateConsumerProduct(editingProduct.id, {
                  name: editingProduct.name,
                  brand: editingProduct.brand || null,
                  expiry_date: editingProduct.expiry_date,
                  quantity: Math.max(0.01, Number(editingProduct.quantity) || 1),
                  unit: editingProduct.unit,
                  storage_location: editingProduct.storage_location || null,
                  barcode: editingProduct.barcode || null,
                  notes: editingProduct.notes || null,
                });
                flash(`Updated "${editingProduct.name}".`);
                setEditingProduct(null);
                loadConsumerProducts();
                loadConsumerDashboard();
              } catch (err) {
                flash((err as Error).message, true);
              }
            }}
          >
            <div className="sheet-handle" />
            <div className="row-between">
              <h2 className="type-title-large">Edit product</h2>
              <button type="button" className="icon-btn" onClick={() => setEditingProduct(null)}>
                <IconClose size={20} />
              </button>
            </div>
            <div className="field-group">
              <label className="field-label">Product name</label>
              <input className="ex-input" required value={editingProduct.name} onChange={(e) => setEditingProduct({ ...editingProduct, name: e.target.value })} />
            </div>
            <div className="list-grid-2">
              <div className="field-group">
                <label className="field-label">Brand</label>
                <input className="ex-input" value={editingProduct.brand || ""} onChange={(e) => setEditingProduct({ ...editingProduct, brand: e.target.value })} />
              </div>
              <div className="field-group">
                <label className="field-label">Expiry date</label>
                <input className="ex-input" type="date" required value={editingProduct.expiry_date} onChange={(e) => setEditingProduct({ ...editingProduct, expiry_date: e.target.value })} />
              </div>
            </div>
            <div className="list-grid-2">
              <div className="field-group">
                <label className="field-label">Quantity</label>
                <input className="ex-input" type="number" min="0.01" step="any" required value={editingProduct.quantity} onChange={(e) => setEditingProduct({ ...editingProduct, quantity: e.target.value })} />
              </div>
              <div className="field-group">
                <label className="field-label">Unit</label>
                <input className="ex-input" value={editingProduct.unit} onChange={(e) => setEditingProduct({ ...editingProduct, unit: e.target.value })} />
              </div>
            </div>
            <div className="list-grid-2">
              <div className="field-group">
                <label className="field-label">Storage location</label>
                <input className="ex-input" value={editingProduct.storage_location || ""} onChange={(e) => setEditingProduct({ ...editingProduct, storage_location: e.target.value })} />
              </div>
              <div className="field-group">
                <label className="field-label">Barcode</label>
                <input className="ex-input" value={editingProduct.barcode || ""} onChange={(e) => setEditingProduct({ ...editingProduct, barcode: e.target.value })} />
              </div>
            </div>
            <div className="field-group">
              <label className="field-label">Notes</label>
              <textarea className="ex-input textarea-field" value={editingProduct.notes || ""} onChange={(e) => setEditingProduct({ ...editingProduct, notes: e.target.value })} />
            </div>
            <div className="row" style={{ gap: 10 }}>
              <button type="button" className="btn-secondary flex-1" onClick={() => setEditingProduct(null)}>Cancel</button>
              <button type="submit" className="btn-primary flex-1">Save changes</button>
            </div>
          </form>
        </div>
      )}

      {/* Add Seller Inventory Modal */}
      {showAddInventory && (
        <div className="modal-backdrop" onClick={() => setShowAddInventory(false)}>
          <form
            className="modal-panel"
            onClick={(e) => e.stopPropagation()}
            onSubmit={async (e) => {
              e.preventDefault();
              try {
                await api.createInventory({
                  name: newInvName.trim(),
                  unit: "unit",
                  initial_batch_number: newInvBatch.trim() || "B-001",
                  initial_expiry_date: newInvExpiry,
                  initial_quantity: Math.max(0.01, Number(newInvQty) || 1),
                  initial_purchase_price: 0,
                  initial_selling_price: Math.max(0.01, Number(newInvSellPrice) || 1),
                });
                flash(`Added "${newInvName.trim()}" to store inventory.`);
                setNewInvName("");
                setNewInvBatch("B-001");
                setNewInvExpiry("");
                setNewInvQty("10");
                setNewInvSellPrice("");
                setShowAddInventory(false);
                loadSellerData();
              } catch (err) {
                flash((err as Error).message, true);
              }
            }}
          >
            <div className="sheet-handle" />
            <div className="row-between">
              <h2 className="type-title-large">Add inventory item</h2>
              <button type="button" className="icon-btn" onClick={() => setShowAddInventory(false)}>
                <IconClose size={20} />
              </button>
            </div>
            <input className="ex-input" required placeholder="Product name *" value={newInvName} onChange={(e) => setNewInvName(e.target.value)} />
            <div className="list-grid-2">
              <input className="ex-input" required placeholder="Batch number *" value={newInvBatch} onChange={(e) => setNewInvBatch(e.target.value)} />
              <input className="ex-input" required type="date" value={newInvExpiry} onChange={(e) => setNewInvExpiry(e.target.value)} />
            </div>
            <div className="list-grid-2">
              <input className="ex-input" required type="number" min="0.01" step="any" placeholder="Quantity *" value={newInvQty} onChange={(e) => setNewInvQty(e.target.value)} />
              <input className="ex-input" required type="number" min="0.01" step="any" placeholder="Selling price *" value={newInvSellPrice} onChange={(e) => setNewInvSellPrice(e.target.value)} />
            </div>
            <div className="row" style={{ gap: 10 }}>
              <button type="button" className="btn-secondary flex-1" onClick={() => setShowAddInventory(false)}>Cancel</button>
              <button type="submit" className="btn-primary flex-1">Save inventory</button>
            </div>
          </form>
        </div>
      )}

      {/* Seller Inventory Detail & Batch Manager Modal */}
      {selectedInventory && (
        <InventoryDetailModal
          inventory={selectedInventory}
          onClose={() => setSelectedInventory(null)}
          onReload={(id) => void openInventoryDetail(id)}
          onFlash={flash}
          onCreateDealForBatch={handleCreateDealFromBatch}
        />
      )}

      {/* Profile Picker Modal (mirrors Android ProfileSelectorScreen.kt) */}
      {showProfilePicker && (
        <div className="modal-backdrop" onClick={() => setShowProfilePicker(false)}>
          <div className="modal-panel" onClick={(e) => e.stopPropagation()} role="dialog" aria-modal="true">
            <div className="sheet-handle" />
            <div className="row-between">
              <h2 className="type-title-large">Who&apos;s using ExpiryX?</h2>
              <button type="button" className="icon-btn" aria-label="Close" onClick={() => setShowProfilePicker(false)}>
                <IconClose size={20} />
              </button>
            </div>
            <p className="type-body-small">
              Choose a profile linked to your account. Each profile keeps its own data and settings.
            </p>
            <div className="stack-sm">
              {profiles.map((p) => (
                <button
                  key={p.id}
                  type="button"
                  className={`profile-select-card ${p.is_default ? "selected" : ""}`}
                  onClick={async () => {
                    try {
                      const res = await api.switchProfile(p.id);
                      saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
                      setRole(res.user.role);
                      setView(defaultViewForRole(res.user.role));
                      setShowProfilePicker(false);
                      flash(`Switched to ${p.profile_name} (${p.role})`);
                    } catch (e) {
                      flash((e as Error).message, true);
                    }
                  }}
                >
                  <div className="avatar">{p.profile_name.slice(0, 1).toUpperCase()}</div>
                  <div className="stack-xs flex-1">
                    <span className="type-title-medium">{p.profile_name}</span>
                    <span className="type-body-small" style={{ textTransform: "capitalize" }}>
                      {p.role}
                    </span>
                  </div>
                  <span className={`selection-radio ${p.is_default ? "selected" : ""}`}>
                    {p.is_default && <IconCheck size={14} />}
                  </span>
                </button>
              ))}
            </div>
            <hr className="divider" />
            <h3 className="type-title-small">Add new profile</h3>
            <select
              className="ex-select"
              value={newProfileRole}
              onChange={(e) => setNewProfileRole(e.target.value as "consumer" | "seller")}
            >
              <option value="consumer">Consumer</option>
              <option value="seller">Seller</option>
            </select>
            <input
              className="ex-input"
              placeholder="Profile name"
              value={newProfileName}
              onChange={(e) => setNewProfileName(e.target.value)}
            />
            {newProfileRole === "seller" && (
              <>
                <input
                  className="ex-input"
                  placeholder="Business name"
                  value={newBizName}
                  onChange={(e) => setNewBizName(e.target.value)}
                />
                <input
                  className="ex-input"
                  placeholder="Business address"
                  value={newBizAddr}
                  onChange={(e) => setNewBizAddr(e.target.value)}
                />
              </>
            )}
            <div className="row" style={{ gap: 10 }}>
              <button type="button" className="btn-secondary flex-1" onClick={() => setShowProfilePicker(false)}>
                Close
              </button>
              <button
                type="button"
                className="btn-primary flex-1"
                onClick={async () => {
                  try {
                    const res = await api.createProfile({
                      role: newProfileRole,
                      profile_name: newProfileName,
                      business_name: newProfileRole === "seller" ? newBizName : undefined,
                      owner_name: newProfileRole === "seller" ? newProfileName : undefined,
                      business_address: newProfileRole === "seller" ? newBizAddr : undefined,
                    });
                    saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
                    setRole(res.user.role);
                    setProfiles(res.profiles);
                    setNewProfileName("");
                    setNewBizName("");
                    setNewBizAddr("");
                    setShowProfilePicker(false);
                    setView(defaultViewForRole(res.user.role));
                    flash("New profile created!");
                  } catch (e) {
                    flash((e as Error).message, true);
                  }
                }}
              >
                Create profile
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Add Consumer Product Modal */}
      {showAddProduct && (
        <div className="modal-backdrop" onClick={() => setShowAddProduct(false)}>
          <form className="modal-panel" onClick={(e) => e.stopPropagation()} onSubmit={handleAddConsumerProduct}>
            <div className="sheet-handle" />
            <div className="row-between">
              <h2 className="type-title-large">Add product</h2>
              <button
                type="button"
                className="icon-btn"
                aria-label="Close"
                onClick={() => setShowAddProduct(false)}
              >
                <IconClose size={20} />
              </button>
            </div>
            <div className="field-group">
              <label className="field-label" htmlFor="new-prod-name">Product name</label>
              <input
                id="new-prod-name"
                className="ex-input"
                required
                placeholder="Organic whole milk"
                value={newProdName}
                onChange={(e) => setNewProdName(e.target.value)}
              />
            </div>
            <div className="row" style={{ gap: 12 }}>
              <div className="field-group flex-1">
                <label className="field-label" htmlFor="new-prod-expiry">Expiry date</label>
                <input
                  id="new-prod-expiry"
                  className="ex-input"
                  type="date"
                  required
                  value={newProdExpiry}
                  onChange={(e) => setNewProdExpiry(e.target.value)}
                />
              </div>
              <div className="field-group" style={{ width: 110 }}>
                <label className="field-label" htmlFor="new-prod-qty">Quantity</label>
                <input
                  id="new-prod-qty"
                  className="ex-input"
                  type="number"
                  min={1}
                  required
                  value={newProdQty}
                  onChange={(e) => setNewProdQty(e.target.value)}
                />
              </div>
            </div>
            <div className="field-group">
              <label className="field-label" htmlFor="new-prod-storage">Storage location (optional)</label>
              <input
                id="new-prod-storage"
                className="ex-input"
                placeholder="Fridge, Pantry, Medicine cabinet"
                value={newProdStorage}
                onChange={(e) => setNewProdStorage(e.target.value)}
              />
            </div>
            <div className="row" style={{ gap: 10 }}>
              <button
                type="button"
                className="btn-secondary flex-1"
                onClick={() => setShowAddProduct(false)}
              >
                Cancel
              </button>
              <button type="submit" className="btn-primary flex-1">
                Save product
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}

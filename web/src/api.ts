import type {
  ActiveSession,
  AdminPlatformStats,
  AdminUserItem,
  AuthStateResponse,
  Category,
  ConsumerAnalytics,
  ConsumerDashboard,
  ConsumerPreference,
  ConsumerProduct,
  Deal,
  NearbyShop,
  NotificationItem,
  NotificationPreference,
  PaginatedResponse,
  PersonalizedDeals,
  ProductReportItem,
  SellerAnalytics,
  SellerDashboard,
  SellerIntelligenceDashboard,
  SellerInventoryItem,
  UserProfile,
} from "./types";

const BASE_URL = (
  import.meta.env.VITE_API_BASE_URL || "http://127.0.0.1:8000/api/v1"
).replace(/\/$/, "");

export function getWsUrl(path: string, token?: string | null): string {
  const wsBase = BASE_URL.replace(/^https:/, "wss:").replace(/^http:/, "ws:");
  return token ? `${wsBase}${path}?token=${encodeURIComponent(token)}` : `${wsBase}${path}`;
}

export function getStoredToken(): string | null {
  return localStorage.getItem("expiryx_access_token");
}

export function saveSession(accessToken: string, refreshToken: string, role: string, email: string) {
  localStorage.setItem("expiryx_access_token", accessToken);
  localStorage.setItem("expiryx_refresh_token", refreshToken);
  localStorage.setItem("expiryx_role", role);
  localStorage.setItem("expiryx_email", email);
}

export function clearSession() {
  localStorage.removeItem("expiryx_access_token");
  localStorage.removeItem("expiryx_refresh_token");
  localStorage.removeItem("expiryx_role");
  localStorage.removeItem("expiryx_email");
}

let refreshInFlight: Promise<boolean> | null = null;

export async function tryRefreshToken(): Promise<boolean> {
  const refreshToken = localStorage.getItem("expiryx_refresh_token");
  if (!refreshToken) return false;
  if (!refreshInFlight) {
    refreshInFlight = fetch(`${BASE_URL}/auth/refresh`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ refresh_token: refreshToken }),
    })
      .then(async (res) => {
        if (!res.ok) {
          clearSession();
          return false;
        }
        const data = await res.json();
        saveSession(data.access_token, data.refresh_token, data.user.role, data.user.email);
        return true;
      })
      .catch(() => false)
      .finally(() => {
        refreshInFlight = null;
      });
  }
  return refreshInFlight;
}

async function apiFetch<T>(path: string, init: RequestInit = {}, retry = true): Promise<T> {
  const token = getStoredToken();
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    ...(init.headers as Record<string, string> | undefined),
  };
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  const res = await fetch(`${BASE_URL}${path}`, { ...init, headers });
  if (res.status === 401 && retry && !path.startsWith("/auth/")) {
    const refreshed = await tryRefreshToken();
    if (refreshed) {
      return apiFetch<T>(path, init, false);
    }
  }
  if (!res.ok) {
    const body = await res.json().catch(() => ({}));
    const msg = body?.error?.message || body?.detail || `Request failed (${res.status})`;
    throw new Error(msg);
  }
  if (res.status === 204) return undefined as T;
  return (await res.json()) as T;
}

export const api = {
  login: (email: string, password: string) =>
    apiFetch<{ access_token: string; refresh_token: string; user: { id: string; email: string; role: string; display_name?: string } }>(
      "/auth/login",
      { method: "POST", body: JSON.stringify({ email, password }) }
    ),
  getCategories: () => apiFetch<Category[]>("/products/categories"),
  discoverDeals: (params: Record<string, string | number | undefined>) => {
    const qs = new URLSearchParams();
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== "") qs.set(k, String(v));
    });
    return apiFetch<{ items: Deal[]; total: number }>(`/deals?${qs.toString()}`);
  },
  getDeal: (id: string, lat?: number, lon?: number) => {
    const qs = new URLSearchParams();
    if (lat !== undefined && lon !== undefined) {
      qs.set("lat", String(lat));
      qs.set("lon", String(lon));
    }
    return apiFetch<Deal>(`/deals/${id}${qs.toString() ? `?${qs.toString()}` : ""}`);
  },
  toggleFavorite: (dealId: string) =>
    apiFetch<{ deal_id: string; is_favorite: boolean }>(`/consumer/favorites/${dealId}`, {
      method: "POST",
    }),
  getFavorites: () => apiFetch<Deal[]>("/consumer/favorites"),
  createOrder: (deal_id: string, quantity: string, fulfillment_type = "pickup") =>
    apiFetch<{ id: string; total_price: string; status: string }>("/orders", {
      method: "POST",
      body: JSON.stringify({ deal_id, quantity, fulfillment_type }),
    }),
  getNearbyShops: (lat?: number, lon?: number, radius_km?: number) => {
    const qs = new URLSearchParams();
    if (lat !== undefined && lon !== undefined) {
      qs.set("lat", String(lat));
      qs.set("lon", String(lon));
    }
    if (radius_km !== undefined) qs.set("radius_km", String(radius_km));
    return apiFetch<NearbyShop[]>(`/marketplace/shops?${qs.toString()}`);
  },
  getRecommendations: (lat?: number, lon?: number) => {
    const qs = new URLSearchParams();
    if (lat !== undefined && lon !== undefined) {
      qs.set("lat", String(lat));
      qs.set("lon", String(lon));
    }
    return apiFetch<PersonalizedDeals>(`/consumer/recommendations?${qs.toString()}`);
  },
  getPreferences: () => apiFetch<ConsumerPreference>("/consumer/preferences"),
  updatePreferences: (body: ConsumerPreference) =>
    apiFetch<ConsumerPreference>("/consumer/preferences", {
      method: "PUT",
      body: JSON.stringify(body),
    }),
  getSellerIntelligence: () =>
    apiFetch<SellerIntelligenceDashboard>("/seller/intelligence/dashboard"),
  createSellerDeal: (payload: {
    batch_id: string;
    discount_percentage: number;
    available_quantity: number;
    valid_until: string;
  }) =>
    apiFetch<Deal>("/seller/deals", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  getSellerDeals: () => apiFetch<Deal[]>("/seller/deals"),
  updateSellerDealStatus: (dealId: string, status: "active" | "inactive") =>
    apiFetch<Deal>(`/seller/deals/${dealId}`, {
      method: "PUT",
      body: JSON.stringify({ status }),
    }),
  getConsumerAnalytics: (startDate?: string, endDate?: string) => {
    const qs = new URLSearchParams();
    if (startDate) qs.set("start_date", startDate);
    if (endDate) qs.set("end_date", endDate);
    return apiFetch<ConsumerAnalytics>(`/consumer/analytics${qs.toString() ? `?${qs.toString()}` : ""}`);
  },
  getSellerAnalytics: (startDate?: string, endDate?: string) => {
    const qs = new URLSearchParams();
    if (startDate) qs.set("start_date", startDate);
    if (endDate) qs.set("end_date", endDate);
    return apiFetch<SellerAnalytics>(`/seller/analytics${qs.toString() ? `?${qs.toString()}` : ""}`);
  },
  exportMyData: () => apiFetch<Record<string, unknown>>("/account/export"),
  deleteMyAccount: (confirmation: string) =>
    apiFetch<{ message: string }>("/account", {
      method: "DELETE",
      body: JSON.stringify({ confirmation }),
    }),
  getActiveSessions: () => apiFetch<ActiveSession[]>("/account/sessions"),
  revokeAllSessions: () =>
    apiFetch<{ message: string }>("/account/sessions/revoke-all", { method: "POST" }),
  googleSignIn: (id_token: string) =>
    apiFetch<{
      access_token: string;
      refresh_token: string;
      auth_state: string;
      active_profile_id?: string | null;
      profiles: UserProfile[];
      user: { id: string; email: string; role: string; display_name?: string };
    }>("/auth/google", { method: "POST", body: JSON.stringify({ id_token }) }),
  getAuthState: () => apiFetch<AuthStateResponse>("/auth/state"),
  getProfiles: () => apiFetch<UserProfile[]>("/profiles"),
  createProfile: (payload: {
    role: "consumer" | "seller";
    profile_name: string;
    phone?: string;
    business_name?: string;
    owner_name?: string;
    business_category?: string;
    business_address?: string;
  }) =>
    apiFetch<{
      access_token: string;
      refresh_token: string;
      active_profile_id?: string | null;
      profiles: UserProfile[];
      user: { id: string; email: string; role: string; display_name?: string };
    }>("/profiles", { method: "POST", body: JSON.stringify(payload) }),
  switchProfile: (profileId: string) =>
    apiFetch<{
      access_token: string;
      refresh_token: string;
      active_profile_id?: string | null;
      profiles: UserProfile[];
      user: { id: string; email: string; role: string; display_name?: string };
    }>(`/profiles/${profileId}/switch`, { method: "POST" }),
  logout: (refresh_token: string | null) =>
    apiFetch<{ message: string }>("/auth/logout", {
      method: "POST",
      body: JSON.stringify({ refresh_token }),
    }),
  firebaseSignIn: (id_token: string) =>
    apiFetch<{
      access_token: string;
      refresh_token: string;
      needs_role_selection?: boolean;
      user: { id: string; email: string; role: string; display_name?: string };
    }>("/auth/firebase", {
      method: "POST",
      body: JSON.stringify({
        id_token,
        timezone:
          typeof Intl !== "undefined"
            ? Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC"
            : "UTC",
      }),
    }),
  getConsumerDashboard: () => apiFetch<ConsumerDashboard>("/consumer/dashboard"),
  listConsumerProducts: (params: {
    search?: string;
    status?: string;
    sort_by?: string;
    page_size?: number;
  }) => {
    const qs = new URLSearchParams();
    qs.set("page_size", String(params.page_size ?? 100));
    qs.set("sort_by", params.sort_by ?? "expiry_date");
    qs.set("sort_dir", "asc");
    if (params.search) qs.set("search", params.search);
    if (params.status && params.status !== "all") qs.set("status", params.status);
    return apiFetch<PaginatedResponse<ConsumerProduct>>(`/consumer/products?${qs.toString()}`);
  },
  createConsumerProduct: (payload: {
    name: string;
    expiry_date: string;
    quantity: number;
    unit?: string;
    storage_location?: string;
    category_name?: string;
  }) =>
    apiFetch<ConsumerProduct>("/consumer/products", {
      method: "POST",
      body: JSON.stringify({ unit: "unit", ...payload }),
    }),
  updateConsumerProduct: (
    id: string,
    payload: {
      name?: string;
      expiry_date?: string;
      quantity?: number;
      storage_location?: string | null;
      outcome?: "consumed" | "expired_discarded";
    }
  ) =>
    apiFetch<ConsumerProduct>(`/consumer/products/${id}`, {
      method: "PUT",
      body: JSON.stringify(payload),
    }),
  deleteConsumerProduct: (id: string) =>
    apiFetch<{ message: string }>(`/consumer/products/${id}`, { method: "DELETE" }),
  getSellerDashboard: () => apiFetch<SellerDashboard>("/seller/dashboard"),
  listSellerInventory: (search?: string) => {
    const qs = new URLSearchParams({ page_size: "100" });
    if (search) qs.set("search", search);
    return apiFetch<PaginatedResponse<SellerInventoryItem>>(`/seller/inventory?${qs.toString()}`);
  },
  getNotifications: (unreadOnly = false) =>
    apiFetch<PaginatedResponse<NotificationItem>>(
      `/notifications?unread_only=${unreadOnly}&page_size=50`
    ),
  getUnreadNotificationCount: () =>
    apiFetch<{ unread_count: number }>("/notifications/unread-count"),
  markNotificationRead: (id: string) =>
    apiFetch<NotificationItem>(`/notifications/${id}/read`, { method: "PUT" }),
  markAllNotificationsRead: () =>
    apiFetch<{ message: string }>("/notifications/read-all", { method: "POST" }),
  getNotificationPreferences: () =>
    apiFetch<NotificationPreference>("/notifications/preferences"),
  updateNotificationPreferences: (payload: Partial<NotificationPreference>) =>
    apiFetch<NotificationPreference>("/notifications/preferences", {
      method: "PUT",
      body: JSON.stringify(payload),
    }),
  getAdminStats: () => apiFetch<AdminPlatformStats>("/admin/stats"),
  listAdminUsers: () => apiFetch<AdminUserItem[]>("/admin/users"),
  listAdminReports: () => apiFetch<ProductReportItem[]>("/admin/reports"),
};

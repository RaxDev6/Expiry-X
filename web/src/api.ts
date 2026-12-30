import type {
  ActiveSession,
  AdminPlatformStats,
  AdminUserItem,
  AuthStateResponse,
  BulkInventoryResponse,
  Category,
  ConsumerAnalytics,
  ConsumerDashboard,
  ConsumerPreference,
  ConsumerProduct,
  Deal,
  InventoryActivityItem,
  InventoryBatchItem,
  InventoryDetailItem,
  NearbyShop,
  NotificationItem,
  NotificationPreference,
  OrderItem,
  PaginatedResponse,
  PersonalizedDeals,
  ProductReportItem,
  RecognitionBarcodeResult,
  RecognitionResult,
  SellerAnalytics,
  SellerDashboard,
  SellerExpiryBuckets,
  SellerIntelligenceDashboard,
  SellerInventoryItem,
  SellerProfileSelf,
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
      auth_state?: string;
      active_profile_id?: string | null;
      profiles?: UserProfile[];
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
  selectRole: (role: "consumer" | "seller") =>
    apiFetch<{
      access_token: string;
      refresh_token: string;
      user: { id: string; email: string; role: string; display_name?: string };
    }>("/auth/role", {
      method: "POST",
      body: JSON.stringify({ role }),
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
    brand?: string;
    category_name?: string;
    purchase_date?: string;
    expiry_date: string;
    quantity: number;
    unit?: string;
    storage_location?: string;
    estimated_value?: string;
    barcode?: string;
    notes?: string;
  }) =>
    apiFetch<ConsumerProduct>("/consumer/products", {
      method: "POST",
      body: JSON.stringify({ unit: "unit", ...payload }),
    }),
  updateConsumerProduct: (
    id: string,
    payload: {
      name?: string;
      brand?: string | null;
      category_name?: string;
      purchase_date?: string | null;
      expiry_date?: string;
      quantity?: number;
      unit?: string;
      storage_location?: string | null;
      estimated_value?: string | null;
      barcode?: string | null;
      notes?: string | null;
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
  verifySeller: (sellerUserId: string, status: "approved" | "rejected") =>
    apiFetch<AdminUserItem>(`/admin/sellers/${sellerUserId}/verification`, {
      method: "PUT",
      body: JSON.stringify({ status }),
    }),
  updateUserStatus: (userId: string, status: "active" | "suspended") =>
    apiFetch<AdminUserItem>(`/admin/users/${userId}/status`, {
      method: "PUT",
      body: JSON.stringify({ status }),
    }),
  resolveReport: (reportId: string, removeDeal: boolean) =>
    apiFetch<ProductReportItem>(`/admin/reports/${reportId}`, {
      method: "PUT",
      body: JSON.stringify({ status: "resolved", remove_deal: removeDeal, admin_notes: "Reviewed by admin" }),
    }),
  register: (payload: {
    role: "consumer" | "seller";
    email: string;
    password: string;
    confirm_password: string;
    full_name?: string;
    phone?: string;
    business_name?: string;
    owner_name?: string;
    business_category?: string;
    business_address?: string;
  }) =>
    apiFetch<{
      access_token: string;
      refresh_token: string;
      dev_verification_otp?: string | null;
      dev_otp?: string | null;
      user: { id: string; email: string; role: string; display_name?: string };
    }>("/auth/register", { method: "POST", body: JSON.stringify(payload) }),
  verifyEmail: (email: string, otp: string) =>
    apiFetch<{ id: string; email: string; email_verified: boolean }>("/auth/verify-email", {
      method: "POST",
      body: JSON.stringify({ email, otp_code: otp }),
    }),
  forgotPassword: (email: string) =>
    apiFetch<{ message: string; dev_otp?: string | null }>("/auth/forgot-password", {
      method: "POST",
      body: JSON.stringify({ email }),
    }),
  resetPassword: (email: string, otp: string, new_password: string) =>
    apiFetch<{ message: string }>("/auth/reset-password", {
      method: "POST",
      body: JSON.stringify({ email, otp_code: otp, new_password }),
    }),
  recognizeImageOcr: async (file: File, retry = true): Promise<RecognitionResult> => {
    const token = getStoredToken();
    const form = new FormData();
    form.append("file", file);
    const res = await fetch(`${BASE_URL}/recognition/ocr`, {
      method: "POST",
      headers: token ? { Authorization: `Bearer ${token}` } : undefined,
      body: form,
    });
    if (res.status === 401 && retry) {
      const refreshed = await tryRefreshToken();
      if (refreshed) return api.recognizeImageOcr(file, false);
    }
    if (!res.ok) {
      const body = await res.json().catch(() => ({}));
      throw new Error(body?.error?.message || body?.detail || `OCR failed (${res.status})`);
    }
    return (await res.json()) as RecognitionResult;
  },
  recognitionBarcodeLookup: (barcode: string, mode: "consumer" | "seller") =>
    apiFetch<RecognitionBarcodeResult>("/recognition/barcode-lookup", {
      method: "POST",
      body: JSON.stringify({ barcode, mode }),
    }),
  getInventoryDetail: (id: string) => apiFetch<InventoryDetailItem>(`/seller/inventory/${id}`),
  createInventory: (payload: {
    name: string;
    brand?: string;
    category_name?: string;
    sku?: string;
    barcode?: string;
    unit?: string;
    initial_batch_number?: string;
    initial_expiry_date?: string;
    initial_manufacturing_date?: string;
    initial_quantity?: number;
    initial_purchase_price?: number;
    initial_selling_price?: number;
  }) =>
    apiFetch<InventoryDetailItem>("/seller/inventory", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  updateInventory: (
    id: string,
    payload: {
      name?: string;
      brand?: string | null;
      category_name?: string;
      sku?: string | null;
      barcode?: string | null;
      unit?: string;
      low_stock_threshold?: number;
    }
  ) =>
    apiFetch<InventoryDetailItem>(`/seller/inventory/${id}`, {
      method: "PUT",
      body: JSON.stringify(payload),
    }),
  deleteInventory: (id: string) =>
    apiFetch<{ message: string }>(`/seller/inventory/${id}`, { method: "DELETE" }),
  createBatch: (payload: {
    inventory_id: string;
    batch_number: string;
    manufacturing_date?: string;
    expiry_date: string;
    quantity: number;
    purchase_price: number;
    selling_price: number;
  }) =>
    apiFetch<InventoryBatchItem>("/seller/batches", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  applyBatchAction: (batchId: string, action: "sold" | "damaged" | "removed_expired" | "restock", quantity: number) =>
    apiFetch<InventoryBatchItem>(`/seller/batches/${batchId}/action`, {
      method: "POST",
      body: JSON.stringify({ action, quantity }),
    }),
  getSellerExpiryBuckets: () => apiFetch<SellerExpiryBuckets>("/seller/expiry"),
  importInventoryCsv: async (file: File, retry = true): Promise<BulkInventoryResponse> => {
    const token = getStoredToken();
    const form = new FormData();
    form.append("file", file);
    const res = await fetch(`${BASE_URL}/seller/inventory/import-csv`, {
      method: "POST",
      headers: token ? { Authorization: `Bearer ${token}` } : undefined,
      body: form,
    });
    if (res.status === 401 && retry) {
      const refreshed = await tryRefreshToken();
      if (refreshed) return api.importInventoryCsv(file, false);
    }
    if (!res.ok) {
      const body = await res.json().catch(() => ({}));
      throw new Error(body?.error?.message || body?.detail || `CSV import failed (${res.status})`);
    }
    return (await res.json()) as BulkInventoryResponse;
  },
  getCsvTemplateUrl: () => `${BASE_URL}/seller/inventory/csv-template`,
  downloadCsvTemplate: async (retry = true): Promise<void> => {
    const token = getStoredToken();
    const res = await fetch(`${BASE_URL}/seller/inventory/csv-template`, {
      headers: token ? { Authorization: `Bearer ${token}` } : undefined,
    });
    if (res.status === 401 && retry) {
      const refreshed = await tryRefreshToken();
      if (refreshed) return api.downloadCsvTemplate(false);
    }
    if (!res.ok) {
      const body = await res.json().catch(() => ({}));
      throw new Error(body?.error?.message || body?.detail || `Template download failed (${res.status})`);
    }
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "expiryx_inventory_template.csv";
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  },
  getSellerActivity: () =>
    apiFetch<PaginatedResponse<InventoryActivityItem>>("/seller/activity?page_size=50"),
  getSellerProfile: () => apiFetch<SellerProfileSelf>("/seller/profile"),
  updateSellerProfile: (payload: {
    business_name?: string;
    owner_name?: string;
    phone?: string;
    business_category?: string;
    business_address?: string;
  }) =>
    apiFetch<SellerProfileSelf>("/seller/profile", {
      method: "PUT",
      body: JSON.stringify(payload),
    }),
  deleteSellerDeal: (dealId: string) =>
    apiFetch<{ message: string }>(`/seller/deals/${dealId}`, { method: "DELETE" }),
  cleanupExpiredDeals: () =>
    apiFetch<{ removed_count: number; message: string }>("/seller/deals/cleanup-expired", {
      method: "POST",
    }),
  getConsumerOrders: () => apiFetch<OrderItem[]>("/orders/consumer"),
  getSellerOrders: () => apiFetch<OrderItem[]>("/orders/seller"),
  updateOrderStatus: (orderId: string, status: string) =>
    apiFetch<OrderItem>(`/orders/${orderId}/status`, {
      method: "PUT",
      body: JSON.stringify({ status }),
    }),
};

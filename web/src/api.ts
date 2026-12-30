import type {
  AuthTokenResponse,
  BarcodeLookup,
  Category,
  ConsumerAnalytics,
  ConsumerCalendar,
  ConsumerDashboard,
  ConsumerProduct,
  Deal,
  NotificationItem,
  NotificationPreferences,
  Order,
  Paginated,
  User
} from "./types";

const API_BASE =
  (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/$/, "") ||
  "http://localhost:8000/api/v1";

const ACCESS_KEY = "expiryx_access_token";
const REFRESH_KEY = "expiryx_refresh_token";

export function getAccessToken(): string | null {
  return localStorage.getItem(ACCESS_KEY);
}

export function setTokens(access: string, refresh: string): void {
  localStorage.setItem(ACCESS_KEY, access);
  localStorage.setItem(REFRESH_KEY, refresh);
}

export function clearTokens(): void {
  localStorage.removeItem(ACCESS_KEY);
  localStorage.removeItem(REFRESH_KEY);
}

async function request<T>(path: string, options: RequestInit = {}, retry = true): Promise<T> {
  const token = getAccessToken();
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    ...(options.headers as Record<string, string> | undefined)
  };
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }

  const res = await fetch(`${API_BASE}${path}`, { ...options, headers });

  if (res.status === 401 && retry) {
    const refreshToken = localStorage.getItem(REFRESH_KEY);
    if (refreshToken) {
      const refreshRes = await fetch(`${API_BASE}/auth/refresh`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ refresh_token: refreshToken })
      });
      if (refreshRes.ok) {
        const data = (await refreshRes.json()) as AuthTokenResponse;
        setTokens(data.access_token, data.refresh_token);
        return request<T>(path, options, false);
      }
      clearTokens();
    }
  }

  if (!res.ok) {
    let message = `Request failed (${res.status})`;
    try {
      const body = await res.json();
      message = body?.error?.message || body?.detail || message;
    } catch {
      // ignore json parse error
    }
    throw new Error(message);
  }

  return (await res.json()) as T;
}

export const api = {
  // Auth
  login: (email: string, password: string) =>
    request<AuthTokenResponse>("/auth/login", {
      method: "POST",
      body: JSON.stringify({ email, password })
    }),
  registerConsumer: (payload: {
    full_name: string;
    email: string;
    phone?: string;
    password: string;
    confirm_password: string;
  }) =>
    request<AuthTokenResponse>("/auth/register", {
      method: "POST",
      body: JSON.stringify({
        role: "consumer",
        ...payload,
        timezone: Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC"
      })
    }),
  selectRole: (role: "consumer" | "seller") =>
    request<AuthTokenResponse>("/auth/role", {
      method: "POST",
      body: JSON.stringify({ role })
    }),
  me: () => request<User>("/auth/me"),
  updateProfile: (payload: { full_name?: string; phone?: string | null; timezone?: string }) =>
    request<User>("/auth/profile", {
      method: "PUT",
      body: JSON.stringify(payload)
    }),
  logout: () =>
    request<{ message: string }>("/auth/logout", {
      method: "POST",
      body: JSON.stringify({ refresh_token: localStorage.getItem(REFRESH_KEY) })
    }),

  // Consumer
  getCategories: () => request<Category[]>("/products/categories"),
  getDashboard: () => request<ConsumerDashboard>("/consumer/dashboard"),
  getProducts: (params: { search?: string; category_id?: string; status?: string } = {}) => {
    const qs = new URLSearchParams({ page_size: "100" });
    if (params.search) qs.set("search", params.search);
    if (params.category_id) qs.set("category_id", params.category_id);
    if (params.status) qs.set("status", params.status);
    return request<Paginated<ConsumerProduct>>(`/consumer/products?${qs.toString()}`);
  },
  createProduct: (payload: Record<string, unknown>) =>
    request<ConsumerProduct>("/consumer/products", {
      method: "POST",
      body: JSON.stringify(payload)
    }),
  updateProduct: (id: string, payload: Record<string, unknown>) =>
    request<ConsumerProduct>(`/consumer/products/${id}`, {
      method: "PUT",
      body: JSON.stringify(payload)
    }),
  deleteProduct: (id: string) =>
    request<{ message: string }>(`/consumer/products/${id}`, { method: "DELETE" }),
  lookupBarcode: (barcode: string) =>
    request<BarcodeLookup>(`/consumer/barcode/${encodeURIComponent(barcode)}`),
  getCalendar: (year: number, month: number) =>
    request<ConsumerCalendar>(`/consumer/calendar?year=${year}&month=${month}`),
  getAnalytics: () => request<ConsumerAnalytics>("/consumer/analytics"),

  // Deals & Favorites
  discoverDeals: (search?: string, sortBy = "discount") => {
    const qs = new URLSearchParams({ sort_by: sortBy, page_size: "50" });
    if (search) qs.set("search", search);
    return request<Paginated<Deal>>(`/deals?${qs.toString()}`);
  },
  getFavorites: () => request<Deal[]>("/consumer/favorites"),
  toggleFavorite: (dealId: string) =>
    request<{ deal_id: string; is_favorite: boolean }>(`/consumer/favorites/${dealId}`, {
      method: "POST"
    }),
  createOrder: (dealId: string, quantity: string) =>
    request<Order>("/orders", {
      method: "POST",
      body: JSON.stringify({ deal_id: dealId, quantity, fulfillment_type: "pickup" })
    }),
  getOrders: () => request<Order[]>("/orders/consumer"),

  // Notifications
  getNotifications: () => request<Paginated<NotificationItem>>("/notifications?page_size=50"),
  markRead: (id: string) =>
    request<NotificationItem>(`/notifications/${id}/read`, { method: "PUT" }),
  markAllRead: () =>
    request<{ message: string }>("/notifications/read-all", { method: "POST" }),
  getPreferences: () => request<NotificationPreferences>("/notifications/preferences"),
  updatePreferences: (prefs: NotificationPreferences) =>
    request<NotificationPreferences>("/notifications/preferences", {
      method: "PUT",
      body: JSON.stringify(prefs)
    })
};

export function createSyncSocket(onEvent: (event: string) => void): WebSocket | null {
  const token = getAccessToken();
  if (!token) return null;
  const wsBase = API_BASE.replace(/^https:\/\//, "wss://").replace(/^http:\/\//, "ws://");
  const ws = new WebSocket(`${wsBase}/ws/consumer?token=${encodeURIComponent(token)}`);
  ws.onmessage = (msg) => {
    try {
      const data = JSON.parse(msg.data) as { event?: string };
      if (data.event && data.event !== "pong") {
        onEvent(data.event);
      }
    } catch {
      // ignore malformed messages
    }
  };
  return ws;
}

export interface Category {
  id: string;
  name: string;
  slug: string;
}

export interface User {
  id: string;
  email: string;
  phone?: string | null;
  role: "consumer" | "seller" | "admin";
  status: string;
  email_verified: boolean;
  auth_provider: string;
  role_selected: boolean;
  is_setup_complete: boolean;
  display_name?: string | null;
  avatar_url?: string | null;
  timezone: string;
  consumer_profile?: {
    full_name: string;
    avatar_url?: string | null;
    default_currency: string;
  } | null;
}

export interface AuthTokenResponse {
  access_token: string;
  refresh_token: string;
  token_type: string;
  expires_in: number;
  user: User;
  needs_role_selection: boolean;
}

export interface ConsumerProduct {
  id: string;
  name: string;
  brand?: string | null;
  category_id?: string | null;
  category?: Category | null;
  purchase_date?: string | null;
  expiry_date: string;
  quantity: string;
  unit: string;
  storage_location?: string | null;
  estimated_value?: string | null;
  barcode?: string | null;
  notes?: string | null;
  outcome: "active" | "consumed" | "expired_discarded";
  days_until_expiry: number;
  expiry_status: "fresh" | "expiring_soon" | "expiring_today" | "expired";
}

export interface ConsumerDashboard {
  greeting_name: string;
  total_tracked: number;
  expiring_soon: number;
  expiring_today: number;
  expired: number;
  consumed_count: number;
  recently_added: ConsumerProduct[];
  upcoming_reminders: Array<{
    product_id: string;
    product_name: string;
    expiry_date: string;
    days_until_expiry: number;
    expiry_status: "fresh" | "expiring_soon" | "expiring_today" | "expired";
    category_name?: string | null;
  }>;
}

export interface CalendarDayEntry {
  date: string;
  total: number;
  expired_count: number;
  expiring_today_count: number;
  expiring_soon_count: number;
  fresh_count: number;
  products: ConsumerProduct[];
}

export interface ConsumerCalendar {
  year: number;
  month: number;
  days: CalendarDayEntry[];
}

export interface ConsumerAnalytics {
  total_tracked: number;
  consumed_before_expiry: number;
  expired_count: number;
  estimated_wastage: string;
  monthly_trends: Array<{
    month: string;
    expiring_count: number;
    consumed_count: number;
    expired_count: number;
  }>;
  category_distribution: Array<{
    category: string;
    count: number;
    estimated_value: string;
  }>;
}

export interface Deal {
  id: string;
  title: string;
  description?: string | null;
  original_price: string;
  discounted_price: string;
  discount_percentage: string;
  available_quantity: string;
  expiry_date: string;
  days_until_expiry: number;
  fulfillment_type: string;
  status: string;
  seller_name: string;
  seller_address: string;
  seller_verified: boolean;
  distance_km?: number | null;
  is_favorite: boolean;
}

export interface Order {
  id: string;
  item_name: string;
  seller_name?: string | null;
  quantity: string;
  total_price: string;
  status: string;
}

export interface NotificationItem {
  id: string;
  title: string;
  body: string;
  is_read: boolean;
  created_at: string;
}

export interface NotificationPreferences {
  push_enabled: boolean;
  email_enabled: boolean;
  reminder_days: number[];
}

export interface BarcodeLookup {
  found: boolean;
  barcode: string;
  name?: string | null;
  brand?: string | null;
  category_name?: string | null;
  default_unit?: string | null;
}

export interface Paginated<T> {
  items: T[];
  total: number;
  page: number;
  page_size: number;
  total_pages: number;
}

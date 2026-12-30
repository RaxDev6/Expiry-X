export type UserRole = "consumer" | "seller" | "admin";

export interface ConsumerProfile {
  full_name: string;
  avatar_url?: string | null;
  default_currency: string;
}

export interface SellerProfile {
  id: string;
  business_name: string;
  owner_name: string;
  business_category: string;
  business_address: string;
  verification_status: string;
}

export interface UserResponse {
  id: string;
  firebase_uid?: string | null;
  auth_provider?: string;
  email: string;
  role: UserRole;
  status: string;
  email_verified: boolean;
  timezone: string;
  consumer_profile?: ConsumerProfile | null;
  seller_profile?: SellerProfile | null;
}

export interface AuthTokenResponse {
  access_token: string;
  refresh_token: string;
  token_type: string;
  expires_in: number;
  user: UserResponse;
  needs_role_selection?: boolean;
}

export interface ConsumerProduct {
  id: string;
  name: string;
  brand?: string | null;
  category?: { id: string; name: string } | null;
  image_url?: string | null;
  expiry_date: string;
  quantity: number;
  unit: string;
  storage_location?: string | null;
  days_until_expiry: number;
  expiry_status: "fresh" | "expiring_soon" | "expiring_today" | "expired";
  outcome: string;
}

export interface DealItem {
  id: string;
  title: string;
  seller_name: string;
  category_name?: string | null;
  image_url?: string | null;
  original_price: number;
  discount_percentage: number;
  discounted_price: number;
  available_quantity: number;
  expiry_date: string;
  days_until_expiry: number;
  status: string;
  seller_verified: boolean;
}

export interface NotificationItem {
  id: string;
  type: string;
  title: string;
  body: string;
  is_read: boolean;
  created_at: string;
}

export interface SyncEvent {
  event_id: string;
  event_type: string;
  entity_type: string;
  entity_id?: string | null;
  timestamp: string;
  payload: Record<string, unknown>;
}

export interface UpcomingReminderItem {
  product_id: string;
  product_name: string;
  expiry_date: string;
  days_until_expiry: number;
  expiry_status: ConsumerProduct["expiry_status"];
  category_name?: string | null;
}

export interface ConsumerDashboardResponse {
  greeting_name?: string;
  total_active_products: number;
  expiring_soon_count: number;
  expiring_today_count: number;
  expired_count: number;
  consumed_count: number;
  upcoming_reminders?: UpcomingReminderItem[];
}

export interface NotificationPreference {
  push_enabled: boolean;
  reminder_days: number[];
  daily_digest_enabled: boolean;
  deal_updates_enabled: boolean;
}

export interface PaginatedResponse<T> {
  items: T[];
  total: number;
  page: number;
  page_size: number;
  total_pages: number;
}

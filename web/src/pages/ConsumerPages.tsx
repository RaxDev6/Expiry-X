import { useCallback, useEffect, useState } from "react";
import { api } from "../api";
import { BarcodeModal } from "../components/BarcodeModal";
import type {
  Category,
  ConsumerAnalytics,
  ConsumerCalendar,
  ConsumerDashboard,
  ConsumerProduct,
  Deal,
  NotificationItem,
  NotificationPreferences,
  Order,
  User
} from "../types";

function StatusBadge({ status }: { status: string }) {
  const label = status.replace(/_/g, " ").replace(/\b\w/g, (m) => m.toUpperCase());
  return <span className={`badge badge-${status}`}>{label}</span>;
}

function formatDays(days: number): string {
  if (days < 0) return `${Math.abs(days)}d overdue`;
  if (days === 0) return "Expires today";
  if (days === 1) return "1 day left";
  return `${days} days left`;
}

export function DashboardPage({
  syncTick,
  onOpenProduct,
  onAddProduct,
  onNavigate
}: {
  syncTick: number;
  onOpenProduct: (p: ConsumerProduct) => void;
  onAddProduct: () => void;
  onNavigate: (tab: string) => void;
}) {
  const [data, setData] = useState<ConsumerDashboard | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.getDashboard().then(setData).catch((e) => setError(e.message));
  }, [syncTick]);

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="page-title">{data ? `Hello, ${data.greeting_name}` : "Dashboard"}</h1>
          <p className="page-subtitle">Stay ahead of expiry dates across your household.</p>
        </div>
        <div className="row">
          <button className="btn btn-secondary" onClick={() => onNavigate("calendar")}>
            Calendar
          </button>
          <button className="btn btn-primary" onClick={onAddProduct}>
            + Add product
          </button>
        </div>
      </div>

      {error && <div className="error-text">{error}</div>}
      {data && (
        <>
          <div className="grid-3">
            <div className="card">
              <div className="metric-label">Tracked</div>
              <div className="metric-value">{data.total_tracked}</div>
            </div>
            <div className="card">
              <div className="metric-label">Expiring soon</div>
              <div className="metric-value" style={{ color: "var(--primary)" }}>
                {data.expiring_soon}
              </div>
            </div>
            <div className="card">
              <div className="metric-label">Expired</div>
              <div
                className="metric-value"
                style={{ color: data.expired > 0 ? "var(--error)" : undefined }}
              >
                {data.expired}
              </div>
            </div>
          </div>

          {data.upcoming_reminders.length > 0 && (
            <div className="stack">
              <h2 style={{ margin: "12px 0 0", fontSize: 17 }}>Upcoming reminders</h2>
              <div className="grid-2">
                {data.upcoming_reminders.map((rem) => (
                  <div className="card" key={rem.product_id}>
                    <div className="row between">
                      <strong>{rem.product_name}</strong>
                      <StatusBadge status={rem.expiry_status} />
                    </div>
                    <div className="muted" style={{ marginTop: 6 }}>
                      {rem.expiry_date} · {formatDays(rem.days_until_expiry)}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}

          <div className="stack">
            <h2 style={{ margin: "12px 0 0", fontSize: 17 }}>Recently added</h2>
            {data.recently_added.length === 0 ? (
              <div className="card muted">No products tracked yet. Add your first item to get started.</div>
            ) : (
              data.recently_added.map((p) => (
                <div
                  key={p.id}
                  className="card card-clickable row between"
                  onClick={() => onOpenProduct(p)}
                >
                  <div>
                    <strong>{p.name}</strong>
                    <div className="muted">
                      {[p.category?.name, `${p.quantity} ${p.unit}`, p.storage_location]
                        .filter(Boolean)
                        .join(" · ")}
                    </div>
                  </div>
                  <div className="row">
                    <span className="muted">{p.expiry_date}</span>
                    <StatusBadge status={p.expiry_status} />
                  </div>
                </div>
              ))
            )}
          </div>
        </>
      )}
    </div>
  );
}

export function ProductsPage({
  syncTick,
  initialProduct,
  startCreating,
  onClearInitial
}: {
  syncTick: number;
  initialProduct: ConsumerProduct | null;
  startCreating: boolean;
  onClearInitial: () => void;
}) {
  const [products, setProducts] = useState<ConsumerProduct[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [search, setSearch] = useState("");
  const [categoryId, setCategoryId] = useState<string>("");
  const [grid, setGrid] = useState(false);
  const [editing, setEditing] = useState<ConsumerProduct | null>(initialProduct);
  const [creating, setCreating] = useState(startCreating);
  const [scannerOpen, setScannerOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (initialProduct) setEditing(initialProduct);
    if (startCreating) setCreating(true);
  }, [initialProduct, startCreating]);

  const load = useCallback(async () => {
    try {
      const [cats, res] = await Promise.all([
        api.getCategories(),
        api.getProducts({
          search: search.trim() || undefined,
          category_id: categoryId || undefined
        })
      ]);
      setCategories(cats);
      setProducts(res.items);
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Failed to load products");
    }
  }, [search, categoryId]);

  useEffect(() => {
    void load();
  }, [load, syncTick]);

  if (creating || editing) {
    return (
      <ProductForm
        product={editing}
        onCancel={() => {
          setCreating(false);
          setEditing(null);
          onClearInitial();
        }}
        onSaved={() => {
          setCreating(false);
          setEditing(null);
          onClearInitial();
          void load();
        }}
      />
    );
  }

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="page-title">My Products</h1>
          <p className="page-subtitle">Track expiry dates, quantities, and storage locations.</p>
        </div>
        <div className="row">
          <button className="btn btn-secondary" onClick={() => setGrid(!grid)}>
            {grid ? "List view" : "Grid view"}
          </button>
          <button className="btn btn-secondary" onClick={() => setScannerOpen(true)}>
            Scan barcode
          </button>
          <button className="btn btn-primary" onClick={() => setCreating(true)}>
            + Add product
          </button>
        </div>
      </div>

      <input
        className="input"
        placeholder="Search products, brand, barcode, or storage..."
        value={search}
        onChange={(e) => setSearch(e.target.value)}
      />

      <div className="row">
        <button className={`chip ${categoryId === "" ? "active" : ""}`} onClick={() => setCategoryId("")}>
          All
        </button>
        {categories.map((c) => (
          <button
            key={c.id}
            className={`chip ${categoryId === c.id ? "active" : ""}`}
            onClick={() => setCategoryId(c.id)}
          >
            {c.name}
          </button>
        ))}
      </div>

      {error && <div className="error-text">{error}</div>}
      {products.length === 0 ? (
        <div className="card muted">No products found. Add an item or scan a barcode.</div>
      ) : (
        <div className={grid ? "grid-3" : "stack"}>
          {products.map((p) => (
            <div key={p.id} className="card card-clickable stack" onClick={() => setEditing(p)}>
              <div className="row between">
                <strong>{p.name}</strong>
                <StatusBadge status={p.expiry_status} />
              </div>
              <div className="muted">
                {[p.category?.name, `${p.quantity} ${p.unit}`, p.storage_location]
                  .filter(Boolean)
                  .join(" · ")}
              </div>
              <div className="muted">
                Expires {p.expiry_date} ({formatDays(p.days_until_expiry)})
              </div>
            </div>
          ))}
        </div>
      )}

      {scannerOpen && (
        <BarcodeModal
          onClose={() => setScannerOpen(false)}
          onDetected={async (code) => {
            setScannerOpen(false);
            const lookup = await api.lookupBarcode(code);
            setEditing(null);
            setCreating(true);
            sessionStorage.setItem(
              "expiryx_prefill_barcode",
              JSON.stringify(lookup.found ? lookup : { barcode: code })
            );
          }}
        />
      )}
    </div>
  );
}

function ProductForm({
  product,
  onCancel,
  onSaved
}: {
  product: ConsumerProduct | null;
  onCancel: () => void;
  onSaved: () => void;
}) {
  const prefillRaw = !product ? sessionStorage.getItem("expiryx_prefill_barcode") : null;
  const prefill = prefillRaw ? (JSON.parse(prefillRaw) as Record<string, string>) : null;
  if (prefillRaw) sessionStorage.removeItem("expiryx_prefill_barcode");

  const [name, setName] = useState(product?.name ?? prefill?.name ?? "");
  const [brand, setBrand] = useState(product?.brand ?? prefill?.brand ?? "");
  const [categoryName, setCategoryName] = useState(
    product?.category?.name ?? prefill?.category_name ?? "Food"
  );
  const [expiryDate, setExpiryDate] = useState(
    product?.expiry_date ?? new Date().toISOString().slice(0, 10)
  );
  const [purchaseDate, setPurchaseDate] = useState(product?.purchase_date ?? "");
  const [quantity, setQuantity] = useState(product?.quantity ?? "1");
  const [unit, setUnit] = useState(product?.unit ?? prefill?.default_unit ?? "unit");
  const [storageLocation, setStorageLocation] = useState(product?.storage_location ?? "");
  const [estimatedValue, setEstimatedValue] = useState(product?.estimated_value ?? "");
  const [barcode, setBarcode] = useState(product?.barcode ?? prefill?.barcode ?? "");
  const [notes, setNotes] = useState(product?.notes ?? "");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setError(null);
    const payload = {
      name: name.trim(),
      brand: brand.trim() || null,
      category_name: categoryName,
      expiry_date: expiryDate,
      purchase_date: purchaseDate || null,
      quantity,
      unit: unit.trim() || "unit",
      storage_location: storageLocation.trim() || null,
      estimated_value: estimatedValue || null,
      barcode: barcode.trim() || null,
      notes: notes.trim() || null
    };
    try {
      if (product) await api.updateProduct(product.id, payload);
      else await api.createProduct(payload);
      onSaved();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to save product");
    } finally {
      setSaving(false);
    }
  };

  const setOutcome = async (outcome: "consumed" | "expired_discarded") => {
    if (!product) return;
    setSaving(true);
    try {
      await api.updateProduct(product.id, { outcome });
      onSaved();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to update status");
    } finally {
      setSaving(false);
    }
  };

  const remove = async () => {
    if (!product || !confirm("Delete this product?")) return;
    await api.deleteProduct(product.id);
    onSaved();
  };

  return (
    <div className="stack" style={{ maxWidth: 640 }}>
      <div className="page-header">
        <h1 className="page-title">{product ? "Edit Product" : "Add Product"}</h1>
        <button className="btn btn-secondary" onClick={onCancel}>
          Back
        </button>
      </div>
      <form className="card stack" onSubmit={submit}>
        <div className="grid-2">
          <div>
            <label className="label">Product name *</label>
            <input className="input" value={name} onChange={(e) => setName(e.target.value)} required />
          </div>
          <div>
            <label className="label">Brand</label>
            <input className="input" value={brand} onChange={(e) => setBrand(e.target.value)} />
          </div>
        </div>
        <div className="grid-2">
          <div>
            <label className="label">Category</label>
            <select
              className="select"
              value={categoryName}
              onChange={(e) => setCategoryName(e.target.value)}
            >
              {["Food", "Beverages", "Medicines", "Cosmetics", "Personal care", "Household", "Other"].map(
                (c) => (
                  <option key={c} value={c}>
                    {c}
                  </option>
                )
              )}
            </select>
          </div>
          <div>
            <label className="label">Expiry date *</label>
            <input
              className="input"
              type="date"
              value={expiryDate}
              onChange={(e) => setExpiryDate(e.target.value)}
              required
            />
          </div>
        </div>
        <div className="grid-3">
          <div>
            <label className="label">Quantity</label>
            <input
              className="input"
              type="number"
              step="0.01"
              min="0.01"
              value={quantity}
              onChange={(e) => setQuantity(e.target.value)}
            />
          </div>
          <div>
            <label className="label">Unit</label>
            <input className="input" value={unit} onChange={(e) => setUnit(e.target.value)} />
          </div>
          <div>
            <label className="label">Est. value</label>
            <input
              className="input"
              type="number"
              step="0.01"
              min="0"
              value={estimatedValue}
              onChange={(e) => setEstimatedValue(e.target.value)}
            />
          </div>
        </div>
        <div className="grid-2">
          <div>
            <label className="label">Storage location</label>
            <input
              className="input"
              placeholder="Fridge, Pantry..."
              value={storageLocation}
              onChange={(e) => setStorageLocation(e.target.value)}
            />
          </div>
          <div>
            <label className="label">Purchase date</label>
            <input
              className="input"
              type="date"
              value={purchaseDate}
              onChange={(e) => setPurchaseDate(e.target.value)}
            />
          </div>
        </div>
        <div>
          <label className="label">Barcode</label>
          <input className="input" value={barcode} onChange={(e) => setBarcode(e.target.value)} />
        </div>
        <div>
          <label className="label">Notes</label>
          <textarea
            className="textarea"
            rows={3}
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
          />
        </div>
        {error && <div className="error-text">{error}</div>}
        <div className="row between">
          <button className="btn btn-primary" type="submit" disabled={saving}>
            {saving ? "Saving..." : "Save product"}
          </button>
          {product && (
            <button className="btn btn-danger" type="button" onClick={remove}>
              Delete
            </button>
          )}
        </div>
      </form>
      {product && product.outcome === "active" && (
        <div className="row">
          <button className="btn btn-secondary" onClick={() => setOutcome("consumed")}>
            Mark as consumed
          </button>
          <button className="btn btn-secondary" onClick={() => setOutcome("expired_discarded")}>
            Mark as expired / discarded
          </button>
        </div>
      )}
    </div>
  );
}

export function CalendarPage({
  syncTick,
  onOpenProduct
}: {
  syncTick: number;
  onOpenProduct: (p: ConsumerProduct) => void;
}) {
  const now = new Date();
  const [year, setYear] = useState(now.getFullYear());
  const [month, setMonth] = useState(now.getMonth() + 1);
  const [calendar, setCalendar] = useState<ConsumerCalendar | null>(null);
  const [selectedDate, setSelectedDate] = useState(now.toISOString().slice(0, 10));

  useEffect(() => {
    api.getCalendar(year, month).then(setCalendar).catch(() => {});
  }, [year, month, syncTick]);

  const byDate = new Map((calendar?.days ?? []).map((d) => [d.date, d]));
  const firstWeekday = new Date(year, month - 1, 1).getDay();
  const daysInMonth = new Date(year, month, 0).getDate();
  const todayIso = new Date().toISOString().slice(0, 10);
  const selectedEntry = byDate.get(selectedDate);
  const monthLabel = new Date(year, month - 1, 1).toLocaleString(undefined, {
    month: "long",
    year: "numeric"
  });

  const shift = (delta: number) => {
    const next = new Date(year, month - 1 + delta, 1);
    setYear(next.getFullYear());
    setMonth(next.getMonth() + 1);
  };

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="page-title">Expiry Calendar</h1>
          <p className="page-subtitle">See upcoming and overdue items by date.</p>
        </div>
        <div className="row">
          <button className="btn btn-secondary" onClick={() => shift(-1)}>
            Prev
          </button>
          <strong style={{ minWidth: 140, textAlign: "center" }}>{monthLabel}</strong>
          <button className="btn btn-secondary" onClick={() => shift(1)}>
            Next
          </button>
        </div>
      </div>

      <div className="card">
        <div className="calendar-grid" style={{ marginBottom: 8 }}>
          {["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"].map((d) => (
            <div key={d} className="muted" style={{ textAlign: "center", fontWeight: 600 }}>
              {d}
            </div>
          ))}
        </div>
        <div className="calendar-grid">
          {Array.from({ length: firstWeekday }).map((_, i) => (
            <div key={`empty-${i}`} />
          ))}
          {Array.from({ length: daysInMonth }).map((_, i) => {
            const day = i + 1;
            const iso = `${year}-${String(month).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
            const entry = byDate.get(iso);
            const dotColor = !entry
              ? "transparent"
              : entry.expired_count > 0
                ? "var(--expired-fg)"
                : entry.expiring_today_count > 0
                  ? "var(--today-fg)"
                  : entry.expiring_soon_count > 0
                    ? "var(--soon-fg)"
                    : "var(--fresh-fg)";
            return (
              <button
                key={iso}
                type="button"
                className={`cal-cell ${iso === todayIso ? "today" : ""} ${iso === selectedDate ? "selected" : ""}`}
                onClick={() => setSelectedDate(iso)}
              >
                <span>{day}</span>
                <span
                  className="cal-dot"
                  style={{ background: iso === selectedDate && entry ? "var(--on-primary)" : dotColor }}
                />
              </button>
            );
          })}
        </div>
      </div>

      <h2 style={{ margin: "8px 0 0", fontSize: 17 }}>Expiring on {selectedDate}</h2>
      {!selectedEntry || selectedEntry.products.length === 0 ? (
        <div className="card muted">No products expiring on this date.</div>
      ) : (
        selectedEntry.products.map((p) => (
          <div
            key={p.id}
            className="card card-clickable row between"
            onClick={() => onOpenProduct(p)}
          >
            <div>
              <strong>{p.name}</strong>
              <div className="muted">
                {p.quantity} {p.unit} · {formatDays(p.days_until_expiry)}
              </div>
            </div>
            <StatusBadge status={p.expiry_status} />
          </div>
        ))
      )}
    </div>
  );
}

export function DiscoverPage({ syncTick }: { syncTick: number }) {
  const [tab, setTab] = useState<"discover" | "favorites" | "orders">("discover");
  const [deals, setDeals] = useState<Deal[]>([]);
  const [favorites, setFavorites] = useState<Deal[]>([]);
  const [orders, setOrders] = useState<Order[]>([]);
  const [search, setSearch] = useState("");
  const [sortBy, setSortBy] = useState("discount");
  const [message, setMessage] = useState<string | null>(null);

  const load = useCallback(async () => {
    if (tab === "discover") {
      const res = await api.discoverDeals(search.trim() || undefined, sortBy);
      setDeals(res.items);
    } else if (tab === "favorites") {
      setFavorites(await api.getFavorites());
    } else {
      setOrders(await api.getOrders());
    }
  }, [tab, search, sortBy]);

  useEffect(() => {
    void load();
  }, [load, syncTick]);

  const toggleFav = async (dealId: string) => {
    await api.toggleFavorite(dealId);
    void load();
  };

  const reserve = async (dealId: string) => {
    try {
      const order = await api.createOrder(dealId, "1");
      setMessage(`Reserved #${order.id.slice(0, 8)} for pickup.`);
      void load();
    } catch (e) {
      setMessage(e instanceof Error ? e.message : "Could not reserve deal.");
    }
  };

  const renderDeal = (deal: Deal) => (
    <div key={deal.id} className="card stack">
      <div className="row between">
        <span className="badge badge-fresh">{Math.round(Number(deal.discount_percentage))}% OFF</span>
        <button className="chip" onClick={() => toggleFav(deal.id)}>
          {deal.is_favorite ? "Saved" : "Save"}
        </button>
      </div>
      <div>
        <strong>{deal.title}</strong>
        <div className="muted">
          {deal.seller_name}
          {deal.seller_verified ? " · Verified" : ""} · {deal.seller_address}
        </div>
      </div>
      <div className="row between">
        <div className="row">
          <strong style={{ color: "var(--primary)", fontSize: 18 }}>${deal.discounted_price}</strong>
          <span className="muted" style={{ textDecoration: "line-through" }}>
            ${deal.original_price}
          </span>
        </div>
        <button className="btn btn-primary" style={{ height: 36 }} onClick={() => reserve(deal.id)}>
          Reserve
        </button>
      </div>
      <div className="muted">
        {deal.available_quantity} left · Expires {deal.expiry_date} ({formatDays(deal.days_until_expiry)})
      </div>
    </div>
  );

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="page-title">Near-expiry deals</h1>
          <p className="page-subtitle">Discover discounted products from verified sellers.</p>
        </div>
      </div>

      <div className="row">
        {(
          [
            ["discover", "Discover"],
            ["favorites", "Saved deals"],
            ["orders", "Reservations"]
          ] as const
        ).map(([key, label]) => (
          <button
            key={key}
            className={`chip ${tab === key ? "active" : ""}`}
            onClick={() => setTab(key)}
          >
            {label}
          </button>
        ))}
      </div>

      {message && <div className="muted" style={{ color: "var(--primary)" }}>{message}</div>}

      {tab === "discover" && (
        <>
          <div className="row">
            <input
              className="input"
              style={{ flex: 1 }}
              placeholder="Search near-expiry deals..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
            <select
              className="select"
              style={{ width: 170 }}
              value={sortBy}
              onChange={(e) => setSortBy(e.target.value)}
            >
              <option value="discount">Best discount</option>
              <option value="price_asc">Lowest price</option>
              <option value="expiry">Expiring soon</option>
            </select>
          </div>
          {deals.length === 0 ? (
            <div className="card muted">No active deals right now.</div>
          ) : (
            <div className="grid-2">{deals.map(renderDeal)}</div>
          )}
        </>
      )}

      {tab === "favorites" &&
        (favorites.length === 0 ? (
          <div className="card muted">No saved deals yet.</div>
        ) : (
          <div className="grid-2">{favorites.map(renderDeal)}</div>
        ))}

      {tab === "orders" &&
        (orders.length === 0 ? (
          <div className="card muted">No reservations yet.</div>
        ) : (
          orders.map((o) => (
            <div key={o.id} className="card row between">
              <div>
                <strong>{o.item_name}</strong>
                <div className="muted">
                  {o.seller_name || "Store"} · Qty {o.quantity}
                </div>
              </div>
              <div className="row">
                <strong>${o.total_price}</strong>
                <span className="chip">{o.status.replace(/_/g, " ")}</span>
              </div>
            </div>
          ))
        ))}
    </div>
  );
}

export function NotificationsPage({ syncTick }: { syncTick: number }) {
  const [items, setItems] = useState<NotificationItem[]>([]);

  const load = useCallback(async () => {
    const res = await api.getNotifications();
    setItems(res.items);
  }, []);

  useEffect(() => {
    void load();
  }, [load, syncTick]);

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="page-title">Notifications</h1>
          <p className="page-subtitle">Expiry reminders and order updates.</p>
        </div>
        {items.some((n) => !n.is_read) && (
          <button
            className="btn btn-secondary"
            onClick={async () => {
              await api.markAllRead();
              void load();
            }}
          >
            Mark all read
          </button>
        )}
      </div>

      {items.length === 0 ? (
        <div className="card muted">All caught up — no notifications right now.</div>
      ) : (
        items.map((n) => (
          <div
            key={n.id}
            className="card card-clickable stack"
            style={{
              background: n.is_read
                ? "var(--surface)"
                : "color-mix(in srgb, var(--primary-container) 35%, var(--surface))"
            }}
            onClick={async () => {
              if (!n.is_read) {
                await api.markRead(n.id);
                void load();
              }
            }}
          >
            <strong>{n.title}</strong>
            <div className="muted">{n.body}</div>
          </div>
        ))
      )}
    </div>
  );
}

export function AnalyticsPage({ syncTick }: { syncTick: number }) {
  const [data, setData] = useState<ConsumerAnalytics | null>(null);

  useEffect(() => {
    api.getAnalytics().then(setData).catch(() => {});
  }, [syncTick]);

  if (!data) return <div className="muted">Loading analytics...</div>;

  const maxCat = Math.max(1, ...data.category_distribution.map((c) => c.count));
  const maxTrend = Math.max(
    1,
    ...data.monthly_trends.map((m) => m.expiring_count + m.expired_count)
  );

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="page-title">Analytics</h1>
          <p className="page-subtitle">Understand your consumption habits and reduce waste.</p>
        </div>
      </div>

      <div className="grid-2">
        <div className="card">
          <div className="metric-label">Total tracked</div>
          <div className="metric-value">{data.total_tracked}</div>
        </div>
        <div className="card">
          <div className="metric-label">Consumed before expiry</div>
          <div className="metric-value">{data.consumed_before_expiry}</div>
        </div>
        <div className="card">
          <div className="metric-label">Expired</div>
          <div className="metric-value" style={{ color: "var(--error)" }}>
            {data.expired_count}
          </div>
        </div>
        <div className="card">
          <div className="metric-label">Estimated wastage</div>
          <div className="metric-value">${data.estimated_wastage}</div>
        </div>
      </div>

      {data.category_distribution.length > 0 && (
        <div className="card stack">
          <strong>Category distribution</strong>
          {data.category_distribution.map((c) => (
            <div className="bar-row" key={c.category}>
              <span>{c.category}</span>
              <div className="bar-track">
                <div className="bar-fill" style={{ width: `${(c.count / maxCat) * 100}%` }} />
              </div>
              <span style={{ textAlign: "right" }}>{c.count}</span>
            </div>
          ))}
        </div>
      )}

      {data.monthly_trends.length > 0 && (
        <div className="card stack">
          <strong>Monthly expiry trends</strong>
          {data.monthly_trends.map((m) => {
            const total = m.expiring_count + m.expired_count;
            return (
              <div className="bar-row" key={m.month}>
                <span>{m.month}</span>
                <div className="bar-track">
                  <div className="bar-fill" style={{ width: `${(total / maxTrend) * 100}%` }} />
                </div>
                <span style={{ textAlign: "right" }}>{total}</span>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

export function SettingsPage({
  user,
  theme,
  onThemeChange,
  onUserUpdated,
  onLogout
}: {
  user: User;
  theme: "system" | "light" | "dark";
  onThemeChange: (t: "system" | "light" | "dark") => void;
  onUserUpdated: (u: User) => void;
  onLogout: () => void;
}) {
  const [fullName, setFullName] = useState(
    user.consumer_profile?.full_name ?? user.display_name ?? ""
  );
  const [phone, setPhone] = useState(user.phone ?? "");
  const [timezone, setTimezone] = useState(user.timezone);
  const [prefs, setPrefs] = useState<NotificationPreferences | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  useEffect(() => {
    api.getPreferences().then(setPrefs).catch(() => {});
  }, []);

  const saveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    const updated = await api.updateProfile({
      full_name: fullName.trim(),
      phone: phone.trim() || null,
      timezone: timezone.trim() || "UTC"
    });
    onUserUpdated(updated);
    setMessage("Profile saved.");
  };

  const toggleDay = async (day: number) => {
    if (!prefs) return;
    const set = new Set(prefs.reminder_days);
    if (set.has(day)) set.delete(day);
    else set.add(day);
    const reminder_days = Array.from(set).sort((a, b) => a - b);
    if (reminder_days.length === 0) return;
    const updated = await api.updatePreferences({ ...prefs, reminder_days });
    setPrefs(updated);
  };

  return (
    <div className="stack" style={{ maxWidth: 640 }}>
      <div className="page-header">
        <div>
          <h1 className="page-title">Profile & Settings</h1>
          <p className="page-subtitle">{user.email}</p>
        </div>
      </div>

      <form className="card stack" onSubmit={saveProfile}>
        <strong>Profile details</strong>
        <div>
          <label className="label">Full name</label>
          <input className="input" value={fullName} onChange={(e) => setFullName(e.target.value)} />
        </div>
        <div>
          <label className="label">Phone</label>
          <input className="input" value={phone} onChange={(e) => setPhone(e.target.value)} />
        </div>
        <div>
          <label className="label">Timezone</label>
          <input className="input" value={timezone} onChange={(e) => setTimezone(e.target.value)} />
        </div>
        {message && <div className="muted" style={{ color: "var(--primary)" }}>{message}</div>}
        <button className="btn btn-primary" type="submit">
          Save profile
        </button>
      </form>

      <div className="card stack">
        <strong>Appearance</strong>
        <div className="row">
          {(["system", "light", "dark"] as const).map((mode) => (
            <button
              key={mode}
              type="button"
              className={`chip ${theme === mode ? "active" : ""}`}
              onClick={() => onThemeChange(mode)}
            >
              {mode.charAt(0).toUpperCase() + mode.slice(1)}
            </button>
          ))}
        </div>
      </div>

      {prefs && (
        <div className="card stack">
          <div className="row between">
            <div>
              <strong>Push expiry reminders</strong>
              <div className="muted">Notify me before tracked products expire</div>
            </div>
            <input
              type="checkbox"
              checked={prefs.push_enabled}
              onChange={async (e) => {
                const updated = await api.updatePreferences({
                  ...prefs,
                  push_enabled: e.target.checked
                });
                setPrefs(updated);
              }}
            />
          </div>
          <div className="muted">Reminder schedule (days before expiry)</div>
          <div className="row">
            {[1, 3, 7, 14].map((d) => (
              <button
                key={d}
                type="button"
                className={`chip ${prefs.reminder_days.includes(d) ? "active" : ""}`}
                onClick={() => toggleDay(d)}
              >
                {d}d
              </button>
            ))}
          </div>
        </div>
      )}

      <button className="btn btn-secondary" onClick={onLogout}>
        Sign out
      </button>
    </div>
  );
}

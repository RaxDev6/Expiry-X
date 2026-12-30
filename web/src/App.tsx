import { useCallback, useEffect, useState } from "react";
import { api, clearSession, getStoredToken, getWsUrl, saveSession } from "./api";
import type {
  ActiveSession,
  Category,
  ConsumerAnalytics,
  ConsumerPreference,
  Deal,
  DiscountRecommendation,
  NearbyShop,
  PersonalizedDeals,
  SellerAnalytics,
  SellerIntelligenceDashboard,
  UserProfile,
} from "./types";

type View = "deals" | "for-you" | "shops" | "saved" | "seller-intel" | "analytics" | "privacy";

export default function App() {
  const [role, setRole] = useState<string | null>(() => localStorage.getItem("expiryx_role"));
  const [email, setEmail] = useState<string | null>(() => localStorage.getItem("expiryx_email"));
  const [view, setView] = useState<View>(() =>
    localStorage.getItem("expiryx_role") === "seller" ? "seller-intel" : "deals"
  );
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
  const [sellerDeals, setSellerDeals] = useState<Deal[]>([]);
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

  const flash = (text: string, error = false) => {
    setNotice({ text, error });
    window.setTimeout(() => setNotice(null), 4000);
  };

  useEffect(() => {
    const t = window.setTimeout(() => setDebouncedSearch(search), 300);
    return () => window.clearTimeout(t);
  }, [search]);

  const loadDeals = useCallback(async () => {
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
      const [intel, list] = await Promise.all([api.getSellerIntelligence(), api.getSellerDeals()]);
      setSellerIntel(intel);
      setSellerDeals(list);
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
    if (view === "shops") loadShops();
    if (view === "for-you" || view === "saved") loadConsumerExtras();
    if (view === "seller-intel") loadSellerData();
    if (view === "analytics") loadAnalytics();
    if (view === "privacy") loadPrivacy();
  }, [view, loadShops, loadConsumerExtras, loadSellerData, loadAnalytics, loadPrivacy]);

  // Real-time WebSocket sync across web & Android
  useEffect(() => {
    const ws = new WebSocket(getWsUrl("/ws/marketplace"));
    ws.onopen = () => setWsConnected(true);
    ws.onclose = () => setWsConnected(false);
    ws.onmessage = (event) => {
      try {
        const msg = JSON.parse(event.data);
        if (["deal_created", "deal_updated", "deal_stock_changed", "deal_deactivated"].includes(msg.event)) {
          loadDeals();
          if (role === "seller") loadSellerData();
          if (role === "consumer") loadConsumerExtras();
          if (view === "analytics") loadAnalytics();
        }
      } catch {
        // ignore malformed message
      }
    };
    return () => ws.close();
  }, [loadDeals, loadSellerData, loadConsumerExtras, loadAnalytics, role, view]);

  useEffect(() => {
    if (role !== "seller") return;
    const token = getStoredToken();
    if (!token) return;
    const ws = new WebSocket(getWsUrl("/ws/seller", token));
    ws.onmessage = (event) => {
      try {
        const msg = JSON.parse(event.data);
        if (["order_created", "intelligence_refreshed"].includes(msg.event)) {
          loadSellerData();
        }
      } catch {
        // ignore
      }
    };
    return () => ws.close();
  }, [role, loadSellerData]);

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

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const res = await api.login(authEmail, authPass);
      saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
      setRole(res.user.role);
      setEmail(res.user.email);
      setShowAuth(false);
      setView(res.user.role === "seller" ? "seller-intel" : "deals");
      flash(`Signed in as ${res.user.email}`);
    } catch (err) {
      flash((err as Error).message, true);
    }
  };

  const handleLogout = () => {
    clearSession();
    setRole(null);
    setEmail(null);
    setSellerIntel(null);
    setPersonalized(null);
    setSavedDeals([]);
    setView("deals");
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

  const renderDealCard = (deal: Deal) => (
    <article key={deal.id} className="card card-interactive">
      {deal.image_url ? (
        <img className="deal-img" src={deal.image_url} alt={deal.title} loading="lazy" />
      ) : (
        <div className="deal-img">{deal.category_name || "Near-expiry offer"}</div>
      )}
      <div className="row-between">
        <span className="pill">{Math.round(Number(deal.discount_percentage))}% OFF</span>
        <span
          className={`pill ${
            deal.days_until_expiry <= 2
              ? "pill-danger"
              : deal.days_until_expiry <= 5
              ? "pill-warn"
              : "pill-fresh"
          }`}
        >
          {deal.days_until_expiry === 0
            ? "Expires today"
            : `${deal.days_until_expiry}d left`}
        </span>
      </div>
      <div>
        <strong>{deal.title}</strong>
        <div className="subtitle">
          {deal.seller_name}
          {deal.seller_verified ? " · Verified" : ""}
          {deal.distance_km != null ? ` · ${deal.distance_km} km` : ""}
        </div>
      </div>
      <div className="price-row">
        <span className="price-new">${deal.discounted_price}</span>
        <span className="price-old">${deal.original_price}</span>
      </div>
      <div className="subtitle">
        {deal.available_quantity} left · Valid until {deal.valid_until.slice(0, 10)}
      </div>
      <div className="row-between">
        <button
          className="btn btn-primary"
          onClick={async () => {
            setReserveQty("1");
            const full = await api.getDeal(deal.id, effectiveLat, effectiveLon).catch(() => deal);
            setSelectedDeal(full);
          }}
        >
          View deal
        </button>
        {role !== "seller" && (
          <button className="btn" onClick={() => handleToggleFav(deal.id)}>
            {deal.is_favorite ? "Saved" : "Save"}
          </button>
        )}
      </div>
    </article>
  );

  return (
    <div>
      <header className="topbar">
        <div className="brand">
          <div className="brand-mark">EX</div>
          <span>ExpiryX</span>
        </div>
        <nav className="nav-links">
          <button className={`nav-btn ${view === "deals" ? "active" : ""}`} onClick={() => setView("deals")}>
            Smart Deals
          </button>
          <button className={`nav-btn ${view === "shops" ? "active" : ""}`} onClick={() => setView("shops")}>
            Nearby Shops
          </button>
          {role === "consumer" && (
            <>
              <button className={`nav-btn ${view === "for-you" ? "active" : ""}`} onClick={() => setView("for-you")}>
                For You
              </button>
              <button className={`nav-btn ${view === "saved" ? "active" : ""}`} onClick={() => setView("saved")}>
                Saved ({savedDeals.length})
              </button>
            </>
          )}
          {role === "seller" && (
            <button
              className={`nav-btn ${view === "seller-intel" ? "active" : ""}`}
              onClick={() => setView("seller-intel")}
            >
              Intelligence
            </button>
          )}
          {role && (
            <>
              <button
                className={`nav-btn ${view === "analytics" ? "active" : ""}`}
                onClick={() => setView("analytics")}
              >
                Analytics
              </button>
              <button
                className={`nav-btn ${view === "privacy" ? "active" : ""}`}
                onClick={() => setView("privacy")}
              >
                Account
              </button>
            </>
          )}
        </nav>
        <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
          <span className="subtitle" style={{ margin: 0 }}>
            <span className="live-dot" style={{ opacity: wsConnected ? 1 : 0.35 }} />
            {wsConnected ? "Live" : "Syncing"}
          </span>
          {email ? (
            <>
              <button
                className="btn"
                onClick={async () => {
                  const list = await api.getProfiles().catch(() => []);
                  setProfiles(list);
                  setShowProfilePicker(true);
                }}
              >
                Switch profile
              </button>
              <button className="btn" onClick={handleLogout}>
                Sign out
              </button>
            </>
          ) : (
            <button className="btn btn-primary" onClick={() => setShowAuth(true)}>
              Sign in
            </button>
          )}
        </div>
      </header>

      <main className="container">
        {notice && (
          <div className={`notice ${notice.error ? "notice-error" : ""}`} style={{ marginBottom: 16 }}>
            {notice.text}
          </div>
        )}

        {view === "deals" && (
          <section>
            <div className="header-row">
              <div>
                <h1>Smart Deals Marketplace</h1>
                <p className="subtitle">
                  Verified live discounts sourced directly from active seller inventory.
                </p>
              </div>
              <button className="btn" onClick={requestLocation}>
                {coords ? "Location active" : "Use my location"}
              </button>
            </div>
            <div className="controls-bar">
              <input
                className="input input-search"
                placeholder="Search products or shops..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
              />
              <select className="select" value={sortBy} onChange={(e) => setSortBy(e.target.value)}>
                <option value="discount">Highest discount</option>
                <option value="distance">Nearest first</option>
                <option value="price_asc">Lowest price</option>
                <option value="expiry">Expiring soonest</option>
              </select>
            </div>
            <div className="chip-row">
              <button
                className={`chip ${categoryId === "" ? "active" : ""}`}
                onClick={() => setCategoryId("")}
              >
                All categories
              </button>
              {categories.map((c) => (
                <button
                  key={c.id}
                  className={`chip ${categoryId === c.id ? "active" : ""}`}
                  onClick={() => setCategoryId(categoryId === c.id ? "" : c.id)}
                >
                  {c.name}
                </button>
              ))}
            </div>
            {deals.length === 0 ? (
              <div className="empty-state">
                <h3>No active offers right now</h3>
                <p>Offers appear here immediately when sellers publish valid near-expiry stock.</p>
              </div>
            ) : (
              <div className="grid-deals">{deals.map(renderDealCard)}</div>
            )}
          </section>
        )}

        {view === "shops" && (
          <section>
            <div className="header-row">
              <div>
                <h1>Participating Nearby Shops</h1>
                <p className="subtitle">Browse verified local stores with active near-expiry offers.</p>
              </div>
              <button className="btn" onClick={requestLocation}>Use my location</button>
            </div>
            {shops.length === 0 ? (
              <div className="empty-state">
                <h3>No shops found nearby</h3>
                <p>Try widening your search radius or checking back as sellers list new offers.</p>
              </div>
            ) : (
              <div className="grid-deals">
                {shops.map((shop) => (
                  <div key={shop.seller_user_id} className="card">
                    <div className="row-between">
                      <strong>{shop.business_name}</strong>
                      <span className="pill">{shop.active_deals_count} deals</span>
                    </div>
                    <div className="subtitle">{shop.business_category}</div>
                    <div className="subtitle">{shop.business_address}</div>
                    <div className="kv-line">
                      <span>Max discount</span>
                      <strong>{Math.round(Number(shop.max_discount_pct))}% off</strong>
                    </div>
                    {shop.distance_km != null && (
                      <div className="kv-line">
                        <span>Distance</span>
                        <strong>{shop.distance_km} km</strong>
                      </div>
                    )}
                    {shop.latitude != null && shop.longitude != null && (
                      <a
                        className="btn"
                        style={{ textAlign: "center", textDecoration: "none" }}
                        target="_blank"
                        rel="noreferrer"
                        href={`https://www.google.com/maps/dir/?api=1&destination=${shop.latitude},${shop.longitude}`}
                      >
                        Directions
                      </a>
                    )}
                  </div>
                ))}
              </div>
            )}
          </section>
        )}

        {view === "for-you" && (
          <section>
            <div className="header-row">
              <div>
                <h1>Personalized For You</h1>
                <p className="subtitle">Ranked from preferred categories, budget, and proximity — no sensitive data required.</p>
              </div>
            </div>
            {personalized && (
              <>
                <h2 style={{ fontSize: 18 }}>Recommended deals</h2>
                <div className="grid-deals" style={{ marginBottom: 24 }}>
                  {personalized.recommended_for_you.map(renderDealCard)}
                </div>
                {personalized.budget_friendly.length > 0 && (
                  <>
                    <h2 style={{ fontSize: 18 }}>Budget-friendly picks</h2>
                    <div className="grid-deals" style={{ marginBottom: 24 }}>
                      {personalized.budget_friendly.map(renderDealCard)}
                    </div>
                  </>
                )}
                {personalized.recently_viewed.length > 0 && (
                  <>
                    <h2 style={{ fontSize: 18 }}>Recently viewed</h2>
                    <div className="grid-deals">{personalized.recently_viewed.map(renderDealCard)}</div>
                  </>
                )}
              </>
            )}
          </section>
        )}

        {view === "saved" && (
          <section>
            <h1>Saved Offers</h1>
            {savedDeals.length === 0 ? (
              <div className="empty-state">
                <h3>No saved offers</h3>
                <p>Save any deal to track price updates and expiration reminders.</p>
              </div>
            ) : (
              <div className="grid-deals">{savedDeals.map(renderDealCard)}</div>
            )}
          </section>
        )}

        {view === "seller-intel" && sellerIntel && (
          <section>
            <div className="header-row">
              <div>
                <h1>Seller Expiry Intelligence</h1>
                <p className="subtitle">Automated risk classification, safe discount recommendations, and waste analytics.</p>
              </div>
              <button className="btn" onClick={loadSellerData}>Refresh</button>
            </div>

            <div className="grid-kpi">
              <div className="card">
                <span className="kpi-label">Near-expiry value at risk</span>
                <span className="kpi-value">${sellerIntel.near_expiry_value_at_risk}</span>
              </div>
              <div className="card">
                <span className="kpi-label">Potential recovery</span>
                <span className="kpi-value" style={{ color: "var(--primary)" }}>
                  ${sellerIntel.potential_recovery_value}
                </span>
              </div>
              <div className="card">
                <span className="kpi-label">Critical / Urgent batches</span>
                <span className="kpi-value">{sellerIntel.critical_count + sellerIntel.urgent_count}</span>
              </div>
              <div className="card">
                <span className="kpi-label">Expired value (blocked)</span>
                <span className="kpi-value" style={{ color: "var(--danger-fg)" }}>
                  ${sellerIntel.expired_value}
                </span>
              </div>
            </div>

            <h2 style={{ fontSize: 18 }}>Smart Discount Recommendations</h2>
            {sellerIntel.recommendations.length === 0 ? (
              <div className="empty-state" style={{ marginBottom: 24 }}>
                <h3>No eligible discount suggestions</h3>
                <p>Expired or policy-restricted batches are never recommended for sale.</p>
              </div>
            ) : (
              <div className="grid-deals" style={{ marginBottom: 28 }}>
                {sellerIntel.recommendations.map((rec) => (
                  <div key={rec.batch_id} className="card">
                    <div className="row-between">
                      <strong>{rec.product_name}</strong>
                      <span className="pill">Priority {rec.priority_score}</span>
                    </div>
                    <div className="subtitle">
                      Batch {rec.batch_number} · {rec.days_until_expiry}d left · {rec.quantity} units
                    </div>
                    <div className="kv-line">
                      <span>Suggested discount</span>
                      <strong>
                        {rec.suggested_discount_pct}% ({rec.recommended_discount_min}–{rec.recommended_discount_max}%)
                      </strong>
                    </div>
                    <div className="kv-line">
                      <span>Suggested / Floor price</span>
                      <strong>
                        ${rec.suggested_price} / ${rec.minimum_price_floor}
                      </strong>
                    </div>
                    <div className="subtitle">{rec.rationale[0]}</div>
                    <button
                      className="btn btn-primary"
                      onClick={() => {
                        setPublishTarget(rec);
                        setPublishDiscount(rec.suggested_discount_pct);
                        setPublishQty(rec.quantity);
                        setPublishDays("3");
                      }}
                    >
                      Review &amp; publish offer
                    </button>
                  </div>
                ))}
              </div>
            )}

            <h2 style={{ fontSize: 18 }}>Active Offers</h2>
            <div className="table-wrap" style={{ marginBottom: 28 }}>
              <table>
                <thead>
                  <tr>
                    <th>Title</th>
                    <th>Price</th>
                    <th>Discount</th>
                    <th>Stock</th>
                    <th>Status</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {sellerDeals.map((d) => (
                    <tr key={d.id}>
                      <td>{d.title}</td>
                      <td>${d.discounted_price}</td>
                      <td>{d.discount_percentage}%</td>
                      <td>{d.available_quantity}</td>
                      <td><span className="pill">{d.status}</span></td>
                      <td>
                        {(d.status === "active" || d.status === "inactive") && (
                          <button
                            className="btn"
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
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <h2 style={{ fontSize: 18 }}>Waste &amp; Stock Movement</h2>
            <div className="grid-kpi">
              <div className="card">
                <span className="kpi-label">Waste rate</span>
                <span className="kpi-value">{sellerIntel.waste_stats.waste_rate_pct}%</span>
              </div>
              <div className="card">
                <span className="kpi-label">Total waste value</span>
                <span className="kpi-value">${sellerIntel.waste_stats.total_waste_value}</span>
              </div>
              <div className="card">
                <span className="kpi-label">Recovered via deals</span>
                <span className="kpi-value">${sellerIntel.waste_stats.recovered_via_deals_value}</span>
              </div>
              <div className="card">
                <span className="kpi-label">Avg sell-through</span>
                <span className="kpi-value">{sellerIntel.avg_sell_through_rate_pct}%</span>
              </div>
            </div>
          </section>
        )}
        {view === "analytics" && role === "consumer" && consumerAnalytics && (
          <section>
            <div className="header-row">
              <div>
                <h1>Consumer Analytics</h1>
                <p className="subtitle">Live metrics calculated from your tracked items and discounted reservations.</p>
              </div>
              <div className="chip-row" style={{ marginBottom: 0 }}>
                {[30, 90, null].map((d) => (
                  <button key={String(d)} className={`chip ${rangeDays === d ? "active" : ""}`} onClick={() => setRangeDays(d)}>
                    {d ? `${d} days` : "All time"}
                  </button>
                ))}
              </div>
            </div>
            <div className="grid-kpi">
              <div className="card"><span className="kpi-label">Products tracked</span><span className="kpi-value">{consumerAnalytics.total_tracked}</span></div>
              <div className="card"><span className="kpi-label">Consumed before expiry</span><span className="kpi-value">{consumerAnalytics.consumed_before_expiry}</span></div>
              <div className="card"><span className="kpi-label">Money saved on deals</span><span className="kpi-value" style={{ color: "var(--primary)" }}>${consumerAnalytics.money_saved_on_deals}</span></div>
              <div className="card"><span className="kpi-label">Waste-reduction rate</span><span className="kpi-value">{consumerAnalytics.waste_reduction_rate_pct}%</span></div>
              <div className="card"><span className="kpi-label">Expired / wasted</span><span className="kpi-value" style={{ color: "var(--danger-fg)" }}>{consumerAnalytics.expired_count}</span></div>
              <div className="card"><span className="kpi-label">Estimated wastage</span><span className="kpi-value">${consumerAnalytics.estimated_wastage}</span></div>
            </div>
            {consumerAnalytics.category_distribution.length > 0 && (
              <div className="table-wrap">
                <table>
                  <thead><tr><th>Category</th><th>Items</th><th>Estimated value</th></tr></thead>
                  <tbody>
                    {consumerAnalytics.category_distribution.map((c) => (
                      <tr key={c.category}><td>{c.category}</td><td>{c.count}</td><td>${c.estimated_value}</td></tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        )}

        {view === "analytics" && role === "seller" && sellerAnalytics && (
          <section>
            <div className="header-row">
              <div>
                <h1>Seller Analytics</h1>
                <p className="subtitle">Real-time inventory valuation, waste prevention, and discount performance.</p>
              </div>
              <div className="chip-row" style={{ marginBottom: 0 }}>
                {[30, 90, null].map((d) => (
                  <button key={String(d)} className={`chip ${rangeDays === d ? "active" : ""}`} onClick={() => setRangeDays(d)}>
                    {d ? `${d} days` : "All time"}
                  </button>
                ))}
              </div>
            </div>
            <div className="grid-kpi">
              <div className="card"><span className="kpi-label">Total inventory value</span><span className="kpi-value">${sellerAnalytics.inventory_valuation}</span></div>
              <div className="card"><span className="kpi-label">Approaching expiry (7d)</span><span className="kpi-value">${sellerAnalytics.approaching_expiry_value}</span></div>
              <div className="card"><span className="kpi-label">Expired stock value</span><span className="kpi-value" style={{ color: "var(--danger-fg)" }}>${sellerAnalytics.expired_stock_value}</span></div>
              <div className="card"><span className="kpi-label">Losses prevented</span><span className="kpi-value" style={{ color: "var(--primary)" }}>${sellerAnalytics.estimated_losses_prevented}</span></div>
              <div className="card"><span className="kpi-label">Units sold via discounts</span><span className="kpi-value">{sellerAnalytics.discount_units_sold}</span></div>
              <div className="card"><span className="kpi-label">Discount conversion</span><span className="kpi-value">{sellerAnalytics.discount_conversion_rate_pct}%</span></div>
            </div>
            {sellerAnalytics.category_inventory.length > 0 && (
              <div className="table-wrap">
                <table>
                  <thead><tr><th>Category</th><th>Quantity</th><th>Stock value</th></tr></thead>
                  <tbody>
                    {sellerAnalytics.category_inventory.map((c) => (
                      <tr key={c.category}><td>{c.category}</td><td>{c.quantity}</td><td>${c.value}</td></tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        )}

        {view === "privacy" && role && (
          <section>
            <h1>Privacy &amp; Account Management</h1>
            <div className="grid-deals">
              <div className="card">
                <strong>Export personal data</strong>
                <p className="subtitle">Download a portable JSON copy of your ExpiryX records (no passwords or tokens).</p>
                <button
                  className="btn btn-primary"
                  onClick={async () => {
                    try {
                      const data = await api.exportMyData();
                      const blob = new Blob([JSON.stringify(data, null, 2)], { type: "application/json" });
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
                  Download JSON export
                </button>
              </div>
              <div className="card">
                <strong>Active sessions ({sessions.length})</strong>
                <p className="subtitle">Invalidate refresh tokens across all signed-in devices.</p>
                <button
                  className="btn"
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
                  Revoke all sessions
                </button>
              </div>
              <div className="card">
                <strong style={{ color: "var(--danger-fg)" }}>Delete account</strong>
                <p className="subtitle">Permanently removes your account and records. Type DELETE to confirm.</p>
                <input
                  className="input"
                  placeholder="Type DELETE"
                  value={deleteConfirm}
                  onChange={(e) => setDeleteConfirm(e.target.value)}
                />
                <button
                  className="btn"
                  disabled={deleteConfirm.trim().toUpperCase() !== "DELETE"}
                  style={{ color: "var(--danger-fg)" }}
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
                  Delete permanently
                </button>
              </div>
            </div>
          </section>
        )}
      </main>

      {selectedDeal && (
        <div className="modal-backdrop" onClick={() => setSelectedDeal(null)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <span className="pill">{Math.round(Number(selectedDeal.discount_percentage))}% OFF</span>
              <button className="btn" onClick={() => setSelectedDeal(null)}>Close</button>
            </div>
            <h2 style={{ margin: 0 }}>{selectedDeal.title}</h2>
            <div className="subtitle">
              {selectedDeal.seller_name} · {selectedDeal.seller_address}
            </div>
            <div className="kv-line"><span>Original price</span><strong>${selectedDeal.original_price}</strong></div>
            <div className="kv-line"><span>Discounted price</span><strong>${selectedDeal.discounted_price}</strong></div>
            <div className="kv-line"><span>Available stock</span><strong>{selectedDeal.available_quantity}</strong></div>
            <div className="kv-line"><span>Expires</span><strong>{selectedDeal.expiry_date} ({selectedDeal.days_until_expiry}d)</strong></div>
            <div className="kv-line"><span>Valid until</span><strong>{selectedDeal.valid_until.slice(0, 10)}</strong></div>
            {selectedDeal.description && <p className="subtitle">{selectedDeal.description}</p>}
            {role !== "seller" && (
              <>
                <input
                  className="input"
                  type="number"
                  min={1}
                  max={Number(selectedDeal.available_quantity)}
                  value={reserveQty}
                  onChange={(e) => setReserveQty(e.target.value)}
                />
                <button className="btn btn-primary" onClick={handleReserve}>
                  Reserve for pickup (no payment processing)
                </button>
              </>
            )}
          </div>
        </div>
      )}

      {publishTarget && (
        <div className="modal-backdrop" onClick={() => setPublishTarget(null)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <h2 style={{ margin: 0 }}>Publish Smart Discount</h2>
            <p className="subtitle" style={{ margin: 0 }}>
              {publishTarget.product_name} · Batch {publishTarget.batch_number} · Floor ${publishTarget.minimum_price_floor}
            </p>
            <label className="subtitle">Discount % (suggested: {publishTarget.suggested_discount_pct}%)</label>
            <input className="input" value={publishDiscount} onChange={(e) => setPublishDiscount(e.target.value)} />
            <label className="subtitle">Available quantity</label>
            <input className="input" value={publishQty} onChange={(e) => setPublishQty(e.target.value)} />
            <label className="subtitle">Offer validity (days)</label>
            <input className="input" value={publishDays} onChange={(e) => setPublishDays(e.target.value)} />
            <div className="row-between">
              <button className="btn" onClick={() => setPublishTarget(null)}>Cancel</button>
              <button className="btn btn-primary" onClick={handlePublishRecommendedDeal}>Publish live</button>
            </div>
          </div>
        </div>
      )}

      {showAuth && (
        <div className="modal-backdrop" onClick={() => setShowAuth(false)}>
          <form className="modal" onClick={(e) => e.stopPropagation()} onSubmit={handleLogin}>
            <h2 style={{ margin: 0 }}>Sign in to ExpiryX</h2>
            <p className="subtitle" style={{ margin: 0 }}>
              Use the same email/Google account as Android to sync profiles and data.
            </p>
            <input
              className="input"
              type="email"
              required
              placeholder="Email"
              value={authEmail}
              onChange={(e) => setAuthEmail(e.target.value)}
            />
            <input
              className="input"
              type="password"
              required
              placeholder="Password"
              value={authPass}
              onChange={(e) => setAuthPass(e.target.value)}
            />
            <div className="row-between">
              <button type="button" className="btn" onClick={() => setShowAuth(false)}>Cancel</button>
              <button type="submit" className="btn btn-primary">Sign in</button>
            </div>
          </form>
        </div>
      )}

      {showProfilePicker && (
        <div className="modal-backdrop" onClick={() => setShowProfilePicker(false)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <h2 style={{ margin: 0 }}>Who&apos;s using ExpiryX?</h2>
            <p className="subtitle" style={{ margin: 0 }}>
              Switch between profiles linked to your account without signing out.
            </p>
            {profiles.map((p) => (
              <div key={p.id} className="card" style={{ padding: 12 }}>
                <div className="row-between">
                  <div>
                    <strong>{p.profile_name}</strong>
                    <div className="subtitle" style={{ margin: 0 }}>{p.role}</div>
                  </div>
                  <button
                    className="btn btn-primary"
                    onClick={async () => {
                      try {
                        const res = await api.switchProfile(p.id);
                        saveSession(res.access_token, res.refresh_token, res.user.role, res.user.email);
                        setRole(res.user.role);
                        setView(res.user.role === "seller" ? "seller-intel" : "deals");
                        setShowProfilePicker(false);
                        flash(`Switched to ${p.profile_name} (${p.role})`);
                      } catch (e) {
                        flash((e as Error).message, true);
                      }
                    }}
                  >
                    {p.is_default ? "Active" : "Switch"}
                  </button>
                </div>
              </div>
            ))}
            <hr style={{ border: "none", borderTop: "1px solid var(--border)", width: "100%" }} />
            <strong>Add New Profile</strong>
            <select
              className="select"
              value={newProfileRole}
              onChange={(e) => setNewProfileRole(e.target.value as "consumer" | "seller")}
            >
              <option value="consumer">Consumer</option>
              <option value="seller">Seller</option>
            </select>
            <input
              className="input"
              placeholder="Profile name"
              value={newProfileName}
              onChange={(e) => setNewProfileName(e.target.value)}
            />
            {newProfileRole === "seller" && (
              <>
                <input
                  className="input"
                  placeholder="Business name"
                  value={newBizName}
                  onChange={(e) => setNewBizName(e.target.value)}
                />
                <input
                  className="input"
                  placeholder="Business address"
                  value={newBizAddr}
                  onChange={(e) => setNewBizAddr(e.target.value)}
                />
              </>
            )}
            <div className="row-between">
              <button className="btn" onClick={() => setShowProfilePicker(false)}>Close</button>
              <button
                className="btn btn-primary"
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
                    setView(res.user.role === "seller" ? "seller-intel" : "deals");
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
    </div>
  );
}

import { useEffect, useRef, useState } from "react";
import { api } from "../api";
import type {
  BulkInventoryResponse,
  InventoryActivityItem,
  InventoryBatchItem,
  InventoryDetailItem,
  SellerExpiryBuckets,
  SellerProfileSelf,
} from "../types";
import { IconClock, IconHistory, IconInbox, IconUpload } from "./Icons";

export function SellerExpiryBucketsView({
  onFlash,
  onCreateDealForBatch,
}: {
  onFlash: (msg: string, error?: boolean) => void;
  onCreateDealForBatch: (batch: InventoryBatchItem) => void;
}) {
  const [buckets, setBuckets] = useState<SellerExpiryBuckets | null>(null);
  const [loading, setLoading] = useState(true);

  const load = async () => {
    setLoading(true);
    try {
      setBuckets(await api.getSellerExpiryBuckets());
    } catch (e) {
      onFlash((e as Error).message, true);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void load();
  }, []);

  if (loading && !buckets) {
    return (
      <div className="state-view">
        <div className="spinner" />
        <p className="state-subtitle">Loading expiry buckets...</p>
      </div>
    );
  }

  const sections: [string, InventoryBatchItem[], boolean][] = buckets
    ? [
        ["Expired — Do not sell", buckets.expired, true],
        ["Expiring today", buckets.expiring_today, false],
        ["Within 3 days", buckets.within_3_days, false],
        ["Within 7 days", buckets.within_7_days, false],
        ["Within 30 days", buckets.within_30_days, false],
      ]
    : [];

  if (sections.every(([, list]) => list.length === 0)) {
    return (
      <div className="state-view">
        <div className="state-icon">
          <IconClock size={40} />
        </div>
        <h3 className="type-title-medium">All stock is healthy</h3>
        <p className="state-subtitle">No batches are expired or expiring within the next 30 days.</p>
      </div>
    );
  }

  return (
    <section className="stack-lg">
      {sections.map(([label, list, isExpired]) =>
        list.length === 0 ? null : (
          <div key={label} className="stack-sm">
            <h2 className="type-title-medium" style={isExpired ? { color: "var(--md-error)" } : undefined}>
              {label} ({list.length})
            </h2>
            <div className="list-grid">
              {list.map((batch) => (
                <div key={batch.id} className="ex-card">
                  <div className="row-between">
                    <strong className="type-title-medium truncate">
                      {batch.inventory_name || "Item"} · {batch.batch_number}
                    </strong>
                    <span className={`status-pill ${isExpired ? "status-expired" : "status-soon"}`}>
                      {isExpired ? "Expired" : `${batch.days_until_expiry}d left`}
                    </span>
                  </div>
                  <p className="type-body-small">
                    {batch.quantity} left · Expires {batch.expiry_date}
                  </p>
                  <div className="row" style={{ gap: 8, marginTop: 4 }}>
                    {isExpired ? (
                      <button
                        type="button"
                        className="btn-danger btn-sm flex-1"
                        onClick={async () => {
                          try {
                            await api.applyBatchAction(batch.id, "removed_expired", Number(batch.quantity) || 1);
                            onFlash(`Removed expired batch ${batch.batch_number}.`);
                            void load();
                          } catch (e) {
                            onFlash((e as Error).message, true);
                          }
                        }}
                      >
                        Remove expired
                      </button>
                    ) : (
                      <>
                        <button
                          type="button"
                          className="btn-secondary btn-sm flex-1"
                          onClick={() => onCreateDealForBatch(batch)}
                        >
                          Offer discount
                        </button>
                        <button
                          type="button"
                          className="btn-secondary btn-sm"
                          onClick={async () => {
                            try {
                              await api.applyBatchAction(batch.id, "damaged", 1);
                              onFlash("Marked 1 unit damaged.");
                              void load();
                            } catch (e) {
                              onFlash((e as Error).message, true);
                            }
                          }}
                        >
                          Damaged 1
                        </button>
                      </>
                    )}
                  </div>
                </div>
              ))}
            </div>
          </div>
        )
      )}
    </section>
  );
}

export function SellerBulkImportView({ onFlash }: { onFlash: (msg: string, error?: boolean) => void }) {
  const fileRef = useRef<HTMLInputElement | null>(null);
  const [loading, setLoading] = useState(false);
  const [result, setResult] = useState<BulkInventoryResponse | null>(null);

  return (
    <section className="stack-md" style={{ maxWidth: 680 }}>
      <div className="ex-card">
        <div className="row" style={{ gap: 8 }}>
          <IconUpload size={20} style={{ color: "var(--md-primary)" }} />
          <h2 className="type-title-medium">Import Inventory from CSV</h2>
        </div>
        <p className="type-body-small">
          Supported columns: name, brand, category, sku, barcode, unit, batch_number,
          manufacturing_date, expiry_date, quantity, purchase_price, selling_price.
        </p>
        <input
          ref={fileRef}
          type="file"
          accept=".csv,text/csv"
          hidden
          onChange={async (e) => {
            const file = e.target.files?.[0];
            if (!file) return;
            setLoading(true);
            try {
              const res = await api.importInventoryCsv(file);
              setResult(res);
              onFlash(`Imported ${res.created_count} item(s).`);
            } catch (err) {
              onFlash((err as Error).message, true);
            } finally {
              setLoading(false);
              e.target.value = "";
            }
          }}
        />
        <div className="row row-wrap" style={{ gap: 10 }}>
          <button type="button" className="btn-primary" disabled={loading} onClick={() => fileRef.current?.click()}>
            <IconUpload size={16} />
            {loading ? "Uploading CSV..." : "Select CSV file"}
          </button>
          <button
            type="button"
            className="btn-secondary"
            onClick={() => api.downloadCsvTemplate().catch((err) => onFlash((err as Error).message, true))}
          >
            Download template
          </button>
        </div>
      </div>

      {result && (
        <div className="ex-card">
          <h3 className="type-title-small">Import summary</h3>
          <p className="type-body-small accent-text">
            Created: {result.created_count} · Skipped / errors: {result.skipped_count}
          </p>
          {result.errors.slice(0, 10).map((err) => (
            <p key={`${err.row}-${err.reason}`} className="error-text" style={{ margin: 0 }}>
              • Row {err.row}{err.name ? ` (${err.name})` : ""}: {err.reason}
            </p>
          ))}
        </div>
      )}
    </section>
  );
}

export function SellerActivityView({ onFlash }: { onFlash: (msg: string, error?: boolean) => void }) {
  const [items, setItems] = useState<InventoryActivityItem[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    api
      .getSellerActivity()
      .then((res) => setItems(res.items || []))
      .catch((e) => onFlash((e as Error).message, true))
      .finally(() => setLoading(false));
  }, []);

  if (loading) {
    return (
      <div className="state-view">
        <div className="spinner" />
        <p className="state-subtitle">Loading stock movement history...</p>
      </div>
    );
  }

  if (items.length === 0) {
    return (
      <div className="state-view">
        <div className="state-icon">
          <IconHistory size={40} />
        </div>
        <h3 className="type-title-medium">No stock movement yet</h3>
        <p className="state-subtitle">
          Additions, sales, damaged write-offs, expired removals, and deal creation appear here.
        </p>
      </div>
    );
  }

  return (
    <section className="stack-sm">
      {items.map((act) => (
        <div key={act.id} className="ex-card">
          <div className="row-between">
            <strong className="type-title-small">{act.inventory_name || "Inventory item"}</strong>
            <span className="status-pill status-primary">{act.event_type.replace(/_/g, " ")}</span>
          </div>
          <p className="type-body-small">
            {[
              act.batch_number ? `Batch ${act.batch_number}` : null,
              `Delta: ${act.quantity_delta}`,
              act.revenue_impact !== "0" && act.revenue_impact !== "0.00"
                ? `Impact: $${act.revenue_impact}`
                : null,
            ]
              .filter(Boolean)
              .join(" · ")}
          </p>
          {act.note && <p className="type-body-small">{act.note}</p>}
        </div>
      ))}
    </section>
  );
}

export function SellerProfileEditor({ onFlash }: { onFlash: (msg: string, error?: boolean) => void }) {
  const [profile, setProfile] = useState<SellerProfileSelf | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    api.getSellerProfile().then(setProfile).catch(() => undefined);
  }, []);

  if (!profile) return null;

  return (
    <form
      className="ex-card stack-sm"
      onSubmit={async (e) => {
        e.preventDefault();
        setSaving(true);
        try {
          const updated = await api.updateSellerProfile({
            business_name: profile.business_name,
            owner_name: profile.owner_name,
            phone: profile.phone || undefined,
            business_category: profile.business_category,
            business_address: profile.business_address,
          });
          setProfile(updated);
          onFlash("Business profile saved.");
        } catch (err) {
          onFlash((err as Error).message, true);
        } finally {
          setSaving(false);
        }
      }}
    >
      <div className="row-between">
        <h3 className="type-title-medium">Business Profile</h3>
        <span className="status-pill status-primary">
          {profile.verification_status}
        </span>
      </div>
      <div className="list-grid-2">
        <div className="field-group">
          <label className="field-label">Business name</label>
          <input
            className="ex-input"
            required
            value={profile.business_name}
            onChange={(e) => setProfile({ ...profile, business_name: e.target.value })}
          />
        </div>
        <div className="field-group">
          <label className="field-label">Owner name</label>
          <input
            className="ex-input"
            required
            value={profile.owner_name}
            onChange={(e) => setProfile({ ...profile, owner_name: e.target.value })}
          />
        </div>
      </div>
      <div className="list-grid-2">
        <div className="field-group">
          <label className="field-label">Business category</label>
          <input
            className="ex-input"
            required
            value={profile.business_category}
            onChange={(e) => setProfile({ ...profile, business_category: e.target.value })}
          />
        </div>
        <div className="field-group">
          <label className="field-label">Phone</label>
          <input
            className="ex-input"
            value={profile.phone || ""}
            onChange={(e) => setProfile({ ...profile, phone: e.target.value })}
          />
        </div>
      </div>
      <div className="field-group">
        <label className="field-label">Business address</label>
        <input
          className="ex-input"
          required
          value={profile.business_address}
          onChange={(e) => setProfile({ ...profile, business_address: e.target.value })}
        />
      </div>
      <button type="submit" className="btn-primary" disabled={saving}>
        {saving ? "Saving..." : "Save business profile"}
      </button>
    </form>
  );
}

export function InventoryDetailModal({
  inventory,
  onClose,
  onReload,
  onFlash,
  onCreateDealForBatch,
}: {
  inventory: InventoryDetailItem;
  onClose: () => void;
  onReload: (id: string) => void;
  onFlash: (msg: string, error?: boolean) => void;
  onCreateDealForBatch: (batch: InventoryBatchItem) => void;
}) {
  const [batchNumber, setBatchNumber] = useState("");
  const [expiryDate, setExpiryDate] = useState("");
  const [quantity, setQuantity] = useState("1");
  const [buyPrice, setBuyPrice] = useState("0");
  const [sellPrice, setSellPrice] = useState("");
  const [editingMeta, setEditingMeta] = useState(false);
  const [metaName, setMetaName] = useState(inventory.name);
  const [metaBrand, setMetaBrand] = useState(inventory.brand || "");
  const [metaSku, setMetaSku] = useState(inventory.sku || "");
  const [metaBarcode, setMetaBarcode] = useState(inventory.barcode || "");
  const [metaUnit, setMetaUnit] = useState(inventory.unit);
  const [metaLowStock, setMetaLowStock] = useState(inventory.low_stock_threshold);

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-panel" style={{ maxWidth: 560 }} onClick={(e) => e.stopPropagation()}>
        <div className="sheet-handle" />
        <div className="row-between">
          <div>
            <h2 className="type-title-large">{inventory.name}</h2>
            <p className="type-body-small">
              Total active stock: {inventory.total_quantity} {inventory.unit} · {inventory.batch_count} batch(es)
            </p>
          </div>
          <div className="row" style={{ gap: 4 }}>
            <button
              type="button"
              className="btn-text btn-sm"
              onClick={() => setEditingMeta((v) => !v)}
            >
              {editingMeta ? "Cancel edit" : "Edit item"}
            </button>
            <button type="button" className="btn-text btn-sm" onClick={onClose}>Close</button>
          </div>
        </div>

        {editingMeta && (
          <form
            className="ex-card stack-sm"
            style={{ padding: 12 }}
            onSubmit={async (e) => {
              e.preventDefault();
              try {
                await api.updateInventory(inventory.id, {
                  name: metaName.trim(),
                  brand: metaBrand.trim() || null,
                  sku: metaSku.trim() || null,
                  barcode: metaBarcode.trim() || null,
                  unit: metaUnit.trim() || "unit",
                  low_stock_threshold: Math.max(0, Number(metaLowStock) || 0),
                });
                setEditingMeta(false);
                onFlash("Inventory details updated.");
                onReload(inventory.id);
              } catch (err) {
                onFlash((err as Error).message, true);
              }
            }}
          >
            <input className="ex-input" required placeholder="Product name *" value={metaName} onChange={(e) => setMetaName(e.target.value)} />
            <div className="list-grid-2">
              <input className="ex-input" placeholder="Brand" value={metaBrand} onChange={(e) => setMetaBrand(e.target.value)} />
              <input className="ex-input" placeholder="SKU" value={metaSku} onChange={(e) => setMetaSku(e.target.value)} />
            </div>
            <div className="list-grid-2">
              <input className="ex-input" placeholder="Barcode" value={metaBarcode} onChange={(e) => setMetaBarcode(e.target.value)} />
              <input className="ex-input" placeholder="Unit" value={metaUnit} onChange={(e) => setMetaUnit(e.target.value)} />
            </div>
            <input className="ex-input" type="number" min="0" step="any" placeholder="Low-stock threshold" value={metaLowStock} onChange={(e) => setMetaLowStock(e.target.value)} />
            <button type="submit" className="btn-primary btn-sm">Save item details</button>
          </form>
        )}

        <h3 className="type-title-small">Batches (expiry-ordered)</h3>
        {inventory.batches.length === 0 ? (
          <div className="state-view" style={{ padding: 20 }}>
            <IconInbox size={28} />
            <p className="state-subtitle">No batches added yet.</p>
          </div>
        ) : (
          <div className="stack-sm">
            {inventory.batches.map((b) => (
              <div key={b.id} className="ex-card" style={{ padding: 12 }}>
                <div className="row-between">
                  <strong className="type-title-small">Batch {b.batch_number}</strong>
                  <span
                    className={`status-pill ${
                      b.expiry_status === "expired"
                        ? "status-expired"
                        : b.expiry_status === "expiring_today"
                          ? "status-today"
                          : b.expiry_status === "expiring_soon"
                            ? "status-soon"
                            : "status-fresh"
                    }`}
                  >
                    {b.expiry_status === "expired" ? "Expired" : `${b.days_until_expiry}d left`}
                  </span>
                </div>
                <p className="type-body-small">
                  Exp {b.expiry_date} · Qty {b.quantity} · Buy ${b.purchase_price} / Sell ${b.selling_price}
                </p>
                {Number(b.quantity) > 0 && (
                  <div className="row row-wrap" style={{ gap: 6, marginTop: 4 }}>
                    {b.expiry_status === "expired" ? (
                      <button
                        type="button"
                        className="btn-danger btn-sm"
                        onClick={async () => {
                          await api.applyBatchAction(b.id, "removed_expired", Number(b.quantity));
                          onFlash(`Removed expired stock from ${b.batch_number}.`);
                          onReload(inventory.id);
                        }}
                      >
                        Remove expired
                      </button>
                    ) : (
                      <>
                        <button
                          type="button"
                          className="btn-secondary btn-sm"
                          onClick={async () => {
                            await api.applyBatchAction(b.id, "sold", 1);
                            onFlash(`Marked 1 unit sold from ${b.batch_number}.`);
                            onReload(inventory.id);
                          }}
                        >
                          Sell 1
                        </button>
                        <button
                          type="button"
                          className="btn-secondary btn-sm"
                          onClick={() => onCreateDealForBatch(b)}
                        >
                          Offer discount
                        </button>
                      </>
                    )}
                  </div>
                )}
              </div>
            ))}
          </div>
        )}

        <hr className="divider" />
        <form
          className="stack-sm"
          onSubmit={async (e) => {
            e.preventDefault();
            try {
              await api.createBatch({
                inventory_id: inventory.id,
                batch_number: batchNumber.trim(),
                expiry_date: expiryDate,
                quantity: Number(quantity),
                purchase_price: Number(buyPrice) || 0,
                selling_price: Number(sellPrice),
              });
              setBatchNumber("");
              setExpiryDate("");
              setQuantity("1");
              setSellPrice("");
              onFlash("New batch added without overwriting existing batches.");
              onReload(inventory.id);
            } catch (err) {
              onFlash((err as Error).message, true);
            }
          }}
        >
          <h3 className="type-title-small">Add new batch</h3>
          <div className="list-grid-2">
            <input className="ex-input" required placeholder="Batch number *" value={batchNumber} onChange={(e) => setBatchNumber(e.target.value)} />
            <input className="ex-input" required type="date" value={expiryDate} onChange={(e) => setExpiryDate(e.target.value)} />
          </div>
          <div className="list-grid-2">
            <input className="ex-input" required type="number" min="0.01" step="any" placeholder="Qty *" value={quantity} onChange={(e) => setQuantity(e.target.value)} />
            <input className="ex-input" required type="number" min="0.01" step="any" placeholder="Selling price *" value={sellPrice} onChange={(e) => setSellPrice(e.target.value)} />
          </div>
          <button type="submit" className="btn-primary btn-full">Save batch</button>
        </form>
      </div>
    </div>
  );
}

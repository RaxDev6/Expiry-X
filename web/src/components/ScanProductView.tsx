import { useRef, useState } from "react";
import { api } from "../api";
import type { Category, RecognitionBarcodeResult, RecognitionResult } from "../types";
import { IconCheck, IconScanner, IconSearch, IconUpload, IconWarning } from "./Icons";

interface ScanProductViewProps {
  mode: "consumer" | "seller";
  categories: Category[];
  onSaved: (message: string) => void;
  onError: (message: string) => void;
}

function ConfidencePill({ level }: { level: "high" | "medium" | "low" | "none" }) {
  if (level === "none") return null;
  const cls =
    level === "high" ? "status-fresh" : level === "medium" ? "status-soon" : "status-expired";
  const label = level === "high" ? "High" : level === "medium" ? "Verify" : "Check";
  return <span className={`status-pill ${cls}`}>{label}</span>;
}

export function ScanProductView({ mode, categories, onSaved, onError }: ScanProductViewProps) {
  const fileRef = useRef<HTMLInputElement | null>(null);
  const [barcodeInput, setBarcodeInput] = useState("");
  const [ocrLoading, setOcrLoading] = useState(false);
  const [barcodeLoading, setBarcodeLoading] = useState(false);
  const [saving, setSaving] = useState(false);

  const [ocrResult, setOcrResult] = useState<RecognitionResult | null>(null);
  const [barcodeResult, setBarcodeResult] = useState<RecognitionBarcodeResult | null>(null);
  const [showRawOcr, setShowRawOcr] = useState(false);

  // Editable confirmation fields
  const [name, setName] = useState("");
  const [brand, setBrand] = useState("");
  const [categoryName, setCategoryName] = useState("Food");
  const [barcode, setBarcode] = useState("");
  const [expiryDate, setExpiryDate] = useState("");
  const [mfgDate, setMfgDate] = useState("");
  const [quantity, setQuantity] = useState("1");
  const [unit, setUnit] = useState("unit");
  const [storageLocation, setStorageLocation] = useState("");
  const [price, setPrice] = useState("");
  const [batchNumber, setBatchNumber] = useState("");
  const [purchasePrice, setPurchasePrice] = useState("0");

  const handleImageSelected = async (file: File) => {
    setOcrLoading(true);
    try {
      const res = await api.recognizeImageOcr(file);
      setOcrResult(res);
      if (res.product_name && !name) setName(res.product_name);
      if (res.brand && !brand) setBrand(res.brand);
      if (res.category_name) setCategoryName(res.category_name);
      if (res.expiry_date) setExpiryDate(res.expiry_date);
      if (res.manufacturing_date) setMfgDate(res.manufacturing_date);
      if (res.batch_number && !batchNumber) setBatchNumber(res.batch_number);
      if (res.mrp && !price) setPrice(res.mrp);
      if (!res.ocr_available) {
        onError("Server OCR engine is currently unavailable; enter details manually or use barcode lookup.");
      }
    } catch (e) {
      onError((e as Error).message);
    } finally {
      setOcrLoading(false);
    }
  };

  const handleBarcodeLookup = async () => {
    const code = barcodeInput.trim();
    if (!code) return;
    setBarcodeLoading(true);
    try {
      const res = await api.recognitionBarcodeLookup(code, mode);
      setBarcodeResult(res);
      setBarcode(res.normalized_barcode || code);
      if (res.found) {
        if (res.name && !name) setName(res.name);
        if (res.brand && !brand) setBrand(res.brand);
        if (res.category_name) setCategoryName(res.category_name);
        if (res.default_unit) setUnit(res.default_unit);
      }
    } catch (e) {
      onError((e as Error).message);
    } finally {
      setBarcodeLoading(false);
    }
  };

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || !expiryDate.trim()) {
      onError("Product name and expiry date are required.");
      return;
    }
    setSaving(true);
    try {
      if (mode === "consumer") {
        await api.createConsumerProduct({
          name: name.trim(),
          brand: brand.trim() || undefined,
          category_name: categoryName,
          expiry_date: expiryDate.trim(),
          quantity: Math.max(0.01, Number(quantity) || 1),
          unit: unit.trim() || "unit",
          storage_location: storageLocation.trim() || undefined,
          estimated_value: price.trim() || undefined,
          barcode: barcode.trim() || undefined,
        });
        onSaved(`Saved "${name.trim()}" to your tracked products.`);
      } else {
        await api.createInventory({
          name: name.trim(),
          brand: brand.trim() || undefined,
          category_name: categoryName,
          barcode: barcode.trim() || undefined,
          unit: unit.trim() || "unit",
          initial_batch_number: batchNumber.trim() || `B-${Date.now().toString().slice(-4)}`,
          initial_expiry_date: expiryDate.trim(),
          initial_manufacturing_date: mfgDate.trim() || undefined,
          initial_quantity: Math.max(0.01, Number(quantity) || 1),
          initial_purchase_price: Number(purchasePrice) || 0,
          initial_selling_price: Math.max(0.01, Number(price) || 1),
        });
        onSaved(`Added "${name.trim()}" and initial batch to store inventory.`);
      }
      setName("");
      setBrand("");
      setBarcode("");
      setBarcodeInput("");
      setExpiryDate("");
      setMfgDate("");
      setQuantity("1");
      setStorageLocation("");
      setPrice("");
      setBatchNumber("");
      setOcrResult(null);
      setBarcodeResult(null);
    } catch (err) {
      onError((err as Error).message);
    } finally {
      setSaving(false);
    }
  };

  const categoryNames =
    categories.length > 0
      ? categories.map((c) => c.name)
      : ["Food", "Beverages", "Medicines", "Cosmetics", "Personal care", "Household", "Other"];

  return (
    <section className="stack-lg" style={{ maxWidth: 820 }}>
      <div className="list-grid-2">
        {/* Barcode Lookup */}
        <div className="ex-card">
          <div className="row" style={{ gap: 8 }}>
            <IconScanner size={20} style={{ color: "var(--md-primary)" }} />
            <h2 className="type-title-medium">Barcode Lookup</h2>
          </div>
          <p className="type-body-small">
            Enter an EAN, UPC, or QR code to look up product details and check for duplicates.
          </p>
          <div className="row" style={{ gap: 8 }}>
            <input
              className="ex-input flex-1"
              placeholder="e.g. 8901262010016"
              value={barcodeInput}
              onChange={(e) => setBarcodeInput(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === "Enter") {
                  e.preventDefault();
                  void handleBarcodeLookup();
                }
              }}
            />
            <button
              type="button"
              className="btn-secondary"
              disabled={barcodeLoading || !barcodeInput.trim()}
              onClick={handleBarcodeLookup}
            >
              <IconSearch size={16} />
              {barcodeLoading ? "..." : "Lookup"}
            </button>
          </div>
          {barcodeResult && (
            <div className={barcodeResult.duplicate_found ? "warning-banner" : "type-body-small"}>
              {barcodeResult.duplicate_found
                ? `Existing record found: ${barcodeResult.existing_record_name || barcodeResult.barcode}. Review before saving.`
                : barcodeResult.found
                  ? `Matched from ${barcodeResult.source}: ${barcodeResult.name || barcodeResult.barcode}`
                  : "Barcode not in catalog — scan the label or enter details below."}
            </div>
          )}
        </div>

        {/* Label Photo OCR */}
        <div className="ex-card">
          <div className="row" style={{ gap: 8 }}>
            <IconUpload size={20} style={{ color: "var(--md-primary)" }} />
            <h2 className="type-title-medium">Label OCR Extraction</h2>
          </div>
          <p className="type-body-small">
            Upload or capture a photo of the product packaging. Images are analyzed in memory and not stored.
          </p>
          <input
            ref={fileRef}
            type="file"
            accept="image/*"
            capture="environment"
            hidden
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) void handleImageSelected(file);
              e.target.value = "";
            }}
          />
          <div className="scan-dropzone">
            {ocrLoading ? (
              <>
                <div className="spinner" />
                <span className="type-body-small">Extracting dates &amp; product text...</span>
              </>
            ) : (
              <>
                <button
                  type="button"
                  className="btn-primary"
                  onClick={() => fileRef.current?.click()}
                >
                  <IconUpload size={18} />
                  Upload / Take label photo
                </button>
                <span className="type-label-small" style={{ color: "var(--md-on-surface-variant)" }}>
                  Detects EXP, USE BY, BEST BEFORE, MFG/PKD, MRP &amp; Batch
                </span>
              </>
            )}
          </div>
        </div>
      </div>

      {/* Extraction warnings & unlabeled dates */}
      {ocrResult && (ocrResult.warnings.length > 0 || ocrResult.is_already_expired) && (
        <div className={`warning-banner ${ocrResult.is_already_expired ? "expired" : ""}`}>
          <div className="row" style={{ gap: 6, marginBottom: 4 }}>
            <IconWarning size={16} />
            <strong>
              {ocrResult.is_already_expired
                ? "Product appears already expired"
                : "Double-check extracted dates against packaging"}
            </strong>
          </div>
          {ocrResult.warnings.map((w, idx) => (
            <div key={idx}>• {w}</div>
          ))}
        </div>
      )}

      {ocrResult && ocrResult.unlabeled_date_candidates.length > 0 && (
        <div className="ex-card">
          <span className="type-label-medium">Unlabeled dates detected — tap to assign as Expiry:</span>
          <div className="chip-row chip-row-wrap">
            {ocrResult.unlabeled_date_candidates.map((cand) => (
              <button
                key={`${cand.parsed_date}-${cand.raw_token}`}
                type="button"
                className={`filter-chip ${expiryDate === cand.parsed_date ? "active" : ""}`}
                onClick={() => setExpiryDate(cand.parsed_date)}
              >
                EXP: {cand.parsed_date}
              </button>
            ))}
          </div>
        </div>
      )}

      {/* Confirmation Form */}
      <form className="ex-card stack-md" onSubmit={handleSave}>
        <div className="row-between">
          <h2 className="type-title-medium">
            {mode === "consumer" ? "Confirm & Save Product" : "Confirm & Add Inventory Batch"}
          </h2>
          {ocrResult && (
            <button
              type="button"
              className="btn-text btn-sm"
              onClick={() => setShowRawOcr((v) => !v)}
            >
              {showRawOcr ? "Hide raw OCR" : "View raw OCR"}
            </button>
          )}
        </div>

        {showRawOcr && ocrResult?.raw_text && (
          <pre
            style={{
              margin: 0,
              padding: 12,
              borderRadius: "var(--shape-sm)",
              background: "var(--md-surface-variant)",
              fontSize: 12,
              whiteSpace: "pre-wrap",
              color: "var(--md-on-surface-variant)",
            }}
          >
            {ocrResult.raw_text}
          </pre>
        )}

        <div className="list-grid-2">
          <div className="field-group">
            <div className="row-between">
              <label className="field-label" htmlFor="scan-name">Product name *</label>
              {ocrResult && <ConfidencePill level={ocrResult.product_name_confidence} />}
            </div>
            <input
              id="scan-name"
              className="ex-input"
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Product name"
            />
          </div>
          <div className="field-group">
            <div className="row-between">
              <label className="field-label" htmlFor="scan-brand">Brand</label>
              {ocrResult && <ConfidencePill level={ocrResult.brand_confidence} />}
            </div>
            <input
              id="scan-brand"
              className="ex-input"
              value={brand}
              onChange={(e) => setBrand(e.target.value)}
              placeholder="Brand (optional)"
            />
          </div>
        </div>

        <div className="field-group">
          <span className="field-label">Category</span>
          <div className="chip-row chip-row-wrap">
            {categoryNames.map((cat) => (
              <button
                key={cat}
                type="button"
                className={`filter-chip ${categoryName.toLowerCase() === cat.toLowerCase() ? "active" : ""}`}
                onClick={() => setCategoryName(cat)}
              >
                {cat}
              </button>
            ))}
          </div>
        </div>

        <div className="list-grid-2">
          <div className="field-group">
            <div className="row-between">
              <label className="field-label" htmlFor="scan-exp">Expiry date *</label>
              {ocrResult && <ConfidencePill level={ocrResult.expiry_confidence} />}
            </div>
            <input
              id="scan-exp"
              className="ex-input"
              type="date"
              required
              value={expiryDate}
              onChange={(e) => setExpiryDate(e.target.value)}
            />
          </div>
          <div className="field-group">
            <div className="row-between">
              <label className="field-label" htmlFor="scan-mfg">Manufacturing date (MFG/PKD)</label>
              {ocrResult && <ConfidencePill level={ocrResult.manufacturing_confidence} />}
            </div>
            <input
              id="scan-mfg"
              className="ex-input"
              type="date"
              value={mfgDate}
              onChange={(e) => setMfgDate(e.target.value)}
            />
          </div>
        </div>

        <div className="list-grid-2">
          <div className="field-group">
            <label className="field-label" htmlFor="scan-qty">Quantity *</label>
            <input
              id="scan-qty"
              className="ex-input"
              type="number"
              min="0.01"
              step="any"
              required
              value={quantity}
              onChange={(e) => setQuantity(e.target.value)}
            />
          </div>
          <div className="field-group">
            <label className="field-label" htmlFor="scan-unit">Unit</label>
            <input
              id="scan-unit"
              className="ex-input"
              value={unit}
              onChange={(e) => setUnit(e.target.value)}
            />
          </div>
        </div>

        <div className="list-grid-2">
          <div className="field-group">
            <label className="field-label" htmlFor="scan-barcode">Barcode</label>
            <input
              id="scan-barcode"
              className="ex-input"
              value={barcode}
              onChange={(e) => setBarcode(e.target.value)}
              placeholder="EAN / UPC / QR"
            />
          </div>
          {mode === "consumer" ? (
            <div className="field-group">
              <label className="field-label" htmlFor="scan-storage">Storage location</label>
              <input
                id="scan-storage"
                className="ex-input"
                value={storageLocation}
                onChange={(e) => setStorageLocation(e.target.value)}
                placeholder="Fridge, Pantry, Medicine Box"
              />
            </div>
          ) : (
            <div className="field-group">
              <label className="field-label" htmlFor="scan-batch">Batch number</label>
              <input
                id="scan-batch"
                className="ex-input"
                value={batchNumber}
                onChange={(e) => setBatchNumber(e.target.value)}
                placeholder="Auto if blank"
              />
            </div>
          )}
        </div>

        {mode === "seller" && (
          <div className="list-grid-2">
            <div className="field-group">
              <label className="field-label" htmlFor="scan-buy">Purchase price</label>
              <input
                id="scan-buy"
                className="ex-input"
                type="number"
                min="0"
                step="any"
                value={purchasePrice}
                onChange={(e) => setPurchasePrice(e.target.value)}
              />
            </div>
            <div className="field-group">
              <label className="field-label" htmlFor="scan-sell">Selling price / MRP *</label>
              <input
                id="scan-sell"
                className="ex-input"
                type="number"
                min="0.01"
                step="any"
                required
                value={price}
                onChange={(e) => setPrice(e.target.value)}
              />
            </div>
          </div>
        )}

        <button type="submit" className="btn-primary btn-lg btn-full" disabled={saving}>
          <IconCheck size={18} />
          {saving
            ? "Saving..."
            : mode === "consumer"
              ? "Save product"
              : "Save inventory & batch"}
        </button>
      </form>
    </section>
  );
}

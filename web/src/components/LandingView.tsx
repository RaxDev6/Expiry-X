import { AndroidDownloadButton } from "./AndroidDownloadButton";
import {
  IconBell,
  IconCalendar,
  IconInventory,
  IconMoon,
  IconScanner,
  IconSun,
} from "./Icons";

interface LandingViewProps {
  isDarkActive: boolean;
  onToggleTheme: () => void;
  onOpenSignIn: () => void;
  onOpenRegister: () => void;
  onBrowseDeals: () => void;
}

const CORE_FEATURES = [
  {
    icon: IconScanner,
    title: "Barcode & OCR scanning",
    description:
      "Scan packaging labels to detect barcodes, manufacturing dates, and expiry dates with manual confirmation.",
  },
  {
    icon: IconCalendar,
    title: "Expiry tracking & calendar",
    description:
      "Monitor upcoming expirations across household products or store stock with clear Fresh, Soon, Today, and Expired statuses.",
  },
  {
    icon: IconBell,
    title: "Automated reminders",
    description:
      "Receive duplicate-free alerts before products expire, synchronized with your ExpiryX Android app.",
  },
  {
    icon: IconInventory,
    title: "Batch inventory management",
    description:
      "Track multiple seller batches with independent expiry dates, CSV bulk import, stock logs, and waste analytics.",
  },
];

export function LandingView({
  isDarkActive,
  onToggleTheme,
  onOpenSignIn,
  onOpenRegister,
  onBrowseDeals,
}: LandingViewProps) {
  return (
    <div className="landing-shell">
      <header className="landing-header">
        <div className="brand">
          <span className="brand-mark">
            <IconInventory size={20} />
          </span>
          <span>ExpiryX</span>
        </div>
        <div className="row" style={{ gap: 8 }}>
          <button
            type="button"
            className="icon-btn"
            aria-label={isDarkActive ? "Switch to light mode" : "Switch to dark mode"}
            onClick={onToggleTheme}
          >
            {isDarkActive ? <IconSun size={20} /> : <IconMoon size={20} />}
          </button>
          <button type="button" className="btn-secondary btn-sm" onClick={onOpenSignIn}>
            Sign in
          </button>
        </div>
      </header>

      <main className="landing-main">
        <section className="landing-hero">
          <div className="brand-mark brand-mark-lg">
            <IconInventory size={32} />
          </div>
          <h1 className="type-display-small">Track expiry dates before waste happens.</h1>
          <p className="type-body-large" style={{ color: "var(--md-on-surface-variant)" }}>
            ExpiryX helps households stay ahead of expiration dates and helps businesses manage
            batch inventory, monitor near-expiry stock, and reduce product wastage.
          </p>

          <div className="landing-actions">
            <button type="button" className="btn-primary btn-lg flex-1" onClick={onOpenRegister}>
              Create account
            </button>
            <button type="button" className="btn-secondary btn-lg flex-1" onClick={onOpenSignIn}>
              Sign in
            </button>
          </div>

          <button type="button" className="btn-text btn-sm" onClick={onBrowseDeals}>
            Browse near-expiry deals (secondary)
          </button>
        </section>

        <section className="landing-features" aria-label="Core ExpiryX capabilities">
          {CORE_FEATURES.map((feat) => {
            const Icon = feat.icon;
            return (
              <div key={feat.title} className="ex-card">
                <div className="feature-icon-box">
                  <Icon size={20} />
                </div>
                <h2 className="type-title-medium">{feat.title}</h2>
                <p className="type-body-small">{feat.description}</p>
              </div>
            );
          })}
        </section>

        <section style={{ maxWidth: 680, width: "100%", margin: "0 auto" }}>
          <AndroidDownloadButton variant="card" />
        </section>
      </main>

      <footer className="landing-footer">
        <div className="landing-footer-inner">
          <span>ExpiryX — Smart Product Expiry Tracking &amp; Inventory Management</span>
          <span>Synchronized across Web &amp; Android</span>
        </div>
      </footer>
    </div>
  );
}

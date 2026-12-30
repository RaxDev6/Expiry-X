import { AndroidDownloadButton } from "./AndroidDownloadButton";
import { GoogleGLogo, IconInventory, IconMoon, IconSun } from "./Icons";

interface LandingViewProps {
  isDarkActive: boolean;
  googleLoading: boolean;
  googleConfigured: boolean;
  authError: string | null;
  onToggleTheme: () => void;
  onGoogleSignIn: () => void;
  onOpenEmailSignIn: () => void;
  onOpenRegister: () => void;
}

/**
 * Mirrors Android LoginScreen.kt:
 * Centered ExpiryX brand mark -> tagline -> Official "Continue with Google" button ->
 * subtle email fallback link.
 */
export function LandingView({
  isDarkActive,
  googleLoading,
  googleConfigured,
  authError,
  onToggleTheme,
  onGoogleSignIn,
  onOpenEmailSignIn,
  onOpenRegister,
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
        <button
          type="button"
          className="icon-btn"
          aria-label={isDarkActive ? "Switch to light mode" : "Switch to dark mode"}
          onClick={onToggleTheme}
        >
          {isDarkActive ? <IconSun size={20} /> : <IconMoon size={20} />}
        </button>
      </header>

      <main
        className="landing-main"
        style={{
          justifyContent: "center",
          maxWidth: 460,
          paddingTop: 24,
          paddingBottom: 40,
        }}
      >
        <section className="landing-hero" style={{ width: "100%", gap: 14 }}>
          <div className="brand-mark brand-mark-lg">
            <IconInventory size={32} />
          </div>
          <h1 className="type-display-small">ExpiryX</h1>
          <p
            className="type-body-large"
            style={{ color: "var(--md-on-surface-variant)", maxWidth: 360 }}
          >
            Track expiry dates before waste happens. Sign in securely with your Google account.
          </p>

          <div style={{ width: "100%", marginTop: 18 }}>
            <button
              type="button"
              className="btn-google"
              disabled={googleLoading}
              onClick={onGoogleSignIn}
            >
              {googleLoading ? (
                <>
                  <span className="spinner spinner-sm" />
                  <span>Connecting to Google...</span>
                </>
              ) : (
                <>
                  <GoogleGLogo size={20} />
                  <span>Continue with Google</span>
                </>
              )}
            </button>
          </div>

          {!googleConfigured && !authError && (
            <p
              className="type-body-small"
              style={{ color: "var(--status-soon-fg)", marginTop: 4 }}
            >
              Add VITE_FIREBASE_* keys in web/.env.local or Vercel Environment Variables to enable
              Google Sign-In.
            </p>
          )}

          {authError && (
            <p className="error-text" role="alert" style={{ marginTop: 4 }}>
              {authError}
            </p>
          )}

          <hr className="divider" style={{ marginTop: 20, marginBottom: 4 }} />

          <div className="row" style={{ gap: 12, flexWrap: "wrap", justifyContent: "center" }}>
            <button type="button" className="btn-text btn-sm" onClick={onOpenEmailSignIn}>
              Have an existing email account?
            </button>
            <button type="button" className="btn-text btn-sm" onClick={onOpenRegister}>
              Create email account
            </button>
          </div>
        </section>

        <section style={{ width: "100%", marginTop: 8 }}>
          <AndroidDownloadButton variant="compact" />
        </section>
      </main>
    </div>
  );
}

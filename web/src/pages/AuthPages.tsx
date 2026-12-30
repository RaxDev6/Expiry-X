import { useState } from "react";
import { api, setTokens } from "../api";
import type { User } from "../types";

interface AuthViewProps {
  onAuthenticated: (user: User, needsRoleSelection: boolean) => void;
}

export function AuthPage({ onAuthenticated }: AuthViewProps) {
  const [mode, setMode] = useState<"login" | "register">("login");
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [phone, setPhone] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setLoading(true);
    try {
      const data =
        mode === "login"
          ? await api.login(email.trim(), password)
          : await api.registerConsumer({
              full_name: fullName.trim(),
              email: email.trim(),
              phone: phone.trim() || undefined,
              password,
              confirm_password: confirmPassword
            });
      setTokens(data.access_token, data.refresh_token);
      onAuthenticated(data.user, data.needs_role_selection || !data.user.is_setup_complete);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Authentication failed");
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="auth-center">
      <div className="card auth-card stack" style={{ maxWidth: 440 }}>
        <div>
          <div className="brand" style={{ padding: 0, marginBottom: 8 }}>
            ExpiryX
          </div>
          <h1 className="page-title">
            {mode === "login" ? "Welcome back" : "Create your Consumer account"}
          </h1>
          <p className="page-subtitle">
            {mode === "login"
              ? "Sign in to manage expiry dates and discover deals."
              : "Track products, get timely reminders, and reduce waste."}
          </p>
        </div>

        <form className="stack" onSubmit={handleSubmit}>
          {mode === "register" && (
            <>
              <div>
                <label className="label">Full name</label>
                <input
                  className="input"
                  value={fullName}
                  onChange={(e) => setFullName(e.target.value)}
                  required
                />
              </div>
              <div>
                <label className="label">Phone (optional)</label>
                <input
                  className="input"
                  value={phone}
                  onChange={(e) => setPhone(e.target.value)}
                />
              </div>
            </>
          )}
          <div>
            <label className="label">Email</label>
            <input
              className="input"
              type="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              required
            />
          </div>
          <div>
            <label className="label">Password</label>
            <input
              className="input"
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
              minLength={mode === "register" ? 8 : 1}
            />
          </div>
          {mode === "register" && (
            <div>
              <label className="label">Confirm password</label>
              <input
                className="input"
                type="password"
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                required
                minLength={8}
              />
            </div>
          )}
          {error && <div className="error-text">{error}</div>}
          <button className="btn btn-primary" type="submit" disabled={loading}>
            {loading ? "Please wait..." : mode === "login" ? "Sign in" : "Create account"}
          </button>
        </form>

        <button
          type="button"
          className="btn btn-secondary"
          onClick={() => {
            setMode(mode === "login" ? "register" : "login");
            setError(null);
          }}
        >
          {mode === "login" ? "New to ExpiryX? Create a Consumer account" : "Already have an account? Sign in"}
        </button>
      </div>
    </div>
  );
}

export function RoleSelectionPage({ onRoleSaved }: { onRoleSaved: (user: User) => void }) {
  const [selected, setSelected] = useState<"consumer" | "seller" | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleContinue = async () => {
    if (!selected) return;
    setLoading(true);
    setError(null);
    try {
      const data = await api.selectRole(selected);
      setTokens(data.access_token, data.refresh_token);
      onRoleSaved(data.user);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save role");
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="auth-center">
      <div className="auth-card stack" style={{ gap: 24 }}>
        <div>
          <h1 className="page-title" style={{ fontSize: 30 }}>
            Welcome to ExpiryX
          </h1>
          <p className="page-subtitle" style={{ fontSize: 16 }}>
            How would you like to use ExpiryX?
          </p>
        </div>

        <div className="grid-2">
          <button
            type="button"
            className={`role-card ${selected === "consumer" ? "selected" : ""}`}
            onClick={() => setSelected("consumer")}
            style={{ textAlign: "left" }}
          >
            <strong style={{ fontSize: 17 }}>Consumer</strong>
            <span className="muted" style={{ fontSize: 14 }}>
              Track products, manage expiry dates and discover deals.
            </span>
          </button>
          <button
            type="button"
            className={`role-card ${selected === "seller" ? "selected" : ""}`}
            onClick={() => setSelected("seller")}
            style={{ textAlign: "left" }}
          >
            <strong style={{ fontSize: 17 }}>Seller</strong>
            <span className="muted" style={{ fontSize: 14 }}>
              Manage inventory, monitor expiry dates and list deals.
            </span>
          </button>
        </div>

        {error && <div className="error-text">{error}</div>}
        <button
          className="btn btn-primary"
          disabled={!selected || loading}
          onClick={handleContinue}
        >
          {loading ? "Saving..." : "Continue"}
        </button>
      </div>
    </div>
  );
}

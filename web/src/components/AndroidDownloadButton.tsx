import { useCallback, useEffect, useState } from "react";
import {
  fetchLatestAndroidRelease,
  formatFileSize,
  type AndroidReleaseState,
} from "../githubRelease";
import { IconAndroid, IconDownload, IconError, IconRefresh } from "./Icons";

interface AndroidDownloadButtonProps {
  variant?: "card" | "compact";
  className?: string;
}

export function AndroidDownloadButton({
  variant = "card",
  className = "",
}: AndroidDownloadButtonProps) {
  const [state, setState] = useState<AndroidReleaseState | null>(null);
  const [loading, setLoading] = useState(true);

  const loadRelease = useCallback(async (forceRefresh = false) => {
    setLoading(true);
    const result = await fetchLatestAndroidRelease({ forceRefresh });
    setState(result);
    setLoading(false);
  }, []);

  useEffect(() => {
    let active = true;
    (async () => {
      const result = await fetchLatestAndroidRelease();
      if (!active) return;
      setState(result);
      setLoading(false);
    })();
    return () => {
      active = false;
    };
  }, []);

  if (variant === "compact") {
    return (
      <div className={`android-dl-compact ${className}`.trim()}>
        {loading ? (
          <div className="android-dl-compact-status" role="status" aria-live="polite">
            <span className="android-dl-spinner" aria-hidden="true" />
            <span>Checking APK...</span>
          </div>
        ) : state?.status === "available" ? (
          <a
            href={state.downloadUrl}
            download={state.assetName}
            rel="noopener noreferrer"
            className="android-dl-compact-btn"
            aria-label={`Download for Android ${state.version} ARM64 APK`}
          >
            <IconAndroid size={17} />
            <span className="android-dl-compact-text">
              <span className="android-dl-compact-title">Download for Android</span>
              <span className="android-dl-compact-version">
                Latest version: {state.version}
              </span>
            </span>
            <IconDownload size={15} className="android-dl-compact-arrow" />
          </a>
        ) : state?.status === "no-release" || state?.status === "no-arm64-asset" ? (
          <div className="android-dl-compact-message" role="status">
            <IconAndroid size={16} />
            <span>
              {state.status === "no-arm64-asset"
                ? `No ARM64 APK for ${state.version}`
                : "No ARM64 release yet"}
            </span>
          </div>
        ) : (
          <div className="android-dl-compact-error" role="status">
            <span className="android-dl-compact-error-label">
              {state?.status === "rate-limited" ? "Rate limited" : "Release check failed"}
            </span>
            <button
              type="button"
              className="android-dl-retry-link"
              onClick={() => loadRelease(true)}
            >
              <IconRefresh size={12} />
              Retry
            </button>
          </div>
        )}
      </div>
    );
  }

  return (
    <section
      className={`android-dl-card ${className}`.trim()}
      aria-label="Download ExpiryX for Android"
    >
      <div className="android-dl-card-main">
        <div className="android-dl-icon-box" aria-hidden="true">
          <IconAndroid size={22} />
        </div>
        <div className="android-dl-copy">
          <h2 className="android-dl-title">Download for Android</h2>
          {loading ? (
            <p className="android-dl-meta" role="status" aria-live="polite">
              <span className="android-dl-spinner" aria-hidden="true" />
              Checking latest release...
            </p>
          ) : state?.status === "available" ? (
            <p className="android-dl-meta">
              <span>Latest version: {state.version}</span>
              <span className="android-dl-chip">ARM64</span>
              {state.fileSizeBytes > 0 && (
                <span className="android-dl-size">{formatFileSize(state.fileSizeBytes)}</span>
              )}
            </p>
          ) : state?.status === "no-release" || state?.status === "no-arm64-asset" ? (
            <p className="android-dl-meta" role="status">
              {state.message}
            </p>
          ) : (
            <p className="android-dl-meta android-dl-meta-error" role="status">
              <IconError size={14} />
              <span>{state?.message ?? "Unable to check for the latest release."}</span>
            </p>
          )}
        </div>
      </div>

      <div className="android-dl-actions">
        {loading ? (
          <button type="button" className="btn-secondary btn-sm" disabled>
            Checking...
          </button>
        ) : state?.status === "available" ? (
          <a
            href={state.downloadUrl}
            download={state.assetName}
            rel="noopener noreferrer"
            className="btn-primary android-dl-btn"
            aria-label={`Download ExpiryX ${state.version} ARM64 APK directly`}
          >
            <IconDownload size={16} />
            <span>Download APK</span>
          </a>
        ) : state?.status === "rate-limited" || state?.status === "error" ? (
          <button
            type="button"
            className="btn-secondary btn-sm android-dl-btn"
            onClick={() => loadRelease(true)}
          >
            <IconRefresh size={14} />
            <span>Retry</span>
          </button>
        ) : null}
      </div>
    </section>
  );
}

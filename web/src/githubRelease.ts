export const GITHUB_OWNER = "RaxDev6";
export const GITHUB_REPO = "Expiry-X";
export const GITHUB_RELEASES_LATEST_URL = `https://api.github.com/repos/${GITHUB_OWNER}/${GITHUB_REPO}/releases/latest`;

const CACHE_KEY = `expiryx_android_release_cache_v1_${GITHUB_OWNER}_${GITHUB_REPO}`;
const SUCCESS_CACHE_TTL_MS = 5 * 60 * 1000; // 5 minutes
const EMPTY_CACHE_TTL_MS = 2 * 60 * 1000; // 2 minutes
const AUTO_SYNC_INTERVAL_MS = 5 * 60 * 1000; // 5 minutes
const STALE_ON_FOCUS_MS = 60 * 1000; // 1 minute

export interface GitHubReleaseAsset {
  id: number;
  name: string;
  content_type?: string;
  size: number;
  state?: string;
  browser_download_url: string;
}

export interface GitHubRelease {
  id: number;
  tag_name: string;
  name?: string | null;
  draft: boolean;
  prerelease: boolean;
  published_at?: string | null;
  assets: GitHubReleaseAsset[];
}

export type AndroidReleaseState =
  | {
      status: "available";
      version: string;
      tagName: string;
      assetName: string;
      downloadUrl: string;
      fileSizeBytes: number;
      publishedAt: string | null;
      cached: boolean;
    }
  | {
      status: "no-release";
      message: string;
      cached: boolean;
    }
  | {
      status: "no-arm64-asset";
      version: string;
      tagName: string;
      message: string;
      cached: boolean;
    }
  | {
      status: "rate-limited";
      message: string;
      resetAt: number | null;
    }
  | {
      status: "error";
      message: string;
    };

interface CachedPayload {
  timestamp: number;
  ttlMs: number;
  etag?: string | null;
  data: AndroidReleaseState;
}

const ALLOWED_APK_CONTENT_TYPES = new Set([
  "application/vnd.android.package-archive",
  "application/octet-stream",
  "application/apk",
  "application/x-android-package",
]);

type ReleaseListener = (state: AndroidReleaseState) => void;

let memoryCache: CachedPayload | null = null;
let lastKnownState: AndroidReleaseState | null = null;
let rateLimitedUntil: number | null = null;
let inflightRequest: Promise<AndroidReleaseState> | null = null;
const listeners = new Set<ReleaseListener>();
let autoSyncTimer: number | null = null;
let autoSyncAttached = false;

/**
 * Formats a GitHub release tag (e.g. "1.2.0" or "v1.2.0") consistently as "v1.2.0".
 */
export function formatVersionTag(tagName: string): string {
  const trimmed = tagName.trim();
  if (!trimmed) return "";
  return trimmed.startsWith("v") || trimmed.startsWith("V") ? `v${trimmed.slice(1)}` : `v${trimmed}`;
}

/**
 * Formats byte count into a human-readable size (e.g. "18.4 MB").
 */
export function formatFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return "";
  const units = ["B", "KB", "MB", "GB"];
  let value = bytes;
  let unitIndex = 0;
  while (value >= 1024 && unitIndex < units.length - 1) {
    value /= 1024;
    unitIndex += 1;
  }
  return `${value >= 10 || unitIndex === 0 ? Math.round(value) : value.toFixed(1)} ${units[unitIndex]}`;
}

function isValidGitHubAssetUrl(rawUrl: string): boolean {
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== "https:") return false;
    const host = parsed.hostname.toLowerCase();
    return host === "github.com" || host === "objects.githubusercontent.com";
  } catch {
    return false;
  }
}

/**
 * Strictly selects the published release ARM64 APK asset from a GitHub release.
 * Rejects universal APKs, AABs, debug APKs, and non-ARM64 ABI builds.
 */
export function selectArm64ApkAsset(assets: GitHubReleaseAsset[]): GitHubReleaseAsset | null {
  if (!Array.isArray(assets) || assets.length === 0) return null;

  const candidates = assets.filter((asset) => {
    if (!asset || typeof asset.name !== "string" || typeof asset.browser_download_url !== "string") {
      return false;
    }

    // Ignore incomplete/unverified uploads if GitHub provides the state field.
    if (asset.state && asset.state.toLowerCase() !== "uploaded") {
      return false;
    }

    const name = asset.name.toLowerCase();

    // Must be an APK file (never .aab or other artifacts).
    if (!name.endsWith(".apk")) return false;
    if (name.includes(".aab")) return false;

    // Validate asset MIME type metadata when provided.
    if (asset.content_type) {
      const normalizedType = asset.content_type.split(";")[0].trim().toLowerCase();
      if (normalizedType && !ALLOWED_APK_CONTENT_TYPES.has(normalizedType)) {
        return false;
      }
    }

    // Explicitly reject universal, debug, and non-ARM64 builds.
    if (
      name.includes("universal") ||
      name.includes("debug") ||
      name.includes("armeabi") ||
      name.includes("x86") ||
      name.includes("mips")
    ) {
      return false;
    }

    // Must explicitly target ARM64 architecture.
    const isArm64 =
      name.includes("arm64-v8a") ||
      name.includes("arm64_v8a") ||
      /\barm64\b/.test(name) ||
      /(^|[-_.])arm64([-_.]|$)/.test(name) ||
      name.includes("aarch64");
    if (!isArm64) return false;

    // Must use a valid HTTPS GitHub asset download URL.
    if (!isValidGitHubAssetUrl(asset.browser_download_url)) {
      return false;
    }

    // Must have a positive byte size if reported.
    if (typeof asset.size === "number" && asset.size <= 0) {
      return false;
    }

    return true;
  });

  if (candidates.length === 0) return null;

  // Prefer signed release builds over unsigned builds, then prefer exact "arm64-v8a" naming.
  candidates.sort((a, b) => {
    const aName = a.name.toLowerCase();
    const bName = b.name.toLowerCase();

    const aUnsigned = aName.includes("unsigned") ? 1 : 0;
    const bUnsigned = bName.includes("unsigned") ? 1 : 0;
    if (aUnsigned !== bUnsigned) return aUnsigned - bUnsigned;

    const aExactAbi = aName.includes("arm64-v8a") ? 0 : 1;
    const bExactAbi = bName.includes("arm64-v8a") ? 0 : 1;
    if (aExactAbi !== bExactAbi) return aExactAbi - bExactAbi;

    const aRelease = aName.includes("release") ? 0 : 1;
    const bRelease = bName.includes("release") ? 0 : 1;
    if (aRelease !== bRelease) return aRelease - bRelease;

    return b.size - a.size;
  });

  return candidates[0];
}

function readCachedPayload(allowExpired = false): CachedPayload | null {
  const now = Date.now();
  if (memoryCache && (allowExpired || now - memoryCache.timestamp < memoryCache.ttlMs)) {
    return memoryCache;
  }

  try {
    const raw = window.localStorage.getItem(CACHE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as CachedPayload;
    if (!parsed || typeof parsed.timestamp !== "number" || typeof parsed.ttlMs !== "number" || !parsed.data) {
      return null;
    }
    if (!allowExpired && now - parsed.timestamp >= parsed.ttlMs) {
      return null;
    }
    memoryCache = parsed;
    return parsed;
  } catch {
    return null;
  }
}

function readCache(): AndroidReleaseState | null {
  const payload = readCachedPayload(false);
  return payload ? markCached(payload.data) : null;
}

function markCached(state: AndroidReleaseState): AndroidReleaseState {
  if (state.status === "available" || state.status === "no-release" || state.status === "no-arm64-asset") {
    return { ...state, cached: true };
  }
  return state;
}

function notifyListeners(state: AndroidReleaseState): void {
  lastKnownState = state;
  listeners.forEach((listener) => {
    try {
      listener(state);
    } catch {
      // Keep notifying other subscribers if one throws.
    }
  });
}

function writeCache(data: AndroidReleaseState, ttlMs: number, etag?: string | null): void {
  const payload: CachedPayload = {
    timestamp: Date.now(),
    ttlMs,
    etag: etag ?? null,
    data,
  };
  memoryCache = payload;
  try {
    window.localStorage.setItem(CACHE_KEY, JSON.stringify(payload));
  } catch {
    // Ignore storage quota or private browsing errors.
  }
}

function refreshCacheTimestamp(payload: CachedPayload, ttlMs: number, etag?: string | null): AndroidReleaseState {
  const updated: CachedPayload = {
    timestamp: Date.now(),
    ttlMs,
    etag: etag ?? payload.etag ?? null,
    data: markCached(payload.data),
  };
  memoryCache = updated;
  try {
    window.localStorage.setItem(CACHE_KEY, JSON.stringify(updated));
  } catch {
    // Ignore storage quota or private browsing errors.
  }
  return updated.data;
}

function isCacheStale(maxAgeMs: number): boolean {
  const payload = readCachedPayload(true);
  if (!payload) return true;
  return Date.now() - payload.timestamp >= maxAgeMs;
}

function parseRateLimitReset(headers: Headers): number | null {
  const resetHeader = headers.get("x-ratelimit-reset");
  if (!resetHeader) return null;
  const epochSeconds = Number(resetHeader);
  return Number.isFinite(epochSeconds) && epochSeconds > 0 ? epochSeconds * 1000 : null;
}

export function formatResetTime(resetAt: number | null): string | null {
  if (!resetAt) return null;
  const remainingMs = resetAt - Date.now();
  if (remainingMs <= 0) return "shortly";
  const mins = Math.ceil(remainingMs / 60000);
  if (mins <= 1) return "in about 1 minute";
  return `in about ${mins} minutes`;
}

/**
 * Fetches the latest published (non-draft, non-prerelease) GitHub release for ExpiryX
 * and resolves its ARM64 APK direct download asset URL.
 *
 * Uses ETag conditional requests (`If-None-Match`) during background revalidation so
 * unchanged `304 Not Modified` responses do not count against GitHub's rate limit.
 */
export async function fetchLatestAndroidRelease(options?: {
  forceRefresh?: boolean;
  background?: boolean;
}): Promise<AndroidReleaseState> {
  const forceRefresh = options?.forceRefresh === true;
  const background = options?.background === true;

  if (!forceRefresh && !background) {
    const cached = readCache();
    if (cached) {
      notifyListeners(cached);
      return cached;
    }
    if (inflightRequest) return inflightRequest;
  }

  if (background) {
    if (inflightRequest) return inflightRequest;
    if (rateLimitedUntil && Date.now() < rateLimitedUntil) {
      if (lastKnownState) return lastKnownState;
    }
  }

  const cachedPayload = readCachedPayload(true);
  const requestHeaders: Record<string, string> = {
    Accept: "application/vnd.github+json",
  };
  // Use ETag conditional revalidation for automatic background checks.
  if (!forceRefresh && cachedPayload?.etag) {
    requestHeaders["If-None-Match"] = cachedPayload.etag;
  }

  const request = (async (): Promise<AndroidReleaseState> => {
    try {
      const response = await fetch(GITHUB_RELEASES_LATEST_URL, {
        method: "GET",
        headers: requestHeaders,
        cache: "no-store",
      });

      const responseEtag = response.headers.get("etag");

      if (response.status === 304 && cachedPayload) {
        rateLimitedUntil = null;
        const ttlMs =
          cachedPayload.data.status === "available" ? SUCCESS_CACHE_TTL_MS : EMPTY_CACHE_TTL_MS;
        const refreshed = refreshCacheTimestamp(cachedPayload, ttlMs, responseEtag);
        notifyListeners(refreshed);
        return refreshed;
      }

      if (response.status === 404) {
        rateLimitedUntil = null;
        const result: AndroidReleaseState = {
          status: "no-release",
          message: "No published Android release is available yet.",
          cached: false,
        };
        writeCache(result, EMPTY_CACHE_TTL_MS, responseEtag);
        notifyListeners(result);
        return result;
      }

      if (response.status === 403 || response.status === 429) {
        const remaining = response.headers.get("x-ratelimit-remaining");
        const isRateLimit = response.status === 429 || remaining === "0";
        if (isRateLimit) {
          const resetAt = parseRateLimitReset(response.headers);
          rateLimitedUntil = resetAt ?? Date.now() + 5 * 60 * 1000;
          const resetText = formatResetTime(resetAt);
          if (background && lastKnownState?.status === "available") {
            return lastKnownState;
          }
          const result: AndroidReleaseState = {
            status: "rate-limited",
            resetAt,
            message: resetText
              ? `GitHub API rate limit reached. Try again ${resetText}.`
              : "GitHub API rate limit reached. Please try again in a few minutes.",
          };
          notifyListeners(result);
          return result;
        }
        if (background && lastKnownState?.status === "available") {
          return lastKnownState;
        }
        const result: AndroidReleaseState = {
          status: "error",
          message: "Unable to access GitHub releases right now.",
        };
        notifyListeners(result);
        return result;
      }

      if (!response.ok) {
        if (background && lastKnownState?.status === "available") {
          return lastKnownState;
        }
        const result: AndroidReleaseState = {
          status: "error",
          message: `GitHub API returned an error (${response.status}).`,
        };
        notifyListeners(result);
        return result;
      }

      rateLimitedUntil = null;
      const release = (await response.json()) as GitHubRelease;

      if (!release || release.draft || release.prerelease || !release.tag_name) {
        const result: AndroidReleaseState = {
          status: "no-release",
          message: "No published Android release is available yet.",
          cached: false,
        };
        writeCache(result, EMPTY_CACHE_TTL_MS, responseEtag);
        notifyListeners(result);
        return result;
      }

      const version = formatVersionTag(release.tag_name);
      const arm64Asset = selectArm64ApkAsset(release.assets || []);

      if (!arm64Asset) {
        const result: AndroidReleaseState = {
          status: "no-arm64-asset",
          version,
          tagName: release.tag_name,
          message: `Release ${version} does not include an ARM64 APK yet.`,
          cached: false,
        };
        writeCache(result, EMPTY_CACHE_TTL_MS, responseEtag);
        notifyListeners(result);
        return result;
      }

      const result: AndroidReleaseState = {
        status: "available",
        version,
        tagName: release.tag_name,
        assetName: arm64Asset.name,
        downloadUrl: arm64Asset.browser_download_url,
        fileSizeBytes: arm64Asset.size,
        publishedAt: release.published_at ?? null,
        cached: false,
      };
      writeCache(result, SUCCESS_CACHE_TTL_MS, responseEtag);
      notifyListeners(result);
      return result;
    } catch {
      if (background && lastKnownState?.status === "available") {
        return lastKnownState;
      }
      const result: AndroidReleaseState = {
        status: "error",
        message: "Could not reach GitHub to check for the latest Android release.",
      };
      notifyListeners(result);
      return result;
    } finally {
      inflightRequest = null;
    }
  })();

  if (!forceRefresh) {
    inflightRequest = request;
  }

  return request;
}

function handleVisibilityChange(): void {
  if (document.visibilityState === "visible" && isCacheStale(STALE_ON_FOCUS_MS)) {
    void fetchLatestAndroidRelease({ background: true });
  }
}

function handleWindowFocus(): void {
  if (isCacheStale(STALE_ON_FOCUS_MS)) {
    void fetchLatestAndroidRelease({ background: true });
  }
}

function handleWindowOnline(): void {
  void fetchLatestAndroidRelease({ background: true });
}

function handleStorageEvent(event: StorageEvent): void {
  if (event.key !== CACHE_KEY || !event.newValue) return;
  try {
    const parsed = JSON.parse(event.newValue) as CachedPayload;
    if (!parsed?.data) return;
    memoryCache = parsed;
    notifyListeners(markCached(parsed.data));
  } catch {
    // Ignore malformed storage updates.
  }
}

function startAutoSync(): void {
  if (autoSyncAttached || typeof window === "undefined") return;
  autoSyncAttached = true;

  autoSyncTimer = window.setInterval(() => {
    if (document.visibilityState === "visible") {
      void fetchLatestAndroidRelease({ background: true });
    }
  }, AUTO_SYNC_INTERVAL_MS);

  document.addEventListener("visibilitychange", handleVisibilityChange);
  window.addEventListener("focus", handleWindowFocus);
  window.addEventListener("online", handleWindowOnline);
  window.addEventListener("storage", handleStorageEvent);
}

function stopAutoSync(): void {
  if (!autoSyncAttached || typeof window === "undefined") return;
  autoSyncAttached = false;

  if (autoSyncTimer !== null) {
    window.clearInterval(autoSyncTimer);
    autoSyncTimer = null;
  }

  document.removeEventListener("visibilitychange", handleVisibilityChange);
  window.removeEventListener("focus", handleWindowFocus);
  window.removeEventListener("online", handleWindowOnline);
  window.removeEventListener("storage", handleStorageEvent);
}

/**
 * Subscribes a UI component to the shared latest-release state and enables
 * automatic background syncing (periodic polling, focus/visibility revalidation,
 * reconnect sync, and cross-tab storage sync) with a single shared coordinator.
 */
export function subscribeAndroidRelease(listener: ReleaseListener): () => void {
  listeners.add(listener);
  startAutoSync();

  const cached = readCache();
  if (cached) {
    lastKnownState = cached;
    listener(cached);
    if (isCacheStale(STALE_ON_FOCUS_MS)) {
      void fetchLatestAndroidRelease({ background: true });
    }
  } else if (lastKnownState) {
    listener(lastKnownState);
    void fetchLatestAndroidRelease({ background: true });
  } else {
    void fetchLatestAndroidRelease();
  }

  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      stopAutoSync();
    }
  };
}

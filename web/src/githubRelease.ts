export const GITHUB_OWNER = "RaxDev6";
export const GITHUB_REPO = "Expiry-X";
export const GITHUB_RELEASES_LATEST_URL = `https://api.github.com/repos/${GITHUB_OWNER}/${GITHUB_REPO}/releases/latest`;

const CACHE_KEY = `expiryx_android_release_cache_v1_${GITHUB_OWNER}_${GITHUB_REPO}`;
const SUCCESS_CACHE_TTL_MS = 10 * 60 * 1000; // 10 minutes
const EMPTY_CACHE_TTL_MS = 2 * 60 * 1000; // 2 minutes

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
  data: AndroidReleaseState;
}

const ALLOWED_APK_CONTENT_TYPES = new Set([
  "application/vnd.android.package-archive",
  "application/octet-stream",
  "application/apk",
  "application/x-android-package",
]);

let memoryCache: CachedPayload | null = null;
let inflightRequest: Promise<AndroidReleaseState> | null = null;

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

function readCache(): AndroidReleaseState | null {
  const now = Date.now();
  if (memoryCache && now - memoryCache.timestamp < memoryCache.ttlMs) {
    return markCached(memoryCache.data);
  }

  try {
    const raw = window.localStorage.getItem(CACHE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as CachedPayload;
    if (!parsed || typeof parsed.timestamp !== "number" || typeof parsed.ttlMs !== "number" || !parsed.data) {
      return null;
    }
    if (now - parsed.timestamp >= parsed.ttlMs) {
      window.localStorage.removeItem(CACHE_KEY);
      return null;
    }
    memoryCache = parsed;
    return markCached(parsed.data);
  } catch {
    return null;
  }
}

function markCached(state: AndroidReleaseState): AndroidReleaseState {
  if (state.status === "available" || state.status === "no-release" || state.status === "no-arm64-asset") {
    return { ...state, cached: true };
  }
  return state;
}

function writeCache(data: AndroidReleaseState, ttlMs: number): void {
  const payload: CachedPayload = {
    timestamp: Date.now(),
    ttlMs,
    data,
  };
  memoryCache = payload;
  try {
    window.localStorage.setItem(CACHE_KEY, JSON.stringify(payload));
  } catch {
    // Ignore storage quota or private browsing errors.
  }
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
 */
export async function fetchLatestAndroidRelease(options?: {
  forceRefresh?: boolean;
}): Promise<AndroidReleaseState> {
  const forceRefresh = options?.forceRefresh === true;

  if (!forceRefresh) {
    const cached = readCache();
    if (cached) return cached;
    if (inflightRequest) return inflightRequest;
  }

  const request = (async (): Promise<AndroidReleaseState> => {
    try {
      const response = await fetch(GITHUB_RELEASES_LATEST_URL, {
        method: "GET",
        headers: {
          Accept: "application/vnd.github+json",
        },
        cache: forceRefresh ? "no-store" : "default",
      });

      if (response.status === 404) {
        const result: AndroidReleaseState = {
          status: "no-release",
          message: "No published Android release is available yet.",
          cached: false,
        };
        writeCache(result, EMPTY_CACHE_TTL_MS);
        return result;
      }

      if (response.status === 403 || response.status === 429) {
        const remaining = response.headers.get("x-ratelimit-remaining");
        const isRateLimit = response.status === 429 || remaining === "0";
        if (isRateLimit) {
          const resetAt = parseRateLimitReset(response.headers);
          const resetText = formatResetTime(resetAt);
          return {
            status: "rate-limited",
            resetAt,
            message: resetText
              ? `GitHub API rate limit reached. Try again ${resetText}.`
              : "GitHub API rate limit reached. Please try again in a few minutes.",
          };
        }
        return {
          status: "error",
          message: "Unable to access GitHub releases right now.",
        };
      }

      if (!response.ok) {
        return {
          status: "error",
          message: `GitHub API returned an error (${response.status}).`,
        };
      }

      const release = (await response.json()) as GitHubRelease;

      if (!release || release.draft || release.prerelease || !release.tag_name) {
        const result: AndroidReleaseState = {
          status: "no-release",
          message: "No published Android release is available yet.",
          cached: false,
        };
        writeCache(result, EMPTY_CACHE_TTL_MS);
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
        writeCache(result, EMPTY_CACHE_TTL_MS);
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
      writeCache(result, SUCCESS_CACHE_TTL_MS);
      return result;
    } catch {
      return {
        status: "error",
        message: "Could not reach GitHub to check for the latest Android release.",
      };
    } finally {
      inflightRequest = null;
    }
  })();

  if (!forceRefresh) {
    inflightRequest = request;
  }

  return request;
}

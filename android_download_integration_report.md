# ExpiryX — Dynamic Android Download Button Integration Report

## 1. Repository & GitHub API Configuration

- **Detected Git Remote:** `https://github.com/RaxDev6/Expiry-X.git`
- **Owner / Repository:** `RaxDev6` / `Expiry-X`
- **Public Releases Endpoint:** `https://api.github.com/repos/RaxDev6/Expiry-X/releases/latest`
- **Authentication:** None (public GitHub API only; no tokens or secrets used)
- **Request Header:** `Accept: application/vnd.github+json`

GitHub's `/releases/latest` endpoint returns only the latest published release (excluding drafts and prereleases). As an extra safeguard, the client also verifies `draft === false` and `prerelease === false` before accepting a release.

## 2. ARM64 APK Selection Logic

Based on `android/app/build.gradle.kts`, ExpiryX builds ABI splits with `include("arm64-v8a")` and `isUniversalApk = true`. The release workflow (`.github/workflows/android-release.yml`) uploads `android/app/build/outputs/apk/release/*.apk` to GitHub Releases on `v*` tag pushes.

In `web/src/githubRelease.ts`, `selectArm64ApkAsset()` applies strict filtering:

- Requires `state === "uploaded"` when GitHub provides asset state metadata.
- Requires filename ending with `.apk` (rejects `.aab` and non-APK assets).
- Validates `content_type` when present (allows `application/vnd.android.package-archive`, `application/octet-stream`, `application/apk`, `application/x-android-package`).
- Explicitly rejects filenames containing `universal`, `debug`, `armeabi`, `x86`, or `mips`.
- Requires an ARM64 identifier (`arm64-v8a`, `arm64_v8a`, `arm64`, or `aarch64`).
- Validates that `browser_download_url` is an HTTPS URL hosted on `github.com` or `objects.githubusercontent.com`.
- Requires positive asset byte size when reported.
- Tie-breaking prefers signed release APKs over `-unsigned` APKs, exact `arm64-v8a` naming, and `release` naming.
- Uses the exact `browser_download_url` returned by GitHub — no hardcoded version or download URL.

## 3. UI & Design System Integration

Implemented without redesigning the website, reusing ExpiryX's Material 3 CSS variables (`--md-primary`, `--md-on-primary`, `--md-primary-container`, `--md-surface`, `--md-outline-variant`, `--md-error`, `--shape-md`, `--shape-lg`, and spacing tokens) for both light and dark themes:

- **Desktop (`>= 1024px`):** Compact **Download for Android** button inside the persistent sidebar footer (`.android-dl-compact`), showing `Download for Android` and `Latest version: vX.X.X`.
- **Mobile & Tablet (`< 1024px`):** Responsive card banner at the bottom of `<main className="app-content">` (`.android-dl-card.android-dl-mobile-only`), showing the Android icon, **Download for Android**, `Latest version: vX.X.X`, `ARM64` badge, file size, and direct **Download APK** button.
- **Direct Download Behavior:** Uses a native `<a href={browser_download_url} download={assetName} rel="noopener noreferrer">` element so clicking directly initiates the APK download from GitHub without redirecting to the GitHub releases page.
- **Icons:** Added `IconAndroid` to `web/src/components/Icons.tsx` matching the existing stroke style, paired with the existing `IconDownload`, `IconRefresh`, and `IconError` icons.

## 4. Loading, Error Handling & Caching

- **Loading state:** Shows a subtle spinner and status text (`Checking APK...` / `Checking latest release...`).
- **No published release (`404` or draft/prerelease):** Displays `"No published Android release is available yet."` with no download button.
- **Release missing ARM64 APK:** Displays `"Release vX.X.X does not include an ARM64 APK yet."` with no download button.
- **Rate limit (`429` or `403` with `X-RateLimit-Remaining: 0`):** Displays a clear rate-limit message including approximate reset time when `X-RateLimit-Reset` is provided, plus a **Retry** button.
- **Network / API error:** Displays a clear error message with a **Retry** button (which bypasses the cache via `forceRefresh: true`).
- **Caching:**
  - In-memory cache + in-flight request deduplication (prevents duplicate requests on mount/re-render).
  - `localStorage` persistence with **10-minute TTL** for valid releases and **2-minute TTL** for empty/missing-asset responses.
  - Errors and rate limits are not cached.

## 5. Modified & Created Files

- **Created:** [githubRelease.ts](file:///C:/projects/expiry%20x/web/src/githubRelease.ts) — GitHub Releases API client, strict ARM64 asset selector, rate-limit handling, and caching.
- **Created:** [AndroidDownloadButton.tsx](file:///C:/projects/expiry%20x/web/src/components/AndroidDownloadButton.tsx) — Responsive `compact` and `card` download button component covering all states.
- **Modified:** [Icons.tsx](file:///C:/projects/expiry%20x/web/src/components/Icons.tsx) — Added `IconAndroid` icon component.
- **Modified:** [styles.css](file:///C:/projects/expiry%20x/web/src/styles.css) — Added scoped `.android-dl-*` styles using existing ExpiryX theme tokens.
- **Modified:** [App.tsx](file:///C:/projects/expiry%20x/web/src/App.tsx) — Rendered `<AndroidDownloadButton variant="compact" />` in the desktop sidebar footer and `<AndroidDownloadButton variant="card" className="android-dl-mobile-only" />` at the bottom of `<main>`.

No backend files, Android build files, APKs, GitHub releases, or deployments were modified or created.

## 6. Verification Status

Per the project's development rule, builds, TypeScript compilation, and automated tests were **not** executed. Please run the web build and verify the 7 scenarios below manually:

1. **Latest release detection:** Confirm `https://api.github.com/repos/RaxDev6/Expiry-X/releases/latest` is called and drafts/prereleases are ignored.
2. **ARM64 asset selection:** Confirm `app-arm64-v8a-release.apk` is chosen while `app-universal-release.apk`, debug APKs, and `.aab` files are ignored.
3. **Version display:** Confirm `Latest version: vX.X.X` matches the published GitHub release `tag_name`.
4. **Actual download URL:** Confirm clicking downloads directly from `browser_download_url` (never the releases page) on both Android and desktop browsers.
5. **Missing ARM64 APK handling:** Confirm no fake download button is shown when a release has no ARM64 APK or when no release is published (`404`).
6. **API failure & rate-limit handling:** Confirm a clear message and working **Retry** button appear when offline, on HTTP 5xx, or on HTTP 403/429 rate limits.
7. **Mobile and desktop layouts:** Confirm the compact button renders cleanly in the desktop sidebar (`>= 1024px`) and the card banner renders cleanly on tablet/mobile (`< 1024px`) in both light and dark modes.

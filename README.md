# Meloder

On-device Android media inspector and downloader built with **Kotlin**, **Jetpack Compose**, and **Material 3**.

Meloder uses a quiet, true-black monochrome interface (`#000000` canvas, `#F5F5F5` inverted pill actions, `#222222` hairlines, `#333333` thread connectors, system sans-serif typography) with zero ads, zero external backend servers, and scoped Android `MediaStore` storage.

---

## Features

- **Multi-link & Share-Sheet intake** — paste a single URL, multiple URLs in threaded rows, or share directly from other apps via `ACTION_SEND`.
- **On-device extraction & muxing** — powered by [`youtubedl-android`](https://github.com/yausername/youtubedl-android) (`library` + `ffmpeg` `0.18.1`, embedded Python, FFmpeg, and QuickJS) plus direct native HTTP extractors for supported image/carousel/public posts.
- **Format & quality presets** — Video (`Best`, `1080p`, `720p`, `480p`, preferring H.264 + AAC MP4), Audio (`M4A`, `MP3`), GIF (`Convert to .gif` via 2-pass `palettegen`/`paletteuse` or `Keep .mp4`), and original-resolution images.
- **Carousel & gallery selector** — inspect multi-item posts, pick individual slides or select all, and track grouped batch downloads visually in the Downloads tab.
- **Persistent queue** — Room-backed queue executed via WorkManager foreground `dataSync` slots (configurable `1–3` concurrent downloads on standard devices), with progress, speed/ETA, pause, cancel, retry, open (`ACTION_VIEW`), share (`ACTION_SEND`), and optional file deletion.
- **Scoped `MediaStore` storage (Android 10+ / `minSdk 29`)** — no legacy storage permissions required:
  - Videos → `Movies/Meloder/<Platform>/`
  - Images & GIFs → `Pictures/Meloder/<Platform>/`
  - Audio → `Music/Meloder/<Platform>/`
- **Privacy-first optional cookies** — import Netscape `cookies.txt` (shared or per-platform via SAF file picker). Files live strictly in app-private `files/cookies`, are never logged, are excluded from Android cloud backup & device transfer, and all cookie toggles default **OFF**.
- **In-app engine & app updates** — manual `yt-dlp` engine updates (`Stable` / `Nightly` channel) and manual GitHub Releases update checks (`Alfinpratamaa/meloder`).

### Low-RAM / Low-Spec Android Discipline

Meloder is tuned to stay smooth and avoid OOM/LMKD kills on 2–3 GB RAM devices alongside Python/`yt-dlp` and FFmpeg subprocesses:

- **Lazy engine startup** — `YoutubeDL` and `FFmpeg` initialize only when first needed, not during `Application.onCreate()`.
- **Low-RAM concurrency cap** — devices with `ActivityManager.isLowRamDevice` or `<= 3 GiB` total RAM automatically cap concurrent download slots to `1`.
- **Serialized FFmpeg GIF transcodes** — guarded by a `Mutex` with `-threads 2`, capped output width (`360px` low-RAM / `480px` standard), and a bounded 40-line stderr ring buffer.
- **Bounded memory & streaming I/O** — fixed `16 KiB` copy buffers for downloads and `MediaStore` commits, `4 MiB` cap on extractor HTML/JSON responses, `512 KiB` cap on update-check responses, and Room/notification progress throttled to `>= 400 ms` or `>= 2%` delta.
- **Capped image decoding** — Coil 3 uses explicit downsampled target sizes (`720x720` hero, `320x320` carousel tiles, `256x256` queue rows), `RGB_565` on low-RAM devices, capped memory (`12%` low-RAM / `18%` standard) & `50 MB` disk caches, and clears memory cache in `onTrimMemory`.

---

## Supported Platforms & Honest Caveats

| Platform | Engine Path | Supported Media | Optional Cookies | Known Caveats |
| --- | --- | --- | --- | --- |
| **YouTube** | `yt-dlp` (QuickJS auto-injected) | Videos, Shorts, audio extraction (`M4A`/`MP3`) | Yes (`youtube.com`) | Uses QuickJS JS runtime bundled by `youtubedl-android`. Some videos may fail due to upstream PO-token / bot-check restrictions or anti-abuse throttling; age-/member-gated videos may require user-supplied cookies (use a burner account). Live/upcoming streams and DRM content are rejected. |
| **TikTok** | `yt-dlp` primary for video; native SSR rehydration for photo slideshows & fallback | Videos, photo slideshows (+ optional music MP3) | Yes (`tiktok.com`) | Short links (`vm.tiktok.com`, `vt.tiktok.com`, `/t/`) are resolved before extraction. Upstream anti-bot changes can require updating the `yt-dlp` engine. Live streams are rejected. |
| **Instagram** | Native `/embed/captioned/` primary for `/p/` images & carousels; `yt-dlp` primary for Reels/TV | Posts, carousels, Reels, TV | Yes (`instagram.com`) | Public posts work best; Stories always require imported cookies and may still be rate-limited or gated. Instagram periodically changes embed/GraphQL markup. |
| **X (Twitter)** | Native Syndication API primary; `yt-dlp` fallback | Videos, photos (`name=orig`), animated GIFs (`GIF`/`MP4`) | Yes (`x.com`) | `twitter.com`, `mobile.*`, and `t.co` links are supported. Spaces/broadcasts and protected tweets are unsupported. |
| **Threads** | Native public SSR (`data-sjs` + OpenGraph fallback) | Public video, image, and carousel posts | **No** (public-only) | Strictly public-only — cookies are never sent to Threads. Private, deleted, or login-walled posts fail cleanly without prompting for cookies. |

### Known Packaging Caveat (`youtubedl-android:0.18.1`)

- **16 KB page-size alignment:** `youtubedl-android:0.18.1` bundles native binaries (including `libwebp` inside the packaged libraries) that may not yet be 16 KB-aligned on newer Android 15/16 devices enforcing strict 16 KB ELF alignment. APKs also enable `useLegacyPackaging = true` and `android:extractNativeLibs="true"` so `libpython.so`, `libffmpeg.so`, `libffprobe.so`, `libqjs.so`, and `.zip.so` payloads extract to `nativeLibraryDir` as required by `youtubedl-android`.
- **No DRM/paywall bypass:** Meloder does not bypass DRM, paywalls, private accounts, or geo-restrictions. Always respect platform terms and creators' rights.
- **Cookies safety:** If you choose to import `cookies.txt` for age-gated or bot-checked public media, prefer a dedicated burner account rather than your primary account.

---

## Requirements

- **JDK 17** (Eclipse Temurin recommended)
- **Android SDK** Platform `36` (`platforms;android-36`), Build-Tools `36.0.0` (`build-tools;36.0.0`), and `platform-tools`
- **Gradle 8.14.9** (via included `./gradlew` wrapper)
- **Toolchain:** AGP `8.13.2` · Kotlin `2.3.21` · KSP `2.3.16` · Compose BOM `2026.06.01` · `minSdk 29` · `compileSdk / targetSdk 36`

---

## Local Build & Verification

```bash
# Run Android Lint, JVM unit tests, and assemble all debug APKs
./gradlew lintDebug testDebugUnitTest assembleDebug

# Run only JVM unit tests
./gradlew testDebugUnitTest

# Assemble release APKs (unsigned unless KEYSTORE_* env vars are set)
./gradlew assembleRelease
```

ABI-split and universal APKs are output under `app/build/outputs/apk/<buildType>/`:

- `app-arm64-v8a-<buildType>.apk`
- `app-armeabi-v7a-<buildType>.apk`
- `app-x86_64-<buildType>.apk`
- `app-universal-<buildType>.apk`

Each split uses a unique collision-free version code (`baseVersionCode * 10 + offset`: universal `+0`, `armeabi-v7a` `+1`, `arm64-v8a` `+2`, `x86_64` `+3`).

---

## CI/CD & Signed Releases

GitHub Actions (`.github/workflows/android.yml`) runs two jobs:

1. **`Build, Lint & Test (Debug)`** — runs on pushes to `main`/`master` and pull requests. Executes `./gradlew lintDebug testDebugUnitTest assembleDebug --stacktrace` and uploads debug APKs plus lint/unit-test reports.
2. **`Build & Publish Signed Release`** — runs on tag pushes matching `v*`. Decodes the release keystore from GitHub Secrets, runs `./gradlew lintRelease testReleaseUnitTest assembleRelease --stacktrace`, renames APKs to `meloder-<tag>-<abi>.apk`, generates `SHA256SUMS.txt`, publishes a GitHub Release, and deletes the temporary keystore in `if: always()`.

### 1. Generate a Release Keystore

Run once locally and **store the `.jks` file and passwords safely offline** (never commit them to git):

```bash
keytool -genkeypair -v \
  -keystore meloder-release.jks \
  -storetype PKCS12 \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -alias meloder
```

### 2. Base64-Encode the Keystore

- **Linux (GNU `base64`):**
  ```bash
  base64 -w 0 meloder-release.jks > meloder-release.jks.b64
  ```
- **macOS (BSD `base64`):**
  ```bash
  base64 -i meloder-release.jks | tr -d '\n' > meloder-release.jks.b64
  ```

### 3. Add GitHub Actions Secrets

Go to **Repository → Settings → Secrets and variables → Actions → New repository secret** and add:

| Secret Name | Value |
| --- | --- |
| `KEYSTORE_BASE64` | Full single-line contents of `meloder-release.jks.b64` |
| `KEYSTORE_PASSWORD` | Store password entered when creating `meloder-release.jks` |
| `KEY_ALIAS` | Key alias (e.g. `meloder`) |
| `KEY_PASSWORD` | Key password (same as store password for PKCS12 keystores) |

Delete `meloder-release.jks.b64` after uploading it to GitHub Secrets.

### 4. Cut a Release

1. Bump `baseVersionCode` and `versionName` in `app/build.gradle.kts` (e.g. `0.2.0`), commit, and push to `main`.
2. Tag and push:
   ```bash
   git tag v0.2.0
   git push origin v0.2.0
   ```
3. Wait for the `Build & Publish Signed Release` job to attach all 4 APKs and `SHA256SUMS.txt` to the GitHub Release.

---

## License

No license file has been added yet (`TBD`).

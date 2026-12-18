<div align="center">
  <img src="docs/images/app_icon.jpg" alt="PairSync Logo" width="112" style="border-radius: 24px;" />
  <h1>PairSync</h1>
  <p>
    <strong>Anonymous Multi-Device Session Pairing &amp; Real-Time Request Sync for Android</strong>
  </p>
  <p>
    <img src="https://img.shields.io/badge/Platform-Android%20(API%2024%2B)-22D3EE?style=flat-square&logo=android&logoColor=white" alt="Platform Android" />
    <img src="https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-34D399?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <img src="https://img.shields.io/badge/Sync-Firebase%20Firestore-FBBF24?style=flat-square&logo=firebase&logoColor=black" alt="Firebase Firestore" />
    <img src="https://img.shields.io/badge/Release-GitHub%20Actions%20APK-6366F1?style=flat-square&logo=githubactions&logoColor=white" alt="GitHub Actions APK" />
  </p>
</div>

<p align="center">
  <img src="docs/images/hero_banner.jpg" alt="PairSync Hero Banner" width="100%" />
</p>

---

## Overview

**PairSync** enables instant multi-device pairing and real-time request approval using persistent **Anonymous Device UUIDs (v4)**, scannable **QR codes**, and **6-digit short sync codes**—without requiring per-session usernames or manual pairing credentials.

Once two devices pair into a session, permission prompts, clipboard/data payloads, and remote action triggers flow across devices in real time with instant **Accept / Decline** resolution.

---

## App Showcase

<p align="center">
  <img src="docs/images/showcase.jpg" alt="PairSync UI Showcase — QR Pairing, Live Approval Stream, and Anonymous Device UUID" width="100%" />
</p>

| Hub | Capabilities |
| :--- | :--- |
| **Pair Hub** | Generate a live scannable QR code (`pairsync://join/<code>`) and 6-digit sync code with an `MM:SS` expiration countdown bar, or join via manual code entry / CameraX + ML Kit QR scanner. |
| **Live Sync** | Dispatch `PERMISSION`, `DATA_SYNC`, and `ACTION_TRIGGER` requests and approve or decline incoming requests in real time with spring-animated pairing celebration. |
| **Identity** | Inspect, copy, rename, or rotate the device's local DataStore-persisted **Anonymous UUID v4** and view synced device nodes. |

---

## Architecture & Sync Flow

<p align="center">
  <img src="docs/images/architecture.jpg" alt="PairSync Architecture Flow" width="100%" />
</p>

1. **Local Anonymous Identity (`DeviceIdentityStore`)** — Generates and persists a `UUID v4` and editable device alias locally via Jetpack DataStore Preferences.
2. **Ephemeral Session Pairing (`PairSyncRepository`)** — Hosts create a 6-digit session in Firestore with a 15-minute `expiresAt` timestamp and live countdown timer; peers join via CameraX + ML Kit QR scanning or short code entry.
3. **Real-Time Approval Stream (`Firestore snapshots()`)** — Requests are streamed live and locked upon `accepted` / `rejected` resolution via zero-trust Firestore Security Rules.
4. **Network Resilience (`NetworkConnectivityMonitor`)** — Uses `ConnectivityManager.NetworkCallback` to display animated offline and `"Back online — real-time sync resumed"` status banners.

---

## Tech Stack

- **Language & Concurrency:** Kotlin, Coroutines, `StateFlow`, `callbackFlow`
- **UI & Design:** Jetpack Compose, Material Design 3, Custom Bundled Typography (`Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono`)
- **QR & Camera:** ZXing Core (`QRCodeWriter`), CameraX, ML Kit Barcode Scanning
- **Cloud & Auth:** Firebase Firestore (Enterprise named database), Firebase Auth + Jetpack Credential Manager (Google Sign-In)
- **Persistence:** Jetpack DataStore Preferences

---

## Automated GitHub APK Releases

This repository includes `.github/workflows/release-apk.yml` to test, build, and publish installable APKs automatically as **GitHub Releases**:

1. **Trigger via Tag Push:**
   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```
2. **Or Trigger Manually:** Open **Actions → Release PairSync APK → Run workflow** and enter a version tag (e.g., `v1.0.0`).
3. **Signed Release APKs (Optional):** Add `KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` in **Settings → Secrets and variables → Actions** to automatically include a signed `PairSync-<tag>-release.apk` alongside `PairSync-<tag>-debug.apk` and `SHA256SUMS.txt`.

---

## Local Verification

```bash
# Run local JVM unit tests
./gradlew :app:testDebugUnitTest --tests "com.example.PairSyncLogicTest"

# Build debug APK
./gradlew :app:assembleDebug
```

<div align="center">
  <img src="docs/images/app_icon.jpg" alt="PairSync Logo" width="116" style="border-radius: 26px;" />
  <h1>PairSync</h1>
  <p>
    <strong>Anonymous Multi-Device Session Pairing &amp; Real-Time Request Sync for Android</strong>
  </p>
  <p>
    <img src="https://img.shields.io/badge/Platform-Android%20(API%2024%2B)-22D3EE?style=flat-square&logo=android&logoColor=white" alt="Platform Android" />
    <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
    <img src="https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-34D399?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <img src="https://img.shields.io/badge/Backend-Firebase%20Firestore-FBBF24?style=flat-square&logo=firebase&logoColor=black" alt="Firebase Firestore" />
    <img src="https://img.shields.io/badge/Auth-Credential%20Manager-4285F4?style=flat-square&logo=google&logoColor=white" alt="Google Credential Manager" />
    <img src="https://img.shields.io/badge/CI%2FCD-GitHub%20Actions%20APK-6366F1?style=flat-square&logo=githubactions&logoColor=white" alt="GitHub Actions APK" />
  </p>
  <p>
    <a href="#features">Features</a> •
    <a href="#app-showcase">Showcase</a> •
    <a href="#architecture--sync-flow">Architecture</a> •
    <a href="#firestore-schema--security">Schema &amp; Security</a> •
    <a href="#setup--local-build">Setup</a> •
    <a href="#automated-github-apk-releases">APK Releases</a>
  </p>
</div>

<p align="center">
  <img src="docs/images/hero_banner.jpg" alt="PairSync Hero Banner" width="100%" />
</p>

---

## Overview

**PairSync** is a modern Android application built with **Kotlin** and **Jetpack Compose (Material Design 3)** for low-friction multi-device session pairing and real-time request synchronization.

Each device generates and persists an **Anonymous Device UUID (v4)** locally, pairs with companion devices using a live scannable **QR code** or **6-digit short sync code**, and exchanges permission prompts, clipboard/data payloads, and remote action triggers with instantaneous **Accept / Decline** resolution over **Firebase Firestore**.

---

## App Showcase

<p align="center">
  <img src="docs/images/showcase.jpg" alt="PairSync UI Showcase — QR Pairing, Live Approval Stream, and Anonymous Device UUID" width="100%" />
</p>

| Screen / Tab | Purpose |
| :--- | :--- |
| **Pair Hub** | Host a pairing session with a live QR code (`pairsync://join/<code>`) and 6-digit sync code, watch the `MM:SS` expiry countdown bar, or join via manual code / CameraX + ML Kit QR scanner. |
| **Live Sync** | Compose and dispatch `PERMISSION`, `DATA_SYNC`, and `ACTION_TRIGGER` requests, respond in real time with **Accept / Decline**, and close active sessions cleanly. |
| **Identity** | View, copy, rename, or rotate the local DataStore-persisted **Anonymous UUID v4**, monitor synced device nodes, and manage sign-out safely. |

---

## Features

- **Persistent Anonymous Device UUID v4:** Generated automatically on first launch and stored in Jetpack DataStore Preferences (`DeviceIdentityStore`), with one-tap copy, editable device alias, and safe UUID rotation.
- **Dual Pairing Modes (QR & 6-Digit Code):** Generates high-contrast QR matrices via ZXing (`QRCodeWriter`) alongside a 6-digit short sync code (`789241`), paired with a CameraX + ML Kit Barcode Scanner dialog and manual input fallback.
- **Live Expiry Countdown & Success Celebration:** Active waiting sessions display a real-time `MM:SS` countdown bar (`15:00` TTL) with color transitions and trigger a spring-animated verification dialog upon pairing.
- **Real-Time Approval Stream:** Firestore `.snapshots()` listeners stream `SyncRequest` items instantaneously across paired devices, enforcing immutable terminal states (`accepted` / `rejected`).
- **Offline-to-Online Reconnection Banner:** `ConnectivityManager.NetworkCallback` monitors connectivity changes and displays animated offline and `"Back online — real-time sync resumed"` status banners.
- **Adaptive Layout & Custom Typography:** Supports `enableEdgeToEdge()`, `WindowInsets.safeDrawing`, phone `NavigationBar` / tablet `NavigationRail`, and locally bundled Google Fonts (`Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono`).

---

## Architecture & Sync Flow

<p align="center">
  <img src="docs/images/architecture.jpg" alt="PairSync Architecture Flow" width="100%" />
</p>

PairSync follows **MVVM + Repository** architecture with unidirectional `StateFlow` pipelines:

```text
app/src/main/java/com/example/
├── MainActivity.kt                      # Edge-to-edge host & uid-keyed auth gating
├── auth/
│   ├── AuthScreen.kt                    # Onboarding & Google Sign-In UI
│   └── GoogleAuthHelper.kt              # Credential Manager & NonCancellable sign-out
├── data/
│   ├── local/
│   │   ├── DeviceIdentityStore.kt       # DataStore persistence for UUID v4 & alias
│   │   └── NetworkConnectivityMonitor.kt# ConnectivityManager callbackFlow monitor
│   ├── model/
│   │   └── SyncModels.kt                # @Keep Firestore models & UiState sealed types
│   └── remote/
│       ├── FirestoreErrorHandler.kt     # Structured JSON error diagnostics
│       └── PairSyncRepository.kt        # Firestore queries, pairing, and request mutations
└── ui/
    ├── PairSyncViewModel.kt             # Session & live request StateFlow orchestration
    ├── PairSyncHomeScreen.kt            # Adaptive NavigationBar / NavigationRail shell
    ├── PairingHubTab.kt                 # Host QR/short code & join card
    ├── LiveSyncTab.kt                   # Request composer & Accept/Decline stream
    ├── DeviceIdentityTab.kt             # UUID management & registered device nodes
    ├── PairingAnimations.kt             # MM:SS countdown bar & spring success dialog
    ├── QrCodeUtils.kt                   # ZXing QR matrix builder & Compose Canvas view
    ├── QrScannerDialog.kt               # CameraX + ML Kit QR barcode scanner
    └── theme/                           # Material 3 ColorScheme, Typography, Shapes
```

---

## Firestore Schema & Security

All collections are protected by zero-trust rules in `firestore.rules` (mirrored in `firebase-blueprint.json`):

| Collection Path | Purpose | Access & Integrity Guarantees |
| :--- | :--- | :--- |
| `/pairing_sessions/{sessionId}` | Ephemeral 6-digit pairing rooms (`waiting`, `paired`, `closed`) | `list` restricted to `memberUids`; `get` for members or active non-expired waiting codes; terminal `closed` lock. |
| `/pairing_sessions/{sessionId}/sync_requests/{requestId}` | Cross-device permission, data, and action requests | Denormalized `memberUids`; `pending` → `accepted` / `rejected` one-way transition lock; server timestamps enforced. |
| `/users/{userId}/device_nodes/{deviceId}` | Per-user registry of anonymous device UUIDs | Strictly isolated to `request.auth.uid == userId` with immutable `createdAt` and `deviceId`. |

---

## Tech Stack

| Layer | Technologies |
| :--- | :--- |
| **Language & Async** | Kotlin, Coroutines, Flow (`StateFlow`, `callbackFlow`) |
| **UI Framework** | Jetpack Compose, Material Design 3, Custom Adaptive Layouts |
| **Typography & Icons** | Space Grotesk, Plus Jakarta Sans, JetBrains Mono, Material Symbols Extended |
| **QR & Camera** | ZXing Core `3.5.3`, CameraX `1.5.0`, ML Kit Barcode Scanning `17.3.0` |
| **Cloud & Auth** | Firebase Firestore (Named Enterprise DB), Firebase Auth, Jetpack Credential Manager |
| **Local Storage** | Jetpack DataStore Preferences |

---

## Setup & Local Build

### Prerequisites

- Android Studio (Koala / Ladybug or newer) with **JDK 17** and **Android SDK 37** (`minSdk = 24`)
- A provisioned Firebase project with **Firestore** and **Google Sign-In** enabled (`app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml`)

### Local Commands

1. **Clone the repository:**
   ```bash
   git clone <your-repo-url>
   cd PairSync
   ```

2. **Prepare the debug keystore (if not already present):**
   ```bash
   base64 -d debug.keystore.base64 > debug.keystore
   ```
   > Ensure your debug SHA-1/SHA-256 fingerprints are registered in Firebase Console so Jetpack Credential Manager Google Sign-In succeeds.

3. **Run unit tests:**
   ```bash
   ./gradlew :app:testDebugUnitTest --tests "com.example.PairSyncLogicTest"
   ```

4. **Build a Debug APK:**
   ```bash
   ./gradlew :app:assembleDebug
   ```

5. **Test Firestore Security Rules (optional, requires Firebase CLI & Node.js):**
   ```bash
   firebase emulators:exec --only firestore --project demo-no-project "node --test firestore.test.js"
   ```

---

## Automated GitHub APK Releases

The included `.github/workflows/release.yml` workflow automates testing, building, checksum generation, and publishing GitHub Releases with installable APKs:

1. **Release via Git Tag:**
   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```
2. **Release Manually:** Go to **Actions → Release PairSync APK → Run workflow** and specify a version tag (e.g., `v1.0.0`).
3. **Signed Release APKs & Firebase CI Config (Optional):** Configure these repository secrets under **Settings → Secrets and variables → Actions**:
   - `GOOGLE_SERVICES_JSON` — Contents (or Base64) of `app/google-services.json` so CI APKs include Firebase & Google Sign-In
   - `KEYSTORE_BASE64` — Base64-encoded `.jks` release keystore
   - `STORE_PASSWORD` — Keystore password
   - `KEY_PASSWORD` — Upload key (`upload` alias) password

When configured, each GitHub Release includes `PairSync-<tag>-release.apk`, `PairSync-<tag>-debug.apk`, and `SHA256SUMS.txt`.

---

## Companion Web App (`/web`)

The `/web` directory provides a standalone **React.js + Vite** browser companion connected to the same Firebase project and Firestore database so you can host QR sessions, join via 6-digit sync codes, and accept or decline mobile pairing & permission requests directly from a desktop browser.

```text
web/
├── .env.example              # Pre-configured projectId & named Firestore DB ID
├── index.html
├── package.json              # React 18, Firebase Web SDK v11, qrcode.react, Lucide
├── vite.config.js
└── src/
    ├── firebase.js           # Auth + named Firestore instance initialization
    ├── App.jsx               # QR hosting, code pairing, request composer & Accept/Decline
    ├── styles.css            # Midnight dark + cyan/mint companion styling
    └── utils/
        └── deviceIdentity.js # localStorage-persisted anonymous browser UUID v4
```

### Run the Web Companion Locally

```bash
cd web
cp .env.example .env.local
# Add VITE_FIREBASE_API_KEY and VITE_FIREBASE_APP_ID from Firebase Console -> Web App
npm install
npm run dev
```

### Deploy Web Companion to Vercel

1. Set **Root Directory** to `web` (Framework Preset: `Vite`).
2. Add Environment Variables from `web/.env.example`:
   - `VITE_FIREBASE_API_KEY`
   - `VITE_FIREBASE_APP_ID`
   - `VITE_FIREBASE_AUTH_DOMAIN`
   - `VITE_FIREBASE_PROJECT_ID`
   - `VITE_FIRESTORE_DATABASE_ID`
3. In **Firebase Console → Authentication → Settings → Authorized domains**, add your Vercel domain (e.g., `pair-sync.vercel.app`) so Google Sign-In works in the browser.



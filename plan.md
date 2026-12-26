# MASTER BUILD SPECIFICATION — SwiftPrint Pro (Smart Business & High-Speed Android Print App)

> **CRITICAL ENVIRONMENT CONSTRAINT (READ FIRST):**
> This workspace is on a **CrowdStrike-protected Windows laptop with NO local Java, NO Android SDK, and NO admin rights**.
> - **DO NOT** run `java`, `javac`, `gradle`, `./gradlew`, or `adb` commands in the local terminal.
> - **DO NOT** attempt to generate a binary `gradle-wrapper.jar` locally.
> - Instead, configure `.github/workflows/build-apk.yml` using `gradle/actions/setup-gradle@v6` with an explicit Gradle version so GitHub Actions compiles the APK cleanly in the cloud (`gradle assembleDebug`) on every push.
> - Because you cannot run a local compiler, you MUST strictly double-check all Kotlin imports, Jetpack Compose Material 3 APIs, Room KSP annotations, and Maven dependency versions before finishing each phase so the GitHub Actions build succeeds on the first run.

---

## 1. PROJECT OVERVIEW & GOALS

Build **SwiftPrint Pro**, a native Android application (Kotlin + Jetpack Compose) engineered for fast, reliable, high-volume network printing (supporting Epson EcoTank series, Canon PIXMA, HP, Brother, and any IPP / RAW Port 9100 Wi-Fi printer).

It solves every major weakness of stock manufacturer apps:
1. **True Background Print Queue** (add unlimited jobs back-to-back without waiting for the current print to stop or reopening the app).
2. **Zero-Lost-Track Smart Error Recovery** (handles paper out, paper jam, cover open, ink empty, and Wi-Fi dropouts by tracking the exact printed page and resuming cleanly without reprinting already-printed pages).
3. **In-Built Smart PDF Optimizer & Compressor** (shrinks oversized/scanned PDFs on-device before spooling to eliminate slow inkjet printing delays).
4. **Quick Options Panel + One-Click Saved Presets** (select any PDF → tap 1 preset → instant print).
5. **Business Dashboard & Print Analytics** (live printer status, CMYK ink levels, daily/monthly page counts, color vs. B&W breakdown, cost/revenue tracking, and CSV audit export).
6. **Smart Extra Tools** (Smart Manual Duplex wizard for non-duplex printers, ID Card 2-in-1 Copy, page removal/selection before printing, N-up layout, multi-printer failover, and Android "Share to Queue").

---

## 2. TECH STACK & DEPENDENCIES

- **Language:** Kotlin 2.0.21 (or compatible stable 2.x with KSP)
- **Android Gradle Plugin:** 8.7.3 | **Gradle:** 8.10.2 (installed via GitHub Actions)
- **SDK:** `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`
- **UI:** Jetpack Compose (Material 3), Navigation Compose, Material Icons Extended, Compose Canvas / Lottie animations (`com.airbnb.android:lottie-compose:6.6.0`)
- **Architecture:** MVVM + Clean Layered Architecture (`data`, `domain`, `engine`, `service`, `ui`) + Kotlin Coroutines & StateFlow
- **Persistence:** Room Database (`androidx.room:room-runtime`, `room-ktx`, KSP `room-compiler`) + DataStore Preferences
- **Printing & Network Stack:**
  - `com.hp.jipp:jipp-core:0.7.18` and `com.hp.jipp:jipp-pdl:0.7.18` (IPP packet builder/parser + PWG-Raster / PCLm generation)
  - `com.squareup.okhttp3:okhttp:4.12.0` (IPP HTTP transport with strict connect/read/write timeouts & chunked streaming)
  - Native Android `NsdManager` (mDNS auto-discovery for `_ipp._tcp`, `_ipps._tcp`, `_pdl-datastream._tcp`) + **Direct Static IP** entry (crucial for corporate VLANs where mDNS is blocked)
  - Custom lightweight **SNMPv1/v2c UDP Client** (`java.net.DatagramSocket`, Port 161) querying RFC 3805 Printer MIB OIDs for live ink levels, paper status, jam/cover alerts, and hardware page counters
  - **Multi-Protocol Print Transport**:
    1. **Auto-Negotiate Mode (Default):** Queries IPP `Get-Printer-Attributes` (`document-format-supported`). Uses native `application/pdf` if supported; otherwise streams **PWG-Raster / PCLm** via JIPP-PDL (eliminates printer-side CPU choke on EcoTank/inkjet printers!).
    2. **High-Speed RAW Port 9100 Mode:** Direct TCP socket streaming (supports ESC/P-R raster / PCLm / JPEG fallback) for printers where IPP/IPPS is slow or disabled.
    3. **System Print Fallback:** Optional handoff to Android `PrintManager` if a proprietary driver is required.
- **On-Device PDF Engine:** Native Android `android.graphics.pdf.PdfRenderer` + `android.graphics.pdf.PdfDocument` (zero bloated native NDK dependencies; guarantees small APK size and rock-solid stability).

---

## 3. CORE FEATURES & ENGINEERING SPECIFICATIONS

### A. Smart High-Speed Print Engine & Pipelined Streaming
- **Zero-Crash PDF Handling:** Always read `val totalPages = renderer.pageCount`, clamp all user page ranges strictly within `0 until totalPages`, recycle every `Bitmap` immediately after encoding, and close every `PdfRenderer.Page` and `ParcelFileDescriptor` inside `try/finally` blocks.
- **Pipelined Page Processing:** Use a bounded Kotlin `Channel` (capacity = 2) so while Page `N` is transmitting over Wi-Fi, Page `N+1` is already being compressed/rasterized in the background (`Dispatchers.Default`).
- **Page-by-Page Checkpoint Tracking:** Send jobs with per-page checkpoint awareness (streaming discrete page segments or polling `Get-Job-Attributes` `job-impressions-completed` via IPP + SNMP status verification) and persist `lastConfirmedPage` into Room DB after every completed page.

### B. Best-in-Class Error Handling & Auto-Recovery State Machine
Run the print queue inside a persistent Android **Foreground Service** (`PrintQueueForegroundService`) holding a partial `WakeLock` and `WifiManager.WifiLock` while actively printing so Android never kills the queue when the screen locks or the user switches apps.

**Job State Machine:**
`QUEUED` → `OPTIMIZING` → `CONNECTING` → `PRINTING` → (`PAUSED_ERROR` | `PAUSED_MANUAL_DUPLEX` | `PAUSED_USER`) → `COMPLETED` | `FAILED` | `CANCELLED`

**Specific Faults to Detect & Handle Automatically:**
1. **Paper Empty (`media-empty` / `media-needed` via IPP or SNMP):**
   - Immediately pause queue at exact `lastConfirmedPage`.
   - Fire high-priority notification + in-app alert banner: *"Paper Out on Page X of Y — Load paper to auto-resume."*
   - Poll printer every 3 seconds; once printer reports `idle` + paper loaded, offer 1-tap **"Resume from Page X"** or **"Reprint Page X & Continue"** (plus optional Auto-Resume toggle).
2. **Paper Jam / Cover Open / Ink Empty (`media-jam`, `cover-open`, `marker-supply-empty`):**
   - Pause safely, show clear human-readable recovery instructions, NEVER advance the page pointer past the jammed page, and prompt user to confirm which page to restart from once cleared.
3. **Wi-Fi Drop / Socket Timeout / Printer Reboot:**
   - Monitor `ConnectivityManager.NetworkCallback` + TCP socket exceptions (`SocketTimeoutException`, `ConnectException`, `IOException`).
   - Enter `RECONNECTING` state with exponential backoff (2s → 4s → 8s → 15s, up to configurable retry limit).
   - Once printer IP responds to TCP ping/IPP probe, automatically verify printer state and resume cleanly from `lastConfirmedPage + 1` with **zero lost jobs**.
4. **App Force-Closed / Phone Restarted:**
   - On next app launch, inspect Room DB for any interrupted `PRINTING` / `PAUSED_ERROR` jobs and present a **"Resume Interrupted Queue"** recovery card.

### C. In-Built Smart PDF Optimizer & Compressor (Fix Slow Printing)
- Runs automatically on large/oversized PDFs (configurable auto-trigger threshold, e.g., > 2.0 MB or > 400 KB/page) or manually via quick toggle.
- **Compression Profiles:**
  - **Turbo Fast (150 DPI, JPEG Q65):** Best for text/invoices/forms — up to 85–92% smaller, ultra-fast Wi-Fi transfer and printer spooling.
  - **Balanced Business (200 DPI, JPEG Q78):** Crisp text & graphics — ~65–80% smaller.
  - **High Detail (300 DPI, JPEG Q90):** Charts, IDs, brochures.
  - **Original (Passthrough):** No re-encoding.
- **Smart B&W Color Stripping:** When preset is set to **Black & White / Grayscale**, convert rendered pages to true 8-bit grayscale (`ColorMatrix` saturation = 0) during compression to cut payload size by another ~50% and prevent printers from wasting color ink.
- **Oversize Page Auto-Fit:** Automatically scales oversized blueprints/non-standard PDFs cleanly to the target paper size (A4 / Letter / Legal / A5 / 4x6) with proper aspect ratio preservation and optional margin control.
- **Live UI Feedback:** Display original size vs. optimized size, percentage saved, and estimated time saved before/during spooling.

### D. Quick Options Panel & One-Click Saved Presets
- **Quick Options Dock (Bottom Sheet / Collapsible Panel on Print Screen):**
  - Color Mode: `Color` | `Black & White`
  - Duplex Mode: `Single-Sided` | `Auto 2-Sided (Long Edge)` | `Auto 2-Sided (Short Edge)` | `Smart Manual 2-Sided`
  - Paper Size: `A4`, `Letter`, `Legal`, `A5`, `4x6 Photo`
  - Print Quality: `Draft (Fast)`, `Normal`, `High`
  - Optimization: `Auto Compress`, `Turbo 150 DPI`, `Balanced 200 DPI`, `Original`
  - Layout: `1-up`, `2-in-1`, `4-in-1` (N-up saves paper!)
  - Copies (`1–99`), Page Range (`All`, `Odd Only`, `Even Only`, `Custom e.g. 1-3, 5, 8-10`), Collate toggle
- **One-Click Saved Presets (Stored in Room DB):**
  - Ship with 4 sensible defaults users can edit/delete + unlimited custom presets:
    1. ⚡ *Fast B&W Draft* (B&W, Single, A4, Draft, Turbo Compress)
    2. 📄 *Business Color A4* (Color, Single, A4, Normal, Balanced Compress)
    3. 📖 *Eco 2-Sided Handout* (B&W, Smart/Auto Duplex, 2-in-1, A4)
    4. 🖼️ *Photo 4x6 High* (Color, Single, 4x6, High, Original)
  - **One-Click Workflow:** User taps a PDF (or selects multiple PDFs) → taps any Preset chip → taps **Print / Add to Queue** (or enables **"Instant Queue on Preset Tap"** mode for true 1-tap printing!).

### E. True Multi-Job Print Queue (Non-Blocking)
- Add 1 or 50 PDFs/images into the queue while Job #1 is actively printing.
- **Android Share Target (`ACTION_SEND` & `ACTION_SEND_MULTIPLE`):** Register intent filters for `application/pdf` and `image/*` so sharing from WhatsApp, Telegram, Chrome, Gmail, or File Manager opens a lightweight **Quick Queue Overlay** — pick a preset and tap "Add to Queue" without ever disrupting the currently printing job!
- **Queue Controls:**
  - Drag-and-drop reordering (or Up/Down priority buttons + "Bump to Next").
  - Pause/Resume entire queue or individual jobs.
  - Cancel single job or clear completed jobs.
  - Live per-job progress bar (`Optimizing 60%` → `Printing Page 4/12` → `Completed in 18s`).

### F. Business Dashboard & High-Value Missing Features
1. **Business Analytics Dashboard (Home Screen):**
   - **Live Printer Status Card:** Printer model, IP address, online/offline indicator with ping ms, live **CMYK Ink Level Bars** (with Low Ink warning badge < 15%), and active printer switcher dropdown.
   - **Live Print Counter KPIs:** Today's Pages Printed, This Month's Pages, Color vs. B&W percentage bar, Queue Depth, and Faults Auto-Recovered.
   - **Cost & Revenue Estimator:** User configures cost/price per B&W page and per Color page (currency configurable, default `LKR` / `$`); dashboard calculates daily/monthly printing cost & estimated shop revenue automatically!
   - **Exportable Print Audit Log:** Filterable history of every job (timestamp, filename, printer, preset, pages, B&W/Color, status, estimated cost) with 1-tap **Export to CSV** via Android Share Sheet.
   - **1-Tap Reprint:** Re-queue any recent job directly from history if the cached/source URI is still accessible.
2. **Smart Manual Duplex Wizard (For Non-Duplex Printers like EcoTank L3250):**
   - Automatically splits job into **Pass 1 (Odd Pages: 1, 3, 5...)** → pauses cleanly and shows a clear animated diagram instructing the user how to flip and reinsert the paper stack → user taps **"Continue Even Pages"** → prints **Pass 2 (Even Pages in reverse order)** so the final stack comes out in perfect page order!
3. **Pre-Print PDF Quick Editor & Thumbnail Picker:**
   - Instant page thumbnail grid before printing: tap pages to **exclude unwanted/blank pages** (saves ink & paper!), rotate individual pages 90°, or reorder pages.
4. **Quick ID Card 2-in-1 Print Tool:**
   - Capture/pick Front and Back images of an ID card / NIC → auto-crops and places both crisp, true-to-scale on a single A4 page ready for 1-tap printing.
5. **Multi-Printer Profiles & Automatic Failover:**
   - Save multiple printers (e.g., *Office Epson L3250*, *Shop Canon G4780*) via mDNS discovery or manual Static IP.
   - Optional **"Auto-Failover"** toggle: if Primary Printer is offline or jammed for > 30s, prompt to route pending queued jobs to Backup Printer in 1 tap.
6. **Optional Watermark / Footer Stamp:**
   - Quick toggle to stamp `CONFIDENTIAL`, `COPY`, `PAID`, or `Date/Time + Page X of Y` during PDF rendering.

---

## 4. MODERN UI / UX & ANIMATION DESIGN

- **Visual Theme:** Clean Material 3 design with sleek **Light & Dark Mode** (deep slate dark surface `#0F172A`, crisp white light cards `#FFFFFF`, electric indigo `#4F46E5` primary accent, emerald `#10B981` ready/success, amber `#F59E0B` warning/paused, coral red `#EF4444` fault/jam).
- **Bottom Navigation Bar (4 Focused Tabs):**
  1. **Dashboard** (Live Printer Card + Ink Levels + Active Job Banner + Business Counters & Cost KPIs + Quick Action FABs: *Print PDF*, *ID 2-in-1*, *Batch Queue*)
  2. **Quick Print** (PDF/Image Picker + Thumbnail Strip with Page Exclude + One-Click Preset Carousel + Collapsible Quick Options Panel + Compression Savings Pill + Primary Print/Queue CTA)
  3. **Queue** (Active Printing Card with live page animation + Waiting Queue with Priority Reorder + Error Recovery Banner + Pause/Resume Queue Toggle)
  4. **History & Settings** (Searchable Print Audit Log + CSV Export + Cost/Currency Settings + Multi-Printer Manager + Failover & Recovery Preferences)
- **Proper Loading & State Animations:**
  - **Discovery Radar Animation:** Smooth Compose Canvas pulsing radar rings when scanning Wi-Fi for printers.
  - **PDF Optimization Progress Ring:** Animated circular gauge showing live compression progress & animated size reduction counter.
  - **Active Printing Animation:** Animated paper-feed graphic + smooth linear progress indicator showing `Page X / Y` and transfer speed (`KB/s`).
  - **Shimmer Placeholders:** Smooth shimmer loading skeletons while PDF thumbnails render.
  - **Error Recovery Pulse:** Attention-grabbing amber/red pulsing status pill when paper runs out or Wi-Fi drops, with animated slide-in recovery action card.

---

## 5. PROJECT DIRECTORY STRUCTURE

Create a clean, idiomatic Android Gradle project:
```text
SwiftPrintPro/
├── .github/
│   └── workflows/
│       └── build-apk.yml          # Cloud APK build (JDK 17 + Gradle 8.10.2, no local Java needed)
├── gradle/
│   └── libs.versions.toml         # Version catalog for clean dependency management
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml    # Foreground service, Wi-Fi/NSD permissions, ACTION_SEND PDF/Image filters
│       ├── res/                   # Adaptive icon, themes, strings, file_paths.xml
│       └── java/com/swiftprint/pro/
│           ├── SwiftPrintApp.kt
│           ├── MainActivity.kt
│           ├── data/
│           │   ├── db/            # Room DB, DAOs, Entities (PrintJob, Preset, PrinterProfile, PrintHistory)
│           │   ├── prefs/         # DataStore business settings (cost per page, thresholds, auto-resume)
│           │   └── repository/    # Repositories exposing StateFlows
│           ├── engine/
│           │   ├── discovery/     # NsdPrinterDiscovery + StaticIpValidator
│           │   ├── snmp/          # Lightweight UDP SNMPv1/v2c Printer MIB reader (ink levels, status, errors)
│           │   ├── ipp/           # JIPP IPP Client + PWG-Raster/PCLm Encoder + Job/Printer Status Poller
│           │   ├── raw/           # High-speed RAW TCP Port 9100 streaming transport
│           │   ├── pdf/           # PdfOptimizerEngine (DPI downscale, grayscale, N-up, watermark, ID 2-in-1, safe page filtering)
│           │   └── recovery/      # PrintRecoveryStateMachine (fault classifier, reconnect backoff, manual duplex splitter)
│           ├── service/
│           │   └── PrintQueueForegroundService.kt  # WakeLock, WifiLock, persistent notification, non-blocking queue worker
│           └── ui/
│               ├── theme/         # Color, Type, Theme (Light & Dark Material 3)
│               ├── components/    # Animations (Radar, PaperFeed, Shimmer), InkLevelBars, PresetChips, RecoveryBanner
│               ├── dashboard/     # DashboardScreen + ViewModel
│               ├── print/         # QuickPrintScreen + PdfPreviewSheet + QuickOptionsPanel + IdCardToolScreen
│               ├── queue/         # QueueScreen + ViewModel
│               └── history/       # HistoryAndSettingsScreen + PrinterManagerSheet + CsvExporter
└── README.md                      # Setup, GitHub Desktop push guide, and APK download instructions
```

---

## 6. CLOUD CI/CD WORKFLOW (`.github/workflows/build-apk.yml`)

Generate `.github/workflows/build-apk.yml` with these exact modern GitHub Actions versions and zero dependency on a local `gradle-wrapper.jar`:
```yaml
name: Build SwiftPrint Pro APK

on:
  push:
    branches: [ main, master ]
  workflow_dispatch:

jobs:
  build-apk:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v7

      - name: Set up JDK 17
        uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: '17'

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v6
        with:
          gradle-version: '8.10.2'

      - name: Build Debug APK
        run: gradle assembleDebug --no-daemon --stacktrace

      - name: Upload SwiftPrint Pro APK
        uses: actions/upload-artifact@v7
        with:
          name: SwiftPrintPro-debug-apk
          path: app/build/outputs/apk/debug/app-debug.apk
          retention-days: 30
```

---

## 7. EXECUTION PLAN FOR ANTIGRAVITY (BUILD IN ORDER)

Execute all phases completely with **ZERO placeholder TODOs or unimplemented stubs**:

- **Phase 1 — Project Scaffold & Cloud CI:** Create `settings.gradle.kts`, `gradle/libs.versions.toml`, `build.gradle.kts`, `app/build.gradle.kts`, `AndroidManifest.xml`, `res/`, and `.github/workflows/build-apk.yml`.
- **Phase 2 — Data Layer:** Implement Room entities, DAOs, database singleton, default presets pre-population, DataStore business preferences, and repositories.
- **Phase 3 — PDF Engine & Tools:** Implement `PdfOptimizerEngine` (safe `pageCount` bounds, DPI downsampling, B&W grayscale conversion, N-up 2-in-1 / 4-in-1 layout, page exclusion/rotation, watermark stamping, and ID Card 2-in-1 A4 composer).
- **Phase 4 — Network, IPP, RAW 9100 & SNMP Engine:** Implement mDNS `NsdPrinterDiscovery`, static IP verifier, UDP SNMP Printer MIB reader (CMYK ink levels + paper/jam status), JIPP IPP client (`Get-Printer-Attributes`, `Print-Job`, `Get-Job-Attributes`, `Cancel-Job`, PWG-Raster/PCLm conversion), and RAW Port 9100 fast streamer.
- **Phase 5 — Foreground Service & Smart Recovery:** Implement `PrintQueueForegroundService` with WakeLock/WifiLock, pipelined page streaming, page-level checkpoint saving to Room, automatic Wi-Fi reconnect backoff, paper-out/jam pause-and-resume, and Smart Manual Duplex Pass 1 / Pass 2 orchestration.
- **Phase 6 — Modern Compose UI & Animations:** Build all 4 tabs (`Dashboard`, `Quick Print`, `Queue`, `History & Settings`), custom Compose Canvas loading/radar/paper-feed animations, Quick Options dock, One-Click Preset bar, Share-to-Queue overlay, ID Card 2-in-1 modal, and CSV Audit Exporter.
- **Phase 7 — Static Verification Audit (Mandatory Before Finishing):** Since we cannot run Gradle locally, perform a thorough static audit of EVERY file:
  1. Verify every import exists in the declared `libs.versions.toml` dependencies.
  2. Verify Compose Material 3 experimental APIs have `@OptIn(ExperimentalMaterial3Api::class)` where required.
  3. Verify `AndroidManifest.xml` declares all required permissions (`INTERNET`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `CAMERA`) and registers `PrintQueueForegroundService` with `android:foregroundServiceType="dataSync"`.
  4. Verify Room KSP plugin version strictly matches the Kotlin version in `libs.versions.toml`.
  5. Summarize any manual step (like pushing with GitHub Desktop and downloading the artifact from GitHub Actions).

Begin Phase 1 now and proceed cleanly through Phase 7.

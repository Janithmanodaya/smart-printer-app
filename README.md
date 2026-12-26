# SwiftPrint Pro — Smart Business & High-Speed Android Print App

Native Android application (Kotlin + Jetpack Compose + Material 3) engineered for fast, reliable, high-volume Wi-Fi/LAN printing on Epson EcoTank, Canon PIXMA, HP, Brother, and any IPP / RAW Port 9100 printer.

## Key Capabilities

- **True Background Print Queue (`PrintQueueForegroundService`):** Add unlimited PDFs & images back-to-back while printing continues with the screen locked or while using other apps (`WakeLock` + `WifiLock` + `BootCompletedReceiver` + Unrestricted Battery Mode toggle).
- **5-Day Saved Draft & Pre-Compressed Cache Vault:** Every PDF or image loaded into the app (printed or not yet printed) is stored cleanly for 5 days along with its compressed output so repeat prints skip redundant compression automatically, and expired drafts auto-clean after 5 days.
- **Glossy Photo & Image Printing:** Supports IPP `media-col` paper types (`Plain Paper`, `Photo Glossy`, `Semi-Gloss / Satin`, `Photo Matte`, `Cardstock`), `Borderless Fill`, `4x6 Photo`, `Passport 6-up` grid, and `Vivid Glossy Photo Boost`.
- **Zero-Lost-Track Error Recovery:** Detects Paper Empty, Paper Jam, Cover Open, Ink Empty, and Wi-Fi dropouts via IPP + SNMPv2c RFC 3805 Printer MIB, persisting exact page checkpoints in Room DB and resuming cleanly without reprinting completed pages.
- **Smart PDF Optimizer & Pre-Print Editor:** On-device DPI downsampling (`Turbo 150 DPI`, `Balanced 200 DPI`, `High 300 DPI`), true B&W grayscale stripping, N-up (`2-in-1`, `4-in-1`), watermarks/footers, page thumbnail exclusion, and 90° rotation.
- **Smart Extra Tools:** Smart Manual Duplex wizard (Pass 1 Odd → Flip Diagram → Pass 2 Even Reversed), ID Card / NIC 2-in-1 true-to-scale A4 tool, Android **Share-to-Queue** overlay, Multi-Printer Failover, Business Cost/Revenue Dashboard, CMYK Ink Bars, and CSV Audit Export.

## Build & Download APK via GitHub Actions (No Local Java/Android SDK Required)

This project builds cleanly in the cloud via [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml) using JDK 17 and Gradle 8.10.2.

### Step 1: Push to GitHub using GitHub Desktop
1. Open **GitHub Desktop**.
2. Choose **File → Add Local Repository** and select this folder (`Smart Printer app`).
3. If prompted to initialize a Git repository, click **Create a repository** (ensure `.gitignore` is kept).
4. Commit all files to `main` (e.g., commit message: `Initial SwiftPrint Pro complete app`).
5. Click **Publish repository** (or **Push origin**).

### Step 2: Download Your Compiled APK
1. Open your repository on **GitHub.com**.
2. Click the **Actions** tab → select the **Build SwiftPrint Pro APK** workflow run.
3. Once the green checkmark completes (~2–3 minutes), scroll down to **Artifacts** and download **`SwiftPrintPro-debug-apk`**.
4. Unzip and install `app-debug.apk` on your Android device (Android 8.0 / API 26+).

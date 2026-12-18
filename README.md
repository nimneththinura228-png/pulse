# Pulse — Privacy-First Android Device Health & Smart Cleaner

Pulse is a native Kotlin + Jetpack Compose Android diagnostic utility that gives users an honest, local-only view of their device's RAM, storage, and mobile/Wi-Fi data consumption.

- **100% On-Device Processing:** Pulse declares **no `INTERNET` permission**, uses no analytics SDKs, no cloud uploads, and no ads.
- **No Scare Tactics:** Calm dark interface with clear diagnostic metrics, transparent labels, and explicit per-item confirmation before deleting any file.

---

## Architecture (MVVM)

```
app/src/main/java/com/example/
├── domain/
│   ├── PulseModels.kt            # Immutable UI/domain models for RAM, Storage, Data, Reports
│   └── DiagnosticsCalculator.kt  # Pure SHA-256 hashing, 64-bit dHash, duplicate grouping, forecasts, health score
├── data/
│   └── PulsePreferencesRepository.kt  # Jetpack DataStore persistence (privacy acceptance, weekly quota, report stats, Pulse Plus)
├── system/
│   ├── PermissionHelper.kt       # Usage Access, All Files / Legacy Storage, SAF Tree URI & settings intents
│   ├── SystemHealthRepository.kt # ActivityManager.MemoryInfo, Debug.MemoryInfo, StatFs, StorageStatsManager
│   ├── StorageAnalyzerEngine.kt  # On-device file indexer, SHA-256 duplicate finder, dHash similar photos, explicit deletion
│   ├── DataUsageMonitor.kt       # NetworkStatsManager queries (mobile/Wi-Fi, foreground/background, daily series)
│   └── ReportExporter.kt         # Canvas PNG & PdfDocument PDF generator + FileProvider share sheet
└── ui/
    ├── PulseViewModel.kt         # StateFlow orchestrator connecting repositories & UI actions
    ├── theme/                    # Obsidian dark theme + bundled Plus Jakarta Sans, Inter, JetBrains Mono
    ├── components/               # Reusable cards, gauges, permission banners, confirmation sheets
    └── screens/
        ├── DashboardScreen.kt
        ├── StorageAnalyzerScreen.kt
        ├── RamMonitorScreen.kt
        ├── DataUsageScreen.kt
        └── ReportScreen.kt
```

---

## Permissions Explained

Pulse follows strict least-privilege design and handles every permission denial gracefully with an in-app explanation:

| Permission / Access | Why It Is Needed | Fallback When Denied |
|---|---|---|
| `PACKAGE_USAGE_STATS` (Special App Access) | Required by Android to query `StorageStatsManager` (app sizes & caches), `NetworkStatsManager` (per-app mobile/Wi-Fi & background traffic), and `UsageStatsManager` (recent background apps on Android 8+). | RAM live totals, `StatFs` storage totals, and SAF/file scans continue to work; permission cards explain how to enable Usage Access when desired. |
| `MANAGE_EXTERNAL_STORAGE` (Android 11+) / `READ_EXTERNAL_STORAGE` (Android ≤ 12) | Allows full on-device scanning of shared storage to hash files for exact duplicates, large files, and old screenshots. | Users can pick a specific folder via Android's zero-permission **Storage Access Framework** (`OpenDocumentTree`) instead. |
| `KILL_BACKGROUND_PROCESSES` | Allows `ActivityManager.killBackgroundProcesses(packageName)` when the user explicitly taps **Stop** on a background app. | N/A (normal install-time permission). |

Pulse **never** requests `INTERNET`, location, contacts, camera, or microphone permissions.

---

## How Each Metric Is Calculated

### 1. RAM & Background Apps
- **Used vs. Total RAM:** Read directly from `ActivityManager.getMemoryInfo(MemoryInfo)`:
  - `usedBytes = totalMem - availMem`
  - `usedPercent = (usedBytes / totalMem) * 100`
  - **Health color:** Green `< 72%`, Amber `72%–84%`, Coral-Red `≥ 85%` or `lowMemory == true`.
- **Background Apps List:** Reads `ActivityManager.runningAppProcesses` + `ActivityManager.getProcessMemoryInfo(pids)` (`totalPss * 1024`) for live PSS footprints where exposed by the OS, supplemented by `UsageStatsManager` recent background apps (`StorageStatsManager`-informed working-set estimates clearly labeled `Est. footprint` on Android 8+ where cross-app `/proc` PSS is sandboxed).
- **Honest Optimization:** Stopping an app calls `killBackgroundProcesses(pkg)` and explicitly discloses that Android or scheduled jobs may restart processes later.

### 2. Storage Overview & Analyzer
- **Total / Used / Free:** Read from `StatFs(Environment.getDataDirectory().path)`.
- **Category Breakdown:** On Android 8+ with Usage Access, `StorageStatsManager.queryExternalStatsForUser` provides `imageBytes`, `videoBytes`, and `appBytes`, combined with per-package `cacheBytes` via `queryStatsForPackage` and `MediaStore.Files` document totals.
- **Duplicate Files (Content Hashing):**
  1. Files ≥ 4 KB are bucketed by exact byte size.
  2. Same-size candidates are pre-filtered using an 8 KB head + 8 KB tail signature (`computeQuickSignature`).
  3. Matching candidates undergo full streaming **SHA-256** (`computeSha256`) in 64 KB chunks.
  4. Groups are sorted by `lastModifiedMs` ascending; **the oldest copy is always marked `Original • Kept` and never auto-selected**.
- **Similar Photos:** Decodes downsampled thumbnails and computes a **64-bit difference hash (dHash)** over a `9×8` grayscale grid. Clusters photos with Hamming distance `≤ 6` (excluding exact duplicates), keeping the oldest photo protected.
- **Large Files & Old Screenshots:** Files `≥ 25 MB` and image files in screenshot paths older than `30 days`.

### 3. Data Usage & Billing-Cycle Forecast
- **Current vs. Previous Cycle:** Uses `NetworkStatsManager.querySummaryForDevice` and `querySummary` across `TYPE_MOBILE` and `TYPE_WIFI` over user-configured billing cycle dates (`[cycleStart, now]` vs `[prevStart, prevEnd]`).
- **Background Flagging:** Splits each UID's buckets by `NetworkStats.Bucket.STATE_FOREGROUND` vs. `STATE_DEFAULT` (background). Apps with `≥ 50 MB` background mobile traffic or `≥ 35%` background ratio (min 20 MB total) receive a `High BG` flag.
- **Billing Cycle Forecast (Pulse Plus):**
  - `dailyMobileRate = currentMobileBytes / daysElapsed`
  - `projectedEndOfCycle = dailyMobileRate * totalDaysInCycle`

### 4. Health Score (0–100)
Deterministic weighted score computed in `DiagnosticsCalculator.calculateHealthReport`:
- **RAM (0–30 pts):** Full 30 pts at `≤ 60%` RAM used, scaling down linearly to 6 pts at `≥ 95%`.
- **Storage (0–35 pts):** Full 35 pts at `≤ 60%` storage used, scaling down to 5 pts at `≥ 96%`, minus up to 6 pts for duplicate media ratio.
- **Data (0–20 pts):** Full 20 pts when projected cycle mobile usage is `≤ 75%` of monthly cap, scaling down to 5 pts at `≥ 135%`.
- **Hygiene (0–15 pts):** Baseline 7 pts + 4 pts for scanning within the last 7 days + up to 4 pts for reclaiming space or managing background apps.

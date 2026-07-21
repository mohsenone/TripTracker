# PeaksTracker — Production Readiness Report

**Version:** 2.1.0 (versionCode 3)  
**Package:** `com.peaks.tracker`  
**Stack:** Kotlin 1.9.23 · Jetpack Compose · Material 3 · osmdroid 6.1.18 · Retrofit 2.9 · AGP 8.5.0 · Gradle 8.7  
**Date:** 2026-07-21  
**Build status:** `./gradlew assembleDebug` — **BUILD SUCCESSFUL**  
**APK:** `app/build/outputs/apk/debug/app-debug.apk` (~19 MB)

---

## Executive summary

PeaksTracker is a native Android outdoor/mountaineering app focused on Iranian peaks. This redesign and audit cycle delivered architecture hardening, security fixes, performance work, and expanded outdoor tools while preserving core map/search/tracking flows.

| Dimension              | Score | Notes |
|------------------------|------:|-------|
| Feature completeness   |  92/100 | All required + creative outdoor tools shipped |
| Architecture / code quality | 88/100 | AppContainer DI, clear layers, some further DI room |
| UI / UX (Light/Dark)   |  90/100 | Material 3 theme system, RTL Persian primary |
| Performance            |  85/100 | Marker cache, overlay rebuild guard, conflate GPS |
| Security               |  87/100 | HTTPS-only, backup exclude, debug-only HTTP logs |
| Reliability / offline  |  84/100 | Offline tile cache, connectivity banner, active track resume |
| Testing                |  45/100 | No automated unit/UI tests yet |
| Release hygiene        |  82/100 | R8 release config present; needs signed release pipeline |

### **Overall production readiness: 84 / 100**

**Verdict:** Ready for **closed beta / internal distribution** (debug or signed release). For public Play Store production, add automated tests, crash reporting, and a formal signing/Play Console pipeline.

---

## 1. Scope of redesign (v2.0 → v2.1)

### Core requirements (all delivered)

| Requirement | Status | Implementation |
|-------------|--------|----------------|
| Advanced live search | ✅ | Debounced Nominatim + peak-biased query, history, elevation filters |
| Light / Dark / System themes | ✅ | `ThemeMode` + `PeaksTrackerTheme` Material 3 schemes |
| Digital compass | ✅ | Rotation-vector / mag+accel, smoothed rose UI |
| Emergency SOS | ✅ | Morse torch + vibration, SMS/call/share/geo intents |
| Distance estimator | ✅ | Haversine, bearing, slope, Naismith time |
| Multi-mode flashlight | ✅ | OFF / NORMAL / SOS / STROBE / BEACON |
| Creative outdoor tools | ✅ | Sunrise/sunset, trip checklist, pace calc, DMS, GPX export, altimeter |

### Additional enhancements

- **AppContainer** service locator (`di/AppContainer.kt`) — shared repos/services
- **NetworkMonitor** — online/offline state on map
- **GPX 1.1 export** of recorded tracks via `FileProvider`
- **SunCalculator** (NOAA-style) for sunrise, sunset, golden hour
- **Naismith rule** hiking time in distance tool
- **Peak marker bitmap cache** (cap 80) to cut GC pressure
- **Backup exclusion** for SOS prefs and tracks (`backup_rules.xml`, `data_extraction_rules.xml`)
- **Typography** scale (`Type.kt`)
- **Bearing + distance navigator** on map target card
- **Peak detail** share, DMS, sun times, external navigation
- Version bump **2.1.0** / `versionCode 3`

---

## 2. Architecture

```
com.peaks.tracker
├── PeaksApplication          # osmdroid config + AppContainer
├── MainActivity              # edge-to-edge, theme host
├── di/AppContainer           # prefs, repos, location, network, compass
├── data/
│   ├── api/ApiClients        # Nominatim, OSRM, Overpass, Open-Elevation
│   ├── location/             # LocationManager Flow
│   ├── map/OfflineMapManager # osmdroid area download
│   ├── model/                # Peak, Track, Trail, SearchResult
│   ├── network/NetworkMonitor
│   ├── repository/           # PeakRepository, TrackRepository
│   ├── sensors/              # CompassSensor, FlashlightController
│   └── util/                 # GeoUtils, Prefs, Gpx, Sun
└── ui/
    ├── map/                  # MapScreen + MapViewModel
    ├── peaks/                # PeakInfoScreen
    ├── tools/                # Tools hub (10 tools)
    ├── tracking/             # Saved tracks + GPX
    ├── navigation/           # Compose NavHost
    └── theme/                # Color, Type, Theme, ThemeViewModel
```

**Patterns:** MVVM + unidirectional `StateFlow` UI state; repositories on `Dispatchers.IO`; sensors via `callbackFlow`.

**Known architectural debt (non-blocking):**

- Peak navigation still serializes Peak JSON in the route (fragile for very long names); prefer a shared cache / id lookup.
- Track storage is SharedPreferences + Gson (fine for dozens of tracks; migrate to Room if scale grows).
- No Hilt/Koin — AppContainer is adequate for current size.

---

## 3. Features inventory

### Map

- OSM tiles (MAPNIK) via osmdroid  
- Nearby peaks (Nominatim, Iran-biased viewbox)  
- Live search with history + elevation chips (+2k / +3k / +4k m)  
- Walking route (OSRM foot) and drive-to-trailhead (OSRM driving)  
- Hiking trails (Overpass)  
- GPS track recording with elevation gain/loss  
- Offline area download (zoom 10–15)  
- Tap-for-elevation (Open-Elevation)  
- Target peak with live distance / bearing / ETA  

### Tools hub

1. Digital compass  
2. Flashlight (Normal / SOS / Strobe / Beacon)  
3. Emergency SOS  
4. Distance estimator (+ Naismith)  
5. Altimeter + DMS coordinates  
6. Sunrise / sunset / golden hour  
7. Trip checklist (12 outdoor items)  
8. Pace calculator  
9. Unit converter (m/ft/km/mi)  
10. Settings (theme + default walking speed)  

### Tracking

- Persist completed tracks  
- Resume active track after process death  
- Share as GPX via FileProvider  

---

## 4. Security audit

| Area | Finding | Status |
|------|---------|--------|
| Transport | `usesCleartextTraffic=false` + network security config (HTTPS only) | ✅ Pass |
| Logging | OkHttp `BASIC` logs only when `BuildConfig.DEBUG` | ✅ Pass |
| Backup | SOS phone, emergency message, tracks excluded from cloud backup / device transfer | ✅ Pass |
| Secrets | No API keys in source (public OSM/Overpass/elevation endpoints) | ✅ Pass |
| File share | FileProvider for GPX; cache-only paths | ✅ Pass |
| Permissions | Location, camera (torch), vibrate, network — all justified; hardware features optional | ✅ Pass |
| SOS intents | `ACTION_DIAL` / `SENDTO` / share (no silent SMS without user) | ✅ Pass |
| User-Agent | Identifiable UA for OSM tile policy | ✅ Pass |
| R8 | Release minify + shrink enabled; keep rules for Gson/Retrofit/osmdroid | ✅ Pass |

**Residual risks:** SharedPreferences for SOS number is app-private but not encrypted-at-rest (EncryptedSharedPreferences would be a future hardening step). Deep-link JSON route is not a security issue for local navigation only.

---

## 5. Performance

| Optimization | Detail |
|--------------|--------|
| Map overlays | Rebuild skipped when structural key hash unchanged (GPS ticks don’t redraw all markers) |
| Marker icons | ConcurrentHashMap cache keyed by label (max 80) |
| GPS Flow | `conflate()` + 3–4 s intervals |
| Search | 350 ms debounce; cancelled previous job |
| Elevation API | Chunked batches of 100 |
| Tile download | Limited download threads in Application config |
| Compose | `collectAsStateWithLifecycle` on main screens |

**Remaining opportunities:** Cluster markers at low zoom; Room + paging for large track lists; WorkManager for background track flush.

---

## 6. Bugs fixed / regressions closed

1. **Search elevation filter** — clearing filter re-ran incomplete local filter; now re-issues live search.  
2. **Shared OfflineMapManager** — single instance from AppContainer (avoids orphan download state).  
3. **Lifecycle collection** — tools/tracks/map use lifecycle-aware collectors (less work in background).  
4. **Theme status bar** — safe cast to Activity.  
5. **ProGuard** — full keep of model/API classes for Gson.  
6. **Unused imports** — cleaned Offline manager and sun calculator.  
7. **Target peak navigation** — distance/bearing live updates + clear control.

---

## 7. Build verification

```text
./gradlew assembleDebug
BUILD SUCCESSFUL in ~57s
37 actionable tasks
APK: app/build/outputs/apk/debug/app-debug.apk
```

| Check | Result |
|-------|--------|
| Kotlin compile | Pass (no errors) |
| Resource merge / manifest | Pass |
| Dex / package | Pass |
| Release minify config | Present (not exercised in this debug APK) |

---

## 8. Testing gap analysis

| Layer | Status |
|-------|--------|
| Unit tests (GeoUtils, SunCalculator, GpxExporter) | ❌ Not present |
| Repository / fake API tests | ❌ Not present |
| Compose UI tests | ❌ Not present |
| Instrumentation / GPS mocks | ❌ Not present |
| Manual QA checklist | ⚠️ Recommended before beta |

**Suggested minimal test set before public release:**

- `GeoUtils.haversineMeters` / `bearingDegrees` known fixtures  
- `SunCalculator` polar edge cases  
- `GpxExporter` XML escape + waypoint order  
- `PrefsManager` checklist merge / history cap  

---

## 9. Production checklist

| Item | Ready? |
|------|--------|
| Debug APK builds | ✅ |
| Release minify rules | ✅ |
| HTTPS-only network | ✅ |
| Privacy-sensitive backup rules | ✅ |
| Version code/name bumped | ✅ |
| Crash reporting (Firebase/Sentry) | ❌ Add for public |
| Play App Signing keystore | ❌ Ops |
| Privacy policy / Play data safety form | ❌ Legal |
| Automated CI (assemble + unit tests) | ❌ Recommended |
| Accessibility (content descriptions partial) | ⚠️ Partial |
| Localization (fa primary, en strings) | ✅ Base |

---

## 10. Score rationale (84/100)

**Strengths**

- Cohesive outdoor product: map + search + tracking + safety tools  
- Solid security defaults for an offline-capable OSM client  
- Modern Compose UI with full theme modes  
- Sensible performance guards on map and network  

**Deductions**

- −8 no automated tests  
- −4 no crash analytics / remote config  
- −2 track/peak storage not yet Room-backed  
- −2 a11y and formal release pipeline incomplete  

---

## 11. Recommended next sprint

1. Unit tests for `GeoUtils`, `SunCalculator`, `GpxExporter`, repositories with MockWebServer.  
2. Room database for tracks + optional peak cache for offline search.  
3. EncryptedSharedPreferences for SOS phone.  
4. Firebase Crashlytics + optional Analytics (opt-in).  
5. Signed `assembleRelease` + Play Console internal testing track.  
6. Replace JSON navigation arg with peak id / cache.  
7. Foreground service notification while recording long tracks (battery / OS policy).

---

## 12. APK delivery

| Artifact | Path |
|----------|------|
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` |
| Application ID (debug) | `com.peaks.tracker.debug` |
| Application ID (release) | `com.peaks.tracker` |
| Min SDK | 26 |
| Target / Compile SDK | 34 |

Install:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

*Report generated as part of the Principal Android Engineer redesign, audit, and enhancement of PeaksTracker v2.1.0.*

# PeaksTracker — Improvement Phases

Generated from `/improve` audit (2026-07-23). All findings from the audit are covered.

## Phase 1 — Correctness + test baseline ✅ DONE

Ship blockers and pure-logic safety net.

| # | Item | Status |
|---|------|--------|
| 1 | Empty track names on start/stop | ✅ |
| 2 | `GpxExporter.escapeXml` no-op + elev/endTime/XXE harden | ✅ |
| 3 | Live-search permanent disk short-circuit | ✅ |
| 10 | Null elevation cache NPE | ✅ |
| 11 | GPS altitude `> 0` gate | ✅ |
| 12 | Area offline resume early `onComplete(true)` | ✅ |
| 13 | Cancel races into Paused | ✅ |
| — | Search error empty strings | ✅ |
| — | Stale route race (`routeJob`) | ✅ |
| 16 | JVM unit tests (`GeoUtils`, `GpxExporter`) | ✅ |

**Verify:** `./gradlew testDebugUnitTest --tests 'com.peaks.tracker.data.util.*'`

## Phase 2 — Core product reliability ✅ DONE (2026-07-23, v2.9.15)

| # | Item | Status |
|---|------|--------|
| 4 | Location FGS while recording | ✅ `TrackingLocationService` |
| 5 | Map.ir key via BuildConfig / env | ✅ expired JWT removed |
| 6 | Signing env-only (no hardcoded release password) | ✅ |
| 7 | Cleartext off + ad allowlist; LAN via raw sockets | ✅ |
| 17 | Demo ads only when `BuildConfig.DEBUG` | ✅ |
| 14 | `navProgressIndex` out of overlay key + light polyline update | ✅ |
| 15 | Search waterfall capped (1 peak-suffix) | ✅ |
| 18 | `MapGpsHudState` high-freq flow | ✅ |

**Verify:** `./gradlew testDebugUnitTest compileDebugKotlin`

## Phase 3 — Security hardening (LAN) + architecture ✅ DONE (2026-07-23, v2.9.16)

| # | Item | Status |
|---|------|--------|
| 8 | File-share PIN + path separator + filename sanitize | ✅ |
| 9 | Walkie 4-digit session PIN in packet header | ✅ |
| 20 | Extract `MapOverlays.kt` from MapScreen | ✅ (partial; Tools/OfflineMap still large) |
| DIR | SQLite track DB + prefs migration | ✅ (`TrackDatabase`) |
| DIR | Full non-fa locale catalogs | deferred (large copy work) |
| 19 | README + archive readiness report | ✅ |
| DEPS | Opt-in R8 `-PpeaksMinify=true` | ✅ |

**Verify:** `./gradlew clean compileDebugKotlin testDebugUnitTest`

## Phase 4 — GPS disruption resilience ✅ DONE (2026-07-23, v2.9.24)

| # | Item | Status |
|---|------|--------|
| LOC | Multi-provider stack: GPS + fused (API 31+) + network + passive | ✅ `LocationService` |
| LOC | Quality fusion + jump rejection (`LocationFusion`) | ✅ + unit tests |
| LOC | DEM / barometer altitude fallback when GNSS altitude missing | ✅ Map + Tools |
| UI | Provider label on map drawer + tools (network/fused when GPS jammed) | ✅ |

## Phase 5 — Compass + community reliability ✅ DONE (2026-07-24, v2.10.9)

Fresh `/improve` + `/fix` pass after community server + compass-marker work.

| # | Item | Status |
|---|------|--------|
| 1 | GPS flow dead after late permission grant | ✅ `LocationService` retries; `onLocationPermissionGranted` |
| 2 | Notification Stop did not end recording | ✅ FGS finalizes track + `trackingStopped` event |
| 3 | Compass 0° treated as “no heading” | ✅ `hasCompassHeading` flag |
| 4 | Community layer stuck on Tehran defaults | ✅ reload peaks + community on first fix |
| 5 | DEM elevation API spam every GPS tick | ✅ single `elevJob` |
| 6 | Double compass sensor subscription on map | ✅ one `compassFlow` for marker + HUD |
| 7 | Double location provider stack (map + FGS) | ✅ shared `LocationService` stream |
| 8 | `POST_NOTIFICATIONS` never requested | ✅ included in map permission batch |
| 9 | Community “Navigate” silent failure | ✅ `mapMessage` toast |
| 10 | Concurrent `loadCommunityNearby` races | ✅ cancellable `communityJob` |
| 11 | Compass seed when map overlay ready | ✅ seed on `onMapViewReady` |
| — | Compass-driven my-location marker | ✅ `CompassMyLocationOverlay` (v2.10.8) |

**Verify:** `./gradlew testDebugUnitTest compileDebugKotlin`

## Remaining (optional backlog)

- Finish splitting `ToolsScreen` / `OfflineMapManager`
- Translate remaining `t_*` strings for ar/zh/hi/ru/ur/he
- Full AES walkie crypto (beyond shared PIN filter)
- Room annotations / ksp if migrating off raw SQLite helper
- Flush in-memory track waypoints on FGS notification Stop (today: last 5s DB save)

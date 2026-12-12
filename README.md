# CycleCount — Samsung Battery Health & Cycle Count

An offline, Google Play-compliant Android app that streamlines the Samsung `*#9900#` SysDump battery health (`mSavedBatteryAsoc`) and cycle count (`mSavedBatteryUsages`) workflow—eliminating the need for third-party log viewers like LogLog and manual text searching.

## What It Improves Over the Manual Reddit Method

1. **One-Tap Dialer / Copy**: Opens the dialer pre-filled with `*#9900#` (no `CALL_PHONE` permission needed) or copies it to the clipboard, with an inline reminder about **Auto Blocker**.
2. **No LogLog App Required**: Uses Android's **Storage Access Framework (SAF)** (`ACTION_OPEN_DOCUMENT_TREE` / `ACTION_OPEN_DOCUMENT`) so the user picks `Internal storage → log` once. Future scans are 1-tap.
3. **Fast Streaming Parser**: Streams large `dumpState_*` logs (including `.log`, `.txt`, `.gz`, and `.zip`) in the background without freezing, extracting:
   - `mSavedBatteryAsoc` (Battery Health %)
   - `mSavedBatteryUsages` (divided by 100 for exact cycle count, e.g. `33248` → `332.48`)
   - `mSavedBatteryMaxTemp` & `mSavedBatteryMaxCurrent` (when present)
4. **Live Telemetry & History**: Shows live `BatteryManager` stats (including Android 14+ `BATTERY_PROPERTY_CYCLE_COUNT` if exposed by the OS) and stores local scan history.

## Play Store Readiness

- **Zero dangerous permissions**: No `MANAGE_EXTERNAL_STORAGE`, no `READ_EXTERNAL_STORAGE`, no `CALL_PHONE`, and no `INTERNET` permission.
- **100% Offline**: All log parsing and history storage stay on-device.

## Building

```bash
# Run unit tests & build debug APK
./gradlew testDebugUnitTest assembleDebug

# Build signed Play Store App Bundle (.aab)
./gradlew bundleRelease
```
# cycleCount

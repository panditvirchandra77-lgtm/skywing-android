# SkyWing (`app.skywing.live`)

Standalone Android live voice-browser scaffold combining:
- **Glasswing Live**: live `WebView` + visible AI actions + touch-to-interrupt safety + WebView debugging (`CDP`)
- **Skydive** (`skydive-interfaces.md`):
  - **`DomDiffEngine.kt`**: incremental DOM/AX diffs (`+` added, `~` changed, `-removed` ID ranges) with stable WeakMap IDs
  - **Picture-pixel coordinate frame + revision lock**: rejects clicks from stale frames
  - **`ActionGuard.kt`**: mandatory per-turn `get_app_state` precondition + quiet-period input budgeting (`clickQuietPeriodMs`, `keyboardQuietPeriodMs`, `directInputFreeMsMax`)
  - **`InkOverlayView.kt`**: pink tap dot, highlight rect, and label annotations over the live WebView

## Build APK

### Option A: GitHub Actions (1-click)
Push this folder to a GitHub repo → **Actions** tab → download `SkyWing-debug-apk`.

### Option B: Local / Nebula (`android-sdk`)
```bash
export ANDROID_HOME=/home/nebula/android-sdk
gradle assembleDebug --no-daemon
# Output: app/build/outputs/apk/debug/app-debug.apk
```

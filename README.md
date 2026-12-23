# VM Stream

Private, lightweight Android streaming app built with Kotlin, Jetpack Compose, Material 3, Media3 (`ExoPlayer` + `MediaSessionService`), and `yt-dlp`.

- **Package**: `com.vmapps.stream`
- **Version**: `v1.0.0` (`versionCode = 1`)
- **ABI**: `arm64-v8a` only
- **Minify**: `isMinifyEnabled = false`

## Features
- In-app YouTube search (`ytsearch:`) and direct ad-free playback.
- Paste or Share links from Instagram, Facebook, X, Reddit, Vimeo, SoundCloud, JioSaavn, and more.
- Smooth `MergingMediaSource` playback for separate HD video + audio streams (no heavy FFmpeg binary required).
- Background audio playback via `Media3 MediaSessionService` with notification and lock-screen play/pause/seek controls.
- In-app `yt-dlp` auto-update button and QuickJS runtime status indicator.
- 5 Material 3 theme swatches (`Midnight Cyan`, `AMOLED Black`, `Emerald`, `Royal Violet`, `Daylight`) with full `surfaceContainer*` tokens.
- Slim switches (`VmSlimSwitch`) and floating pill bottom navigation bar (`VmFloatingBottomBar`).
- Exact `1:1` EN/HI bilingual string parity.

## Deploy (Termux)
```bash
ship-app vm-stream latest:vm-stream -m "Initial VM Stream v1.0.0 release"
```

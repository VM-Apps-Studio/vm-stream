# VM Stream

Private, lightweight Android streaming app built with Kotlin, Jetpack Compose, Material 3, Media3 (`ExoPlayer` + `MediaSessionService`), and `yt-dlp`.

- **Package**: `com.vmapps.stream`
- **Version**: `v1.2.1` (`Build 8`)
- **ABI**: `arm64-v8a` only
- **Minify**: `isMinifyEnabled = false`

## Features
- **Phase 1 (Playback Engine)**: YouTube in-app search (`ytsearch12:`), paste/share link playback (`ACTION_SEND`), `MergingMediaSource` for H.264/MP4 HD video + audio with separate HTTP headers, progressive MP4 fallback, `vm-downloader`'s YouTube `player_client` fallback ladder + `--rm-cache-dir`, exact HTTP error diagnostics, auto retry, and `Retry` button.
- **Phase 2 (Player & Search UX)**: Lightweight `LruCache` 16:9 video thumbnails with duration badges, playback speed selector (`0.75×`–`2×`), PiP, and landscape fullscreen toggle.
- **Phase 3 (Library & Controls)**: Lightweight JSON `HistoryStore` (Recent History & Saved Favorites), Favorite heart toggle, and Sleep Timer (`Off`, `15m`, `30m`, `60m`).
- **Engine & Updates**: Background audio via `Media3 MediaSessionService`, in-app `yt-dlp` auto-update + QuickJS status, 5 theme swatches (`surfaceContainer*` tokens), `VmSlimSwitch`, `VmFloatingBottomBar`, `84/84` EN/HI exact parity, and persistent signing auto-updater (`VM-Apps-Studio/vm-app-releases`).

## Deploy (Termux)
```bash
ship-app vm-stream latest:vm-stream -m "Phase 4: Final polish & audit (v1.2.1)"
```
